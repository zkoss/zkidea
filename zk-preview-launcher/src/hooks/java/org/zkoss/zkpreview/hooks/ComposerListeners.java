package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.event.Events;
import org.zkoss.zk.ui.select.Selectors;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The listeners a composer's class wires by convention, reconstructed from its class files the
 * way ZK wires them at run time: S4 {@code @Listen}, S5 {@code onX$id}, S6b plain {@code onX}.
 * Done the same way in both isolation modes, so a listing reads alike whether or not the composer
 * ran; under isolation, a composer that calls {@code addEventListener} (S7) is undetermined.
 */
final class ComposerListeners {

    private static final String LISTEN_ANNOTATION = "Lorg/zkoss/zk/ui/select/annotation/Listen;";
    private static final String DEFAULT_LISTEN_EVENT = "onClick";
    private static final char FORWARD_METHOD_SEPARATOR = '$';
    /** {@code ConventionWires.addForwards} looks at names of 5+ chars whose last {@code $} is past {@code onX}. */
    private static final int MIN_FORWARD_METHOD_LENGTH = 5;
    private static final int MIN_SEPARATOR_INDEX = 3;

    /** A source component and event a {@code onX$id} method name leads to. */
    private record ForwardSource(Component component, String event) {
    }

    private final ListenerListing listing;
    private final ControllerClasses classes;
    private final ZkInternals internals;
    private final boolean isolated;
    /** Component, event and handler of each {@code @Listen} row: ZK wires a method once per event and component. */
    private final Set<List<Object>> wiredListens = new HashSet<>();

    ComposerListeners(ListenerListing listing, ControllerClasses classes, ZkInternals internals, boolean isolated) {
        this.listing = listing;
        this.classes = classes;
        this.internals = internals;
        this.isolated = isolated;
    }

    /** @param applyComp the component whose {@code apply} named {@code className} */
    void add(Component applyComp, String className) {
        ControllerClass composer;
        try {
            composer = classes.resolve(className);
        } catch (UnreadableClassException e) {
            listing.undetermined(applyComp, e.reason(), e.detail());
            return;
        }
        switch (composer.kind()) {
            case SELECTOR:
                addListenMethods(applyComp, composer);
                break;
            case FORWARD:
                addForwardMethods(applyComp, composer);
                addPlainEventMethods(applyComp, composer);
                break;
            case GENERIC:
                addPlainEventMethods(applyComp, composer);
                break;
            case OTHER:
                break;
            default:
                throw new IllegalStateException("unhandled composer kind " + composer.kind());
        }
        if (isolated) {
            for (String caller : composer.addEventListenerCallers()) {
                listing.undetermined(applyComp, ListenerListing.Reason.ADD_EVENT_LISTENER_CALL, caller);
            }
        }
    }

    /** S4, mirroring {@code Selectors.wireEventListeners0} with ZK's own value parser and selector matching. */
    private void addListenMethods(Component applyComp, ControllerClass composer) {
        for (ControllerMethod method : composer.publicMethods()) {
            List<String> values = method.method().annotationValues(LISTEN_ANNOTATION);
            if (values == null || values.isEmpty()) {
                continue;
            }
            Optional<String[][]> listenClauses;
            try {
                listenClauses = internals.splitListenValue(values.get(0));
            } catch (RuntimeException e) {
                listing.undetermined(applyComp, ListenerListing.Reason.SELECTOR_UNPARSABLE, values.get(0));
                continue;
            }
            listenClauses.ifPresent(all -> {
                for (String[] clause : all) {
                    addListenClause(applyComp, method, clause);
                }
            });
        }
    }

    /** @param clause {@code [event or null, selector]}; the event may carry a priority, {@code onClick(10)} */
    private void addListenClause(Component applyComp, ControllerMethod method, String[] clause) {
        String event = clause[0] == null ? DEFAULT_LISTEN_EVENT : clause[0].replaceFirst("\\(.*$", "");
        String selector = clause[1];
        List<Component> matched;
        try {
            matched = Selectors.find(applyComp, selector);
        } catch (RuntimeException e) {
            listing.undetermined(applyComp, ListenerListing.Reason.SELECTOR_UNPARSABLE, selector);
            return;
        }
        if (matched.isEmpty()) {
            listing.warning(ListenerListing.WarningKind.LISTEN_SELECTOR_MATCHES_NOTHING, selector, method.handler());
        }
        for (Component target : matched) {
            if (wiredListens.add(List.of(target, event, method.handler()))) {
                listing.add(target, new ListenerRow(event, ListenerSource.LISTEN).detail(selector).handler(method));
            }
        }
    }

    /**
     * S5, mirroring {@code ConventionWires.addForwards}: ids are read right to left, each looked up
     * from the previous component. ZK's last fallback, {@code page.getXelVariable}, needs an
     * execution and is not tried; a method whose ids find nothing is skipped, as ZK skips it.
     */
    private void addForwardMethods(Component applyComp, ControllerClass composer) {
        Set<String> seen = new HashSet<>();
        for (ControllerMethod method : composer.publicMethods()) {
            String name = method.name();
            boolean forwardName = name.length() >= MIN_FORWARD_METHOD_LENGTH && Events.isValid(name)
                    && name.lastIndexOf(FORWARD_METHOD_SEPARATOR) >= MIN_SEPARATOR_INDEX;
            if (forwardName && seen.add(name)) {
                forwardSource(applyComp, name).ifPresent(source -> listing.add(source.component(),
                        new ListenerRow(source.event(), ListenerSource.FORWARD_COMPOSER).handler(method)));
            }
        }
    }

    private static Optional<ForwardSource> forwardSource(Component applyComp, String methodName) {
        Component source = applyComp;
        String event = methodName;
        int separator;
        while ((separator = event.lastIndexOf(FORWARD_METHOD_SEPARATOR)) >= MIN_SEPARATOR_INDEX) {
            Object found = source.getAttributeOrFellow(event.substring(separator + 1), true);
            if (!(found instanceof Component)) {
                return Optional.empty();
            }
            source = (Component) found;
            event = event.substring(0, separator);
        }
        return Optional.of(new ForwardSource(source, event));
    }

    /**
     * S6b, mirroring {@code GenericEventListener.bindComponent}. That also registers the
     * {@code onX$id} names, but only as the far end of S5's forwards, so they are left out here.
     */
    private void addPlainEventMethods(Component applyComp, ControllerClass composer) {
        Set<String> seen = new HashSet<>();
        for (ControllerMethod method : composer.publicMethods()) {
            String name = method.name();
            boolean plainEventName = Events.isValid(name) && name.indexOf(FORWARD_METHOD_SEPARATOR) < 0;
            if (plainEventName && seen.add(name)) {
                listing.add(applyComp, new ListenerRow(name, ListenerSource.COMPOSER_METHOD).handler(method));
            }
        }
    }
}

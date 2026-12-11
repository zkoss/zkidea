package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.AbstractComponent;
import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.select.Selectors;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The private ZK state the listing has no public API for: the forwards and listener objects a
 * component holds ({@code AbstractComponent._auxinf}) and ZK's own {@code @Listen} value parser.
 * The field layout is the same in ZK 9.6.0.2, 10.1 and 11.0 (ListenerListingTest runs all three);
 * when a ZK version changes it, the source that needed it is reported once as
 * {@code zkInternalsUnreadable} and left out, instead of failing the listing (D20).
 */
final class ZkInternals {

    /** One {@code forward} as ZK stores it; the target is a {@code Component}, a path or {@code null}. */
    record Forward(String event, Object target, String targetEvent) {
    }

    /** One listener object registered on a component for {@code event}. */
    record RegisteredListener(String event, Object listener) {
    }

    private enum Source {
        FORWARDS("forward (AbstractComponent._auxinf.forwards)"),
        LISTENERS("code listeners (AbstractComponent._auxinf.listeners)"),
        LISTEN_PARSER("@Listen (Selectors.splitListenAnnotationValues)");

        private final String description;

        Source(String description) {
            this.description = description;
        }
    }

    private final ListenerListing listing;
    private final Set<Source> unreadable = EnumSet.noneOf(Source.class);
    private Method listenParser;

    ZkInternals(ListenerListing listing) {
        this.listing = listing;
    }

    List<Forward> forwards(Component comp) {
        List<Forward> forwards = new ArrayList<>();
        try {
            for (Map.Entry<?, ?> entry : auxiliaryMap(comp, "forwards").entrySet()) {
                Object forwardInfo = entry.getValue();
                for (Object targetInfo : (Collection<?>) readField(forwardInfo, "targets")) {
                    forwards.add(new Forward((String) entry.getKey(), readField(targetInfo, "target"),
                            (String) readField(targetInfo, "event")));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return reportUnreadable(Source.FORWARDS, e);
        }
        return forwards;
    }

    List<RegisteredListener> listeners(Component comp) {
        List<RegisteredListener> listeners = new ArrayList<>();
        try {
            for (Map.Entry<?, ?> entry : auxiliaryMap(comp, "listeners").entrySet()) {
                for (Object listenerInfo : (Collection<?>) entry.getValue()) {
                    Object listener = readField(listenerInfo, "listener");
                    listeners.add(new RegisteredListener((String) entry.getKey(), listener));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return reportUnreadable(Source.LISTENERS, e);
        }
        return listeners;
    }

    /**
     * ZK's own split of a {@code @Listen} value into {@code [event, selector]} clauses, so the
     * listing parses exactly as {@code Selectors.wireEventListeners} does.
     *
     * @return the clauses; empty when this ZK lacks the private parser (reported once)
     * @throws RuntimeException ZK's own exception for a value it rejects
     */
    Optional<String[][]> splitListenValue(String value) {
        try {
            if (listenParser == null) {
                listenParser = Selectors.class.getDeclaredMethod("splitListenAnnotationValues", String.class);
                listenParser.setAccessible(true);
            }
            return Optional.of((String[][]) listenParser.invoke(null, value));
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause()
                    : new IllegalArgumentException(value, e.getCause());
        } catch (ReflectiveOperationException | RuntimeException e) {
            reportUnreadable(Source.LISTEN_PARSER, e);
            return Optional.empty();
        }
    }

    private static Map<?, ?> auxiliaryMap(Component comp, String name) throws ReflectiveOperationException {
        if (!(comp instanceof AbstractComponent)) {
            return Map.of();
        }
        Field auxinf = AbstractComponent.class.getDeclaredField("_auxinf");
        auxinf.setAccessible(true);
        Object auxInfo = auxinf.get(comp);
        Map<?, ?> map = auxInfo == null ? null : (Map<?, ?>) readField(auxInfo, name);
        return map == null ? Map.of() : map;
    }

    private static Object readField(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private <T> List<T> reportUnreadable(Source source, Exception cause) {
        if (unreadable.add(source)) {
            listing.undetermined(null, ListenerListing.Reason.ZK_INTERNALS_UNREADABLE,
                    source.description + ": " + cause);
        }
        return List.of();
    }
}

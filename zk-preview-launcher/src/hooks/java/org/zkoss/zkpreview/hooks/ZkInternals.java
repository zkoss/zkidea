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
 * The ZK state the listing reads by reflection: the forwards a component holds, the listener
 * objects it holds ({@code AbstractComponent._auxinf}) and ZK's own {@code @Listen} value parser.
 * Forwards go through the getters ZK 10 made public, and through the private fields only on a ZK
 * that lacks them (D25); the hooks compile against ZK 9.6.0.2, which has no such getters. The
 * private field layout is the same in ZK 9.6.0.2, 10.1 and 11.0 (ListenerListingTest runs all
 * three); when a ZK version changes what a source reads, that source is reported once as
 * {@code zkInternalsUnreadable} and left out, instead of failing the listing (D20).
 */
final class ZkInternals {

    /** One {@code forward} as ZK stores it; the target is a {@code Component}, a path or {@code null}. */
    record Forward(String event, Object target, String targetEvent) {
    }

    /** One listener object registered on a component for {@code event}. */
    record RegisteredListener(String event, Object listener) {
    }

    /** One way of reading the forwards a component holds; which one depends on the loaded ZK (D25). */
    interface ForwardReader {

        List<Forward> read(AbstractComponent comp) throws ReflectiveOperationException;

        /** What it reads, named in the {@code zkInternalsUnreadable} detail when reading fails. */
        String description();
    }

    /** ZK 10 and later: {@code getForwards()}, then the {@code ForwardInfo} and {@code TargetInfo} getters. */
    private static final class PublicGetterForwardReader implements ForwardReader {

        private final Method getForwards;
        private final Method getTargets;
        private final Method getTarget;
        private final Method getEvent;

        /** @throws ReflectiveOperationException when this ZK lacks one of the getters, as ZK 9.6 does */
        PublicGetterForwardReader() throws ReflectiveOperationException {
            getForwards = AbstractComponent.class.getMethod("getForwards");
            getTargets = nestedClass("ForwardInfo").getMethod("getTargets");
            Class<?> targetInfo = nestedClass("TargetInfo");
            getTarget = targetInfo.getMethod("getTarget");
            getEvent = targetInfo.getMethod("getEvent");
        }

        private static Class<?> nestedClass(String simpleName) throws ClassNotFoundException {
            return Class.forName(AbstractComponent.class.getName() + "$" + simpleName, false,
                    AbstractComponent.class.getClassLoader());
        }

        @Override
        public List<Forward> read(AbstractComponent comp) throws ReflectiveOperationException {
            List<Forward> forwards = new ArrayList<>();
            for (Map.Entry<?, ?> entry : forwardMap(comp).entrySet()) {
                for (Object targetInfo : (Collection<?>) getTargets.invoke(entry.getValue())) {
                    forwards.add(new Forward((String) entry.getKey(), getTarget.invoke(targetInfo),
                            (String) getEvent.invoke(targetInfo)));
                }
            }
            return forwards;
        }

        private Map<?, ?> forwardMap(AbstractComponent comp) throws ReflectiveOperationException {
            try {
                return (Map<?, ?>) getForwards.invoke(comp);
            } catch (InvocationTargetException e) {
                // getForwards() reads _auxinf.forwards without checking _auxinf, which stays null on a
                // component with nothing set (ZK 10.0, 10.1, 11.0); such a component has no forwards.
                if (e.getCause() instanceof NullPointerException) {
                    return Map.of();
                }
                throw e;
            }
        }

        @Override
        public String description() {
            return "AbstractComponent.getForwards()";
        }
    }

    /** ZK 9.6: {@code _auxinf.forwards}, then each {@code ForwardInfo}'s and {@code TargetInfo}'s fields. */
    private static final class PrivateFieldForwardReader implements ForwardReader {

        @Override
        public List<Forward> read(AbstractComponent comp) throws ReflectiveOperationException {
            List<Forward> forwards = new ArrayList<>();
            for (Map.Entry<?, ?> entry : auxiliaryMap(comp, "forwards").entrySet()) {
                for (Object targetInfo : (Collection<?>) readField(entry.getValue(), "targets")) {
                    forwards.add(new Forward((String) entry.getKey(), readField(targetInfo, "target"),
                            (String) readField(targetInfo, "event")));
                }
            }
            return forwards;
        }

        @Override
        public String description() {
            return "AbstractComponent._auxinf.forwards";
        }
    }

    private enum Source {
        FORWARDS("forward"),
        LISTENERS("code listeners (AbstractComponent._auxinf.listeners)"),
        LISTEN_PARSER("@Listen (Selectors.splitListenAnnotationValues)");

        private final String description;

        Source(String description) {
            this.description = description;
        }
    }

    private final ListenerListing listing;
    private final ForwardReader forwardReader;
    private final Set<Source> unreadable = EnumSet.noneOf(Source.class);
    private Method listenParser;

    ZkInternals(ListenerListing listing) {
        this(listing, forwardReaderOfLoadedZk());
    }

    /** Lets ForwardReaderTest supply a failing reader, the D20 path no pinned ZK reaches. */
    ZkInternals(ListenerListing listing, ForwardReader forwardReader) {
        this.listing = listing;
        this.forwardReader = forwardReader;
    }

    /** The public getters when this ZK has them all; the private fields only when it does not (D25). */
    static ForwardReader forwardReaderOfLoadedZk() {
        try {
            return new PublicGetterForwardReader();
        } catch (ReflectiveOperationException getterMissing) {
            return new PrivateFieldForwardReader();
        }
    }

    List<Forward> forwards(Component comp) {
        if (!(comp instanceof AbstractComponent)) {
            return List.of();
        }
        try {
            return forwardReader.read((AbstractComponent) comp);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return reportUnreadable(Source.FORWARDS,
                    Source.FORWARDS.description + " (" + forwardReader.description() + ")", e);
        }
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
        return reportUnreadable(source, source.description, cause);
    }

    /** @param what the source and what was read for it, named in the detail */
    private <T> List<T> reportUnreadable(Source source, String what, Exception cause) {
        if (unreadable.add(source)) {
            listing.undetermined(null, ListenerListing.Reason.ZK_INTERNALS_UNREADABLE, what + ": " + cause);
        }
        return List.of();
    }
}

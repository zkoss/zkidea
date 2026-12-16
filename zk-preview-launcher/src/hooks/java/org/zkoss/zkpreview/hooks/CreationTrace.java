package org.zkoss.zkpreview.hooks;

import org.zkoss.util.resource.Location;
import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.metainfo.ComponentInfo;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Which ZUL element ZK was creating on this thread when a render failed (FR-31, #155), so the
 * launcher can put that element's file and line on a failure whose message has none (a duplicate
 * {@code id}, an {@code <include>} whose target does not exist).
 *
 * <p>{@link PreviewUiFactory#newComponent} reports each element as it starts ({@link #enter}) and
 * as it finishes ({@link #exit}). A failure is attributed to:
 * <ul>
 *   <li>the innermost element still being created, when there is one: the failure came from
 *       building it (its properties, its parent check);</li>
 *   <li>otherwise the element finished last, but only when the failure's stack runs through that
 *       component's {@code afterCompose} and the element declares no child elements, so nothing
 *       else was created after it. This is the {@code <include>} case: ZK calls
 *       {@code afterCompose} after the element's children, and it loads the included page there.</li>
 * </ul>
 * Anything else, such as a composer failing after the whole tree was built, is attributed to no
 * element rather than to whichever element happened to be created last.
 *
 * <p>Thread-scoped for the same reason as {@link IsolationScope}: renders are concurrent and ZK
 * composes on the request thread here. The launcher calls {@link #reset} before each render and
 * {@link #failureLocation} on its failure path, by reflection and with JDK types only.
 */
public final class CreationTrace {

    private static final String AFTER_COMPOSE = "afterCompose";
    private static final String[] NO_LOCATION = new String[0];

    private static final ThreadLocal<CreationTrace> CURRENT = ThreadLocal.withInitial(CreationTrace::new);

    private final Deque<ComponentInfo> creating = new ArrayDeque<>();
    private ComponentInfo finishedLast;
    private Set<String> finishedLastClasses = Set.of();

    private CreationTrace() {
    }

    static void enter(ComponentInfo compInfo) {
        CURRENT.get().creating.push(compInfo);
    }

    static void exit(Component comp) {
        CreationTrace trace = CURRENT.get();
        trace.finishedLast = trace.creating.pop();
        trace.finishedLastClasses = classNamesOf(comp.getClass());
    }

    /** Forgets this thread's trace; the launcher calls it before each render. */
    public static void reset() {
        CURRENT.remove();
    }

    /**
     * {@code {path, line}} of the element the failure {@code error} belongs to, or an empty array
     * when it belongs to none. {@code path} is the location ZK's parser recorded (the page's system
     * id); the launcher turns it into a page path.
     */
    public static String[] failureLocation(Throwable error) {
        return CURRENT.get().failingElement(error)
                .flatMap(ElementLines::locationOf)
                .map(CreationTrace::toPathAndLine)
                .orElse(NO_LOCATION);
    }

    private Optional<ComponentInfo> failingElement(Throwable error) {
        if (!creating.isEmpty()) {
            return Optional.of(creating.peek());
        }
        if (finishedLast != null && finishedLast.getChildren().isEmpty() && failedInAfterCompose(error)) {
            return Optional.of(finishedLast);
        }
        return Optional.empty();
    }

    private boolean failedInAfterCompose(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            for (StackTraceElement frame : t.getStackTrace()) {
                if (AFTER_COMPOSE.equals(frame.getMethodName()) && finishedLastClasses.contains(frame.getClassName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> classNamesOf(Class<?> cls) {
        Set<String> names = new HashSet<>();
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            names.add(c.getName());
        }
        return names;
    }

    private static String[] toPathAndLine(Location location) {
        return new String[] {location.getPath(), String.valueOf(location.getLineNumber())};
    }
}

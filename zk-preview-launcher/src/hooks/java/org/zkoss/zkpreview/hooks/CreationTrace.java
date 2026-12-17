package org.zkoss.zkpreview.hooks;

import org.zkoss.util.resource.Location;
import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.metainfo.ComponentInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Which ZUL element ZK was creating on this thread when a render failed (FR-31, #155), so the
 * launcher can put that element's file and line on a failure whose message has none (a duplicate
 * {@code id}, an {@code <include>} whose target does not exist).
 *
 * <p>{@link PreviewUiFactory#newComponent} reports each element it creates ({@link #created}) and
 * each one whose creation threw ({@link #failed}). A failure is attributed to:
 * <ul>
 *   <li>the element whose creation threw, when that exception is in the failure's cause chain: the
 *       failure came from building it (its properties, its parent check). Tying it to the exception
 *       keeps an element whose failure project code caught and survived from being blamed for a
 *       later, unrelated one;</li>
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

    /** The element whose creation threw most recently in this render, and what it threw. */
    private ComponentInfo failedElement;
    private Throwable failedWith;
    private ComponentInfo finishedLast;
    private Set<String> finishedLastClasses = Set.of();

    private CreationTrace() {
    }

    static void created(ComponentInfo compInfo, Component comp) {
        CreationTrace trace = CURRENT.get();
        trace.finishedLast = compInfo;
        trace.finishedLastClasses = classNamesOf(comp.getClass());
    }

    /**
     * Records that creating {@code compInfo} threw {@code error}. The innermost element sees the
     * exception first; the enclosing elements it propagates through keep that attribution.
     */
    static void failed(ComponentInfo compInfo, Throwable error) {
        CreationTrace trace = CURRENT.get();
        if (trace.failedWith == null || !causeChainOf(error).contains(trace.failedWith)) {
            trace.failedElement = compInfo;
            trace.failedWith = error;
        }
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
        if (failedWith != null && causeChainOf(error).contains(failedWith)) {
            return Optional.of(failedElement);
        }
        if (finishedLast != null && finishedLast.getChildren().isEmpty() && failedInAfterCompose(error)) {
            return Optional.of(finishedLast);
        }
        return Optional.empty();
    }

    private static List<Throwable> causeChainOf(Throwable error) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable t = error; t != null && !chain.contains(t); t = t.getCause()) {
            chain.add(t);
        }
        return chain;
    }

    private boolean failedInAfterCompose(Throwable error) {
        for (Throwable t : causeChainOf(error)) {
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

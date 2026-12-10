package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Execution;
import org.zkoss.zk.ui.impl.AbortBySendRedirect;
import org.zkoss.zk.ui.sys.AbortingReason;
import org.zkoss.zk.ui.sys.ExecutionCtrl;
import org.zkoss.zk.ui.sys.Visualizer;
import org.zkoss.zk.ui.util.ExecutionCleanup;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Records where a page navigated to when it called {@code Executions.sendRedirect} during its own
 * first paint (#68), so the launcher can explain the redirect instead of serving a page whose only
 * effect is a client-side jump to a URL the preview cannot serve.
 *
 * <p>ZK answers such a call on an initial load by setting an {@link AbortBySendRedirect} on the
 * execution's visualizer and emitting a client {@code redirect} command, not an HTTP 302. This reads
 * that reason when the execution is cleaned up and stores the URL as an execution attribute, which
 * lands on the render's own request: each render has its own request, so concurrent renders cannot
 * see each other's target. The launcher reads it by the name in {@link #TARGET_ATTRIBUTE}.
 *
 * <p>Registered via the bundled {@code zk.xml} {@code <listener>}; active in both isolation modes,
 * because an Initiator or a zscript redirects whether or not the controllers run.
 */
public class RedirectRecorder implements ExecutionCleanup {

    /** The request attribute that holds the redirect target; read by the launcher by reflection. */
    public static final String TARGET_ATTRIBUTE = "org.zkoss.zkpreview.redirectTarget";

    /** The browsing-context keywords that, in the pane, all name the window that shows the page. */
    private static final List<String> THIS_WINDOW = List.of("_self", "_top", "_parent");

    @Override
    public void cleanup(Execution exec, Execution parent, List<Throwable> errs) throws Exception {
        Visualizer visualizer = ((ExecutionCtrl) exec).getVisualizer();
        if (visualizer == null) {
            return;
        }
        AbortingReason reason = abortingReason(visualizer);
        if (!(reason instanceof AbortBySendRedirect)) {
            return;
        }
        Object[] urlAndWindow = reason.getResponse().getRawData();
        Object url = urlAndWindow[0];
        if (url instanceof String && !((String) url).isEmpty() && navigatesThisWindow(urlAndWindow[1])) {
            exec.setAttribute(TARGET_ATTRIBUTE, url);
        }
    }

    /**
     * True when the redirect replaces the page in the pane. Another window ({@code _blank} or a
     * name) is only opened beside it, while this page composes and stays. The pane shows the page
     * as the top-level document, so {@code _top} and {@code _parent} name it too.
     */
    private static boolean navigatesThisWindow(Object window) {
        if (!(window instanceof String) || ((String) window).isEmpty()) {
            return true;
        }
        return THIS_WINDOW.stream().anyMatch(name -> name.equalsIgnoreCase((String) window));
    }

    /**
     * {@code getAbortingReason} is declared on ZK's {@code UiVisualizer}, a package-private class,
     * not on the {@link Visualizer} interface; hence the reflective call (verified on ZK 9.6, 10 EE
     * and 11).
     */
    private static AbortingReason abortingReason(Visualizer visualizer) throws ReflectiveOperationException {
        Method getter = visualizer.getClass().getMethod("getAbortingReason");
        getter.setAccessible(true);
        return (AbortingReason) getter.invoke(visualizer);
    }
}

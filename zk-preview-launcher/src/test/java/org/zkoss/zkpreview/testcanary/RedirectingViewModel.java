package org.zkoss.zkpreview.testcanary;

/**
 * A controller that redirects while it is constructed (#68), the controller case of a first-paint
 * redirect: once controllers run, the page navigates to {@link #TARGET}; isolated, it is never built.
 *
 * <p>This sourceSet has no ZK compile dependency and must not gain one (see
 * {@link FailingViewModel}), so {@code Executions.sendRedirect} is called by reflection through the
 * render thread's context class loader: the launcher sets it to the ZK loader for each render, while
 * this class's own loader cannot see ZK. For the same reason the redirect is in the constructor and
 * not in an {@code @Init} method, which would need ZK's annotation.
 */
public class RedirectingViewModel {

    public static final String TARGET = "/vmtarget";

    public RedirectingViewModel() throws ReflectiveOperationException {
        Class<?> executions = Class.forName("org.zkoss.zk.ui.Executions", true,
                Thread.currentThread().getContextClassLoader());
        executions.getMethod("sendRedirect", String.class).invoke(null, TARGET);
    }

    public String getGreeting() {
        return "REDIRECTINGVIEWMODELVALUE";
    }
}

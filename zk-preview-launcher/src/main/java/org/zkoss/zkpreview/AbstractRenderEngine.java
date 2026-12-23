package org.zkoss.zkpreview;

import org.zkoss.zkpreview.mockcore.MockHttpServletRequestCore;
import org.zkoss.zkpreview.mockcore.MockHttpServletResponseCore;
import org.zkoss.zkpreview.mockcore.MockServletContextCore;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Servlet-namespace-agnostic core of the render engine (review M1, Template Method). It owns the
 * entire drive logic — classloader isolation, bootstrapping {@code DHtmlLayoutServlet} (page render)
 * and {@code DHtmlUpdateServlet} (resource serving under {@code /zkau/web/*}) by reflection, the
 * render and resource service calls, the AU stub and shutdown — referencing only JDK types and the
 * {@code mockcore} bases. Everything whose type is tied to a servlet namespace — constructing the
 * mock servlet objects, the {@code ServletContextEvent}, and the {@code ServletRequest}/
 * {@code ServletResponse}/{@code ServletConfig}/{@code ServletContextEvent} class literals reflection
 * needs — is a {@code protected} seam the {@code jakarta}/{@code javax} subclasses fill in.
 *
 * <p>Companion to the {@code mockcore} Bridge: the same drift-prone logic that used to be copied per
 * namespace now lives in exactly one place. The subclasses hold no state and only construct their
 * own-namespace mocks, so the base constructor may safely call the seams during bootstrap.
 */
public abstract class AbstractRenderEngine implements RenderEngine {

    /** ZK's library-wide "how often to re-stat a cached resource" knob (unit: seconds). */
    private static final String CHECK_PERIOD_PROPERTY = "org.zkoss.util.resource.checkPeriod";

    /** ZK's "parse this file too, after {@code /WEB-INF/zk.xml}" knob. */
    private static final String CONFIG_PATH_PROPERTY = "org.zkoss.zk.config.path";

    /** The {@code ui-factory-class} the bundled {@code /preview/zk.xml} registers. */
    private static final String ISOLATION_UI_FACTORY = "org.zkoss.zkpreview.hooks.PreviewUiFactory";

    /** Longest controller-failure line put on a response header / into a warning. */
    private static final int FAILURE_LINE_LIMIT = 300;

    /** The hooks' {@code ExecutionCleanup} that records a first-paint {@code sendRedirect} (#68). */
    private static final String REDIRECT_RECORDER = "org.zkoss.zkpreview.hooks.RedirectRecorder";

    private static final int FIRST_REDIRECT_STATUS = 300;
    private static final int FIRST_NON_REDIRECT_STATUS = 400;

    /** ZK's {@code WebManager.ATTR_DESKTOP}: {@code DHtmlLayoutServlet} leaves the page's desktop on
     * the request under this name (the same string in the jakarta builds), still alive after
     * {@code service} returns. */
    private static final String DESKTOP_ATTRIBUTE = "javax.zkoss.zk.ui.desktop";
    /** How many desktops of controllers-on renders stay live for server events; the oldest goes first. */
    static final int LIVE_DESKTOP_LIMIT = 8;
    /** The parameter ZK's client names the desktop of an AU request with. */
    private static final String DESKTOP_ID_PARAMETER = "dtid";
    private static final String AU_CONTENT_TYPE = "text/plain;charset=UTF-8";
    /** Set by the HTTP layer itself, from the body it sends. */
    private static final java.util.Set<String> NOT_PASSED_ON = java.util.Set.of("content-type", "content-length",
            "content-encoding", "transfer-encoding");

    /** What a render answers with: the page, or the page's listener listing ({@code ?listeners=json}). */
    private enum Output { PAGE, LISTENERS }

    /** One request as it travels to every attempt that serves it, the isolated retry included. */
    private record RenderRequest(String zulPath, Map<String, String> headers, Output output) {
    }

    private final ScopedZkClassLoader zkLoader;
    private final ControllerPolicy controllerPolicy;
    private final LiveDesktops liveDesktops = new LiveDesktops(LIVE_DESKTOP_LIMIT, this::endSession);
    /** {@code IsolationScope.set(boolean)} / {@code .clear()} on the hooks classes, reached by
     * reflection for the same reason the servlets above are: the hook classes are compiled
     * against ZK and live on the scoped ZK classloader, so the main sourceSet must not -- and
     * cannot -- link against them. */
    private final Method isolationScopeSet;
    private final Method isolationScopeClear;
    /** {@code RedirectRecorder.TARGET_ATTRIBUTE}, read from the hooks class for the same reason. */
    private final String redirectTargetAttribute;
    /** {@code ListenerCollector.collect(Object desktop)} on the hooks classes, reached by reflection
     * for the same reason as {@link #isolationScopeSet}. JDK types only cross: a desktop in, a JSON
     * {@code String} out. */
    private final Method listenerCollect;
    /** {@code BindingCheck.check(String path)} on the hooks classes (FR-33): an {@code Optional<String>}
     *  JSON object back, empty for a missing page; JDK types only cross, as for the listing. */
    private final Method bindingCheck;
    /** The status ZK's renderer answers for a page it cannot find, and so the one a check answers too. */
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_OK = 200;
    private static final int HTTP_SERVER_ERROR = 500;
    /** {@code CreationTrace.reset()} and {@code CreationTrace.failureLocation(Throwable)} on the hooks
     * classes (FR-31): which element a failed render was creating. A {@code Throwable} in, a
     * {@code String[]} out. */
    private final Method creationTraceReset;
    private final Method creationTraceFailureLocation;
    /** Shared mock context created by the subclass; downcast back to the adapter type inside the seams. */
    protected final MockServletContextCore servletContext;
    /** ZK's {@code HttpSessionListener}, kept to end each render's session and, on {@link #close}, the
     * web app: it is the one that created ZK's {@code WebManager}, so only its {@code contextDestroyed}
     * destroys the web app ({@code DHtmlLayoutServlet.destroy} leaves a manager it did not create). */
    private final Object sessionListener;
    private final Method sessionDestroyedMethod;
    private final Object layoutServlet;
    private final Method layoutServiceMethod;
    private final Object updateServlet;
    private final Method updateServiceMethod;

    protected AbstractRenderEngine(List<File> zkJars, Path webappDir, ForbiddenLoadTracker forbiddenLoadTracker) {
        this(zkJars, webappDir, forbiddenLoadTracker, ControllerPolicy.fromProcessDefault());
    }

    protected AbstractRenderEngine(List<File> zkJars, Path webappDir, ForbiddenLoadTracker forbiddenLoadTracker,
            ControllerPolicy controllerPolicy) {
        alwaysRecheckSourcesOnDisk();
        readIsolationHooksAfterProjectSettings();
        this.controllerPolicy = controllerPolicy;
        this.zkLoader = IsolatedRuntime.buildZkClassLoader(zkJars, getClass().getClassLoader(),
                forbiddenLoadTracker);
        this.servletContext = createServletContext(webappDir);
        servletContext.configWarning().ifPresent(w -> System.err.println("[zk-preview] " + w));

        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            Class<?> listenerCls = zkLoader.loadClass("org.zkoss.zk.ui.http.HttpSessionListener");
            sessionListener = listenerCls.getConstructor().newInstance();
            listenerCls.getMethod("contextInitialized", servletContextEventClass())
                    .invoke(sessionListener, newServletContextEvent(servletContext));
            sessionDestroyedMethod = listenerCls.getMethod("sessionDestroyed", httpSessionEventClass());

            Class<?> layoutCls = zkLoader.loadClass("org.zkoss.zk.ui.http.DHtmlLayoutServlet");
            layoutServlet = layoutCls.getConstructor().newInstance();
            Object layoutConfig = createServletConfig("zkLoader", servletContext,
                    Map.of("update-uri", "/zkau", "compress", "false"));
            layoutCls.getMethod("init", servletConfigClass()).invoke(layoutServlet, layoutConfig);
            layoutServiceMethod = layoutCls.getMethod("service", servletRequestClass(), servletResponseClass());

            Class<?> updateCls = zkLoader.loadClass("org.zkoss.zk.au.http.DHtmlUpdateServlet");
            updateServlet = updateCls.getConstructor().newInstance();
            Object updateConfig = createServletConfig("auEngine", servletContext, Map.of());
            updateCls.getMethod("init", servletConfigClass()).invoke(updateServlet, updateConfig);
            updateServiceMethod = updateCls.getMethod("service", servletRequestClass(), servletResponseClass());
            requireIsolationHooks();

            Class<?> scopeCls = zkLoader.loadClass("org.zkoss.zkpreview.hooks.IsolationScope");
            isolationScopeSet = scopeCls.getMethod("set", boolean.class);
            isolationScopeClear = scopeCls.getMethod("clear");
            redirectTargetAttribute = (String) zkLoader.loadClass(REDIRECT_RECORDER)
                    .getField("TARGET_ATTRIBUTE").get(null);
            listenerCollect = zkLoader.loadClass("org.zkoss.zkpreview.hooks.ListenerCollector")
                    .getMethod("collect", Object.class);
            bindingCheck = zkLoader.loadClass("org.zkoss.zkpreview.hooks.BindingCheck")
                    .getMethod("check", String.class);
            Class<?> traceCls = zkLoader.loadClass("org.zkoss.zkpreview.hooks.CreationTrace");
            creationTraceReset = traceCls.getMethod("reset");
            creationTraceFailureLocation = traceCls.getMethod("failureLocation", Throwable.class);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to bootstrap the ZK mock webapp", e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    /**
     * ZK answered an error status instead of a page (#71). The only status observed in practice is
     * {@code 404}, which is how ZK reports a page it cannot find: {@code DHtmlLayoutServlet} fails
     * to obtain a desktop and calls {@code sendError} on the response. The gate is {@code >= 400}
     * rather than {@code == 404} because the alternative is the bug this replaces -- any other
     * status ZK chooses to set (its own {@code 503} when a session hits its concurrent-request
     * limit, reachable here since every preview shares one mock session) would otherwise be
     * answered as an empty {@code 200} again.
     *
     * <p>The captured body is deliberately dropped: {@code sendError} means "discard the buffer and
     * use the container's error page" in the servlet contract, and the measured body is empty
     * anyway. The reader gets the line built here instead, which the HTTP layer completes with the
     * docroot -- the one fact this engine does not know and the one a mistyped path needs.
     */
    private static RenderResult pageNotServed(String zulPath, int status) {
        String reason = status == 404
                ? "no such page: " + zulPath
                : "ZK's page renderer answered HTTP " + status + " for " + zulPath;
        // The launcher was silent on a miss, so neither the response nor the console distinguished
        // "no such page" from "rendered blank". preview-zul.py tails stderr for diagnostics.
        System.err.println("[zk-preview] " + reason);
        return RenderResult.notServed(status, reason);
    }

    /**
     * Makes ZK re-stat a cached page definition on every request instead of trusting it for the
     * next 5 seconds ({@code ResourceCache}'s default check period).
     *
     * <p>Server-side staleness is invisible in a real webapp -- the user just hits reload -- but
     * fatal here, because the preview pane reloads only on save (AC-5): an edit saved inside the
     * window is answered from the cache, and no further event ever arrives to correct the pane.
     * The failure is also perfectly camouflaged, since a page whose parse threw is never cached:
     * fixing a broken ZUL always refreshes, and it is the <em>next</em> edit that silently doesn't.
     *
     * <p>A non-positive value disables the window (ZK keeps the cache entry but compares
     * {@code lastModified} every time, so an unchanged file still isn't re-parsed). It cannot be
     * set through the bundled {@code zk.xml}: {@code <file-check-period>} is parsed as
     * positive-only. Set only when absent, so an explicit {@code -D} on the CLI still wins.
     */
    private static void alwaysRecheckSourcesOnDisk() {
        if (System.getProperty(CHECK_PERIOD_PROPERTY) == null) {
            System.setProperty(CHECK_PERIOD_PROPERTY, "-1");
        }
    }

    /**
     * Makes ZK read the isolation hooks from their own file, {@link
     * MockServletContextCore#ISOLATION_HOOKS_PATH}, instead of from {@code /WEB-INF/zk.xml} (#81).
     * {@code WebManager} parses {@code /WEB-INF/zk.xml} and then the config path, each in its own
     * try block: a project file ZK's parser rejects is logged and skipped, and the hooks still apply.
     *
     * <p>A system property because ZK's {@code Library} is not loaded yet, and
     * {@code Library.getProperty} falls back to the system property of the same name. Set always,
     * unlike {@link #alwaysRecheckSourcesOnDisk}: an explicit {@code -D} pointing elsewhere would
     * drop the hooks, and isolation is not a setting the command line may turn off this way. The
     * project's {@code WEB-INF/zk.xml} cannot set it either; {@code ProjectZkXmlOverlay} drops the key.
     */
    private static void readIsolationHooksAfterProjectSettings() {
        System.setProperty(CONFIG_PATH_PROPERTY, MockServletContextCore.ISOLATION_HOOKS_PATH);
    }

    /**
     * Refuses to run a webapp in which ZK did not register the isolation hooks. The launcher serves
     * them so that no project file it reads can remove them, but a {@code metainfo/zk/zk.xml} or
     * {@code metainfo/zk/config.xml} inside a jar on the classpath reaches ZK unfiltered (only a
     * project directory's is filtered, #116, #118), and a library property set there outranks the
     * system property {@link #readIsolationHooksAfterProjectSettings} sets. Whatever the route, a
     * preview without the hooks would run project classes, so it must fail instead of rendering.
     * The hooks file sets the ui factory together with the other hooks, so it stands for all of them.
     */
    private void requireIsolationHooks() throws ReflectiveOperationException {
        Object webApp = zkLoader.loadClass("org.zkoss.zk.ui.WebApps").getMethod("getCurrent").invoke(null);
        Object config = zkLoader.loadClass("org.zkoss.zk.ui.WebApp").getMethod("getConfiguration").invoke(webApp);
        Class<?> uiFactory = (Class<?>) config.getClass().getMethod("getUiFactoryClass").invoke(config);
        if (uiFactory == null || !ISOLATION_UI_FACTORY.equals(uiFactory.getName())) {
            throw new IllegalStateException("ZK did not register the preview's isolation hooks (ui factory: "
                    + uiFactory + "), so the preview will not render. Possible causes: a metainfo/zk/zk.xml or"
                    + " metainfo/zk/config.xml in a jar on the project's classpath that sets " + CONFIG_PATH_PROPERTY
                    + ", or a damaged launcher jar.");
        }
    }

    /**
     * One render attempt in one mode (P0-2). {@code isolated} is scoped to the rendering thread
     * via the hooks' {@code IsolationScope} rather than a system property: renders are concurrent
     * (PreviewHttpServer's 8-thread pool) and a JVM-global flag flipped for one of them would
     * corrupt the others -- including a plugin preview that never asked to leave isolation.
     */
    private RenderResult renderOnce(RenderRequest request, boolean isolated) {
        String zulPath = request.zulPath();
        MockHttpServletRequestCore req = createRequest(zulPath, null, "GET");
        RenderResult result = null;
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            isolationScopeSet.invoke(null, isolated);
            creationTraceReset.invoke(null);
            // P2-8: the only call site of setHeader in the whole launcher -- the mock has always
            // had the setter and nothing ever called it, so ZK saw a request with no headers at
            // all. Applied here, after the subclass built the request and before service(), so
            // neither namespace adapter has to know about headers. The core lowercases the names
            // on the way in, which is what makes the lookup case-insensitive as the servlet API
            // requires; empty map = exactly today's behaviour.
            request.headers().forEach(req::setHeader);
            MockHttpServletResponseCore resp = createResponse();
            layoutServiceMethod.invoke(layoutServlet, req, resp);
            result = servedOutcome(request, req, resp);
            return result;
        } catch (InvocationTargetException e) {
            return RenderResult.failure(mapFailure(zulPath, e.getCause() != null ? e.getCause() : e));
        } catch (Exception e) {
            return RenderResult.failure(mapFailure(zulPath, e));
        } finally {
            if (!keptLive(request, req, isolated, result)) {
                endSession(req);
            }
            try {
                isolationScopeClear.invoke(null);
                // The trace holds the page's ComponentInfos, whose classes are the engine's ZK
                // classes: left on a pooled thread, it keeps a closed engine's class loader alive.
                creationTraceReset.invoke(null);
            } catch (ReflectiveOperationException ignored) {
                // Nothing actionable: the thread-local is only read by the hooks, and the next
                // render on this thread sets it again before reading it.
            }
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    /**
     * The structured error for a failed render, placed on the ZUL element ZK was creating when the
     * message itself names no line (FR-31, #155). A line found in the message wins. The error is
     * left as it is when the element's page is not in the docroot (a page from a jar): its location
     * would be a local absolute path, which the error page puts into a prefilled GitHub issue.
     */
    private RenderError mapFailure(String zulPath, Throwable failure) {
        RenderError error = ErrorMapper.map(zulPath, failure);
        if (error.getLine() != null) {
            return error;
        }
        return failingElementOf(failure).map(where -> error.at(where.page, where.line)).orElse(error);
    }

    /** Where the element a failed render was creating was declared, when that is known and in the docroot. */
    private Optional<ElementPosition> failingElementOf(Throwable failure) {
        String[] pathAndLine;
        try {
            pathAndLine = (String[]) creationTraceFailureLocation.invoke(null, failure);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Never let locating the failure replace the failure itself.
            System.err.println("[zk-preview] could not locate the element a render failed on: " + e);
            return Optional.empty();
        }
        if (pathAndLine.length != 2 || pathAndLine[0] == null) {
            return Optional.empty();
        }
        int line = Integer.parseInt(pathAndLine[1]);
        if (line <= 0) {
            return Optional.empty();
        }
        return servletContext.docrootPathOf(pathAndLine[0]).map(page -> new ElementPosition(page, line));
    }

    /** A ZUL element's declaration: its page as a docroot path, and the line ZK's parser recorded. */
    private static final class ElementPosition {
        final String page;
        final int line;

        ElementPosition(String page, int line) {
            this.page = page;
            this.line = line;
        }
    }

    /**
     * Ends a render's session the way a container ends an expired one (#142): ZK's session listener
     * drops the session's desktops and stops its desktop cache, which in ZK 10 and later runs a
     * non-daemon {@code Timer} thread per session. Without it every render leaves one such thread
     * running for the life of the process.
     */
    private void endSession(MockHttpServletRequestCore req) {
        try {
            sessionDestroyedMethod.invoke(sessionListener, newHttpSessionEvent(req));
        } catch (ReflectiveOperationException e) {
            System.err.println("[zk-preview] failed to end the session of " + req.getServletPath() + ": "
                    + (e.getCause() != null ? e.getCause() : e));
        }
    }

    /**
     * Keeps the session of a page rendered with the controllers running, so the browser's server
     * events reach its desktop (FR-34). Isolated renders, listings, redirects and failures end
     * theirs as before: no Composer or ViewModel of theirs could answer an event.
     */
    private boolean keptLive(RenderRequest request, MockHttpServletRequestCore req, boolean isolated,
            RenderResult result) {
        if (isolated || result == null || !result.isSuccess() || request.output() != Output.PAGE) {
            return false;
        }
        Optional<String> desktopId = desktopIdOf(req);
        desktopId.ifPresent(id -> liveDesktops.keep(id, req));
        return desktopId.isPresent();
    }

    private static Optional<String> desktopIdOf(MockHttpServletRequestCore req) {
        Object desktop = req.getAttribute(DESKTOP_ATTRIBUTE);
        if (desktop == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable((String) desktop.getClass().getMethod("getId").invoke(desktop));
        } catch (ReflectiveOperationException e) {
            System.err.println("[zk-preview] could not read the id of a rendered desktop: " + e);
            return Optional.empty();
        }
    }

    /**
     * What a completed {@code service()} call produced: no page, the page's listener listing, a
     * page that navigated away during its first paint (#68), or the rendered HTML exactly as ZK
     * wrote it. A fragment-only target is no navigation: a browser jumps inside the page, so the
     * page is served as rendered. That rule sits here rather than in the server because only the
     * engine still holds the page's HTML.
     *
     * <p>A listing is collected before the redirect check: it describes the component tree this
     * render built, whether or not the page then navigated away.
     */
    private RenderResult servedOutcome(RenderRequest request, MockHttpServletRequestCore req,
            MockHttpServletResponseCore resp) throws ReflectiveOperationException {
        if (resp.getStatus() >= FIRST_NON_REDIRECT_STATUS) {
            return pageNotServed(request.zulPath(), resp.getStatus());
        }
        if (request.output() == Output.LISTENERS) {
            // Inside the attempt, so a listing obeys the same controller budget, and an isolated
            // retry lists its own render (D21). Still on this thread with IsolationScope set: the
            // collector reads the mode from it.
            Object desktop = req.getAttribute(DESKTOP_ATTRIBUTE);
            return RenderResult.listing((String) listenerCollect.invoke(null, desktop));
        }
        return redirectTarget(req, resp)
                .filter(target -> !PreviewNavigation.isSameDocumentJump(target))
                .map(RenderResult::redirected)
                .orElseGet(() -> RenderResult.success(resp.getContent()));
    }

    /**
     * Where the page navigated to, if it did. ZK's own {@code Executions.sendRedirect} is not an
     * HTTP redirect on a first paint -- ZK aborts and writes a client {@code redirect} command -- so
     * it is read from the hooks' {@code RedirectRecorder}. The bootstrap script is not scraped: the
     * command is escaped differently by ZK 9 and ZK 10/11, and a page's own text may contain the
     * word. A servlet-level {@code sendRedirect} is the 3xx and {@code Location} it recorded.
     */
    private Optional<String> redirectTarget(MockHttpServletRequestCore req, MockHttpServletResponseCore resp) {
        Object recorded = req.getAttribute(redirectTargetAttribute);
        if (recorded instanceof String) {
            return Optional.of((String) recorded);
        }
        int status = resp.getStatus();
        String location = resp.getHeader("Location");
        boolean servletRedirect = status >= FIRST_REDIRECT_STATUS && status < FIRST_NON_REDIRECT_STATUS;
        if (servletRedirect && location != null && !location.isEmpty()) {
            return Optional.of(location);
        }
        return Optional.empty();
    }

    /**
     * Renders once in the mode {@link ControllerPolicy} asks for, degrading to isolation if the
     * project's controllers cannot deliver (P0-2 items 5 and 6).
     *
     * <p>Isolated -- the default, and everything the IntelliJ plugin ever does -- is today's path
     * exactly: the calling thread, no executor, no budget. The budget deliberately applies only
     * when controllers run, so an isolated render can never newly time out; it is also a
     * whole-render wall clock rather than controller-only time, because the two are inseparable
     * inside one {@code service} call (see {@link ControllerPolicy}).
     *
     * <p>Controllers on: run the attempt on a one-shot daemon thread so a controller that hangs
     * cannot hold the HTTP handler thread forever. A hung attempt can only be interrupted, never
     * killed -- a busy-looping controller keeps its thread and its ZK desktop for the life of the
     * process -- so the thread is <em>abandoned</em>: acceptable for a one-shot preview JVM, and
     * harmless at exit because the pool's threads are daemons.
     *
     * <p>No exception classification: any failed controllers-on attempt is retried isolated, and
     * the two attempts are then <em>compared</em> -- that comparison, not a list of exception
     * types, is what decides whether a controller caused the failure. If the isolated retry
     * succeeds, the defect only exists while the controllers run, so it is theirs
     * ({@link ControllerOutcome#FAILED} plus the cause line). If the isolated retry fails too, the
     * same defect is there with the controllers standing down, so it is the page's: the isolated
     * attempt's {@link RenderError} is reported with <em>no</em> controller claim at all
     * ({@link ControllerOutcome#SKIPPED}, no cause line), and the error page and
     * {@code preview-zul.py}'s exit 1 for a genuinely broken ZUL read exactly as they do today.
     *
     * <p>P2-8: {@code headers} are the requesting browser's own, and only ever <em>travel</em> here
     * -- to {@code renderOnce} on this thread, to {@code renderOnce} on the one-shot executor
     * thread, and to the isolated retry. No branch reads them; they change nothing about the mode
     * logic above.
     */
    @Override
    public RenderResult renderZul(String zulPath, Map<String, String> headers) {
        return render(new RenderRequest(zulPath, headers, Output.PAGE));
    }

    @Override
    public RenderResult renderListeners(String zulPath, Map<String, String> headers) {
        return render(new RenderRequest(zulPath, headers, Output.LISTENERS));
    }

    /**
     * FR-33: reads the page definition on the calling thread, with ZK's class loader as the context
     * one, as a render does. No render, no executor and no controller budget: nothing project-owned
     * runs, so the controllers are reported as skipped in every mode. A parse failure is mapped the
     * way a render's is, so the answer matches the page's own error.
     */
    @Override
    public RenderResult checkBindings(String zulPath) {
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            Optional<?> answer = (Optional<?>) bindingCheck.invoke(null, zulPath);
            RenderResult r = answer.isPresent()
                    ? RenderResult.listing((String) answer.get())
                    : pageNotServed(zulPath, HTTP_NOT_FOUND);
            return r.withControllers(ControllerOutcome.SKIPPED, null);
        } catch (InvocationTargetException e) {
            return RenderResult.failure(ErrorMapper.map(zulPath, e.getCause() != null ? e.getCause() : e));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the binding check of " + zulPath + " could not be called", e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    private RenderResult render(RenderRequest request) {
        return controllerPolicy.runControllers()
                ? renderFailSoft(request)
                : renderDirect(request);
    }

    /**
     * Renders once on the calling thread with no executor, budget or retry: isolated when the
     * policy pins it or -Dzkpreview.isolation is not false; otherwise the controllers run raw
     * (the AC-4 canary).
     */
    private RenderResult renderDirect(RenderRequest request) {
        // A policy that asked for isolation explicitly (--isolation on, ControllerPolicy.of
        // with runControllers=false) means it: it must win over the process-wide property.
        // Only the un-asked-for default falls through to the property, so the AC-4 canary --
        // -Dzkpreview.isolation=false with no CLI option and no explicit policy -- keeps
        // reaching the hooks raw: no executor, no budget, failures surfaced as failures.
        boolean isolated = controllerPolicy.forceIsolated() || IsolationMode.isEnabled();
        RenderResult r = renderOnce(request, isolated);
        return r.withControllers(
                isolated || r.isNotServed() ? ControllerOutcome.SKIPPED : ControllerOutcome.EXECUTED, null);
    }

    /**
     * Runs the controllers on a one-shot thread within the budget and retries isolated on any
     * failure; a missing page is terminal and not retried.
     */
    private RenderResult renderFailSoft(RenderRequest request) {
        ExecutorService oneShot = Executors.newSingleThreadExecutor(controllerThreadFactory());
        try {
            Future<RenderResult> attempt = oneShot.submit(() -> renderOnce(request, false));
            try {
                RenderResult r = attempt.get(controllerPolicy.timeoutSeconds(), TimeUnit.SECONDS);
                return settleControllersAttempt(request, r);
            } catch (TimeoutException e) {
                attempt.cancel(true);
                return retryIsolated(request, "the render exceeded the " + controllerPolicy.timeoutSeconds()
                        + "s controller budget (the budget covers the whole render, not controller time"
                        + " alone; raise it with --controller-timeout)");
            } catch (ExecutionException e) {
                return retryIsolated(request, oneLineCause(e.getCause() != null ? e.getCause() : e));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return retryIsolated(request, "interrupted while running the project's controllers");
            }
        } finally {
            // Interrupts an abandoned attempt if it is sleeping/waiting; a busy one simply
            // outlives this call on its daemon thread.
            oneShot.shutdownNow();
        }
    }

    /**
     * Decides what a completed controllers-on attempt reports: stamped EXECUTED on success or
     * redirect, SKIPPED when there is no page, and retried isolated on any other failure.
     */
    private RenderResult settleControllersAttempt(RenderRequest request, RenderResult result) {
        if (result.isSuccess() || result.isRedirected()) {
            // A redirect is the page's own outcome, not a failure to retry (#68).
            return result.withControllers(ControllerOutcome.EXECUTED, null);
        }
        if (result.isNotServed()) {
            // Terminal, and never retried: there is no page, so no controller can have
            // caused it and a second attempt would find the same nothing. Retrying would
            // also print "the isolated retry failed too" over a file that does not exist,
            // sending the reader to look for a fault instead of a typo (#71).
            return result.withControllers(ControllerOutcome.SKIPPED, null);
        }
        return retryIsolated(request, controllerFailureLine(result.getError()));
    }

    @Override
    public Optional<String> configWarning() {
        return servletContext.configWarning();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Delegates rather than duplicating, so every existing one-argument caller -- the IntelliJ
     * plugin, and each of the launcher's own tests -- walks the identical code path with an empty
     * header map (P2-8).
     */
    @Override
    public RenderResult renderZul(String zulPath) {
        return renderZul(zulPath, Map.of());
    }

    /**
     * The fail-soft half of {@link #renderZul(String, Map)}: today's isolated render, and the
     * comparison that decides whether {@code failure} may be reported as a controller's.
     *
     * <p>P0-2 item 5 scopes both {@code CONTROLLERS: failed -> isolated} and its WARNINGS entry to
     * "a page-level failure caused by user controller code", and the reader is told to go and fix
     * the controller. A ZUL that is broken on its own fails identically with the controllers
     * standing down, so a retry that fails too proves nothing was the controller's fault: claiming
     * one would send the reader to the wrong file. Such a result is returned as the plain isolated
     * failure -- outcome {@code SKIPPED}, no cause line -- which is byte-for-byte the report a
     * broken ZUL gets without {@code --run-controllers}.
     */
    private RenderResult retryIsolated(RenderRequest request, String failure) {
        String zulPath = request.zulPath();
        // The retry carries the same headers as the first attempt: a header-dependent page must not
        // render a different DOM just because the controllers-on attempt failed (P2-8).
        RenderResult isolated = renderOnce(request, true);
        // A retry that redirects did not fail: the failure was the controllers' (#68).
        if (!isolated.isSuccess() && !isolated.isRedirected()) {
            System.err.println("[zk-preview] the isolated retry of " + zulPath
                    + " failed too, so the failure is not controller-caused; reporting it as-is."
                    + " The controllers-on attempt said: " + failure);
            return isolated.withControllers(ControllerOutcome.SKIPPED, null);
        }
        System.err.println("[zk-preview] controllers failed for " + zulPath
                + ", retrying isolated: " + failure);
        return isolated.withControllers(ControllerOutcome.FAILED, failure);
    }

    private static ThreadFactory controllerThreadFactory() {
        AtomicInteger seq = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, "zk-preview-controllers-" + seq.incrementAndGet());
            // Daemon: a controller that never returns must not keep this JVM alive after the
            // caller kills the server (the thread cannot be stopped, only abandoned).
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * The reported cause of a failed controllers-on attempt: ZK's own message, plus the first
     * project frame from the stack -- class, method, file and line -- when there is one.
     *
     * <p>The frame matters because ZK's message frequently does not name the controller at all --
     * a composer throwing {@code IllegalStateException("...")} produces a message about the
     * exception and nothing about who threw it -- and "which of this page's controllers failed"
     * is the first thing the reader needs (P0-2 item 5: name the class and the first cause line).
     * Infrastructure frames are skipped so the named class is the project's, not ZK's; when there
     * is no project frame at all (a {@code ClassNotFoundException}, a zscript failure) the message
     * already carries the class name and nothing is appended.
     *
     * <p>The file and line are here because the isolated retry that follows discards this stack:
     * without them the reader must rerun with isolation off to learn which line threw (G9). A long
     * message is therefore cut before the frame, never the frame itself.
     */
    static String controllerFailureLine(RenderError error) {
        if (error == null) {
            return "unknown controller failure";
        }
        String message = oneLine(error.getMessage());
        String frame = firstProjectFrame(error.getStackTrace());
        if (frame == null) {
            return message == null ? "unknown controller failure" : message;
        }
        String suffix = " (at " + frame + ")";
        String cause = message == null ? "controller failure" : message;
        int room = FAILURE_LINE_LIMIT - suffix.length();
        if (cause.length() > room) {
            cause = cause.substring(0, Math.max(0, room - 3)) + "...";
        }
        return cause + suffix;
    }

    /** Frames of ZK, the JDK, the launcher and the script engines -- never the caller's own code. */
    private static final List<String> INFRASTRUCTURE_PACKAGES = List.of(
            "org.zkoss.", "java.", "javax.", "jakarta.", "jdk.", "sun.", "com.sun.", "bsh.");

    /** One stack-trace frame: group 1 is the frame without its prefix, group 2 its declaring class.
     * The optional {@code <prefix>/} part is the module or classloader name the JDK prints for a
     * class loaded outside the app loader -- every ZK and project frame here carries
     * {@code zk-preview-scoped//}, so ignoring it is not optional. */
    private static final java.util.regex.Pattern STACK_FRAME =
            java.util.regex.Pattern.compile("\\bat (?:\\S*/)?(([A-Za-z_$][\\w.$]*)\\.[\\w$<>]+\\([^)\\r\\n]*\\))");

    /**
     * First frame in {@code stackTrace} whose class is not infrastructure, as the JDK prints it
     * minus the classloader prefix -- {@code com.acme.MyComposer.doAfterCompose(MyComposer.java:27)},
     * or {@code (Unknown Source)} for a class compiled without line numbers; {@code null} if none.
     */
    static String firstProjectFrame(String stackTrace) {
        if (stackTrace == null) {
            return null;
        }
        java.util.regex.Matcher m = STACK_FRAME.matcher(stackTrace);
        while (m.find()) {
            String cls = m.group(2);
            boolean infrastructure = false;
            for (String prefix : INFRASTRUCTURE_PACKAGES) {
                if (cls.startsWith(prefix)) {
                    infrastructure = true;
                    break;
                }
            }
            if (!infrastructure) {
                return m.group(1);
            }
        }
        return null;
    }

    /** Exception class name plus its first message line, collapsed to one bounded line -- it ends
     * up on an HTTP response header and in a one-line WARNINGS entry. */
    static String oneLineCause(Throwable cause) {
        if (cause == null) {
            return "unknown controller failure";
        }
        String message = oneLine(cause.getMessage());
        return message == null ? cause.getClass().getName() : cause.getClass().getName() + ": " + message;
    }

    /** First line of {@code text}, whitespace-collapsed and capped; {@code null} stays {@code null}.
     * The cap marker is ASCII "..." rather than U+2026 on purpose: this line's only destinations
     * are an HTTP response header and the WARNINGS entry built from it, and
     * {@code PreviewHttpServer.headerSafe} transliterates every non-ASCII char to {@code '?'} --
     * a truncated message would otherwise reach the reader ending in a bare question mark. */
    static String oneLine(String text) {
        if (text == null) {
            return null;
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        if (flat.isEmpty()) {
            return null;
        }
        return flat.length() <= FAILURE_LINE_LIMIT ? flat : flat.substring(0, FAILURE_LINE_LIMIT - 3) + "...";
    }

    @Override
    public ResourceResult resource(String pathInfo) {
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            MockHttpServletRequestCore req = createRequest("/zkau", pathInfo, "GET");
            MockHttpServletResponseCore resp = createResponse();
            updateServiceMethod.invoke(updateServlet, req, resp);
            return resourceOutcome(pathInfo, resp.getStatus(), resp.getContentType(), resp.getContentBytes());
        } catch (Exception e) {
            return resourceFailure(pathInfo, e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    /**
     * Classifies a completed {@code /zkau/web/*} fetch, reporting a &ge;400 on stderr before
     * collapsing it to a 404 (review R2-CRIT2). The collapse itself is intentional and unchanged --
     * a failed asset must not paint a ZK error body into a {@code <script>}/{@code <link>} slot --
     * but it used to be indistinguishable from a typo'd path, which made "my preview renders
     * unstyled" undebuggable: no log, no stderr, no distinguishing status, and (because the page
     * itself rendered fine) no error card and so no Report link either.
     *
     * <p>Package-visible and platform-free so both branches are unit-testable without a ZK jar.
     */
    static ResourceResult resourceOutcome(String pathInfo, int status, String contentType, byte[] body) {
        if (status >= 400) {
            System.err.println("[zk-preview] resource " + pathInfo + " -> HTTP " + status
                    + " (serving 404); body: " + snippet(body));
            return ResourceResult.notFound();
        }
        return ResourceResult.of(status, contentType, body);
    }

    /** Reports a thrown {@code /zkau/web/*} fetch on stderr before collapsing it to a 404 (R2-CRIT2). */
    static ResourceResult resourceFailure(String pathInfo, Throwable cause) {
        // Unwrap like renderZul does: the reflective Method.invoke wrapper hides the ZK
        // exception that actually explains the failure.
        Throwable real = (cause instanceof InvocationTargetException && cause.getCause() != null)
                ? cause.getCause() : cause;
        System.err.println("[zk-preview] resource " + pathInfo + " failed (serving 404): " + real);
        real.printStackTrace(System.err);
        return ResourceResult.notFound();
    }

    /** First line of a failed asset's body, bounded -- enough to recognise a ZK error page. */
    private static String snippet(byte[] body) {
        if (body == null || body.length == 0) return "<empty>";
        String text = new String(body, 0, Math.min(body.length, 200), StandardCharsets.UTF_8);
        int nl = text.indexOf('\n');
        return (nl >= 0 ? text.substring(0, nl) : text).trim();
    }

    /**
     * {@code POST /zkau} (FR-34): a request for a live desktop is handed to ZK's own
     * {@code DHtmlUpdateServlet} in that desktop's session, with the controllers running, and its
     * answer returned as written; anything else gets the empty envelope of {@link #auStub()}.
     * Requests for one desktop run one at a time, as ZK expects of one browser tab.
     */
    @Override
    public ResourceResult au(byte[] body, String contentType, Map<String, String> headers) {
        String[] desktopIds = MockHttpServletRequestCore.parseForm(new String(body, StandardCharsets.UTF_8))
                .get(DESKTOP_ID_PARAMETER);
        Optional<MockHttpServletRequestCore> render = desktopIds == null || desktopIds.length == 0
                ? Optional.empty()
                : liveDesktops.find(desktopIds[0]);
        if (render.isEmpty()) {
            return ResourceResult.of(HTTP_OK, AU_CONTENT_TYPE, auStub());
        }
        synchronized (render.get()) {
            return serveAu(render.get(), body, contentType, headers);
        }
    }

    private ResourceResult serveAu(MockHttpServletRequestCore render, byte[] body, String contentType,
            Map<String, String> headers) {
        MockHttpServletRequestCore req = createRequestInSession(render, "/zkau", null, "POST");
        req.setBody(contentType, body);
        // Not Accept-Encoding: the update servlet would gzip, and nothing carries the encoding.
        headers.forEach((name, value) -> {
            if (!"accept-encoding".equalsIgnoreCase(name)) {
                req.setHeader(name, value);
            }
        });
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            isolationScopeSet.invoke(null, false);
            creationTraceReset.invoke(null);
            MockHttpServletResponseCore resp = createResponse();
            updateServiceMethod.invoke(updateServlet, req, resp);
            String type = resp.getContentType() == null ? AU_CONTENT_TYPE : resp.getContentType();
            return ResourceResult.of(resp.getStatus(), type, resp.getContentBytes()).withHeaders(passedOn(resp));
        } catch (ReflectiveOperationException e) {
            Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            System.err.println("[zk-preview] a server event failed: " + cause);
            return ResourceResult.of(HTTP_SERVER_ERROR, "text/plain;charset=UTF-8",
                    String.valueOf(cause).getBytes(StandardCharsets.UTF_8));
        } finally {
            try {
                isolationScopeClear.invoke(null);
                // An event can create components (a template re-rendered), which the trace records;
                // as after a render, a pooled thread must not keep them.
                creationTraceReset.invoke(null);
            } catch (ReflectiveOperationException ignored) {
                // As after a render: the next request on this thread sets the scope before reading it.
            }
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    /**
     * The headers ZK set on a server event's response. They matter: without {@code ZK-SID} the
     * client never advances its request sequence, and ZK answers the next event with the cached
     * response of the previous one, so a second click changes nothing.
     */
    private static Map<String, String> passedOn(MockHttpServletResponseCore resp) {
        Map<String, String> headers = new java.util.LinkedHashMap<>();
        for (String name : resp.getHeaderNames()) {
            if (!NOT_PASSED_ON.contains(name)) {
                headers.put(name, resp.getHeader(name));
            }
        }
        return headers;
    }

    @Override
    public byte[] auStub() {
        // Valid empty AU response envelope. The preview is a one-shot render with no
        // live desktop, so any interaction (expand a tree node, sort a grid, page a
        // listbox) fires an AU POST we cannot fulfil. The ZK client JSON.parse()es the
        // response (zAu.pushReqCmds), so it must be a JSON object with an empty "rs"
        // command list -- the client then runs zero commands (an inert no-op) instead
        // of showing "Expected JSON format ... Unexpected token '<'". rid:0 is falsy on
        // the client, so the empty command set is applied without a sequence check.
        return "{\"rid\":0,\"rs\":[]}".getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Stops the web app the way a container undeploys one -- the servlets' {@code destroy}, then the
     * listener's {@code contextDestroyed} -- before closing the class loader, so ZK releases what it
     * holds for the web app (#142); since ZK-6102 (10.3.1, 11) that includes the timers of sessions
     * still open, such as a render whose controllers never returned.
     */
    @Override
    public void close() throws java.io.IOException {
        try {
            stopWebApp();
        } finally {
            zkLoader.close();
        }
    }

    private void stopWebApp() {
        ClassLoader prev = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(zkLoader);
        try {
            liveDesktops.endAll();
            updateServlet.getClass().getMethod("destroy").invoke(updateServlet);
            layoutServlet.getClass().getMethod("destroy").invoke(layoutServlet);
            sessionListener.getClass().getMethod("contextDestroyed", servletContextEventClass())
                    .invoke(sessionListener, newServletContextEvent(servletContext));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to stop the ZK mock webapp", e);
        } finally {
            Thread.currentThread().setContextClassLoader(prev);
        }
    }

    // --- servlet-namespace seams (filled by the jakarta/javax subclasses) ---

    /** Builds the shared mock {@code ServletContext} of this engine's namespace. */
    protected abstract MockServletContextCore createServletContext(Path webappDir);

    /** {@code ServletContextEvent.class} of this namespace, for the {@code contextInitialized} lookup. */
    protected abstract Class<?> servletContextEventClass();

    /** {@code new ServletContextEvent(ctx)} of this namespace. */
    protected abstract Object newServletContextEvent(MockServletContextCore ctx);

    /** {@code HttpSessionEvent.class} of this namespace, for the {@code sessionDestroyed} lookup. */
    protected abstract Class<?> httpSessionEventClass();

    /** {@code new HttpSessionEvent(session)} of this namespace, for the session {@code req} was built over. */
    protected abstract Object newHttpSessionEvent(MockHttpServletRequestCore req);

    /** {@code ServletConfig.class} of this namespace, for the {@code Servlet.init} lookup. */
    protected abstract Class<?> servletConfigClass();

    /** Builds a mock {@code ServletConfig} of this namespace over the shared context. */
    protected abstract Object createServletConfig(String servletName, MockServletContextCore ctx,
            Map<String, String> initParams);

    /** {@code ServletRequest.class} of this namespace, for the {@code Servlet.service} lookup. */
    protected abstract Class<?> servletRequestClass();

    /** {@code ServletResponse.class} of this namespace, for the {@code Servlet.service} lookup. */
    protected abstract Class<?> servletResponseClass();

    /** Builds a mock request over a fresh session (one session per call — see the subclass {@code newSession}). */
    protected abstract MockHttpServletRequestCore createRequest(String servletPath, String pathInfo, String method);

    /** Builds a mock response of this namespace whose captured body the base reads back. */
    protected abstract MockHttpServletResponseCore createResponse();

    /** Builds a mock request over the session of {@code sessionOf}, for a server event on its desktop. */
    protected abstract MockHttpServletRequestCore createRequestInSession(MockHttpServletRequestCore sessionOf,
            String servletPath, String pathInfo, String method);
}

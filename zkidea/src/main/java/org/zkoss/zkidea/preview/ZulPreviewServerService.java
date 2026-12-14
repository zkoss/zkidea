package org.zkoss.zkidea.preview;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.JavaSdkType;
import com.intellij.openapi.projectRoots.JavaSdkVersion;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.jps.model.java.JavaResourceRootType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Project-level service that owns the {@code zk-preview-launcher} helper JVMs used by
 * the ZUL preview editor ({@link ZulPreviewFileEditor}).
 *
 * <p><b>Server lifetime policy</b> -- one helper JVM per distinct
 * {@code (docroot, classpath, configuration files)} key (see {@link ServerKey}), shared
 * by every open preview pane that resolves to that key, and kept alive while at least one open pane
 * uses it (#144). A server is stopped as soon as no pane uses it because its last pane moved to
 * another key or ended a prepare without a server (no ZK jars, a failure; see
 * {@link #endWithoutServer}). When its last pane closes ({@link #release}), or a pane closed while
 * its prepare got the server, it is stopped {@link #IDLE_SERVER_GRACE} later instead, unless a pane
 * uses it again by then: a tab IntelliJ recreates, or one reopened within that time, keeps its JVM.
 * Reopening a tab later starts a new JVM, in exchange for no idle JVM per classpath the project has
 * had. A new key for the
 * same docroot and classpath entries -- a changed configuration file ({@link #configFiles}), a rebuilt
 * output root, a jar replaced in place -- also stops the server of the old key while other panes still
 * show it, as soon as a preview asks for the new one (see {@link #serverFor}). When the project
 * closes, {@link #dispose()} kills every server this service started, so no orphan JVMs are left
 * behind (locked by {@code ManagedPreviewServerTeardownTest}).
 */
public final class ZulPreviewServerService implements Disposable {

    private static final Logger LOG = Logger.getInstance(ZulPreviewServerService.class);
    private static final String LAUNCHER_JAR_NAME = "zk-preview-launcher.jar";
    /** Stack frames of the outermost failure shown on the error card and in its report. */
    private static final int REPORTED_STACK_FRAMES = 8;
    private static final String PLUGIN_ID = "org.zkoss.zkidea";
    /** The project's ZK configuration, relative to the docroot; the launcher reads it at startup. */
    private static final String ZK_XML = "WEB-INF/zk.xml";
    /**
     * The files ZK reads from each classpath directory, once, when the launcher starts (#116, #118);
     * relative to the directory.
     */
    private static final List<String> CLASSPATH_CONFIG_FILES =
            List.of("metainfo/zk/zk.xml", "metainfo/zk/config.xml", "metainfo/zk/lang-addon.xml");
    /**
     * The oldest JVM that can load {@link #LAUNCHER_JAR_NAME}. Must track the launcher module's
     * {@code targetCompatibility} -- {@code LauncherJvmVersionGateTest} reads the packaged jar's
     * actual bytecode level and fails if the two drift apart.
     */
    static final JavaSdkVersion MINIMUM_LAUNCHER_SDK = JavaSdkVersion.JDK_17;
    /**
     * How many launchers one prepare starts before it gives up because their files keep changing
     * under them (see {@link #serverFor}); a start returns once the process is forked, so each attempt
     * is cheap.
     */
    static final int START_ATTEMPTS = 3;
    /**
     * How long a server whose last pane closed keeps running before it is stopped. IntelliJ
     * closes and recreates the editor of a tab that is dragged to another split or window, replaced as
     * the single-click preview tab, or evicted by the tab limit; the recreated pane resolves to the same
     * key, and without this delay every such move would restart the JVM.
     */
    static final Duration IDLE_SERVER_GRACE = Duration.ofSeconds(30);

    private final Project project;
    /**
     * Guarded by {@code this}. The lock covers reading the {@link #configFiles} and the map, never a
     * launcher start or a read of the classpath: {@link #dispose()} takes it on the EDT.
     */
    private final Map<ServerKey, ManagedPreviewServer> serversByKey = new HashMap<>();
    /**
     * The server each pane uses, as of its newest prepare (#144); guarded by {@code this}, like
     * {@link #serversByKey}. Weak keys: a closed pane's {@link Binding#CLOSED} must outlast a prepare of
     * it still in flight, and is dropped once nothing holds the pane.
     */
    private final Map<PreviewPane, Binding> bindings = new WeakHashMap<>();
    /**
     * The servers of {@link #serversByKey} that no pane uses since their last pane closed, or that a
     * prepare got after its pane closed (see {@link #release}), each with the timer that may stop it
     * ({@link #IDLE_SERVER_GRACE}); guarded by {@code this}. A server leaves as soon as a pane uses it
     * again or it is stopped, so a timer that is no longer here does nothing.
     */
    private final Map<ManagedPreviewServer, LingerTimer> lingering = new HashMap<>();
    /** Set by {@link #dispose()}; guarded by {@code this}, like {@link #serversByKey}. */
    private boolean disposed;

    /**
     * Schedules a task to run once after a delay and returns its cancel handle; a seam so that tests can
     * run it at will. The task must run later, on another thread: the service schedules while it holds
     * its lock, and the task takes that lock and announces stopped servers outside it.
     */
    private final BiFunction<Runnable, Duration, Future<?>> scheduler;

    public ZulPreviewServerService(Project project) {
        this(project, (task, delay) -> AppExecutorUtil.getAppScheduledExecutorService()
                .schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS));
    }

    ZulPreviewServerService(Project project, BiFunction<Runnable, Duration, Future<?>> scheduler) {
        this.project = project;
        this.scheduler = scheduler;
    }

    public static ZulPreviewServerService getInstance(@NotNull Project project) {
        return project.getService(ZulPreviewServerService.class);
    }

    /**
     * Resolves the preview target for {@code zulFile} off the EDT, ensures a helper JVM
     * backs it, and delivers the outcome on the EDT via {@code onReady}.
     *
     * <p>The resolve must run inside a read action -- it touches the project model
     * ({@link ProjectFileIndex}/{@link OrderEnumerator}) -- but deliberately <em>not</em>
     * inside {@code ReadAction.compute()}: a long, non-cancellable read action on a
     * background thread can block write actions and freeze the UI, which is why the
     * platform steers this exact case to {@code ReadAction.nonBlocking(...).submit(...)}.
     */
    public void preparePreview(@NotNull VirtualFile zulFile, @NotNull PreviewRequest request,
                               @NotNull Consumer<PreviewResult> onReady) {
        // Resolve the target AND ensure its helper JVM entirely off the EDT (U1): constructing the
        // process (KillableProcessHandler's fork/exec) is synchronous and must not freeze the IDE on
        // the feature's most common path -- opening the first .zul in a module. onTargetResolved runs
        // on the background executor and marshals onReady back to the EDT (the caller drives Swing/JCEF).
        wireResolveOutcome(
                ReadAction.nonBlocking(() -> resolveTarget(zulFile))
                        .expireWith(this)
                        .submit(AppExecutorUtil.getAppExecutorService()),
                target -> onTargetResolved(target, request, onReady),
                ex -> endWithoutServer(request, PreviewResult.error(failureDetail(ex)), onReady));
    }

    /**
     * Wires BOTH outcomes of the target-resolution promise (review R2-CRIT3). Only {@code onSuccess}
     * used to be attached, so a throw from {@link #resolveTarget} rejected the promise silently,
     * {@code onReady} never fired, and the pane stayed on "Starting ZK preview server…" forever with
     * no message, no Report link and no retry -- the same U2 "stuck loading" dead end {@link
     * #startGuarded} closes one step later. Package-visible and platform-free (it touches only the
     * promise and the two supplied consumers) so the wiring is unit-testable without an {@code
     * Application}, exactly like the {@code startGuarded} seam.
     *
     * <p>Cancellation needs no special case here: the promise is expired with this project-level
     * service, so it can only be cancelled at project close, by which point the editor is disposed
     * and its {@code onReady} callback is already a no-op.
     */
    static <T> void wireResolveOutcome(@NotNull Promise<T> resolution,
                                       @NotNull Consumer<? super T> onResolved,
                                       @NotNull Consumer<? super Throwable> onFailed) {
        resolution.onSuccess(onResolved::accept).onError(onFailed::accept);
    }

    private void onTargetResolved(PreviewTarget target, PreviewRequest request, Consumer<PreviewResult> onReady) {
        // Runs on the background executor (U1). Every early return marshals onReady to the EDT.
        // Every outcome carries the render-target environment: the "no ZK"/"stale classpath" cards
        // offer a GitHub report too, and the build tool + resolved jar list are exactly what makes
        // those reports actionable.
        switch (target.presence) {
            case NONE:
                endWithoutServer(request, target.describe(PreviewResult.noZkJars()), onReady);
                return;
            case DECLARED_BUT_MISSING:
                endWithoutServer(request, target.describe(PreviewResult.staleClasspath()), onReady);
                return;
            default:
                break;
        }
        ManagedPreviewServer server = serverFor(request, target.docroot, target.launcherClasspath,
                () -> startServer(target));
        deliver(server, target, onReady);
    }

    /**
     * The running server for this docroot, classpath and the current {@link #configFiles},
     * started through {@code start} when there is none (or it died). The pane of {@code request} then
     * uses it, unless the pane has closed or a newer prepare of it got its server first. Any other
     * server of the same docroot and classpath entries is then stopped and forgotten (#81, #120): it
     * read other files, or a classpath whose entries have since changed on disk. So is every server
     * no pane uses any more, except one lingering because its pane closed (#144, see {@link #release}).
     *
     * <p>Not every change reaches the open panes: a jar replaced in place sends them no event, and a
     * newly opened tab can be the first to see the new key. So once the lock is released, the port of
     * each stopped server that had reported one goes out on {@link PreviewServerStoppedListener#TOPIC},
     * and every pane showing that server prepares again. The first call starts the new server and
     * stops the old one; later calls find the new server running and nothing left to stop.
     *
     * <p>{@code start} runs outside the lock, so two panes can start a server for the same key at
     * once; the one that registers first wins and the other destroys its own. Every registration
     * and every stop uses a key whose files were read in the same hold of the lock, so the
     * stops follow the order of those reads: a caller that read older files before it
     * started cannot stop a server registered for a newer one. The classpath is read outside the
     * lock, again after {@code start} returns, so for the classpath stamps that order holds only up
     * to the short gap between that read and the lock.
     *
     * <p>A start returns once the launcher process is forked, and the launcher reads its files and
     * classpath afterwards. A launcher whose files or classpath stamps changed between the read before
     * {@code start} and the read after it is destroyed before it is registered or handed out, so it
     * can neither stop nor stand in for a server of the new key, and the lookup starts over. After
     * {@link #START_ATTEMPTS} starts in all the pane gets a failure and no longer uses a server, as
     * after {@link #endWithoutServer}, and its next prepare (a build, a saved file) tries again. A
     * change after the second read, while the launcher boots, leaves it registered under the older
     * key, and the next prepare for the new key replaces it.
     *
     * <p>After {@link #dispose()} nothing starts, and a server that was starting is destroyed: a
     * prepare still running when the project closed would otherwise leave a launcher JVM that
     * nobody stops.
     */
    ManagedPreviewServer serverFor(PreviewRequest request, Path docroot, List<File> launcherClasspath,
                                   Supplier<ManagedPreviewServer> start) {
        Claim claim = claimServer(request, docroot, launcherClasspath, start);
        announceStopped(claim.stoppedPorts());
        return claim.server();
    }

    /** One prepare of {@code pane}; a later prepare of the same pane has a higher {@code generation}. */
    record PreviewRequest(PreviewPane pane, int generation) {
    }

    /**
     * {@code pane} has closed: a server no other pane uses is stopped {@link #IDLE_SERVER_GRACE} later,
     * unless a pane uses it again by then (#144). So is the server a prepare of the pane still in flight
     * gets, unless another pane uses it: IntelliJ disposes and recreates the editor for a single-click
     * preview tab or a tab dragged to another split, often before its launcher is up, and the new pane
     * should get that launcher instead of starting another.
     */
    synchronized void release(PreviewPane pane) {
        rebind(pane, Binding.CLOSED);
        // A copy: a timer that ran at once, against the scheduler's contract, would change the map.
        List.copyOf(serversByKey.values()).forEach(this::lingerIfUnused);
    }

    /** {@link #linger}s {@code server} when no pane uses it and it is not lingering already. */
    private void lingerIfUnused(ManagedPreviewServer server) {
        if (!usedServers().contains(server) && !lingering.containsKey(server)) {
            linger(server);
        }
    }

    /** Keeps the unused {@code server} running until a timer ends its lingering (see {@link #release}). */
    private void linger(ManagedPreviewServer server) {
        LingerTimer timer = new LingerTimer();
        lingering.put(server, timer);
        timer.handle = scheduler.apply(() -> announceStopped(endLingering(server, timer)), IDLE_SERVER_GRACE);
    }

    /**
     * Unless {@code server} was used or stopped since {@code timer} began its lingering, stops it with
     * every other server no pane uses; returns the ports those had reported.
     */
    private synchronized List<Integer> endLingering(ManagedPreviewServer server, LingerTimer timer) {
        if (!lingering.remove(server, timer)) {
            return List.of();
        }
        return stopUnusedServers();
    }

    /**
     * The timer of one lingering, told apart from a stale one by identity. Its handle is set in the same
     * hold of the lock that schedules it, so before the timer can run.
     */
    private static final class LingerTimer {
        private Future<?> handle;

        /** Leaves a timer that is already running to finish: it may be announcing stopped servers. */
        void cancel() {
            handle.cancel(false);
        }
    }

    /**
     * The prepare {@code request} ended without a server: its target did not resolve, or the module has
     * no usable ZK jars. Its pane shows {@code outcome}, delivered on the EDT, instead of a launcher, so
     * unless a newer prepare of the pane already got a server, the pane's server is stopped when no other
     * pane uses it.
     */
    void endWithoutServer(PreviewRequest request, PreviewResult outcome, Consumer<PreviewResult> onReady) {
        announceStopped(rebindAndStopUnused(request.pane(), Binding.noServer(request.generation())));
        ApplicationManager.getApplication().invokeLater(() -> onReady.accept(outcome));
    }

    /**
     * The server a pane uses, or none, as of its prepare {@code generation}. An older prepare of the pane
     * cannot replace it: the pane shows only its newest prepare's outcome.
     */
    private record Binding(Optional<ManagedPreviewServer> server, int generation) {

        /** A closed pane; no prepare of it is newer. */
        static final Binding CLOSED = noServer(Integer.MAX_VALUE);

        static Binding noServer(int generation) {
            return new Binding(Optional.empty(), generation);
        }

        boolean isNewerThan(Binding other) {
            return generation > other.generation;
        }
    }

    /** {@link #rebind}, then stops what that left unused; returns the ports those servers had reported. */
    private synchronized List<Integer> rebindAndStopUnused(PreviewPane pane, Binding binding) {
        rebind(pane, binding);
        return stopUnusedServers();
    }

    private boolean isClosed(PreviewPane pane) {
        return bindings.get(pane) == Binding.CLOSED;
    }

    /** Gives {@code pane} {@code binding}, unless the pane closed or a newer prepare of it was bound. */
    private void rebind(PreviewPane pane, Binding binding) {
        Binding current = bindings.get(pane);
        if (current != null && current.isNewerThan(binding)) {
            return;
        }
        bindings.put(pane, binding);
    }

    /** {@link #serverFor} up to the announcement of the stopped servers. */
    private Claim claimServer(PreviewRequest request, Path docroot, List<File> launcherClasspath,
                              Supplier<ManagedPreviewServer> start) {
        for (int attempt = 0; attempt < START_ATTEMPTS; attempt++) {
            Lookup lookup = serverWithoutStarting(request, LauncherInputs.of(docroot, launcherClasspath));
            if (lookup.running().isPresent()) {
                return lookup.running().get();
            }
            ManagedPreviewServer candidate = start.get();
            Optional<Claim> registered = registerOrDestroy(request, lookup.filesRead(),
                    LauncherInputs.of(docroot, launcherClasspath), candidate);
            if (registered.isPresent()) {
                return registered.get();
            }
        }
        ManagedPreviewServer failure = ManagedPreviewServer.failed(new IllegalStateException("the configuration"
                + " files or the classpath of " + docroot + " changed during each of " + START_ATTEMPTS
                + " launcher starts"));
        return new Claim(failure, rebindAndStopUnused(request.pane(), Binding.noServer(request.generation())));
    }

    /** The server a preview gets, and the ports of the servers stopped on the way (see {@link #serverFor}). */
    private record Claim(ManagedPreviewServer server, List<Integer> stoppedPorts) {

        static Claim of(ManagedPreviewServer server) {
            return new Claim(server, List.of());
        }
    }

    /**
     * The key of the files and classpath a prepare read, and the claim it got without starting a
     * server: the live server for that key, or a failure once the project is closing.
     */
    private record Lookup(ServerKey filesRead, Optional<Claim> running) {
    }

    /**
     * The live server for the current {@link #configFiles}, or a failure once the project is
     * closing; no claim when a server must start.
     */
    private synchronized Lookup serverWithoutStarting(PreviewRequest request, LauncherInputs inputs) {
        ServerKey key = inputs.readKey();
        if (disposed) {
            return new Lookup(key, Optional.of(Claim.of(projectClosing())));
        }
        ManagedPreviewServer server = serversByKey.get(key);
        if (server == null || !server.isAlive()) {
            return new Lookup(key, Optional.empty());
        }
        return new Lookup(key, Optional.of(claim(request, key, server)));
    }

    /**
     * Registers {@code candidate} for the current {@link #configFiles} and returns it, unless
     * another caller registered a live server for that key while it started, or the project is
     * closing; then {@code candidate} is destroyed and the winner or a failure is returned. Empty,
     * with {@code candidate} destroyed, when the current key is not {@code filesRead}, the one read
     * before it started (see {@link #serverFor}).
     */
    private synchronized Optional<Claim> registerOrDestroy(PreviewRequest request, ServerKey filesRead,
                                                           LauncherInputs inputs, ManagedPreviewServer candidate) {
        if (disposed) {
            candidate.destroy();
            return Optional.of(Claim.of(projectClosing()));
        }
        ServerKey key = inputs.readKey();
        boolean changedWhileStarting = !key.equals(filesRead);
        if (changedWhileStarting) {
            candidate.destroy();
            return Optional.empty();
        }
        ManagedPreviewServer server = serversByKey.get(key);
        if (server != null && server.isAlive()) {
            candidate.destroy();
        } else {
            serversByKey.put(key, candidate);
            server = candidate;
        }
        return Optional.of(claim(request, key, server));
    }

    /**
     * Binds the pane of {@code request} to {@code server}, which serves {@code key}, in the same hold of
     * the lock that found or registered it: once the lock is released, an unused server can be stopped.
     * When the pane has closed, an unused {@code server} lingers instead (see {@link #release}). Then
     * stops every server {@code key} supersedes and every server no pane uses that is not lingering, so
     * an older prepare of an open pane stops the server it got at once.
     */
    private Claim claim(PreviewRequest request, ServerKey key, ManagedPreviewServer server) {
        rebind(request.pane(), new Binding(Optional.of(server), request.generation()));
        if (isClosed(request.pane())) {
            lingerIfUnused(server);
        }
        List<Integer> stoppedPorts = stopServersSupersededBy(key);
        stoppedPorts.addAll(stopUnusedServers());
        return new Claim(server, stoppedPorts);
    }

    private static ManagedPreviewServer projectClosing() {
        return ManagedPreviewServer.failed(new IllegalStateException("the project is closing"));
    }

    /** Stops and forgets every server {@code current} supersedes; returns the ports those had reported. */
    private List<Integer> stopServersSupersededBy(ServerKey current) {
        return stopServers((key, server) -> current.supersedes(key));
    }

    /**
     * Stops and forgets every server no pane uses (#144), except one lingering because its pane closed
     * (see {@link #release}); returns the ports those had reported. A lingering server a pane uses again stops lingering.
     */
    private List<Integer> stopUnusedServers() {
        Set<ManagedPreviewServer> used = usedServers();
        used.forEach(this::cancelLingering);
        return stopServers((key, server) -> !used.contains(server) && !lingering.containsKey(server));
    }

    /**
     * Ends the lingering of {@code server}, if any, and cancels its timer: a pending timer holds this
     * service, and so the project, until it runs.
     */
    private void cancelLingering(ManagedPreviewServer server) {
        LingerTimer timer = lingering.remove(server);
        if (timer != null) {
            timer.cancel();
        }
    }

    private Set<ManagedPreviewServer> usedServers() {
        return bindings.values().stream()
                .flatMap(binding -> binding.server().stream())
                .collect(Collectors.toSet());
    }

    /** Stops and forgets every server {@code stale} accepts; returns the ports those had reported. */
    private List<Integer> stopServers(BiPredicate<ServerKey, ManagedPreviewServer> stale) {
        List<Integer> stoppedPorts = new ArrayList<>();
        Iterator<Map.Entry<ServerKey, ManagedPreviewServer>> entries = serversByKey.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<ServerKey, ManagedPreviewServer> entry = entries.next();
            if (stale.test(entry.getKey(), entry.getValue())) {
                reportedPort(entry.getValue()).ifPresent(stoppedPorts::add);
                entry.getValue().destroy();
                cancelLingering(entry.getValue());
                entries.remove();
            }
        }
        return stoppedPorts;
    }

    /** Empty while the server is starting or after it failed to start: then no pane shows its page. */
    private static Optional<Integer> reportedPort(ManagedPreviewServer server) {
        CompletableFuture<Integer> port = server.portFuture();
        boolean reported = port.isDone() && !port.isCompletedExceptionally();
        return reported ? Optional.of(port.join()) : Optional.empty();
    }

    /**
     * Publishes outside the service lock: the listeners run on this thread, and {@link #dispose()} takes
     * the lock on the EDT.
     */
    private void announceStopped(List<Integer> stoppedPorts) {
        if (stoppedPorts.isEmpty() || project.isDisposed()) {
            return;
        }
        PreviewServerStoppedListener listener =
                project.getMessageBus().syncPublisher(PreviewServerStoppedListener.TOPIC);
        stoppedPorts.forEach(listener::stopped);
    }

    /**
     * Which running launcher serves a preview. The launcher reads the {@link #configFiles} once, at
     * startup (#81, #120), so their content is part of the key: after an edit to one, every open
     * pane on the docroot prepares its preview again (see {@code ZulPreviewFileEditor}), gets a new
     * launcher, and the launcher of the old key is stopped ({@link #serverFor}). So is one whose
     * classpath entries changed on disk. A classpath that gained or lost an entry is different: the
     * launcher of the old classpath keeps running while an open pane still uses it (see {@link
     * ServerKey#supersedes}), and stops once none does.
     */
    static ServerKey serverKey(Path docroot, List<File> launcherClasspath) {
        return LauncherInputs.of(docroot, launcherClasspath).readKey();
    }

    /**
     * The configuration files the launcher reads once, at startup: the docroot's {@code WEB-INF/zk.xml}
     * and the {@link #classpathConfigFiles} of its classpath. Each may not exist.
     */
    static List<Path> configFiles(Path docroot, List<File> launcherClasspath) {
        List<Path> files = new ArrayList<>(List.of(docroot.resolve(ZK_XML)));
        files.addAll(classpathConfigFiles(launcherClasspath));
        return files;
    }

    /**
     * The {@link #CLASSPATH_CONFIG_FILES} of every directory on the launcher classpath (compiled output
     * and resource roots), existing or not. A jar's copies are left out: a jar changes the classpath
     * signature instead.
     */
    static List<Path> classpathConfigFiles(List<File> launcherClasspath) {
        return launcherClasspath.stream()
                .filter(File::isDirectory)
                .flatMap(directory -> CLASSPATH_CONFIG_FILES.stream().map(name -> directory.toPath().resolve(name)))
                .collect(Collectors.toList());
    }

    /** The {@link #configFiles} an open pane follows, in VFS form ({@code /} separators). */
    static List<String> watchedConfigFiles(Path docroot, List<File> launcherClasspath) {
        return configFiles(docroot, launcherClasspath).stream()
                .map(file -> file.toString().replace(File.separatorChar, '/'))
                .collect(Collectors.toList());
    }

    /**
     * Identifies one launcher: what it serves, from which classpath entries in which state on disk,
     * having read which configuration files ({@link #configFiles}).
     */
    record ServerKey(Path docroot, List<File> classpath, String classpathSignature, String configFingerprint) {

        /**
         * Whether {@code older} served the same docroot from the same classpath entries, and so is out
         * of date: its files or entries have changed since. The entries must match because a
         * {@code .zul} in an excluded folder of the docroot resolves the project's classpath, not its
         * module's; two such panes would otherwise stop each other's launcher on every build. A
         * launcher of other entries stops instead once no pane uses it (#144).
         */
        boolean supersedes(ServerKey older) {
            return docroot.equals(older.docroot) && classpath.equals(older.classpath) && !equals(older);
        }
    }

    /**
     * What a launcher would read, minus the content of the {@link ZulPreviewServerService#configFiles}:
     * reading the classpath stats every entry, so it happens before the service lock is taken, and the
     * files are read under it ({@link #readKey}).
     */
    private record LauncherInputs(Path docroot, List<File> classpath, String classpathSignature,
                                  List<Path> configFiles) {

        static LauncherInputs of(Path docroot, List<File> launcherClasspath) {
            return new LauncherInputs(docroot, List.copyOf(launcherClasspath),
                    ZkClasspathFilter.signature(launcherClasspath),
                    ZulPreviewServerService.configFiles(docroot, launcherClasspath));
        }

        ServerKey readKey() {
            return new ServerKey(docroot, classpath, classpathSignature, configFingerprint(configFiles));
        }
    }

    /** One line per file, its path and the state of its content, hashed together. */
    private static String configFingerprint(List<Path> configFiles) {
        String perFile = configFiles.stream()
                .map(file -> file + "=" + contentFingerprint(file))
                .collect(Collectors.joining("\n"));
        return sha256Hex(perFile.getBytes(StandardCharsets.UTF_8));
    }

    private static String contentFingerprint(Path file) {
        if (!Files.isRegularFile(file)) {
            return "absent";
        }
        try {
            return sha256Hex(Files.readAllBytes(file));
        } catch (IOException e) {
            // The launcher will not be able to read it either and reports that on the page; a
            // per-attempt key would start a new launcher on every preview, so keep one stable key.
            return "unreadable";
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every JDK provides SHA-256", e);
        }
    }

    private void deliver(ManagedPreviewServer server, PreviewTarget target, Consumer<PreviewResult> onReady) {
        server.portFuture().whenComplete((port, ex) -> ApplicationManager.getApplication().invokeLater(() -> {
            PreviewResult result;
            if (ex != null) {
                LOG.warn("ZUL preview server failed to start", ex);
                result = PreviewResult.error(failureDetail(ex));
            } else {
                result = PreviewResult.ready(port, target.requestPath);
            }
            onReady.accept(result.withEnvironment(withLaunchFacts(target.reportEnvironment(), server.launchFacts()))
                    .withConfigFiles(watchedConfigFiles(target.docroot, target.launcherClasspath)));
        }));
    }

    private ManagedPreviewServer startServer(PreviewTarget target) {
        Path classpathFile;
        try {
            classpathFile = writeClasspathFile(target.launcherClasspath);
        } catch (IOException e) {
            return ManagedPreviewServer.failed(e);
        }
        // Build the command line INSIDE the guarded supplier: resolveLauncherJar() throws when the
        // plugin installation directory can't be located, and resolveHelperJava() also touches
        // platform lookups. Any throw here must become a failed server (surfaced as an error+Report
        // card), never an escape that leaves the pane stuck on "loading" forever (U2).
        ManagedPreviewServer server = startGuarded(() -> {
            List<String> parameters = launcherParameters(resolveLauncherJar(), classpathFile,
                    target.docroot, reportArguments("ZKIdea " + PreviewIssueReporter.pluginVersion(),
                            PreviewIssueReporter.ideDescription(),
                            target.buildSystem, target.layout, target.zkJarSummary));
            HelperJava java = resolveHelperJava();
            return new LaunchCommand(new GeneralCommandLine()
                    .withExePath(java.executable())
                    .withParameters(parameters), java.version());
        });
        // The launcher reads the file before it reports its port, so the file is spent once the
        // port future completes -- normally or because the launch failed.
        server.portFuture().whenComplete((port, failure) -> deleteQuietly(classpathFile));
        return server;
    }

    /**
     * The helper JVM's command line. The classpath travels in a file, not inline: a Gradle WAR
     * webapp resolves hundreds of jars and Windows rejects a command line over 32767 characters
     * ("CreateProcess error=206", issue #75). A JVM {@code @argfile} cannot carry it because the
     * launcher reads it as an application argument, which the JVM does not expand.
     */
    static List<String> launcherParameters(Path launcherJar, Path classpathFile, Path docroot,
                                           List<String> reportArguments) {
        List<String> parameters = new ArrayList<>(List.of("-jar", launcherJar.toString(),
                "--classpath-file", classpathFile.toString(),
                "--webapp", docroot.toString(),
                "--port", "0",
                // lets the helper JVM exit when the IDE is stopped without closing the project
                "--parent-pid", Long.toString(ProcessHandle.current().pid())));
        parameters.addAll(reportArguments);
        return parameters;
    }

    /** One absolute path per line, so spaces and backslashes need no quoting. */
    static Path writeClasspathFile(List<File> classpath) throws IOException {
        Path file = Files.createTempFile("zkidea-preview-classpath-", ".txt");
        Files.write(file, classpath.stream().map(File::getAbsolutePath).collect(Collectors.toList()),
                StandardCharsets.UTF_8);
        return file;
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.warn("Could not delete the launcher classpath file " + file, e);
        }
    }

    /**
     * The facts the render-error page's "Report on GitHub" link needs but the launcher cannot know:
     * our identity, plus the render target exactly as IntelliJ resolved it. OS/JDK and the detected
     * servlet variant the launcher fills in itself.
     *
     * <p>Package-visible and platform-free so {@code ReportArgumentsTest} can lock the flag names:
     * they are matched by string key in {@code org.zkoss.zkpreview.CommandLine}, across a module
     * boundary with no shared constant, and the launcher rejects an unknown flag, so a rename on
     * one side alone would stop the helper JVM from starting (exit code 2).
     */
    static List<String> reportArguments(String plugin, String ide, String buildSystem, String layout,
                                        String zkJarSummary) {
        return List.of(
                "--report-plugin", plugin,
                "--report-ide", ide,
                "--report-build", buildSystem,
                "--report-layout", layout,
                "--report-zkjars", zkJarSummary);
    }

    /**
     * Builds and starts a helper server, converting ANY failure -- a throw from {@code
     * commandSupplier} (e.g. {@link #resolveLauncherJar()} when our own jar can't be located) or
     * an {@link ExecutionException} from process creation -- into a "failed" server whose {@code
     * portFuture} completes exceptionally. This guarantees {@link #deliver} always reaches {@code
     * onReady} with an error/Report outcome instead of the escape that used to leave the pane stuck on
     * "loading" (U2). Package-visible and platform-free so it can be unit-tested with any supplier.
     */
    static ManagedPreviewServer startGuarded(Supplier<LaunchCommand> commandSupplier) {
        String facts = "";
        try {
            LaunchCommand command = commandSupplier.get();
            facts = launchFacts(command);
            ManagedPreviewServer server = new ManagedPreviewServer(command.commandLine());
            server.recordLaunchFacts(facts);
            server.start();
            return server;
        } catch (ExecutionException | RuntimeException e) {
            ManagedPreviewServer failed = ManagedPreviewServer.failed(e);
            failed.recordLaunchFacts(facts);
            return failed;
        }
    }

    /** The helper JVM's command line, plus the Java version it runs on, for the failure report. */
    record LaunchCommand(GeneralCommandLine commandLine, String javaVersion) {
    }

    /** The Java executable that runs the helper JVM, and its version. */
    record HelperJava(String executable, String version) {
    }

    /**
     * Pure: what a report needs about how the helper JVM was launched. The command-line length is
     * what explains a Windows "CreateProcess error=206" (issue #75); the helper's Java can differ
     * from the IDE's own runtime, which the report's {@code JDK:} line names.
     */
    static String launchFacts(LaunchCommand command) {
        GeneralCommandLine commandLine = command.commandLine();
        return "Helper JVM: " + commandLine.getExePath() + " (" + command.javaVersion() + ")\n"
                + "Command line: " + commandLine.getCommandLineString().length() + " chars";
    }

    /** Pure: the environment block followed by the launch facts, either of which may be absent. */
    static String withLaunchFacts(String environment, String launchFacts) {
        if (launchFacts.isEmpty()) {
            return environment;
        }
        return (environment == null || environment.isBlank()) ? launchFacts : environment + "\n" + launchFacts;
    }

    /**
     * Detects the module's ZK jars and the docroot for {@code zulFile}. Must run inside
     * a read action -- it touches {@link ProjectFileIndex}/{@link OrderEnumerator}.
     */
    private PreviewTarget resolveTarget(VirtualFile zulFile) {
        Module module = ProjectFileIndex.getInstance(project).getModuleForFile(zulFile);
        // .withoutSdk(): without it, a live launcher process spawned by the real IDE
        // was observed with project-SDK pseudo-entries on its classpath (e.g.
        // ".../zulu-24.jdk/Contents/Home!/java.base", a JDK module root) -- the SDK is
        // never something ZK needs handed explicitly, and filterLibraryJars' defensive
        // "existing regular file only" check is a second line of defense, not the fix.
        List<String> classpathEntries = (module != null)
                ? OrderEnumerator.orderEntries(module).recursively().runtimeOnly().withoutSdk()
                        .classes().getPathsList().getPathList()
                : OrderEnumerator.orderEntries(project).runtimeOnly().withoutSdk()
                        .classes().getPathsList().getPathList();

        // What actually resolved, summarised for a GitHub failure report. Computed over the RAW
        // entries (not the filtered launcher classpath below) so a declared-but-missing ZK jar
        // still shows up -- that is exactly the DECLARED_BUT_MISSING case a reporter needs to see.
        String zkJarSummary = ZkClasspathFilter.classpathSummary(classpathEntries);
        String buildSystem = BuildSystemDetector.detect(module);

        // The same enumeration again, production-only: this one supplies the compiled-output
        // roots (target/classes, ...) the launcher needs to resolve the project's own classes.
        // Enumerated separately rather than reusing the list above, because the two views must
        // differ in both directions: productionOnly() drops provided-scope jars, which the
        // handoff still needs, and the wider view carries test output roots, which it must not
        // have (see ZkClasspathFilter.filterOutputDirectories).
        List<String> productionClassEntries = (module != null)
                ? OrderEnumerator.orderEntries(module).recursively().runtimeOnly().productionOnly()
                        .withoutSdk().classes().getPathsList().getPathList()
                : OrderEnumerator.orderEntries(project).runtimeOnly().productionOnly()
                        .withoutSdk().classes().getPathsList().getPathList();

        // The module's RESOURCE source roots (e.g. src/main/resources), computed once and used
        // for two things: (a) the launcher classpath below (where a user's own ~./
        // ClassWebResource pages live -- ZK resolves ~./x from the classpath at /web/x), and
        // (b) docroot resolution -- a Spring-Boot-jar page under <resourceRoot>/web has no
        // webapp/WEB-INF, so DocrootResolver needs these roots to recognise its classpath web root.
        List<String> resourceRootPaths = (module != null)
                ? ModuleRootManager.getInstance(module)
                        .getSourceRoots(JavaResourceRootType.RESOURCE).stream()
                        .map(VirtualFile::getPath)
                        .collect(Collectors.toList())
                : List.of();

        // ZK presence gate, three-way: NONE ("add a ZK dependency"), DECLARED_BUT_MISSING
        // (declared but not on disk -> "re-import/re-sync"), or PRESENT.
        // Only PRESENT proceeds to a launcher. The actual handoff classpath is deliberately
        // wider than just ZK jars (see filterLibraryJars' javadoc): ZK's own runtime deps (e.g.
        // slf4j-api) are not ZK-prefixed, so a ZK-only allowlist starves the bootstrap.
        ZkClasspathFilter.ZkPresence presence = ZkClasspathFilter.detectZkPresence(classpathEntries);
        boolean hasZkJars = presence == ZkClasspathFilter.ZkPresence.PRESENT;
        List<File> launcherClasspath = hasZkJars
                ? launcherClasspath(classpathEntries, productionClassEntries, resourceRootPaths)
                : List.of();

        List<Path> contentRoots = module == null ? List.of()
                : Arrays.stream(ModuleRootManager.getInstance(module).getContentRoots())
                        .map(vf -> Paths.get(vf.getPath()))
                        .collect(Collectors.toList());

        Path zulPath = Paths.get(zulFile.getPath());
        List<Path> resourceRootDirs = resourceRootPaths.stream().map(Paths::get).collect(Collectors.toList());
        DocrootResolver.Resolution resolution =
                DocrootResolver.resolveWithLayout(zulPath, contentRoots, resourceRootDirs);
        Path docroot = resolution.getDocroot();
        String relative = docroot.relativize(zulPath).toString().replace(File.separatorChar, '/');
        return new PreviewTarget(presence, docroot, launcherClasspath, "/" + relative,
                buildSystem, resolution.getLayout().getLabel(), zkJarSummary);
    }

    /**
     * What the helper JVM gets on {@code --classpath}, in this order: every resolved runtime
     * <b>library jar</b>, then the <b>compiled-output roots</b> of the previewed module and its
     * module dependencies, then the module's <b>resource roots</b>.
     *
     * <p>Order is the contract. Jars first so ZK's own bundled {@code web/} resources win over a
     * user name collision; compiled output before the resource roots, mirroring a real container
     * where {@code WEB-INF/classes} <em>is</em> the compiled output with the resources already
     * copied into it.
     *
     * <p>{@code classpathEntries} is the full runtime enumeration (keeps provided-scope jars);
     * {@code productionClassEntries} is the production-only one and is the only source of
     * directories, so {@code target/test-classes} never reaches the render. The two lists cannot
     * produce duplicates: only files are taken from the first, only directories from the second.
     *
     * <p>Package-visible, static and platform-free so {@code LauncherClasspathTest} and the
     * plugin&lt;-&gt;launcher {@code ZulPreviewLauncherSeamTest} can build the real thing without
     * an {@code Application}.
     */
    static List<File> launcherClasspath(List<String> classpathEntries,
                                        List<String> productionClassEntries,
                                        List<String> resourceRootPaths) {
        List<File> classpath = new ArrayList<>(ZkClasspathFilter.filterLibraryJars(classpathEntries));
        classpath.addAll(ZkClasspathFilter.filterOutputDirectories(productionClassEntries));
        classpath.addAll(ZkClasspathFilter.filterResourceRoots(resourceRootPaths));
        return classpath;
    }

    private HelperJava resolveHelperJava() {
        Sdk sdk = ProjectRootManager.getInstance(project).getProjectSdk();
        if (sdk != null && sdk.getSdkType() instanceof JavaSdkType) {
            JavaSdkVersion version = JavaSdk.getInstance().getVersion(sdk);
            if (canRunLauncherJar(version)) {
                String exe = ((JavaSdkType) sdk.getSdkType()).getVMExecutablePath(sdk);
                if (exe != null) {
                    return new HelperJava(exe, sdk.getVersionString());
                }
            } else {
                LOG.info("Project SDK '" + sdk.getName() + "' (" + version + ") is older than "
                        + MINIMUM_LAUNCHER_SDK + " and cannot load " + LAUNCHER_JAR_NAME
                        + "; running the preview helper on the IDE runtime instead");
            }
        }
        // Fallback: the JRE running the IDE itself. There is no JetBrains guidance prescribing
        // which JDK a plugin should launch a helper JVM from; the corroborated precedent is the
        // project SDK via ProjectRootManager.getProjectSdk() + JavaSdkType.getVMExecutablePath()
        // (above), with the IDE's own runtime as the fallback so a project with no configured
        // -- or too old (see canRunLauncherJar) -- SDK still previews.
        return new HelperJava(Paths.get(System.getProperty("java.home"), "bin",
                SystemInfo.isWindows ? "java.exe" : "java").toString(), System.getProperty("java.version"));
    }

    /**
     * Whether a project SDK of {@code version} can load {@link #LAUNCHER_JAR_NAME}'s main class.
     *
     * <p>The launcher jar is compiled to {@link #MINIMUM_LAUNCHER_SDK} bytecode, so an older project
     * SDK kills the helper JVM at main-class load with {@code UnsupportedClassVersionError} -- before
     * it can print a port, which surfaced only as the generic "exited before it reported a port"
     * card. A {@code null} version (an SDK whose version string {@code JavaSdk#getVersion} cannot
     * parse) is treated as too old: unknown is not worth gambling a hard crash on.
     *
     * <p>Falling back is always available -- the IDE's own runtime is at least Java 17 for every
     * build this plugin supports ({@code sinceBuild} 233.2 / IntelliJ 2023.3) -- and it is safe for
     * the module's compiled classes, which the helper JVM does load ({@link #launcherClasspath}):
     * the fallback only happens when the project SDK is <em>older</em> than 17, and bytecode that
     * SDK produced loads on a 17+ runtime. Matching the project's JDK is a preference, not a
     * requirement, and this keeps it whenever it is viable.
     *
     * <p>Package-visible and platform-free (it touches only the version enum) so
     * {@code LauncherJvmVersionGateTest} can exercise it without an {@code Application}.
     */
    static boolean canRunLauncherJar(JavaSdkVersion version) {
        return version != null && version.isAtLeast(MINIMUM_LAUNCHER_SDK);
    }

    private static Path resolveLauncherJar() {
        return launcherJarNextTo(PathManager.getJarForClass(ZulPreviewServerService.class));
    }

    /**
     * The bundled {@link #LAUNCHER_JAR_NAME}, given the jar this class runs from.
     *
     * <p>This used to ask the platform for our own descriptor
     * ({@code PluginManagerCore.getPlugin(...).getPluginPath()}), but that method became
     * {@code @ApiStatus.Internal} in the 2026.2 platform and the Marketplace compatibility check
     * rejects it -- and every drop-in descriptor lookup is internal too, so there is no supported way
     * to obtain it (see {@code tasks/internal-api-fix-plan.md}). Deriving the location from our own
     * jar needs no descriptor: {@code prepareSandbox} packages the launcher jar into the very same
     * {@code <plugin>/lib} directory this class is loaded from, so it is always a sibling.
     *
     * <p>Package-visible, static and platform-free so {@code LauncherJarLocationTest} can lock it.
     * The throw on an unlocatable jar keeps the previous contract: it happens inside the guarded
     * {@code commandSupplier}, so it surfaces as the preview error+Report card (see
     * {@link #startGuarded}).
     */
    static Path launcherJarNextTo(Path ownJar) {
        Path libDir = ownJar == null ? null : ownJar.getParent();
        if (libDir == null) {
            throw new IllegalStateException(
                    "Could not locate the '" + PLUGIN_ID + "' plugin installation directory");
        }
        return libDir.resolve(LAUNCHER_JAR_NAME);
    }

    /**
     * The error card's text for a failure: the root cause first (R2-CRIT3), then every wrapper's
     * class and message, then where the outermost one was thrown. The root message alone misled
     * issue #75: "The filename or extension is too long" read as a .zul file name, while its
     * wrapper, "Cannot run program ...java.exe", showed the helper JVM's launch had failed.
     */
    static String failureDetail(Throwable t) {
        StringBuilder sb = new StringBuilder(rootMessage(t)).append("\n\nCause chain:");
        for (Throwable cause = t; cause != null; cause = cause.getCause()) {
            sb.append("\n").append(cause);
        }
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(frames.length, REPORTED_STACK_FRAMES); i++) {
            sb.append("\n    at ").append(frames[i]);
        }
        return sb.toString();
    }

    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    @Override
    public synchronized void dispose() {
        disposed = true;
        for (ManagedPreviewServer server : serversByKey.values()) {
            server.destroy();
        }
        serversByKey.clear();
        lingering.values().forEach(LingerTimer::cancel);
        lingering.clear();
    }

    /** Immutable resolution result for one preview request. */
    private static final class PreviewTarget {
        /** Whether the module has usable ZK jars -- drives the R7/U3 gate in {@link #onTargetResolved}. */
        final ZkClasspathFilter.ZkPresence presence;
        final Path docroot;
        /** What the launcher gets on {@code --classpath} -- see {@link #launcherClasspath}. */
        final List<File> launcherClasspath;
        final String requestPath;
        /** The three render-target facts a GitHub failure report needs, resolved once here. */
        final String buildSystem;
        final String layout;
        final String zkJarSummary;

        PreviewTarget(ZkClasspathFilter.ZkPresence presence, Path docroot, List<File> launcherClasspath,
                      String requestPath, String buildSystem, String layout, String zkJarSummary) {
            this.presence = presence;
            this.docroot = docroot;
            this.launcherClasspath = launcherClasspath;
            this.requestPath = requestPath;
            this.buildSystem = buildSystem;
            this.layout = layout;
            this.zkJarSummary = zkJarSummary;
        }

        /** This target's facts as the report's environment block (see {@link PreviewIssueReporter}). */
        String reportEnvironment() {
            return PreviewIssueReporter.environment(buildSystem, layout, zkJarSummary);
        }

        /** {@code result} carrying what this target resolved: the report environment and the files to follow. */
        PreviewResult describe(PreviewResult result) {
            return result.withEnvironment(reportEnvironment())
                    .withConfigFiles(watchedConfigFiles(docroot, launcherClasspath));
        }
    }
}

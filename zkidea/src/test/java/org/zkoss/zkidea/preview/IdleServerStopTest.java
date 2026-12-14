package org.zkoss.zkidea.preview;

import com.intellij.openapi.project.Project;
import com.intellij.util.messages.MessageBus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #144: a launcher is stopped once no open preview pane uses it, not only when a new key for
 * the same docroot and classpath entries supersedes it ({@link SupersededServerTest}). One whose last
 * pane closed is stopped after a grace period (D113), run here by hand through the scheduler seam. A classpath
 * that gains or loses an entry -- the first build creates the output root, a dependency changes --
 * used to leave the old launcher idle until the project closed. The servers are Mockito stand-ins,
 * so no process is spawned and no test sleeps; a race is played out by a start that calls the
 * service again before it returns, which it can because starts run outside the service lock.
 */
class IdleServerStopTest {

    private static final List<File> NO_OUTPUT_ROOT = List.of();
    private static final int OLD_PORT = 40001;
    private static final int NEW_PORT = 40002;

    private final List<Integer> announcedPorts = new CopyOnWriteArrayList<>();
    private final List<Integer> announcedUnderTheLock = new CopyOnWriteArrayList<>();
    private final List<Runnable> scheduledTasks = new ArrayList<>();
    private final List<Duration> scheduledDelays = new ArrayList<>();
    /** The cancel handle of each timer, in scheduling order; running a task does not remove its handle. */
    private final List<Future<?>> timerHandles = new ArrayList<>();
    private final ZulPreviewServerService service = new ZulPreviewServerService(projectRecordingStops(),
            (task, delay) -> {
                scheduledTasks.add(task);
                scheduledDelays.add(delay);
                Future<?> handle = new CompletableFuture<Void>();
                timerHandles.add(handle);
                return handle;
            });
    private final PreviewPane pane = new PreviewPane();
    private final PreviewPane otherPane = new PreviewPane();

    @TempDir
    Path docroot;

    /** T1: the first build adds the output root to the pane's classpath. */
    @Test
    void aPaneThatMovesToAClasspathWithTheOutputRootStopsTheServerItLeft(@TempDir Path classes) {
        ManagedPreviewServer beforeTheBuild = service.serverFor(new PreviewRequest(pane, 1), docroot,
                NO_OUTPUT_ROOT, aliveServer());

        ManagedPreviewServer afterTheBuild = service.serverFor(new PreviewRequest(pane, 2), docroot,
                List.of(classes.toFile()), aliveServer());

        verify(beforeTheBuild, times(1)).destroy();
        verify(afterTheBuild, never()).destroy();
    }

    /** T2: a dependency change adds a jar. */
    @Test
    void aPaneThatMovesToAClasspathWithAnotherJarStopsTheServerItLeft(@TempDir Path lib) throws IOException {
        File zul = jar(lib, "zul.jar");
        ManagedPreviewServer before = service.serverFor(new PreviewRequest(pane, 1), docroot, List.of(zul),
                aliveServer());

        ManagedPreviewServer after = service.serverFor(new PreviewRequest(pane, 2), docroot,
                List.of(zul, jar(lib, "zkbind.jar")), aliveServer());

        verify(before, times(1)).destroy();
        verify(after, never()).destroy();
    }

    /** T3: a page in an excluded folder of the docroot resolves another classpath than its neighbours. */
    @Test
    void twoPanesOnOneDocrootWithDifferentClasspathsKeepBothServers(@TempDir Path classes) {
        List<File> withOutputRoot = List.of(classes.toFile());
        ManagedPreviewServer first = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        ManagedPreviewServer second = service.serverFor(new PreviewRequest(otherPane, 1), docroot, withOutputRoot,
                aliveServer());

        ManagedPreviewServer again = service.serverFor(new PreviewRequest(pane, 2), docroot, NO_OUTPUT_ROOT,
                aliveServer());

        assertSame(first, again, "a re-prepare with the same key keeps the pane's server");
        verify(first, never()).destroy();
        verify(second, never()).destroy();
    }

    /** T4. */
    @Test
    void aServerSharedByTwoPanesKeepsRunningWhenOneMovesAway(@TempDir Path classes) {
        ManagedPreviewServer shared = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, aliveServer());

        service.serverFor(new PreviewRequest(pane, 2), docroot, List.of(classes.toFile()), aliveServer());

        verify(shared, never()).destroy();
    }

    /**
     * T5: two quick prepares of one pane, the older finishing last. The pane shows only the newer
     * outcome, so the older one's server is not used and must not take the newer one's place.
     */
    @Test
    void anOlderPrepareThatFinishesLastDoesNotTakeThePaneBack(@TempDir Path classes) {
        ManagedPreviewServer newer = aliveServer().get();
        ManagedPreviewServer older = aliveServer().get();

        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, () -> {
            service.serverFor(new PreviewRequest(pane, 2), docroot, List.of(classes.toFile()), () -> newer);
            return older;
        });

        verify(older, times(1)).destroy();
        verify(newer, never()).destroy();
        service.release(pane);
        runScheduledTasks();
        verify(newer, times(1)).destroy();
    }

    /**
     * T6: the tab closed while its launcher was still starting. That server lingers like one whose last
     * pane closed: arrowing through files in the single-click preview tab closes each pane before its
     * launcher is up, and the next pane should get that launcher instead of starting another.
     */
    @Test
    void aStartThatEndsAfterThePaneClosedStopsItsServerAfterTheGracePeriod() {
        ManagedPreviewServer started = aliveServer().get();

        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, () -> {
            service.release(pane);
            return started;
        });

        verify(started, never()).destroy();
        assertEquals(List.of(ZulPreviewServerService.IDLE_SERVER_GRACE), scheduledDelays);
        runScheduledTasks();
        verify(started, times(1)).destroy();
        assertNotSame(started, service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer()), "a stopped server must be forgotten, not handed to the next pane");
    }

    /** T6. */
    @Test
    void aPaneThatOpensWithinTheGracePeriodGetsTheServerAClosedPanesStartLeft() {
        ManagedPreviewServer started = aliveServer().get();
        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, () -> {
            service.release(pane);
            return started;
        });

        ManagedPreviewServer next = service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT,
                noStart());
        runScheduledTasks();

        assertSame(started, next);
        verify(started, never()).destroy();
    }

    /**
     * T6: a re-prepare of a pane that closed meanwhile finds the server already lingering since the close;
     * it neither stops that server at once nor starts a second timer.
     */
    @Test
    void aRePrepareOfAPaneThatClosedMeanwhileLeavesTheLingeringServerToItsTimer() {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);

        assertSame(server, service.serverFor(new PreviewRequest(pane, 2), docroot, NO_OUTPUT_ROOT, noStart()));

        verify(server, never()).destroy();
        assertEquals(1, scheduledTasks.size(), "the close's timer is the only one");
        runScheduledTasks();
        verify(server, times(1)).destroy();
    }

    /** T6: a prepare of a closed pane that finds a running server must not keep that server alive. */
    @Test
    void aPrepareThatEndsAfterThePaneClosedDoesNotKeepItsServer() {
        ManagedPreviewServer shared = service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);

        assertSame(shared, service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, aliveServer()));
        service.release(otherPane);
        runScheduledTasks();

        verify(shared, times(1)).destroy();
    }

    /** T7: closing the project. */
    @Test
    void disposeStillStopsEveryServer(@TempDir Path classes) {
        ManagedPreviewServer first = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        ManagedPreviewServer second = service.serverFor(new PreviewRequest(otherPane, 1), docroot,
                List.of(classes.toFile()), aliveServer());

        service.dispose();

        verify(first, times(1)).destroy();
        verify(second, times(1)).destroy();
    }

    /**
     * T8 (D110, D113): no idle launcher is kept for a tab that may be opened again, but it lingers for
     * a grace period, because IntelliJ closes and recreates the editor of a tab that is dragged to
     * another split or window, replaced as the preview tab, or evicted by the tab limit.
     */
    @Test
    void closingTheLastPaneThatUsesAServerStopsItAfterTheGracePeriod() {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServerOn(OLD_PORT));

        service.release(pane);

        verify(server, never()).destroy();
        assertEquals(List.of(Duration.ofSeconds(30)), scheduledDelays);
        runScheduledTasks();
        verify(server, times(1)).destroy();
        assertEquals(List.of(OLD_PORT), announcedPorts);
        assertEquals(List.of(), announcedUnderTheLock);
        assertNotSame(server, service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer()), "a stopped server must be forgotten, not handed to the next pane");
    }

    @Test
    void aPaneThatOpensWithinTheGracePeriodGetsTheLingeringServer() {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);

        ManagedPreviewServer reopened = service.serverFor(new PreviewRequest(otherPane, 1), docroot,
                NO_OUTPUT_ROOT, noStart());
        runScheduledTasks();

        assertSame(server, reopened);
        verify(server, never()).destroy();
    }

    /** Another pane's claim stops every server no pane uses; a lingering one is not stopped early. */
    @Test
    void anotherPanesClaimDuringTheGracePeriodLeavesTheLingeringServerRunning(@TempDir Path classes) {
        ManagedPreviewServer lingering = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);

        service.serverFor(new PreviewRequest(otherPane, 1), docroot, List.of(classes.toFile()), aliveServer());

        verify(lingering, never()).destroy();
    }

    /** A tab closed, reopened and closed again: only the timer of the last close may stop the server. */
    @Test
    void aTimerOfAnEarlierCloseDoesNotStopAServerALaterCloseLeftLingering() {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);
        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, noStart());
        service.release(otherPane);
        assertEquals(2, scheduledTasks.size());

        scheduledTasks.get(0).run();
        verify(server, never()).destroy();

        scheduledTasks.get(1).run();
        verify(server, times(1)).destroy();
    }

    /** A pane that took over a lingering server and moves away stops it at once, as any other move does. */
    @Test
    void aPaneThatTookOverALingeringServerStopsItAtOnceWhenItMovesAway(@TempDir Path classes) {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);
        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, noStart());

        service.serverFor(new PreviewRequest(otherPane, 2), docroot, List.of(classes.toFile()), aliveServer());

        verify(server, times(1)).destroy();
    }

    /** A lingering server that read an older zk.xml is out of date: a new key stops it without waiting. */
    @Test
    void aNewKeyStopsALingeringServerItSupersedes() throws IOException {
        ManagedPreviewServer lingering = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.release(pane);

        writeZkXml("<zk><desktop-config/></zk>");
        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, aliveServer());

        verify(lingering, times(1)).destroy();
        assertTrue(timerHandles.get(0).isCancelled(), "a stopped server must cancel its timer");
        runScheduledTasks();
        verify(lingering, times(1)).destroy();
    }

    /**
     * A pending timer holds the service, and so the project, until it runs: dispose cancels it. One that
     * was already running when cancelled still does nothing.
     */
    @Test
    void disposeDuringTheGracePeriodStopsTheLingeringServerAndCancelsItsTimer() {
        ManagedPreviewServer lingering = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServerOn(OLD_PORT));
        service.release(pane);

        service.dispose();
        verify(lingering, times(1)).destroy();
        assertTrue(timerHandles.get(0).isCancelled(), "dispose must cancel the pending timer");

        runScheduledTasks();
        verify(lingering, times(1)).destroy();
        assertEquals(List.of(), announcedPorts);
    }

    /** A timer whose lingering ended before dispose must not be left pending either. */
    @Test
    void aPaneThatTakesOverALingeringServerCancelsItsTimer() {
        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, aliveServer());
        service.release(pane);

        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, noStart());

        assertTrue(timerHandles.get(0).isCancelled(), "a server used again must cancel its timer");
    }

    @Test
    void aReleaseAfterDisposeSchedulesNothing() {
        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, aliveServer());
        service.dispose();

        service.release(pane);

        assertEquals(List.of(), timerHandles);
    }

    /** T8. */
    @Test
    void closingAPaneLeavesAServerAnotherPaneUses() {
        ManagedPreviewServer shared = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());
        service.serverFor(new PreviewRequest(otherPane, 1), docroot, NO_OUTPUT_ROOT, aliveServer());

        service.release(pane);

        verify(shared, never()).destroy();
    }

    @Test
    void closingAPaneThatNeverPreparedStopsNothing() {
        ManagedPreviewServer server = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServer());

        service.release(new PreviewPane());

        verify(server, never()).destroy();
    }

    /**
     * A build kept rewriting the files under every launcher the prepare started: the pane shows a
     * failure, so the server it showed before is no longer used.
     */
    @Test
    void aPrepareThatGivesUpStartingStopsTheServerThePaneUsed(@TempDir Path classes) {
        ManagedPreviewServer before = service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT,
                aliveServerOn(OLD_PORT));

        ManagedPreviewServer failure = service.serverFor(new PreviewRequest(pane, 2), docroot,
                List.of(classes.toFile()), aStartDuringWhichZkXmlIsSaved());

        assertTrue(failure.portFuture().isCompletedExceptionally(), "the pane must get a failure");
        verify(before, times(1)).destroy();
        assertEquals(List.of(OLD_PORT), announcedPorts);
        assertEquals(List.of(), announcedUnderTheLock);
    }

    @Test
    void anOlderPrepareThatGivesUpStartingKeepsTheNewerServer(@TempDir Path classes) {
        ManagedPreviewServer newer = service.serverFor(new PreviewRequest(pane, 2), docroot, NO_OUTPUT_ROOT,
                aliveServer());

        service.serverFor(new PreviewRequest(pane, 1), docroot, List.of(classes.toFile()),
                aStartDuringWhichZkXmlIsSaved());

        verify(newer, never()).destroy();
    }

    /** As for a superseded launcher, and not while holding the lock {@code dispose()} takes on the EDT. */
    @Test
    void aStoppedIdleServerIsAnnouncedByItsPortOutsideTheServiceLock(@TempDir Path classes) {
        service.serverFor(new PreviewRequest(pane, 1), docroot, NO_OUTPUT_ROOT, aliveServerOn(OLD_PORT));

        service.serverFor(new PreviewRequest(pane, 2), docroot, List.of(classes.toFile()), aliveServerOn(NEW_PORT));

        assertEquals(List.of(OLD_PORT), announcedPorts);
        assertEquals(List.of(), announcedUnderTheLock);
    }

    /** Runs the timers scheduled so far, in order, as the scheduler would once their delay passed. */
    private void runScheduledTasks() {
        List<Runnable> due = new ArrayList<>(scheduledTasks);
        scheduledTasks.clear();
        due.forEach(Runnable::run);
    }

    private static Supplier<ManagedPreviewServer> noStart() {
        return () -> fail("a running server for the key must be reused, not a new one started");
    }

    private void writeZkXml(String content) throws IOException {
        Path zkXml = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content);
    }

    /**
     * Starts launchers that each see {@code WEB-INF/zk.xml} saved before the start returns, so every
     * attempt reads changed files (see {@code SupersededServerTest}).
     */
    private Supplier<ManagedPreviewServer> aStartDuringWhichZkXmlIsSaved() {
        AtomicInteger saves = new AtomicInteger();
        return () -> {
            Path zkXml = docroot.resolve("WEB-INF/zk.xml");
            try {
                Files.createDirectories(zkXml.getParent());
                Files.writeString(zkXml, "<zk><!-- save " + saves.incrementAndGet() + " --></zk>");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return aliveServer().get();
        };
    }

    private static File jar(Path lib, String name) throws IOException {
        return Files.writeString(lib.resolve(name), name).toFile();
    }

    /** A project whose message bus records every announced stop, and whether the service lock was held. */
    private Project projectRecordingStops() {
        PreviewServerStoppedListener recorder = port -> {
            announcedPorts.add(port);
            if (Thread.holdsLock(service)) {
                announcedUnderTheLock.add(port);
            }
        };
        MessageBus bus = mock(MessageBus.class);
        when(bus.syncPublisher(PreviewServerStoppedListener.TOPIC)).thenReturn(recorder);
        Project project = mock(Project.class);
        when(project.getMessageBus()).thenReturn(bus);
        return project;
    }

    /** A launcher still starting: it has not reported a port. */
    private static Supplier<ManagedPreviewServer> aliveServer() {
        return () -> aliveServerWith(new CompletableFuture<>());
    }

    private static Supplier<ManagedPreviewServer> aliveServerOn(int port) {
        return () -> aliveServerWith(CompletableFuture.completedFuture(port));
    }

    private static ManagedPreviewServer aliveServerWith(CompletableFuture<Integer> port) {
        ManagedPreviewServer server = mock(ManagedPreviewServer.class);
        when(server.isAlive()).thenReturn(true);
        when(server.portFuture()).thenReturn(port);
        return server;
    }
}

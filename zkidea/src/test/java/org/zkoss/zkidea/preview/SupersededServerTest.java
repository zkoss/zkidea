package org.zkoss.zkidea.preview;

import com.intellij.openapi.project.Project;
import com.intellij.util.messages.MessageBus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.zkoss.zkidea.preview.ZulPreviewServerService.PreviewRequest;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
 * #81: after a saved {@code WEB-INF/zk.xml}, every open pane on that docroot re-prepares and
 * lands on one new launcher; the launcher that read the old file is stopped, once, by whichever
 * pane gets there first. The servers are Mockito stand-ins, so no process is spawned and
 * {@code destroy()} needs no {@code Application} (doc/testing-guide.md, "3. Plugin fixture tests").
 */
class SupersededServerTest {

    private static final List<File> CLASSPATH = List.of();
    /** How long a test thread waits for another before the test fails; no test sleeps. */
    private static final long WAIT_SECONDS = 5;

    /**
     * A classpath directory's mtime before and after a build added a child. Set explicitly: whether adding
     * a child moves a directory's own size or ms mtime depends on the file system (ext4 keeps a 4096 size,
     * NTFS reports 0), and CI runs on Linux and Windows.
     */
    private static final FileTime BEFORE_THE_BUILD = FileTime.from(Instant.parse("2026-01-01T00:00:00Z"));
    private static final FileTime AFTER_THE_BUILD = FileTime.from(Instant.parse("2026-01-02T00:00:00Z"));
    private static final int OLD_PORT = 40001;
    private static final int NEW_PORT = 40002;

    /** The ports announced on {@link PreviewServerStoppedListener#TOPIC}, in order. */
    private final List<Integer> announcedPorts = new CopyOnWriteArrayList<>();
    private final List<Integer> announcedUnderTheLock = new CopyOnWriteArrayList<>();
    private final List<PreviewPane> openPanes = new CopyOnWriteArrayList<>();
    private final ZulPreviewServerService service = new ZulPreviewServerService(projectRecordingStops());

    @TempDir
    Path docroot;
    @TempDir
    Path otherDocroot;

    @Test
    void aChangedZkXmlStartsANewServerAndStopsTheOldOne() throws IOException {
        writeZkXml(docroot, "<zk/>");
        ManagedPreviewServer old = service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, CLASSPATH, () -> replacement);
        ManagedPreviewServer second = service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        assertSame(replacement, first);
        assertSame(replacement, second, "a second pane on the docroot joins the new server");
        verify(old, times(1)).destroy();
        verify(replacement, never()).destroy();
    }

    @Test
    void anUnchangedZkXmlKeepsTheRunningServer() throws IOException {
        writeZkXml(docroot, "<zk/>");
        ManagedPreviewServer running = service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk/>");
        AtomicInteger starts = new AtomicInteger();
        ManagedPreviewServer again = service.serverFor(aNewPane(), docroot, CLASSPATH, () -> {
            starts.incrementAndGet();
            return aliveServer().get();
        });

        assertSame(running, again);
        assertEquals(0, starts.get(), "a running server for the key must be reused without starting another");
        verify(running, never()).destroy();
    }

    @Test
    void aDeadServerForTheKeyIsReplacedByANewOne() throws IOException {
        writeZkXml(docroot, "<zk/>");
        ManagedPreviewServer dead = service.serverFor(aNewPane(), docroot, CLASSPATH,
                () -> mock(ManagedPreviewServer.class));

        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, CLASSPATH, () -> replacement);
        ManagedPreviewServer second = service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        assertSame(replacement, first, "a dead launcher must be started again");
        assertSame(replacement, second);
        verify(replacement, never()).destroy();
        verify(dead, never()).destroy();
    }

    @Test
    void anotherDocrootsServerIsLeftRunning() throws IOException {
        writeZkXml(docroot, "<zk/>");
        writeZkXml(otherDocroot, "<zk/>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());
        ManagedPreviewServer other = service.serverFor(aNewPane(), otherDocroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        verify(other, never()).destroy();
        assertSame(other, service.serverFor(aNewPane(), otherDocroot, CLASSPATH, aliveServer()));
    }

    /**
     * Two open panes on one docroot with two classpaths both keep their launcher: a new zk.xml stops
     * only the launcher of the same classpath entries, and the other one is still in use (#144).
     */
    @Test
    void aServerForTheSameDocrootWithAnotherClasspathIsLeftRunning() throws IOException {
        writeZkXml(docroot, "<zk/>");
        List<File> otherClasspath = List.of(new File("/other.jar"));
        PreviewRequest otherClasspathPane = aNewPane();
        PreviewRequest pane = aNewPane();
        ManagedPreviewServer otherClasspathServer =
                service.serverFor(otherClasspathPane, docroot, otherClasspath, aliveServer());
        service.serverFor(pane, docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        ManagedPreviewServer newZkXmlServer = service.serverFor(pane, docroot, CLASSPATH, aliveServer());

        verify(otherClasspathServer, never()).destroy();
        verify(newZkXmlServer, never()).destroy();
    }

    /** #120: a classpath {@code metainfo/zk/zk.xml}, like {@code WEB-INF/zk.xml}, is read once at launcher start. */
    @Test
    void aChangedClasspathConfigFileStartsANewServerAndStopsTheOldOne(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        ManagedPreviewServer old = service.serverFor(aNewPane(), docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>changed</config-name></zk>");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, classpath, () -> replacement);

        assertSame(replacement, first, "the edited classpath zk.xml must get a new launcher");
        verify(old, times(1)).destroy();
        verify(replacement, never()).destroy();
    }

    /** A re-prepare after a build that changed no configuration file must keep the running launcher. */
    @Test
    void anUnchangedClasspathConfigFileKeepsTheRunningServer(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        ManagedPreviewServer running = service.serverFor(aNewPane(), docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        AtomicInteger starts = new AtomicInteger();
        ManagedPreviewServer again = service.serverFor(aNewPane(), docroot, classpath, () -> {
            starts.incrementAndGet();
            return aliveServer().get();
        });

        assertSame(running, again);
        assertEquals(0, starts.get(), "a running server for the key must be reused without starting another");
        verify(running, never()).destroy();
    }

    /**
     * Adding {@code metainfo/} to an output root can change the root's own mtime, so the classpath
     * signature moves along with the configuration files; the launcher of the old key must still stop.
     */
    @Test
    void aConfigFileInANewFolderOfAClasspathDirectoryStopsTheOldServer(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        Files.setLastModifiedTime(classes, BEFORE_THE_BUILD);
        ManagedPreviewServer old = service.serverFor(aNewPane(), docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        Files.setLastModifiedTime(classes, AFTER_THE_BUILD);
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, classpath, () -> replacement);

        assertSame(replacement, first, "the new classpath zk.xml must get a new launcher");
        verify(old, times(1)).destroy();
    }

    /** A rebuilt output root or a jar replaced in place moves only the classpath stamps. */
    @Test
    void aJarReplacedInPlaceStopsTheOldServer(@TempDir Path lib) throws IOException {
        Path jar = Files.writeString(lib.resolve("zul.jar"), "a");
        List<File> classpath = List.of(jar.toFile());
        ManagedPreviewServer old = service.serverFor(aNewPane(), docroot, classpath, aliveServer());

        Files.writeString(jar, "replaced");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, classpath, () -> replacement);

        assertSame(replacement, first, "a replaced jar must get a new launcher");
        verify(old, times(1)).destroy();
    }

    /**
     * A page in an excluded folder of the docroot resolves the project's classpath, not its module's,
     * so two open panes on one docroot can differ by an entry such as the output root. A classpath
     * change alone does not stop a launcher, or such panes would stop each other's launcher on every
     * build; each launcher stays while its pane uses it (#144).
     */
    @Test
    void panesOnOneDocrootWhoseClasspathsDifferByAnEntryKeepTheirServers(@TempDir Path classes) throws IOException {
        ManagedPreviewServer withoutClasses = service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        ManagedPreviewServer withClasses = service.serverFor(aNewPane(), docroot, List.of(classes.toFile()),
                aliveServer());

        verify(withoutClasses, never()).destroy();
        verify(withClasses, never()).destroy();
    }

    /**
     * Finding A of the #120 review: panes that show the stopped launcher get no other prepare (a jar
     * replaced in place, a third tab), so the service must tell them, naming the launcher by its port,
     * and not while it holds the lock {@link ZulPreviewServerService#dispose()} takes on the EDT.
     */
    @Test
    void aStoppedServerIsAnnouncedByItsPortOutsideTheServiceLock() throws IOException {
        writeZkXml(docroot, "<zk/>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(OLD_PORT));

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(NEW_PORT));

        assertEquals(List.of(OLD_PORT), announcedPorts);
        assertEquals(List.of(), announcedUnderTheLock);
    }

    /** A launcher that never reported a port is shown by no pane, so there is nothing to announce. */
    @Test
    void aStoppedServerWithoutAPortIsNotAnnounced() throws IOException {
        writeZkXml(docroot, "<zk/>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(NEW_PORT));

        assertEquals(List.of(), announcedPorts);
    }

    @Test
    void aStoppedServerThatFailedToStartIsNotAnnounced() throws IOException {
        writeZkXml(docroot, "<zk/>");
        service.serverFor(aNewPane(), docroot, CLASSPATH,
                () -> aliveServerWith(CompletableFuture.failedFuture(new IllegalStateException("no port"))));

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(NEW_PORT));

        assertEquals(List.of(), announcedPorts);
    }

    @Test
    void aReusedServerAnnouncesNothing() throws IOException {
        writeZkXml(docroot, "<zk/>");
        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(OLD_PORT));

        service.serverFor(aNewPane(), docroot, CLASSPATH, aliveServerOn(NEW_PORT));

        assertEquals(List.of(), announcedPorts);
    }

    /** {@link ZulPreviewServerService#dispose()} takes the service lock on the EDT. */
    @Test
    void noClasspathEntryIsReadUnderTheServiceLock(@TempDir Path classes) {
        List<String> readsUnderTheLock = new CopyOnWriteArrayList<>();
        File recordingClasses = new File(classes.toString()) {
            @Override
            public boolean isDirectory() {
                recordIfLocked("isDirectory");
                return super.isDirectory();
            }

            @Override
            public long length() {
                recordIfLocked("length");
                return super.length();
            }

            @Override
            public long lastModified() {
                recordIfLocked("lastModified");
                return super.lastModified();
            }

            private void recordIfLocked(String read) {
                if (Thread.holdsLock(service)) {
                    readsUnderTheLock.add(read);
                }
            }
        };

        service.serverFor(aNewPane(), docroot, List.of(recordingClasses), aliveServer());

        assertEquals(List.of(), readsUnderTheLock);
    }

    /**
     * A pane that read the classpath before a build changed it, and then started slowly, must not stop
     * the server another pane registered after the build.
     */
    @Test
    void aStartBeganBeforeAClasspathChangeCannotStopTheNewerServer(@TempDir Path classes) throws Exception {
        List<File> classpath = List.of(classes.toFile());
        Files.setLastModifiedTime(classes, BEFORE_THE_BUILD);
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch finishStart = new CountDownLatch(1);
        ManagedPreviewServer slowCandidate = aliveServer().get();
        Supplier<ManagedPreviewServer> slowStart = () -> {
            starting.countDown();
            await(finishStart);
            return slowCandidate;
        };
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> slow =
                    threads.submit(() -> service.serverFor(aNewPane(), docroot, classpath, slowStart));
            assertTrue(starting.await(WAIT_SECONDS, TimeUnit.SECONDS), "the slow start never began");
            Files.createDirectory(classes.resolve("built"));
            Files.setLastModifiedTime(classes, AFTER_THE_BUILD);
            ManagedPreviewServer newer = aliveServer().get();
            ManagedPreviewServer fast = awaitDone(threads.submit(() -> service.serverFor(aNewPane(), docroot,
                    classpath, () -> newer)), "a start for the rebuilt classpath waited for the slow one");
            finishStart.countDown();

            assertSame(newer, fast);
            assertSame(newer, awaitDone(slow, "the slow serverFor did not return"),
                    "the slow pane must join the server of the rebuilt classpath");
            verify(newer, never()).destroy();
            verify(slowCandidate, times(1)).destroy();
        } finally {
            finishStart.countDown();
            threads.shutdownNow();
        }
    }

    /** A pane whose prepare finishes after the project closed must not leave a JVM nobody will stop. */
    @Test
    void noServerStartsAfterTheServiceIsDisposed() {
        service.dispose();
        AtomicInteger starts = new AtomicInteger();

        ManagedPreviewServer server = service.serverFor(aNewPane(), docroot, CLASSPATH, () -> {
            starts.incrementAndGet();
            return aliveServer().get();
        });

        assertEquals(0, starts.get(), "no launcher may start after dispose()");
        assertTrue(server.portFuture().isCompletedExceptionally(), "the pane must get a failure, not a server");
    }

    /** Closing the project runs dispose() on the EDT, so it must not wait for a launcher to start. */
    @Test
    void disposeDoesNotWaitForAStartInFlightAndDestroysItsServer() throws Exception {
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch finishStart = new CountDownLatch(1);
        ManagedPreviewServer candidate = aliveServer().get();
        Supplier<ManagedPreviewServer> slowStart = () -> {
            starting.countDown();
            await(finishStart);
            return candidate;
        };
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> preparing =
                    threads.submit(() -> service.serverFor(aNewPane(), docroot, CLASSPATH, slowStart));
            assertTrue(starting.await(WAIT_SECONDS, TimeUnit.SECONDS), "the start never began");

            awaitDone(threads.submit(service::dispose), "dispose() waited for the launcher start in flight");
            finishStart.countDown();
            ManagedPreviewServer server = awaitDone(preparing, "serverFor did not return");

            verify(candidate, times(1)).destroy();
            assertTrue(server.portFuture().isCompletedExceptionally(), "the pane must get a failure, not a server");
        } finally {
            finishStart.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    void twoConcurrentStartsForOneKeyKeepOneServerAndDestroyTheOther() throws Exception {
        CountDownLatch bothStarting = new CountDownLatch(2);
        List<ManagedPreviewServer> started = new CopyOnWriteArrayList<>();
        Supplier<ManagedPreviewServer> start = () -> {
            bothStarting.countDown();
            await(bothStarting);
            ManagedPreviewServer server = aliveServer().get();
            started.add(server);
            return server;
        };
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> first =
                    threads.submit(() -> service.serverFor(aNewPane(), docroot, CLASSPATH, start));
            Future<ManagedPreviewServer> second =
                    threads.submit(() -> service.serverFor(aNewPane(), docroot, CLASSPATH, start));
            assertTrue(bothStarting.await(WAIT_SECONDS, TimeUnit.SECONDS),
                    "both starts must run at once, outside the service lock");
            ManagedPreviewServer kept = awaitDone(first, "the first serverFor did not return");

            assertSame(kept, awaitDone(second, "the second serverFor did not return"));
            ManagedPreviewServer loser = started.get(0) == kept ? started.get(1) : started.get(0);
            verify(loser, times(1)).destroy();
            verify(kept, never()).destroy();
        } finally {
            threads.shutdownNow();
        }
    }

    /** A pane that read the old zk.xml and then started slowly must not stop the newer server. */
    @Test
    void aStartBeganBeforeAZkXmlSaveCannotStopTheNewerServer() throws Exception {
        writeZkXml(docroot, "<zk/>");
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch finishStart = new CountDownLatch(1);
        ManagedPreviewServer slowCandidate = aliveServer().get();
        Supplier<ManagedPreviewServer> slowStart = () -> {
            starting.countDown();
            await(finishStart);
            return slowCandidate;
        };
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> slow =
                    threads.submit(() -> service.serverFor(aNewPane(), docroot, CLASSPATH, slowStart));
            assertTrue(starting.await(WAIT_SECONDS, TimeUnit.SECONDS), "the slow start never began");
            writeZkXml(docroot, "<zk><desktop-config/></zk>");
            ManagedPreviewServer newer = aliveServer().get();
            ManagedPreviewServer fast = awaitDone(threads.submit(() -> service.serverFor(aNewPane(), docroot, CLASSPATH,
                    () -> newer)), "a start for the newer zk.xml waited for the slow one");
            finishStart.countDown();

            assertSame(newer, fast);
            assertSame(newer, awaitDone(slow, "the slow serverFor did not return"),
                    "the slow pane must join the server of the newer zk.xml");
            verify(newer, never()).destroy();
            verify(slowCandidate, times(1)).destroy();
        } finally {
            finishStart.countDown();
            threads.shutdownNow();
        }
    }

    /**
     * A build that rewrites a classpath {@code metainfo/zk/zk.xml} while a launcher starts: the launcher
     * may have read either content, so it must not be kept for the new one, where the re-prepare after
     * the build would find it and only reload the page.
     */
    @Test
    void aLauncherWhoseClasspathConfigFileChangedWhileItStartedIsNotKept(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        StartRecorder start = new StartRecorder(
                () -> writeClasspathZkXml(classes, "<zk><config-name>changed</config-name></zk>"));

        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, classpath, start);
        ManagedPreviewServer next = service.serverFor(aNewPane(), docroot, classpath, start);

        assertNotSame(start.firstStarted(), next, "the launcher started before the change must not be reused");
        verify(start.firstStarted(), times(1)).destroy();
        assertSame(first, next);
        assertEquals(2, start.count());
    }

    /** The same for a jar replaced in place while the launcher starts: only the classpath stamps move. */
    @Test
    void aLauncherWhoseJarWasReplacedWhileItStartedIsNotKept(@TempDir Path lib) throws IOException {
        Path jar = Files.writeString(lib.resolve("zul.jar"), "a");
        List<File> classpath = List.of(jar.toFile());
        StartRecorder start = new StartRecorder(() -> Files.writeString(jar, "replaced"));

        ManagedPreviewServer first = service.serverFor(aNewPane(), docroot, classpath, start);
        ManagedPreviewServer next = service.serverFor(aNewPane(), docroot, classpath, start);

        assertNotSame(start.firstStarted(), next,
                "the launcher started before the jar was replaced must not be reused");
        verify(start.firstStarted(), times(1)).destroy();
        assertSame(first, next);
        assertEquals(2, start.count());
    }

    /** Files that change during every start must not keep the pane starting launchers for ever. */
    @Test
    void filesThatChangeDuringEveryStartEndInAFailureAndLeaveNoLauncher() throws IOException {
        writeZkXml(docroot, "<zk/>");
        AtomicInteger saves = new AtomicInteger();
        StartRecorder start = new StartRecorder(
                () -> writeZkXml(docroot, "<zk><!-- save " + saves.incrementAndGet() + " --></zk>"));
        start.changeOnEveryStart();

        ManagedPreviewServer server = service.serverFor(aNewPane(), docroot, CLASSPATH, start);

        assertTrue(server.portFuture().isCompletedExceptionally(), "the pane must get a failure, not a stale server");
        assertEquals(ZulPreviewServerService.START_ATTEMPTS, start.count());
        start.started().forEach(candidate -> verify(candidate, times(1)).destroy());
    }

    /** A start that changes the launcher's files before it returns, as a build during the fork would. */
    private static final class StartRecorder implements Supplier<ManagedPreviewServer> {

        private final FileChange change;
        private final List<ManagedPreviewServer> started = new CopyOnWriteArrayList<>();
        private boolean changeOnEveryStart;

        StartRecorder(FileChange change) {
            this.change = change;
        }

        void changeOnEveryStart() {
            changeOnEveryStart = true;
        }

        @Override
        public ManagedPreviewServer get() {
            ManagedPreviewServer server = aliveServer().get();
            if (started.isEmpty() || changeOnEveryStart) {
                applyChange();
            }
            started.add(server);
            return server;
        }

        private void applyChange() {
            try {
                change.apply();
            } catch (IOException e) {
                throw new UncheckedIOException("could not change the launcher's files during a start", e);
            }
        }

        ManagedPreviewServer firstStarted() {
            return started.get(0);
        }

        List<ManagedPreviewServer> started() {
            return started;
        }

        int count() {
            return started.size();
        }
    }

    @FunctionalInterface
    private interface FileChange {
        void apply() throws IOException;
    }

    /** Waits for another test thread; a timeout lets the caller go on, and its assertions then fail. */
    private static void await(CountDownLatch latch) {
        try {
            latch.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static <T> T awaitDone(Future<T> future, String timeoutMessage) throws Exception {
        try {
            return future.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return fail(timeoutMessage);
        } catch (ExecutionException e) {
            return fail(e.getCause());
        }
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

    /**
     * The first prepare of a pane that stays open for the rest of the test. The service holds panes
     * weakly, as an open editor holds its own, so the test keeps each one.
     */
    private PreviewRequest aNewPane() {
        PreviewPane pane = new PreviewPane();
        openPanes.add(pane);
        return new PreviewRequest(pane, 1);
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

    /** Rewrites the file in place: {@code metainfo/zk} already exists after the first call, so the classes
     * root itself, which the classpath signature hashes, is left as it was. */
    private static void writeClasspathZkXml(Path classes, String content) throws IOException {
        Path zkXml = classes.resolve("metainfo/zk/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content, StandardCharsets.UTF_8);
    }

    private static void writeZkXml(Path docroot, String content) throws IOException {
        Path zkXml = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content, StandardCharsets.UTF_8);
    }
}

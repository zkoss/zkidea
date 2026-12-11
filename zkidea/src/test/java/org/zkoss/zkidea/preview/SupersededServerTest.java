package org.zkoss.zkidea.preview;

import com.intellij.openapi.project.Project;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

    private final ZulPreviewServerService service = new ZulPreviewServerService(mock(Project.class));

    @TempDir
    Path docroot;
    @TempDir
    Path otherDocroot;

    @Test
    void aChangedZkXmlStartsANewServerAndStopsTheOldOne() throws IOException {
        writeZkXml(docroot, "<zk/>");
        ManagedPreviewServer old = service.serverFor(docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(docroot, CLASSPATH, () -> replacement);
        ManagedPreviewServer second = service.serverFor(docroot, CLASSPATH, aliveServer());

        assertSame(replacement, first);
        assertSame(replacement, second, "a second pane on the docroot joins the new server");
        verify(old, times(1)).destroy();
        verify(replacement, never()).destroy();
    }

    @Test
    void anUnchangedZkXmlKeepsTheRunningServer() throws IOException {
        writeZkXml(docroot, "<zk/>");
        ManagedPreviewServer running = service.serverFor(docroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk/>");
        AtomicInteger starts = new AtomicInteger();
        ManagedPreviewServer again = service.serverFor(docroot, CLASSPATH, () -> {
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
        ManagedPreviewServer dead = service.serverFor(docroot, CLASSPATH, () -> mock(ManagedPreviewServer.class));

        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(docroot, CLASSPATH, () -> replacement);
        ManagedPreviewServer second = service.serverFor(docroot, CLASSPATH, aliveServer());

        assertSame(replacement, first, "a dead launcher must be started again");
        assertSame(replacement, second);
        verify(replacement, never()).destroy();
        verify(dead, never()).destroy();
    }

    @Test
    void anotherDocrootsServerIsLeftRunning() throws IOException {
        writeZkXml(docroot, "<zk/>");
        writeZkXml(otherDocroot, "<zk/>");
        service.serverFor(docroot, CLASSPATH, aliveServer());
        ManagedPreviewServer other = service.serverFor(otherDocroot, CLASSPATH, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(docroot, CLASSPATH, aliveServer());

        verify(other, never()).destroy();
        assertSame(other, service.serverFor(otherDocroot, CLASSPATH, aliveServer()));
    }

    /** A classpath change keeps the old launcher until the project closes; only a new zk.xml stops one. */
    @Test
    void aServerForTheSameDocrootWithAnotherClasspathIsLeftRunning() throws IOException {
        writeZkXml(docroot, "<zk/>");
        List<File> otherClasspath = List.of(new File("/other.jar"));
        ManagedPreviewServer otherClasspathServer = service.serverFor(docroot, otherClasspath, aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(docroot, CLASSPATH, aliveServer());

        verify(otherClasspathServer, never()).destroy();
    }

    /** #120: a classpath {@code metainfo/zk/zk.xml}, like {@code WEB-INF/zk.xml}, is read once at launcher start. */
    @Test
    void aChangedClasspathConfigFileStartsANewServerAndStopsTheOldOne(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        ManagedPreviewServer old = service.serverFor(docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>changed</config-name></zk>");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(docroot, classpath, () -> replacement);

        assertSame(replacement, first, "the edited classpath zk.xml must get a new launcher");
        verify(old, times(1)).destroy();
        verify(replacement, never()).destroy();
    }

    /** A re-prepare after a build that changed no configuration file must keep the running launcher. */
    @Test
    void anUnchangedClasspathConfigFileKeepsTheRunningServer(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        ManagedPreviewServer running = service.serverFor(docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        AtomicInteger starts = new AtomicInteger();
        ManagedPreviewServer again = service.serverFor(docroot, classpath, () -> {
            starts.incrementAndGet();
            return aliveServer().get();
        });

        assertSame(running, again);
        assertEquals(0, starts.get(), "a running server for the key must be reused without starting another");
        verify(running, never()).destroy();
    }

    /**
     * Adding {@code metainfo/} to an output root changes the root's own size and mtime, so the classpath
     * signature moves along with the configuration files; the launcher of the old key must still stop.
     */
    @Test
    void aConfigFileInANewFolderOfAClasspathDirectoryStopsTheOldServer(@TempDir Path classes) throws IOException {
        List<File> classpath = List.of(classes.toFile());
        ManagedPreviewServer old = service.serverFor(docroot, classpath, aliveServer());

        writeClasspathZkXml(classes, "<zk><config-name>a</config-name></zk>");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(docroot, classpath, () -> replacement);

        assertSame(replacement, first, "the new classpath zk.xml must get a new launcher");
        verify(old, times(1)).destroy();
    }

    /** A rebuilt output root or a jar replaced in place moves only the classpath stamps. */
    @Test
    void aJarReplacedInPlaceStopsTheOldServer(@TempDir Path lib) throws IOException {
        Path jar = Files.writeString(lib.resolve("zul.jar"), "a");
        List<File> classpath = List.of(jar.toFile());
        ManagedPreviewServer old = service.serverFor(docroot, classpath, aliveServer());

        Files.writeString(jar, "replaced");
        ManagedPreviewServer replacement = aliveServer().get();
        ManagedPreviewServer first = service.serverFor(docroot, classpath, () -> replacement);

        assertSame(replacement, first, "a replaced jar must get a new launcher");
        verify(old, times(1)).destroy();
    }

    /**
     * The first build creates the output root, so the classpath gains an entry. Its launcher is left
     * running: a page in an excluded folder of the same docroot resolves another classpath, and two
     * such panes would otherwise stop each other's launcher on every build.
     */
    @Test
    void aClasspathThatGainsAnOutputRootLeavesTheOldServerRunning(@TempDir Path classes) throws IOException {
        ManagedPreviewServer beforeTheFirstBuild = service.serverFor(docroot, CLASSPATH, aliveServer());

        service.serverFor(docroot, List.of(classes.toFile()), aliveServer());

        verify(beforeTheFirstBuild, never()).destroy();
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

        service.serverFor(docroot, List.of(recordingClasses), aliveServer());

        assertEquals(List.of(), readsUnderTheLock);
    }

    /**
     * A pane that read the classpath before a build changed it, and then started slowly, must not stop
     * the server another pane registered after the build.
     */
    @Test
    void aStartBeganBeforeAClasspathChangeCannotStopTheNewerServer(@TempDir Path classes) throws Exception {
        List<File> classpath = List.of(classes.toFile());
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch finishStart = new CountDownLatch(1);
        ManagedPreviewServer slowCandidate = aliveServer().get();
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> slow = threads.submit(() -> service.serverFor(docroot, classpath, () -> {
                starting.countDown();
                await(finishStart);
                return slowCandidate;
            }));
            assertTrue(starting.await(WAIT_SECONDS, TimeUnit.SECONDS), "the slow start never began");
            Files.createDirectory(classes.resolve("built"));
            ManagedPreviewServer newer = aliveServer().get();
            ManagedPreviewServer fast = awaitDone(threads.submit(() -> service.serverFor(docroot, classpath,
                    () -> newer)), "a start for the rebuilt classpath waited for the slow one");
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

        ManagedPreviewServer server = service.serverFor(docroot, CLASSPATH, () -> {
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
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> preparing = threads.submit(() -> service.serverFor(docroot, CLASSPATH, () -> {
                starting.countDown();
                await(finishStart);
                return candidate;
            }));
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
            Future<ManagedPreviewServer> first = threads.submit(() -> service.serverFor(docroot, CLASSPATH, start));
            Future<ManagedPreviewServer> second = threads.submit(() -> service.serverFor(docroot, CLASSPATH, start));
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
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ManagedPreviewServer> slow = threads.submit(() -> service.serverFor(docroot, CLASSPATH, () -> {
                starting.countDown();
                await(finishStart);
                return slowCandidate;
            }));
            assertTrue(starting.await(WAIT_SECONDS, TimeUnit.SECONDS), "the slow start never began");
            writeZkXml(docroot, "<zk><desktop-config/></zk>");
            ManagedPreviewServer newer = aliveServer().get();
            ManagedPreviewServer fast = awaitDone(threads.submit(() -> service.serverFor(docroot, CLASSPATH,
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

    private static Supplier<ManagedPreviewServer> aliveServer() {
        return () -> {
            ManagedPreviewServer server = mock(ManagedPreviewServer.class);
            when(server.isAlive()).thenReturn(true);
            return server;
        };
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

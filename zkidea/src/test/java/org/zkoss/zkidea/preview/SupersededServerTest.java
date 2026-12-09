package org.zkoss.zkidea.preview;

import com.intellij.openapi.project.Project;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #81: after a saved {@code WEB-INF/zk.xml}, every open pane on that docroot re-prepares and
 * lands on one new launcher; the launcher that read the old file is stopped, once, by whichever
 * pane gets there first. The servers are Mockito stand-ins, so no process is spawned and
 * {@code destroy()} needs no {@code Application} (doc/lessons.md, 2026-08-04 item 22).
 */
class SupersededServerTest {

    private static final String CLASSPATH = "classpath-signature";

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
        ManagedPreviewServer again = service.serverFor(docroot, CLASSPATH, aliveServer());

        assertSame(running, again);
        verify(running, never()).destroy();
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
        ManagedPreviewServer otherClasspath = service.serverFor(docroot, "other-classpath", aliveServer());

        writeZkXml(docroot, "<zk><desktop-config/></zk>");
        service.serverFor(docroot, CLASSPATH, aliveServer());

        verify(otherClasspath, never()).destroy();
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

    private static Supplier<ManagedPreviewServer> aliveServer() {
        return () -> {
            ManagedPreviewServer server = mock(ManagedPreviewServer.class);
            when(server.isAlive()).thenReturn(true);
            return server;
        };
    }

    private static void writeZkXml(Path docroot, String content) throws IOException {
        Path zkXml = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content, StandardCharsets.UTF_8);
    }
}

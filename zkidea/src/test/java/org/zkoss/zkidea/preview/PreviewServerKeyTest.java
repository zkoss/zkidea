package org.zkoss.zkidea.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * #81 D14: the launcher reads {@code WEB-INF/zk.xml} once, at startup, so a saved edit to that file
 * only reaches the preview if it leads to a new launcher. The server key is what decides that.
 */
class PreviewServerKeyTest {

    private static final String CLASSPATH = "classpath-signature";

    @TempDir
    Path docroot;

    @Test
    void editingZkXmlChangesTheKey() throws IOException {
        writeZkXml("<zk><desktop-config><theme-uri>/a.css</theme-uri></desktop-config></zk>");
        ZulPreviewServerService.ServerKey before = ZulPreviewServerService.serverKey(docroot, CLASSPATH);

        writeZkXml("<zk><desktop-config><theme-uri>/b.css</theme-uri></desktop-config></zk>");

        assertNotEquals(before, ZulPreviewServerService.serverKey(docroot, CLASSPATH));
    }

    @Test
    void addingZkXmlChangesTheKey() throws IOException {
        ZulPreviewServerService.ServerKey without = ZulPreviewServerService.serverKey(docroot, CLASSPATH);

        writeZkXml("<zk/>");

        assertNotEquals(without, ZulPreviewServerService.serverKey(docroot, CLASSPATH));
    }

    @Test
    void unchangedZkXmlKeepsTheKeySoTheRunningLauncherIsReused() throws IOException {
        writeZkXml("<zk/>");

        assertEquals(ZulPreviewServerService.serverKey(docroot, CLASSPATH),
                ZulPreviewServerService.serverKey(docroot, CLASSPATH));
    }

    @Test
    void aClasspathChangeStillChangesTheKey() throws IOException {
        writeZkXml("<zk/>");

        assertNotEquals(ZulPreviewServerService.serverKey(docroot, "one"),
                ZulPreviewServerService.serverKey(docroot, "two"));
    }

    /** The pane matches this against {@code VFileEvent.getPath()}, which uses {@code /} on every OS. */
    @Test
    void theWatchedZkXmlPathIsInVfsForm() {
        assertEquals("/work/app/src/main/webapp/WEB-INF/zk.xml",
                ZulPreviewServerService.zkXmlPath(Path.of("/work/app/src/main/webapp")));
    }

    private void writeZkXml(String content) throws IOException {
        Path zkXml = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content, StandardCharsets.UTF_8);
    }
}

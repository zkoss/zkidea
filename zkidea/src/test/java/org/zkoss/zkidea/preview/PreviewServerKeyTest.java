package org.zkoss.zkidea.preview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * #81: the launcher reads {@code WEB-INF/zk.xml} once, at startup, so a saved edit to that file
 * only reaches the preview if it leads to a new launcher. The server key is what decides that.
 * #120: the same holds for the {@code metainfo/zk} configuration files of each project directory on
 * the launcher's classpath.
 */
class PreviewServerKeyTest {

    private static final List<File> CLASSPATH = List.of();

    @TempDir
    Path docroot;
    /** A compiled-output root; its {@code metainfo/zk} directory exists before any key is taken, see
     * {@link #createConfigDirectory()}. */
    @TempDir
    Path classes;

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

        assertNotEquals(ZulPreviewServerService.serverKey(docroot, List.of(new File("/one.jar"))),
                ZulPreviewServerService.serverKey(docroot, List.of(new File("/two.jar"))));
    }

    /** The pane matches this against {@code VFileEvent.getPath()}, which uses {@code /} on every OS. */
    @Test
    void theWatchedZkXmlPathIsInVfsForm() {
        assertEquals(List.of("/work/app/src/main/webapp/WEB-INF/zk.xml"),
                ZulPreviewServerService.watchedConfigFiles(Path.of("/work/app/src/main/webapp"), CLASSPATH));
    }

    @ParameterizedTest
    @ValueSource(strings = {"zk.xml", "config.xml", "lang-addon.xml"})
    void editingAClasspathConfigFileChangesTheKey(String name) throws IOException {
        writeClasspathConfigFile(name, "<zk><config-name>a</config-name></zk>");
        ZulPreviewServerService.ServerKey before = ZulPreviewServerService.serverKey(docroot, classesOnly());

        writeClasspathConfigFile(name, "<zk><config-name>changed</config-name></zk>");

        assertNotEquals(before, ZulPreviewServerService.serverKey(docroot, classesOnly()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"zk.xml", "config.xml", "lang-addon.xml"})
    void addingAClasspathConfigFileChangesTheKey(String name) throws IOException {
        createConfigDirectory();
        ZulPreviewServerService.ServerKey without = ZulPreviewServerService.serverKey(docroot, classesOnly());

        writeClasspathConfigFile(name, "<zk/>");

        assertNotEquals(without, ZulPreviewServerService.serverKey(docroot, classesOnly()));
    }

    @Test
    void unchangedClasspathConfigFilesKeepTheKey() throws IOException {
        writeClasspathConfigFile("zk.xml", "<zk/>");
        ZulPreviewServerService.ServerKey before = ZulPreviewServerService.serverKey(docroot, classesOnly());

        writeClasspathConfigFile("zk.xml", "<zk/>");

        assertEquals(before, ZulPreviewServerService.serverKey(docroot, classesOnly()));
    }

    /** The launcher cannot read it either; a key per attempt would start a new launcher on every preview. */
    @Test
    void anUnreadableClasspathConfigFileKeepsOneKey() throws IOException {
        writeClasspathConfigFile("zk.xml", "<zk/>");
        Path zkXml = classes.resolve("metainfo/zk/zk.xml");
        Assumptions.assumeTrue(zkXml.toFile().setReadable(false) && !Files.isReadable(zkXml),
                "the file system cannot make the file unreadable");
        try {
            assertEquals(ZulPreviewServerService.serverKey(docroot, classesOnly()),
                    ZulPreviewServerService.serverKey(docroot, classesOnly()));
        } finally {
            zkXml.toFile().setReadable(true);
        }
    }

    /**
     * The files the key hashes and the pane follows come from the classpath the launcher gets, built
     * by the production {@code launcherClasspath}: every directory on it (compiled output, resource
     * root) is searched, a library jar is not, and a file that does not exist yet is listed too, so
     * creating it counts.
     */
    @Test
    void theWatchedFilesAreTheConfigFilesOfEveryClasspathDirectory(@TempDir Path resources, @TempDir Path lib)
            throws IOException {
        Path jar = Files.createFile(lib.resolve("zul-10.1.0.jar"));
        List<File> launcherClasspath = ZulPreviewServerService.launcherClasspath(
                List.of(jar.toString()), List.of(classes.toString()), List.of(resources.toString()));

        assertEquals(List.of(vfs(docroot) + "/WEB-INF/zk.xml",
                        vfs(classes) + "/metainfo/zk/zk.xml",
                        vfs(classes) + "/metainfo/zk/config.xml",
                        vfs(classes) + "/metainfo/zk/lang-addon.xml",
                        vfs(resources) + "/metainfo/zk/zk.xml",
                        vfs(resources) + "/metainfo/zk/config.xml",
                        vfs(resources) + "/metainfo/zk/lang-addon.xml"),
                ZulPreviewServerService.watchedConfigFiles(docroot, launcherClasspath));
    }

    private List<File> classesOnly() {
        return List.of(classes.toFile());
    }

    /**
     * Creates {@code metainfo/zk} up front: adding a child to the classes root changes that root's own
     * size and modification time, which the classpath signature hashes, and the key would then change
     * for that reason alone.
     */
    private void createConfigDirectory() throws IOException {
        Files.createDirectories(classes.resolve("metainfo/zk"));
    }

    private void writeClasspathConfigFile(String name, String content) throws IOException {
        createConfigDirectory();
        Files.writeString(classes.resolve("metainfo/zk").resolve(name), content, StandardCharsets.UTF_8);
    }

    private static String vfs(Path path) {
        return path.toString().replace(File.separatorChar, '/');
    }

    private void writeZkXml(String content) throws IOException {
        Path zkXml = docroot.resolve("WEB-INF/zk.xml");
        Files.createDirectories(zkXml.getParent());
        Files.writeString(zkXml, content, StandardCharsets.UTF_8);
    }
}

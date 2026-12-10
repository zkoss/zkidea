package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.zkoss.zkpreview.mockcore.ClasspathZkXml;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * #116: what {@link ScopedZkClassLoader} hands ZK for {@code metainfo/zk/zk.xml}, without starting
 * ZK. {@code ProjectZkXmlTest} T12 covers the same through a real render.
 */
class ScopedZkClassLoaderZkXmlTest {

    private static final String ZK_XML = "metainfo/zk/zk.xml";

    private static final String LISTENER = "<listener><listener-class>org.example.Listener</listener-class></listener>";

    private static final String NAMED_WITH_LISTENER =
            "<zk><config-name>probe</config-name><depends>zul</depends>" + LISTENER + "</zk>";

    @Test
    void jarFilePassesAndDirectoryFileIsReplacedByItsFilteredCopy(@TempDir Path temp) throws Exception {
        Path jar = jarWithZkXml(temp.resolve("dep.jar"), NAMED_WITH_LISTENER);
        Path classes = directoryWithZkXml(temp.resolve("classes"), NAMED_WITH_LISTENER);
        URL jarFile = new URL("jar:" + jar.toUri().toURL() + "!/" + ZK_XML);

        try (ScopedZkClassLoader loader = loader(jar, classes)) {
            List<URL> found = Collections.list(loader.getResources(ZK_XML));

            assertEquals(2, found.size(), () -> "" + found);
            assertEquals(jarFile.toExternalForm(), found.get(0).toExternalForm());
            URL copy = found.get(1);
            assertNotEquals(classes.resolve(ZK_XML).toUri().toURL().toExternalForm(), copy.toExternalForm());
            String filtered = read(copy);
            assertTrue(filtered.contains("<config-name>probe</config-name>"), filtered);
            assertTrue(filtered.contains("<depends>zul</depends>"), filtered);
            assertFalse(filtered.contains("listener"), filtered);
        }
    }

    @Test
    void directoryFileWithoutAConfigNameIsLeftOut(@TempDir Path temp) throws Exception {
        Path classes = directoryWithZkXml(temp.resolve("classes"), "<zk>" + LISTENER + "</zk>");

        try (ScopedZkClassLoader loader = loader(classes)) {
            assertEquals(List.of(), Collections.list(loader.getResources(ZK_XML)));
            assertNull(loader.getResource(ZK_XML));
        }
    }

    /** {@code getResource} and {@code getResourceAsStream} reach the same copy, filtered once. */
    @Test
    void singleLookupReturnsTheSameFilteredCopy(@TempDir Path temp) throws Exception {
        Path classes = directoryWithZkXml(temp.resolve("classes"), NAMED_WITH_LISTENER);

        try (ScopedZkClassLoader loader = loader(classes)) {
            URL copy = loader.getResource(ZK_XML);

            assertEquals(Collections.list(loader.getResources(ZK_XML)), List.of(copy));
            assertFalse(read(copy).contains("listener"));
            try (InputStream in = loader.getResourceAsStream(ZK_XML)) {
                assertFalse(new String(in.readAllBytes(), StandardCharsets.UTF_8).contains("listener"));
            }
        }
    }

    @Test
    void otherResourcesAreUntouched(@TempDir Path temp) throws Exception {
        Path classes = directoryWithZkXml(temp.resolve("classes"), NAMED_WITH_LISTENER);
        Path configXml = classes.resolve("metainfo/zk/config.xml");
        Files.writeString(configXml, "<config>" + LISTENER + "</config>");

        try (ScopedZkClassLoader loader = loader(classes)) {
            assertEquals(configXml.toUri().toURL().toExternalForm(),
                    loader.getResource("metainfo/zk/config.xml").toExternalForm());
        }
    }

    @Test
    void unreadableFileIsDropped(@TempDir Path temp) throws Exception {
        URL missing = temp.resolve("missing/" + ZK_XML).toUri().toURL();

        assertTrue(ClasspathZkXml.filteredCopy(missing).isEmpty());
    }

    private static ScopedZkClassLoader loader(Path... entries) throws Exception {
        URL[] urls = new URL[entries.length];
        for (int i = 0; i < entries.length; i++) {
            urls[i] = entries[i].toUri().toURL();
        }
        return new ScopedZkClassLoader(urls, ClassLoader.getPlatformClassLoader(), null);
    }

    private static Path directoryWithZkXml(Path classes, String content) throws Exception {
        Path file = classes.resolve(ZK_XML);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return classes;
    }

    private static Path jarWithZkXml(Path jar, String content) throws Exception {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(ZK_XML));
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return jar;
    }

    private static String read(URL url) throws Exception {
        try (InputStream in = url.openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

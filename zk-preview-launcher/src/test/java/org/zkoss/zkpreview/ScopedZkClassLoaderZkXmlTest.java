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
 * #116, #118: what {@link ScopedZkClassLoader} hands ZK for {@code metainfo/zk/zk.xml},
 * {@code config.xml} and {@code lang-addon.xml}, without starting ZK. {@code ProjectZkXmlTest} T12
 * and T13 cover the same through a real render.
 */
class ScopedZkClassLoaderZkXmlTest {

    private static final String ZK_XML = "metainfo/zk/zk.xml";

    private static final String CONFIG_XML = "metainfo/zk/config.xml";

    private static final String LANG_ADDON = "metainfo/zk/lang-addon.xml";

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

    /** {@code lang.xml} is out of #118's scope: it passes unchanged, like every other resource. */
    @Test
    void otherResourcesAreUntouched(@TempDir Path temp) throws Exception {
        Path classes = directoryWithZkXml(temp.resolve("classes"), NAMED_WITH_LISTENER);
        Path langXml = classes.resolve("metainfo/zk/lang.xml");
        Files.writeString(langXml, "<language><language-name>probe</language-name></language>");

        try (ScopedZkClassLoader loader = loader(classes)) {
            assertEquals(langXml.toUri().toURL().toExternalForm(),
                    loader.getResource("metainfo/zk/lang.xml").toExternalForm());
        }
    }

    /** #118: a directory's {@code config.xml} gets the {@code zk.xml} filter; a jar's passes. */
    @Test
    void directoryConfigXmlIsReplacedByItsFilteredCopyAndJarConfigXmlPasses(@TempDir Path temp) throws Exception {
        String configXml = "<config><config-name>probe</config-name>" + LISTENER + "</config>";
        Path jar = jarWith(temp.resolve("dep.jar"), CONFIG_XML, configXml);
        Path classes = directoryWith(temp.resolve("classes"), CONFIG_XML, configXml);

        try (ScopedZkClassLoader loader = loader(jar, classes)) {
            List<URL> found = Collections.list(loader.getResources(CONFIG_XML));

            assertEquals(2, found.size(), () -> "" + found);
            assertEquals("jar:" + jar.toUri().toURL() + "!/" + CONFIG_XML, found.get(0).toExternalForm());
            String filtered = read(found.get(1));
            assertTrue(filtered.contains("<config-name>probe</config-name>"), filtered);
            assertFalse(filtered.contains("listener"), filtered);
        }
        try (ScopedZkClassLoader directoryOnly = loader(classes)) {
            assertFalse(read(directoryOnly.getResource(CONFIG_XML)).contains("listener"));
        }
    }

    /** #118: a directory's {@code lang-addon.xml} keeps its components, not its message loader. */
    @Test
    void directoryLangAddonIsReplacedByItsFilteredCopyAndJarLangAddonPasses(@TempDir Path temp) throws Exception {
        String langAddon = "<language-addon><addon-name>probe</addon-name><language-name>xul/html</language-name>"
                + "<message-loader-class>org.example.Loader</message-loader-class>"
                + "<component><component-name>probebox</component-name><extends>div</extends></component>"
                + "</language-addon>";
        Path jar = jarWith(temp.resolve("dep.jar"), LANG_ADDON, langAddon);
        Path classes = directoryWith(temp.resolve("classes"), LANG_ADDON, langAddon);

        try (ScopedZkClassLoader loader = loader(jar, classes)) {
            List<URL> found = Collections.list(loader.getResources(LANG_ADDON));

            assertEquals(2, found.size(), () -> "" + found);
            assertEquals("jar:" + jar.toUri().toURL() + "!/" + LANG_ADDON, found.get(0).toExternalForm());
            String filtered = read(found.get(1));
            assertTrue(filtered.contains("<component-name>probebox</component-name>"), filtered);
            assertFalse(filtered.contains("message-loader-class"), filtered);
        }
        try (ScopedZkClassLoader directoryOnly = loader(classes)) {
            assertFalse(read(directoryOnly.getResource(LANG_ADDON)).contains("message-loader-class"));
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
        return directoryWith(classes, ZK_XML, content);
    }

    private static Path directoryWith(Path classes, String resource, String content) throws Exception {
        Path file = classes.resolve(resource);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return classes;
    }

    private static Path jarWithZkXml(Path jar, String content) throws Exception {
        return jarWith(jar, ZK_XML, content);
    }

    private static Path jarWith(Path jar, String resource, String content) throws Exception {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(resource));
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

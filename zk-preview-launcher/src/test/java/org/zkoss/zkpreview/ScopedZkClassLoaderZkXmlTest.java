package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.zkoss.zkpreview.mockcore.ClasspathZkXml;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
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
 * #116, #118, #143: what {@link ScopedZkClassLoader} hands the preview JVM for
 * {@code metainfo/zk/zk.xml}, {@code config.xml}, {@code lang-addon.xml} and {@code lang.xml}, and
 * for the files it hides from project directories (logback, log4j2 and log4j 1.x configuration,
 * {@code META-INF/services}), without starting ZK. {@code ProjectZkXmlTest} T12, T13 and T14 cover
 * the same through a real render.
 */
class ScopedZkClassLoaderZkXmlTest {

    private static final String ZK_XML = "metainfo/zk/zk.xml";

    private static final String CONFIG_XML = "metainfo/zk/config.xml";

    private static final String LANG_ADDON = "metainfo/zk/lang-addon.xml";

    private static final String LANG_XML = "metainfo/zk/lang.xml";

    private static final String STOCK_RENDERER = "<renderer-class>org.zkoss.zul.impl.PageRenderer</renderer-class>";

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
        Path other = classes.resolve("metainfo/zk/probe.properties");
        Files.writeString(other, "probe=1");

        try (ScopedZkClassLoader loader = loader(classes)) {
            assertEquals(other.toUri().toURL().toExternalForm(),
                    loader.getResource("metainfo/zk/probe.properties").toExternalForm());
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

    /**
     * #143: a directory's {@code lang.xml} keeps what defines its language and components; the
     * classes ZK would create or initialise while it loads the language are gone, and its renderer
     * is ZK's stock one.
     */
    @Test
    void directoryLangXmlIsReplacedByItsFilteredCopyAndJarLangXmlPasses(@TempDir Path temp) throws Exception {
        String langXml = "<?taglib uri=\"http://example.org/probe.tld\" prefix=\"p\"?>"
                + "<language><language-name>probe/html</language-name><device-type>ajax</device-type>"
                + "<namespace>http://example.org/probe</namespace><extension>probe</extension>"
                + "<renderer-class>org.example.Renderer</renderer-class>"
                + "<version><version-class>org.example.Version</version-class><version-uid>1</version-uid></version>"
                + "<message-loader-class>org.example.Loader</message-loader-class>"
                + "<treebuilder-class>org.example.TreeBuilder</treebuilder-class>"
                + "<macro-template><macro-class>org.example.Macro</macro-class></macro-template>"
                + "<system-property><name>org.example.probe</name><value>1</value></system-property>"
                + "<component><component-name>probebox</component-name>"
                + "<component-class>org.zkoss.zul.Div</component-class></component>"
                + "</language>";
        Path jar = jarWith(temp.resolve("dep.jar"), LANG_XML, langXml);
        Path classes = directoryWith(temp.resolve("classes"), LANG_XML, langXml);

        try (ScopedZkClassLoader loader = loader(jar, classes)) {
            List<URL> found = Collections.list(loader.getResources(LANG_XML));

            assertEquals(2, found.size(), () -> "" + found);
            assertEquals("jar:" + jar.toUri().toURL() + "!/" + LANG_XML, found.get(0).toExternalForm());
            String filtered = read(found.get(1));
            for (String kept : List.of("<language-name>probe/html</language-name>", "<device-type>ajax</device-type>",
                    "<namespace>http://example.org/probe</namespace>", "<extension>probe</extension>",
                    "<component-name>probebox</component-name>", STOCK_RENDERER)) {
                assertTrue(filtered.contains(kept), () -> kept + " is missing from " + filtered);
            }
            assertFalse(filtered.contains("org.example"), filtered);
            assertFalse(filtered.contains("taglib"), filtered);
        }
        try (ScopedZkClassLoader directoryOnly = loader(classes)) {
            URL copy = directoryOnly.getResource(LANG_XML);
            assertEquals(Collections.list(directoryOnly.getResources(LANG_XML)), List.of(copy));
            assertTrue(read(copy).contains(STOCK_RENDERER));
        }
    }

    /**
     * ZK's {@code DefinitionLoaders} rethrows any failure of a {@code lang.xml}, which stops the
     * launcher, so a copy ZK would refuse is left out instead, with a notice on stderr.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<language><device-type>ajax</device-type><namespace>http://example.org/probe</namespace>"
                    + "<extension>probe</extension><renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name><namespace>http://example.org/probe</namespace>"
                    + "<extension>probe</extension><renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name><device-type>ajax</device-type><namespace> </namespace>"
                    + "<extension>probe</extension><renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name><device-type>ajax</device-type>"
                    + "<namespace>http://example.org/probe</namespace><extension>probe</extension></language>",
            "<language><language-name>probe/html</language-name><device-type>ajax</device-type>"
                    + "<namespace>http://example.org/probe</namespace>"
                    + "<renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name><device-type>ajax</device-type>"
                    + "<namespace>http://example.org/probe</namespace><extension>probe</extension>"
                    + "<extension>pro-be</extension><renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name><device-type>probedevice</device-type>"
                    + "<namespace>http://example.org/probe</namespace><extension>probe</extension>"
                    + "<renderer-class>org.example.Renderer</renderer-class></language>",
            "<language><language-name>probe/html</language-name>"})
    void directoryLangXmlThatZkWouldRefuseIsLeftOutWithANotice(String langXml, @TempDir Path temp) throws Throwable {
        Path classes = directoryWith(temp.resolve("classes"), LANG_XML, langXml);

        String stderr = stderrOf(() -> {
            try (ScopedZkClassLoader loader = loader(classes)) {
                assertEquals(List.of(), Collections.list(loader.getResources(LANG_XML)));
                assertNull(loader.getResource(LANG_XML));
            }
        });

        assertTrue(stderr.contains("[zk-preview] " + classes.resolve(LANG_XML).toUri().toURL()), stderr);
    }

    /** {@code xml} is the zml jar's device type, so a language for it is kept like one for {@code ajax}. */
    @Test
    void directoryLangXmlForTheXmlDeviceIsKeptWithoutANotice(@TempDir Path temp) throws Throwable {
        String langXml = "<language><language-name>probe/xml</language-name><device-type>xml</device-type>"
                + "<namespace>http://example.org/probe</namespace><extension>probe</extension>"
                + "<renderer-class>org.example.Renderer</renderer-class></language>";
        Path classes = directoryWith(temp.resolve("classes"), LANG_XML, langXml);

        String stderr = stderrOf(() -> {
            try (ScopedZkClassLoader loader = loader(classes)) {
                URL copy = loader.getResource(LANG_XML);
                assertNotNull(copy, "the lang.xml for the xml device was left out");
                String filtered = read(copy);
                assertTrue(filtered.contains("<device-type>xml</device-type>"), filtered);
            }
        });

        assertEquals("", stderr);
    }

    /**
     * #143: logback, log4j2 and log4j 1.x run the classes their configuration files name as they
     * start, and a {@code ServiceLoader} creates the providers a services file names, so a project
     * directory's copy is hidden. A jar's copy passes, also when the directory comes first on the
     * classpath. {@code log4j2-test4d76f3f8.xml} stands for the names log4j2 suffixes with a class
     * loader's hash.
     */
    @ParameterizedTest
    @ValueSource(strings = {"META-INF/services/javax.xml.parsers.SAXParserFactory",
            "META-INF/services/ch.qos.logback.classic.spi.Configurator", "logback-test.scmo", "logback.scmo",
            "logback-test.xml", "logback.groovy", "logback.xml",
            "log4j2-test4d76f3f8.xml", "log4j2-test.properties", "log4j2.yaml", "log4j2.yml", "log4j2.json",
            "log4j2.jsn", "log4j2.xml", "log4j2.component.properties", "log4j2.system.properties",
            "META-INF/log4j-provider.properties",
            "META-INF/org/apache/logging/log4j/core/config/plugins/Log4j2Plugins.dat",
            "log4j.xml", "log4j.properties"})
    void directoryCopyIsHiddenAndJarCopyPasses(String name, @TempDir Path temp) throws Exception {
        Path jar = jarWith(temp.resolve("dep.jar"), name, "org.example.FromJar");
        Path classes = directoryWith(temp.resolve("classes"), name, "org.example.FromProject");
        String jarCopy = "jar:" + jar.toUri().toURL() + "!/" + name;

        try (ScopedZkClassLoader directoryFirst = loader(classes, jar)) {
            assertEquals(List.of(jarCopy), Collections.list(directoryFirst.getResources(name)).stream()
                    .map(URL::toExternalForm).toList());
            assertEquals(jarCopy, directoryFirst.getResource(name).toExternalForm());
        }
        try (ScopedZkClassLoader directoryOnly = loader(classes)) {
            assertEquals(List.of(), Collections.list(directoryOnly.getResources(name)));
            assertNull(directoryOnly.getResource(name));
            assertNull(directoryOnly.getResourceAsStream(name));
        }
    }

    /** Only root-level log4j2 configuration names are hidden: log4j2 looks up no others. */
    @ParameterizedTest
    @ValueSource(strings = {"config/log4j2.xml", "log4j2.txt", "app-log4j2.xml"})
    void directoryCopyOfAnotherLog4j2LikeNamePasses(String name, @TempDir Path temp) throws Exception {
        Path classes = directoryWith(temp.resolve("classes"), name, "org.example.FromProject");
        String projectCopy = classes.resolve(name).toUri().toURL().toExternalForm();

        try (ScopedZkClassLoader loader = loader(classes)) {
            assertEquals(projectCopy, loader.getResource(name).toExternalForm());
        }
    }

    @Test
    void unreadableFileIsDropped(@TempDir Path temp) throws Exception {
        URL missing = temp.resolve("missing/" + ZK_XML).toUri().toURL();

        assertTrue(ClasspathZkXml.filteredCopy(missing).isEmpty());
    }

    /** What {@code action} wrote to {@link System#err}. */
    private static String stderrOf(org.junit.jupiter.api.function.Executable action) throws Throwable {
        PrintStream original = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setErr(new PrintStream(captured, true, StandardCharsets.UTF_8));
        try {
            action.execute();
        } finally {
            System.setErr(original);
        }
        return captured.toString(StandardCharsets.UTF_8);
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

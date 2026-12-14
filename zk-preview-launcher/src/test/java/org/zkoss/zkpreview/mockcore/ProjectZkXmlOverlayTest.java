package org.zkoss.zkpreview.mockcore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * T8 (#81): the pure filter over the project's {@code WEB-INF/zk.xml}. Only allow-listed settings
 * survive; the isolation hooks are served from a file of their own and never appear here. The same
 * filter covers the project's classpath {@code metainfo/zk/zk.xml} (#116).
 */
class ProjectZkXmlOverlayTest {

    @Test
    void noProjectFileYieldsNoSettingsAndNoWarning() throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = ProjectZkXmlOverlay.filter(Optional.empty());

        assertEquals(List.of(), topLevelNames(filtered.xml()));
        assertTrue(filtered.warning().isEmpty(), () -> "unexpected warning: " + filtered.warning());
    }

    @Test
    void allowListedElementsAreKept() throws Exception {
        String filtered = filteredXml("<zk>"
                + "<desktop-config><theme-uri>/css/a.css</theme-uri>"
                + "<disable-theme-uri>~./zul/css/zk.wcs</disable-theme-uri></desktop-config>"
                + "<device-config><device-type>ajax</device-type>"
                + "<embed><![CDATA[<script>var EMBEDKEPT=1;</script>]]></embed></device-config>"
                + "<client-config><data-handler><name>probe</name><script>var DATAHANDLERKEPT;</script>"
                + "</data-handler></client-config>"
                + "<system-config><label-location>/WEB-INF/labels.properties</label-location></system-config>"
                + "</zk>");

        assertEquals("/css/a.css", text(filtered, "/zk/desktop-config/theme-uri"));
        assertEquals("~./zul/css/zk.wcs", text(filtered, "/zk/desktop-config/disable-theme-uri"));
        assertEquals("ajax", text(filtered, "/zk/device-config/device-type"));
        assertEquals("<script>var EMBEDKEPT=1;</script>", text(filtered, "/zk/device-config/embed"));
        assertEquals("probe", text(filtered, "/zk/client-config/data-handler/name"));
        assertEquals("var DATAHANDLERKEPT;", text(filtered, "/zk/client-config/data-handler/script"));
        assertEquals("/WEB-INF/labels.properties",
                text(filtered, "/zk/system-config[label-location]/label-location"));
    }

    @Test
    void childrenOutsideTheAllowListAreDroppedFromAllowedParents() throws Exception {
        String filtered = filteredXml("<zk>"
                + "<desktop-config><theme-uri>/css/a.css</theme-uri>"
                + "<theme-provider-class>org.example.Provider</theme-provider-class>"
                + "<file-check-period>60</file-check-period>"
                + "<debug-js>true</debug-js>"
                + "<data-handler><name>x</name><script>var x;</script></data-handler>"
                + "</desktop-config>"
                + "<device-config><device-type>ajax</device-type><embed>e</embed>"
                + "<device-class>org.example.Device</device-class>"
                + "<server-push-class>org.example.Push</server-push-class>"
                + "<unavailable-message>u</unavailable-message>"
                + "<timeout-uri>/t.zul</timeout-uri><timeout-message>m</timeout-message>"
                + "<automatic-timeout>true</automatic-timeout></device-config>"
                + "<client-config><debug-js>true</debug-js></client-config>"
                + "<system-config><ui-factory-class>org.example.Factory</ui-factory-class>"
                + "<disable-event-thread>false</disable-event-thread></system-config>"
                + "</zk>");

        assertEquals(List.of("theme-uri"), childNames(filtered, "/zk/desktop-config"));
        assertEquals(List.of("device-type", "embed"), childNames(filtered, "/zk/device-config"));
        assertEquals(0, count(filtered, "/zk/client-config"),
                "a client-config left with nothing allowed must not be emitted");
        assertEquals(0, count(filtered, "/zk/system-config"), "no project system-config may remain: " + filtered);
    }

    @Test
    void topLevelElementsOutsideTheAllowListAreDropped() throws Exception {
        String filtered = filteredXml("<zk>"
                + "<listener><listener-class>org.example.Listener</listener-class></listener>"
                + "<system-property><name>org.zkoss.theme.preferred</name><value>x</value></system-property>"
                + "<error-page><exception-type>java.lang.Throwable</exception-type>"
                + "<location>/error.zul</location></error-page>"
                + "<language-config><addon-uri>/WEB-INF/lang-addon.xml</addon-uri></language-config>"
                + "<preference><name>a</name><value>b</value></preference>"
                + "<richlet><richlet-name>r</richlet-name><richlet-class>org.example.R</richlet-class></richlet>"
                + "<zscript-config><language-name>x</language-name></zscript-config>"
                + "<xel-config><evaluator-class>org.example.E</evaluator-class></xel-config>"
                + "<session-config><session-timeout>1</session-timeout></session-config>"
                + "</zk>");

        assertEquals(List.of(), topLevelNames(filtered));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "org.zkoss.theme.preferred",
            "org.zkoss.theme.marble.brand",
            "org.zkoss.theme.marble.density",
            "org.zkoss.zul.theme.browserDefault",
            "org.zkoss.zul.Button.mold",
            "org.zkoss.zul.css.flex",
            "org.zkoss.zul.nativebar",
            "preserve-all-blank",
            "org.zkoss.zul.grid.autohidePaging",
            "org.zkoss.zul.listbox.autohidePaging",
            "org.zkoss.zul.tree.autohidePaging",
            "org.zkoss.zul.grid.responsive",
            "org.zkoss.zul.grid.responsive.columns",
            "org.zkoss.zul.listbox.responsive",
            "org.zkoss.zul.listbox.responsive.columns",
            "org.zkoss.zul.daterangebox.separator",
            "org.zkoss.zul.numberFormat",
            "org.zkoss.util.label.web.charset",
            "org.zkoss.util.label.classpath.charset",
            "org.zkoss.util.label.web.location"})
    void allowListedLibraryKeysAreKept(String key) throws Exception {
        String filtered = filteredXml("<zk>" + libraryProperty(key, "/WEB-INF/v.properties") + "</zk>");

        assertEquals(key, text(filtered, "/zk/library-property/name"), filtered);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "org.zkoss.util.resource.checkPeriod",
            "org.zkoss.util.resource.extendlet.checkPeriod",
            "org.zkoss.zk.config.path",
            "org.zkoss.ui.script.ScriptErrorListener.class",
            "org.zkoss.util.resource.LabelLoader.class",
            "org.zkoss.lang.contextClassLoader.class",
            "org.zkoss.bind.appConverters",
            "org.zkoss.zul.include.mode",
            "org.zkoss.web.util.resource.dir",
            "org.zkoss.zk.WCS.cache",
            "mold"})
    void otherLibraryKeysAreDropped(String key) throws Exception {
        String filtered = filteredXml("<zk>" + libraryProperty(key, "x") + "</zk>");

        assertEquals(0, count(filtered, "/zk/library-property"), filtered);
    }

    @Test
    void listAndAppendableLibraryPropertyFormsArePreserved() throws Exception {
        String filtered = filteredXml("<zk><library-property><name>org.zkoss.zul.Button.mold</name>"
                + "<list><value>a</value><value>b</value></list><appendable>true</appendable>"
                + "</library-property></zk>");

        assertEquals(List.of("name", "list", "appendable"), childNames(filtered, "/zk/library-property"));
        assertEquals(2, count(filtered, "/zk/library-property/list/value"));
        assertEquals("true", text(filtered, "/zk/library-property/appendable"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/WEB-INF/labels.properties", "WEB-INF/labels.properties", "/i18n/app.properties"})
    void docrootLabelLocationsAreKept(String path) throws Exception {
        String filtered = filteredXml("<zk><system-config><label-location>" + path
                + "</label-location></system-config>" + libraryProperty("org.zkoss.util.label.web.location", path)
                + "</zk>");

        assertEquals(path, text(filtered, "/zk/system-config[label-location]/label-location"));
        assertEquals(path, text(filtered, "/zk/library-property/value"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "file:///etc/labels.properties",
            "FILE:/etc/labels.properties",
            "~./labels.properties",
            "http://example.com/labels.properties",
            "classpath:labels.properties",
            "C:\\labels.properties",
            "/../outside.properties",
            "../outside.properties",
            "/WEB-INF/..\\..\\outside.properties",
            "<x>/WEB-INF/</x>file:///etc/labels.properties"})
    void labelLocationsOutsideTheDocrootAreDropped(String path) throws Exception {
        String filtered = filteredXml("<zk><system-config><label-location>" + path
                + "</label-location></system-config>" + libraryProperty("org.zkoss.util.label.web.location", path)
                + "</zk>");

        assertEquals(0, count(filtered, "//label-location"), filtered);
        assertEquals(0, count(filtered, "/zk/library-property"), filtered);
    }

    @Test
    void labelLocationInAListIsCheckedToo() throws Exception {
        String filtered = filteredXml("<zk><library-property><name>org.zkoss.util.label.web.location</name>"
                + "<list><value>/WEB-INF/a.properties</value><value>file:///etc/b.properties</value></list>"
                + "</library-property></zk>");

        assertEquals(0, count(filtered, "/zk/library-property"), filtered);
    }

    @Test
    void unparseableProjectFileYieldsNoSettingsAndAWarning() throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = filter("<zk><desktop-config><theme-uri>/a.css</theme-uri></zk>");

        assertEquals(List.of(), topLevelNames(filtered.xml()));
        assertTrue(filtered.warning().isPresent(), "an unparseable zk.xml must be reported");
        assertTrue(filtered.warning().get().contains("zk.xml"), filtered.warning().get());
    }

    /**
     * The filtered file is written as XML 1.0, and a character an XML 1.1 file may hold (such as
     * {@code &#1;}) would make ZK reject it; so an XML 1.1 file is ignored as a whole.
     */
    @Test
    void xml11ProjectFileIsIgnoredWithAWarning() throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = filter(
                "<?xml version=\"1.1\"?><zk><desktop-config><theme-uri>/a.css</theme-uri></desktop-config></zk>");

        assertEquals(List.of(), topLevelNames(filtered.xml()), filtered.xml());
        assertTrue(filtered.warning().isPresent(), "an ignored XML 1.1 file must be reported");
        assertTrue(filtered.warning().get().contains("1.1"), filtered.warning().get());
    }

    @Test
    void namespacedProjectFileIsRecognisedAndEmittedWithoutTheNamespace() throws Exception {
        String filtered = filteredXml("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<zk xmlns=\"http://www.zkoss.org/2005/zk/config\"\n"
                + "    xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                + "    xsi:schemaLocation=\"http://www.zkoss.org/2005/zk/config "
                + "http://www.zkoss.org/2005/zk/config/zk.xsd\">\n"
                + "  <desktop-config><theme-uri>/css/ns.css</theme-uri></desktop-config>\n"
                + "</zk>");

        assertEquals("/css/ns.css", text(filtered, "/zk/desktop-config/theme-uri"));
        assertFalse(filtered.contains("http://www.zkoss.org/2005/zk/config"), filtered);
    }

    /**
     * ZK's idom matches elements by their prefixed tag name, so the real app does not see
     * {@code <x:library-property>} as a library property; neither may the preview.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<x:library-property><name>org.zkoss.theme.preferred</name><value>sapphire</value></x:library-property>",
            "<x:desktop-config><theme-uri>/a.css</theme-uri></x:desktop-config>",
            "<desktop-config><x:theme-uri>/a.css</x:theme-uri></desktop-config>",
            "<library-property><x:name>org.zkoss.theme.preferred</x:name><value>sapphire</value></library-property>"})
    void prefixedElementsAreNotApplied(String element) throws Exception {
        String filtered = filteredXml("<zk xmlns:x=\"urn:example\">" + element + "</zk>");

        assertEquals(List.of(), topLevelNames(filtered), filtered);
    }

    /** ZK does not see the prefixed {@code <x:list>}, so this property has just a value and applies. */
    @Test
    void prefixedChildOfAKeptElementIsLeftOut() throws Exception {
        String filtered = filteredXml("<zk xmlns:x=\"urn:example\">"
                + "<library-property><name>org.zkoss.theme.preferred</name><value>sapphire</value>"
                + "<x:list><value>iceblue</value></x:list></library-property></zk>");

        assertEquals(List.of("name", "value"), childNames(filtered, "/zk/library-property"));
        assertEquals("sapphire", text(filtered, "/zk/library-property/value"));
    }

    @Test
    void externalEntitiesAreNeverResolved() throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = filter(
                "<?xml version=\"1.0\"?>\n<!DOCTYPE zk [<!ENTITY leak SYSTEM \"file:///etc/hosts\">]>\n"
                        + "<zk><desktop-config><theme-uri>&leak;</theme-uri></desktop-config></zk>");

        assertEquals(0, count(filtered.xml(), "/zk/desktop-config"), filtered.xml());
        assertTrue(filtered.warning().isPresent(), "a refused DOCTYPE must be reported");
    }

    /**
     * ZK aborts the rest of a zk.xml on the first element it rejects, so any kept element ZK would
     * reject would silently cost the project's later settings. Each shape here is one of
     * ConfigParser's / Devices' throw sites.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<library-property><value>x</value></library-property>",
            "<library-property><name>org.zkoss.theme.preferred</name></library-property>",
            "<library-property><name>org.zkoss.theme.preferred</name><value>a</value>"
                    + "<list><value>b</value></list></library-property>",
            "<library-property><name>org.zkoss.zul.Button.mold</name><list/></library-property>",
            "<device-config><embed>x</embed></device-config>",
            "<device-config><device-type> </device-type><embed>x</embed></device-config>",
            "<client-config><data-handler><script>var x;</script></data-handler></client-config>",
            "<client-config><data-handler><name>x</name></data-handler></client-config>",
            // ZK reads the first child of a name, and only that child's own text.
            "<device-config><device-type/><device-type>ajax</device-type><embed>x</embed></device-config>",
            "<library-property><name><b>org.zkoss.theme.preferred</b></name><value>x</value></library-property>",
            "<client-config><data-handler><name/><name>x</name><script>var x;</script></data-handler>"
                    + "</client-config>"})
    void elementsZkWouldRejectAreDroppedAndReported(String element) throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = filter("<zk>" + element + "</zk>");

        assertEquals(List.of(), topLevelNames(filtered.xml()), filtered.xml());
        assertTrue(filtered.warning().isPresent(), "a setting ZK would reject must be reported: " + element);
    }

    @Test
    void deviceConfigWithoutEmbedIsDroppedSilently() throws Exception {
        ProjectZkXmlOverlay.FilteredZkXml filtered = filter("<zk><device-config><device-type>ajax</device-type>"
                + "<timeout-uri>/t.zul</timeout-uri></device-config></zk>");

        assertEquals(List.of(), topLevelNames(filtered.xml()));
        assertTrue(filtered.warning().isEmpty(), () -> "unexpected warning: " + filtered.warning());
    }

    // ---- #116: a project's classpath metainfo/zk/zk.xml --------------------------------------

    private static final String CLASSPATH_SOURCE = "/project/target/classes/metainfo/zk/zk.xml";

    /** ZK's ClassLocator orders classpath files by these two, and rejects a file without a name. */
    @Test
    void classpathFileKeepsItsConfigNameAndDependsAndOnlyTheAllowedSettings() throws Exception {
        String filtered = filterClasspath("<zk><config-name>probe</config-name><depends>zul,zkex</depends>"
                + "<listener><listener-class>org.example.Listener</listener-class></listener>"
                + "<desktop-config><theme-uri>/css/a.css</theme-uri></desktop-config>"
                + libraryProperty("org.zkoss.zk.config.path", "/WEB-INF/elsewhere.xml")
                + "</zk>").xml().orElseThrow();

        assertEquals(List.of("config-name", "depends", "desktop-config"), topLevelNames(filtered), filtered);
        assertEquals("probe", text(filtered, "/zk/config-name"));
        assertEquals("zul,zkex", text(filtered, "/zk/depends"));
        assertEquals("/css/a.css", text(filtered, "/zk/desktop-config/theme-uri"));
    }

    /** #118: a {@code config.xml} gets the same filter; ZK ignores its root's name. */
    @Test
    void classpathConfigXmlGetsTheSameFilter() throws Exception {
        String filtered = ProjectZkXmlOverlay.filterClasspathFile("/project/target/classes/metainfo/zk/config.xml",
                ("<config><config-name>probe</config-name>"
                        + "<listener><listener-class>org.example.Listener</listener-class></listener>"
                        + "<version><version-class>org.example.Version</version-class></version>"
                        + "<device-config><device-type>ajax</device-type><embed>e</embed></device-config>"
                        + "</config>").getBytes(StandardCharsets.UTF_8)).xml().orElseThrow();

        assertEquals(List.of("config-name", "device-config"), topLevelNames(filtered), filtered);
    }

    @Test
    void webInfFileStillDropsConfigNameAndDepends() throws Exception {
        String filtered = filteredXml("<zk><config-name>probe</config-name><depends>zul</depends></zk>");

        assertEquals(List.of(), topLevelNames(filtered), filtered);
    }

    /**
     * ZK's {@code XMLResource} throws on a classpath file without a non-empty {@code <config-name>},
     * and that aborts the whole enumeration, ZK's own files included; so the file is dropped.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<zk><desktop-config><theme-uri>/a.css</theme-uri></desktop-config></zk>",
            "<zk><config-name> </config-name></zk>",
            "<zk><config-name><b>probe</b></config-name></zk>",
            "<zk xmlns:x=\"urn:example\"><x:config-name>probe</x:config-name></zk>"})
    void classpathFileWithoutAConfigNameIsDroppedWithAWarning(String project) {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filterClasspath(project);

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheClasspathFile(filtered, "config-name");
    }

    @Test
    void unparseableClasspathFileIsDroppedWithAWarning() {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered =
                filterClasspath("<zk><config-name>probe</config-name><desktop-config></zk>");

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheClasspathFile(filtered, "could not be read");
    }

    @Test
    void xml11ClasspathFileIsDroppedWithAWarning() {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered =
                filterClasspath("<?xml version=\"1.1\"?><zk><config-name>probe</config-name></zk>");

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheClasspathFile(filtered, "1.1");
    }

    @Test
    void settingZkWouldRejectInAClasspathFileIsReportedUnderThatFile() throws Exception {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filterClasspath("<zk><config-name>probe</config-name>"
                + "<device-config><embed>no device type</embed></device-config></zk>");

        assertEquals(List.of("config-name"), topLevelNames(filtered.xml().orElseThrow()));
        assertWarningNamesTheClasspathFile(filtered, "device-config");
    }

    /**
     * The filter runs with the project's class loader as the thread context loader, and JAXP looks
     * up its factories there. A project jar naming its own parser (xerces, saxon) must not get it
     * used, or project code would run while the untrusted file is read.
     */
    @Test
    void parserProvidersFromTheContextLoaderAreNotUsed(@TempDir Path temp) throws Exception {
        Path services = Files.createDirectories(temp.resolve("META-INF/services"));
        Files.writeString(services.resolve(DocumentBuilderFactory.class.getName()), "com.example.ProjectParser");
        Files.writeString(services.resolve(TransformerFactory.class.getName()), "com.example.ProjectTransformer");
        String project = "<zk><config-name>repro</config-name>"
                + "<device-config><device-type>ajax</device-type><embed>x</embed></device-config></zk>";

        String webInf;
        String classpath;
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (URLClassLoader projectLoader = new URLClassLoader(new URL[] {temp.toUri().toURL()}, null)) {
            thread.setContextClassLoader(projectLoader);
            webInf = filteredXml(project);
            classpath = filterClasspath(project).xml().orElseThrow();
        } finally {
            thread.setContextClassLoader(previous);
        }

        assertEquals("x", text(webInf, "/zk/device-config/embed"));
        assertEquals("x", text(classpath, "/zk/device-config/embed"));
    }

    private static void assertWarningNamesTheClasspathFile(ProjectZkXmlOverlay.FilteredClasspathFile filtered,
            String problem) {
        String warning = filtered.warning().orElseThrow(() -> new AssertionError("expected a warning"));
        assertTrue(warning.contains(CLASSPATH_SOURCE), warning);
        assertTrue(warning.contains(problem), warning);
        assertFalse(warning.contains("WEB-INF"), warning);
    }

    private static ProjectZkXmlOverlay.FilteredClasspathFile filterClasspath(String project) {
        return ProjectZkXmlOverlay.filterClasspathFile(CLASSPATH_SOURCE, project.getBytes(StandardCharsets.UTF_8));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static ProjectZkXmlOverlay.FilteredZkXml filter(String project) {
        return ProjectZkXmlOverlay.filter(Optional.of(project.getBytes(StandardCharsets.UTF_8)));
    }

    private static String filteredXml(String project) {
        return filter(project).xml();
    }

    private static String libraryProperty(String name, String value) {
        return "<library-property><name>" + name + "</name><value>" + value + "</value></library-property>";
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static NodeList select(String xml, String xpath) throws Exception {
        return (NodeList) XPathFactory.newInstance().newXPath()
                .evaluate(xpath, parse(xml), XPathConstants.NODESET);
    }

    private static int count(String xml, String xpath) throws Exception {
        return select(xml, xpath).getLength();
    }

    private static String text(String xml, String xpath) throws Exception {
        NodeList nodes = select(xml, xpath);
        assertEquals(1, nodes.getLength(), () -> "expected exactly one " + xpath + " in:\n" + xml);
        return nodes.item(0).getTextContent().trim();
    }

    private static List<String> childNames(String xml, String xpath) throws Exception {
        NodeList nodes = select(xml, xpath);
        assertEquals(1, nodes.getLength(), () -> "expected exactly one " + xpath + " in:\n" + xml);
        return elementNames(nodes.item(0));
    }

    private static List<String> topLevelNames(String xml) throws Exception {
        return elementNames(parse(xml).getDocumentElement());
    }

    private static List<String> elementNames(Node parent) {
        List<String> names = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                names.add(n.getNodeName());
            }
        }
        return names;
    }
}

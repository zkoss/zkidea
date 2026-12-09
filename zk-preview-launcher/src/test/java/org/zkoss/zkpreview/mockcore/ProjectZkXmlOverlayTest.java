package org.zkoss.zkpreview.mockcore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * T8 (#81): the pure merge of the bundled {@code /preview/zk.xml} with the project's
 * {@code WEB-INF/zk.xml}. Only allow-listed settings survive, and the bundled isolation block
 * stays last so it wins every setter it shares with the project.
 */
class ProjectZkXmlOverlayTest {

    private static final String BUNDLED = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!-- bundled -->\n"
            + "<zk>\n"
            + "    <system-config>\n"
            + "        <disable-event-thread>true</disable-event-thread>\n"
            + "        <ui-factory-class>org.zkoss.zkpreview.hooks.PreviewUiFactory</ui-factory-class>\n"
            + "    </system-config>\n"
            + "    <listener>\n"
            + "        <listener-class>org.zkoss.zkpreview.hooks.PlaceholderInjector</listener-class>\n"
            + "    </listener>\n"
            + "</zk>\n";

    private static final String BUNDLED_UI_FACTORY = "org.zkoss.zkpreview.hooks.PreviewUiFactory";

    @Test
    void noProjectFileYieldsTheBundledSettingsAloneAndNoWarning() throws Exception {
        ProjectZkXmlOverlay.MergedZkXml merged = ProjectZkXmlOverlay.merge(BUNDLED, Optional.empty());

        assertEquals(List.of("system-config", "listener"), topLevelNames(merged.xml()));
        assertEquals(BUNDLED_UI_FACTORY, text(merged.xml(), "/zk/system-config/ui-factory-class"));
        assertTrue(merged.warning().isEmpty(), () -> "unexpected warning: " + merged.warning());
    }

    @Test
    void allowListedElementsAreKept() throws Exception {
        String merged = mergeXml("<zk>"
                + "<desktop-config><theme-uri>/css/a.css</theme-uri>"
                + "<disable-theme-uri>~./zul/css/zk.wcs</disable-theme-uri></desktop-config>"
                + "<device-config><device-type>ajax</device-type>"
                + "<embed><![CDATA[<script>var EMBEDKEPT=1;</script>]]></embed></device-config>"
                + "<client-config><data-handler><name>probe</name><script>var DATAHANDLERKEPT;</script>"
                + "</data-handler></client-config>"
                + "<system-config><label-location>/WEB-INF/labels.properties</label-location></system-config>"
                + "</zk>");

        assertEquals("/css/a.css", text(merged, "/zk/desktop-config/theme-uri"));
        assertEquals("~./zul/css/zk.wcs", text(merged, "/zk/desktop-config/disable-theme-uri"));
        assertEquals("ajax", text(merged, "/zk/device-config/device-type"));
        assertEquals("<script>var EMBEDKEPT=1;</script>", text(merged, "/zk/device-config/embed"));
        assertEquals("probe", text(merged, "/zk/client-config/data-handler/name"));
        assertEquals("var DATAHANDLERKEPT;", text(merged, "/zk/client-config/data-handler/script"));
        assertEquals("/WEB-INF/labels.properties",
                text(merged, "/zk/system-config[label-location]/label-location"));
    }

    @Test
    void childrenOutsideTheAllowListAreDroppedFromAllowedParents() throws Exception {
        String merged = mergeXml("<zk>"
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

        assertEquals(List.of("theme-uri"), childNames(merged, "/zk/desktop-config"));
        assertEquals(List.of("device-type", "embed"), childNames(merged, "/zk/device-config"));
        assertEquals(0, count(merged, "/zk/client-config"),
                "a client-config left with nothing allowed must not be emitted");
        assertEquals(1, count(merged, "/zk/system-config"),
                "only the bundled system-config may remain: " + merged);
        assertEquals(BUNDLED_UI_FACTORY, text(merged, "/zk/system-config/ui-factory-class"));
        assertEquals("true", text(merged, "/zk/system-config/disable-event-thread"));
    }

    @Test
    void topLevelElementsOutsideTheAllowListAreDropped() throws Exception {
        String merged = mergeXml("<zk>"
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

        assertEquals(List.of("system-config", "listener"), topLevelNames(merged));
        assertEquals("org.zkoss.zkpreview.hooks.PlaceholderInjector", text(merged, "/zk/listener/listener-class"));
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
        String merged = mergeXml("<zk>" + libraryProperty(key, "/WEB-INF/v.properties") + "</zk>");

        assertEquals(key, text(merged, "/zk/library-property/name"), merged);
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
        String merged = mergeXml("<zk>" + libraryProperty(key, "x") + "</zk>");

        assertEquals(0, count(merged, "/zk/library-property"), merged);
    }

    @Test
    void listAndAppendableLibraryPropertyFormsArePreserved() throws Exception {
        String merged = mergeXml("<zk><library-property><name>org.zkoss.zul.Button.mold</name>"
                + "<list><value>a</value><value>b</value></list><appendable>true</appendable>"
                + "</library-property></zk>");

        assertEquals(List.of("name", "list", "appendable"), childNames(merged, "/zk/library-property"));
        assertEquals(2, count(merged, "/zk/library-property/list/value"));
        assertEquals("true", text(merged, "/zk/library-property/appendable"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/WEB-INF/labels.properties", "WEB-INF/labels.properties", "/i18n/app.properties"})
    void docrootLabelLocationsAreKept(String path) throws Exception {
        String merged = mergeXml("<zk><system-config><label-location>" + path
                + "</label-location></system-config>" + libraryProperty("org.zkoss.util.label.web.location", path)
                + "</zk>");

        assertEquals(path, text(merged, "/zk/system-config[label-location]/label-location"));
        assertEquals(path, text(merged, "/zk/library-property/value"));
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
        String merged = mergeXml("<zk><system-config><label-location>" + path
                + "</label-location></system-config>" + libraryProperty("org.zkoss.util.label.web.location", path)
                + "</zk>");

        assertEquals(0, count(merged, "//label-location"), merged);
        assertEquals(0, count(merged, "/zk/library-property"), merged);
    }

    @Test
    void labelLocationInAListIsCheckedToo() throws Exception {
        String merged = mergeXml("<zk><library-property><name>org.zkoss.util.label.web.location</name>"
                + "<list><value>/WEB-INF/a.properties</value><value>file:///etc/b.properties</value></list>"
                + "</library-property></zk>");

        assertEquals(0, count(merged, "/zk/library-property"), merged);
    }

    @Test
    void bundledIsolationBlockComesLast() throws Exception {
        String merged = mergeXml("<zk><desktop-config><theme-uri>/a.css</theme-uri></desktop-config>"
                + libraryProperty("org.zkoss.theme.preferred", "sapphire")
                + "<system-config><label-location>/WEB-INF/l.properties</label-location></system-config></zk>");

        List<String> names = topLevelNames(merged);
        assertEquals(List.of("system-config", "listener"), names.subList(names.size() - 2, names.size()), merged);
        assertEquals(BUNDLED_UI_FACTORY, text(merged, "/zk/system-config[last()]/ui-factory-class"));
    }

    @Test
    void unparseableProjectFileFallsBackToTheBundledSettingsWithAWarning() throws Exception {
        ProjectZkXmlOverlay.MergedZkXml merged = ProjectZkXmlOverlay.merge(BUNDLED,
                Optional.of("<zk><desktop-config><theme-uri>/a.css</theme-uri></zk>"));

        assertEquals(List.of("system-config", "listener"), topLevelNames(merged.xml()));
        assertTrue(merged.warning().isPresent(), "an unparseable zk.xml must be reported");
        assertTrue(merged.warning().get().contains("zk.xml"), merged.warning().get());
    }

    @Test
    void namespacedProjectFileIsRecognisedAndEmittedWithoutTheNamespace() throws Exception {
        String merged = mergeXml("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<zk xmlns=\"http://www.zkoss.org/2005/zk/config\"\n"
                + "    xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
                + "    xsi:schemaLocation=\"http://www.zkoss.org/2005/zk/config "
                + "http://www.zkoss.org/2005/zk/config/zk.xsd\">\n"
                + "  <desktop-config><theme-uri>/css/ns.css</theme-uri></desktop-config>\n"
                + "</zk>");

        assertEquals("/css/ns.css", text(merged, "/zk/desktop-config/theme-uri"));
        assertFalse(merged.contains("http://www.zkoss.org/2005/zk/config"), merged);
    }

    @Test
    void externalEntitiesAreNeverResolved() throws Exception {
        ProjectZkXmlOverlay.MergedZkXml merged = ProjectZkXmlOverlay.merge(BUNDLED, Optional.of(
                "<?xml version=\"1.0\"?>\n<!DOCTYPE zk [<!ENTITY leak SYSTEM \"file:///etc/hosts\">]>\n"
                        + "<zk><desktop-config><theme-uri>&leak;</theme-uri></desktop-config></zk>"));

        assertEquals(0, count(merged.xml(), "/zk/desktop-config"), merged.xml());
        assertTrue(merged.warning().isPresent(), "a refused DOCTYPE must be reported");
    }

    /**
     * ZK aborts the rest of a zk.xml on the first element it rejects, and the bundled isolation block
     * sits after the project's settings, so any kept element ZK would reject would switch isolation
     * off. Each shape here is one of ConfigParser's / Devices' throw sites.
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
        ProjectZkXmlOverlay.MergedZkXml merged = ProjectZkXmlOverlay.merge(BUNDLED,
                Optional.of("<zk>" + element + "</zk>"));

        assertEquals(List.of("system-config", "listener"), topLevelNames(merged.xml()), merged.xml());
        assertTrue(merged.warning().isPresent(), "a setting ZK would reject must be reported: " + element);
    }

    @Test
    void deviceConfigWithoutEmbedIsDroppedSilently() throws Exception {
        ProjectZkXmlOverlay.MergedZkXml merged = ProjectZkXmlOverlay.merge(BUNDLED,
                Optional.of("<zk><device-config><device-type>ajax</device-type>"
                        + "<timeout-uri>/t.zul</timeout-uri></device-config></zk>"));

        assertEquals(List.of("system-config", "listener"), topLevelNames(merged.xml()));
        assertTrue(merged.warning().isEmpty(), () -> "unexpected warning: " + merged.warning());
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static String mergeXml(String project) {
        return ProjectZkXmlOverlay.merge(BUNDLED, Optional.of(project)).xml();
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

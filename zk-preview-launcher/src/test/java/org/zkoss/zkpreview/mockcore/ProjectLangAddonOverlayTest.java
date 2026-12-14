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

import static org.junit.jupiter.api.Assertions.*;

/**
 * #118: the pure filter over a project's classpath {@code metainfo/zk/lang-addon.xml}. Component
 * definitions and client resources survive whole, and look-only library properties as in
 * {@code zk.xml}; everything else that names a class or changes the JVM is dropped.
 * {@code ProjectZkXmlTest} T13 covers the same through a real render.
 */
class ProjectLangAddonOverlayTest {

    private static final String SOURCE = "/project/target/classes/metainfo/zk/lang-addon.xml";

    private static final String IDENTITY = "<addon-name>probe</addon-name><depends>zkmax</depends>"
            + "<language-name>xul/html</language-name>";

    @Test
    void identityComponentsAndClientResourcesAreKept() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + "<component><component-name>probebox</component-name><extends>div</extends>"
                + "<component-class>com.example.ProbeBox</component-class>"
                + "<widget-class>com.example.ProbeBox</widget-class>"
                + "<component-apply>com.example.ProbeComposer</component-apply>"
                + "<mold><mold-name>fancy</mold-name><mold-uri>mold/fancy.js</mold-uri></mold>"
                + "<property><property-name>sclass</property-name><property-value>PROBE</property-value></property>"
                + "<annotation><annotation-name>default-bind</annotation-name>"
                + "<property-name>value</property-name><attribute><attribute-name>save-when</attribute-name>"
                + "<attribute-value>self.onChange</attribute-value></attribute></annotation>"
                + "</component>"
                + "<javascript package=\"com.example\"/>"
                + "<javascript-module name=\"com.example\" version=\"1.0\"/>"
                + "<stylesheet href=\"~./css/probe.css\" type=\"text/css\"/>"
                + "</language-addon>");

        assertEquals(List.of("addon-name", "depends", "language-name", "component", "javascript",
                "javascript-module", "stylesheet"), topLevelNames(filtered), filtered);
        assertEquals("probe", text(filtered, "/language-addon/addon-name"));
        assertEquals("zkmax", text(filtered, "/language-addon/depends"));
        assertEquals("com.example.ProbeComposer", text(filtered, "/language-addon/component/component-apply"));
        assertEquals("mold/fancy.js", text(filtered, "/language-addon/component/mold/mold-uri"));
        assertEquals("PROBE", text(filtered, "/language-addon/component/property/property-value"));
        assertEquals("self.onChange",
                text(filtered, "/language-addon/component/annotation/attribute/attribute-value"));
        assertEquals("com.example", text(filtered, "/language-addon/javascript/@package"));
        assertEquals("1.0", text(filtered, "/language-addon/javascript-module/@version"));
        assertEquals("~./css/probe.css", text(filtered, "/language-addon/stylesheet/@href"));
    }

    /** Each one names a class ZK loads or instantiates, or changes the whole JVM. */
    @Test
    void classNamingAndJvmWideElementsAreDropped() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + "<message-loader-class>com.example.Loader</message-loader-class>"
                + "<version><version-class>com.example.Version</version-class><version-uid>1</version-uid></version>"
                + "<library-property><name>org.zkoss.zk.config.path</name><value>/x.xml</value></library-property>"
                + "<system-property><name>org.zkoss.zk.config.path</name><value>/x.xml</value></system-property>"
                + "<macro-template><macro-class>com.example.Macro</macro-class></macro-template>"
                + "<native-template><native-class>com.example.Native</native-class></native-template>"
                + "<shadow-template><shadow-class>com.example.Shadow</shadow-class></shadow-template>"
                + "<label-template><component-name>label</component-name>"
                + "<component-attribute>value</component-attribute></label-template>"
                + "<dynamic-tag><component-name>x</component-name></dynamic-tag>"
                + "<renderer-class>com.example.Renderer</renderer-class>"
                + "<strict>true</strict>"
                + "</language-addon>");

        assertEquals(List.of("addon-name", "depends", "language-name"), topLevelNames(filtered), filtered);
        assertFalse(filtered.contains("com.example"), filtered);
    }

    /** The rule {@code zk.xml} uses ({@code ProjectZkXmlOverlayTest}): look-only keys only. */
    @Test
    void lookOnlyLibraryPropertiesAreKept() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + library("org.zkoss.theme.preferred", "iceblue")
                + library("org.zkoss.zul.Groupbox.mold", "3d")
                + library("org.zkoss.ui.script.ScriptErrorListener.class", "com.example.Listener")
                + library("org.zkoss.util.label.web.location", "file:/etc/labels.properties")
                + "</language-addon>");

        assertEquals(List.of("org.zkoss.theme.preferred", "org.zkoss.zul.Groupbox.mold"),
                texts(filtered, "/language-addon/library-property/name"), filtered);
        assertFalse(filtered.contains("com.example"), filtered);
        assertFalse(filtered.contains("/etc/"), filtered);
    }

    /** ZK reads only the property's name and value, so a nested element must not reach it. */
    @Test
    void keptLibraryPropertyLosesNestedElements() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + "<library-property><name>org.zkoss.theme.preferred</name>"
                + "<value>iceblue<x>com.example.Hidden</x></value></library-property></language-addon>");

        assertEquals("iceblue", text(filtered, "/language-addon/library-property/value"));
        assertFalse(filtered.contains("com.example"), filtered);
    }

    /**
     * ZK's {@code ConfigParser.parseLibProperty} throws on such a property, and ZK then drops the
     * rest of the add-on, its components included.
     */
    @Test
    void malformedLibraryPropertyIsDroppedWithAWarning() throws Exception {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter("<language-addon>" + IDENTITY
                + "<library-property><name>org.zkoss.theme.preferred</name></library-property>"
                + "<component><component-name>probebox</component-name><extends>div</extends></component>"
                + "</language-addon>");

        String xml = filtered.xml().orElseThrow(() -> new AssertionError("the rest of the file must be kept"));
        assertEquals(List.of("addon-name", "depends", "language-name", "component"), topLevelNames(xml), xml);
        assertWarningNamesTheFile(filtered, "library-property");
    }

    /**
     * ZK runs it when a page creates its zscript interpreter, so only on a page whose own zscript
     * runs ({@code ProjectZkXmlTest} T13); its attributes ({@code each-time}) are kept.
     */
    @Test
    void zscriptIsKept() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + "<zscript language=\"Java\" each-time=\"true\">com.example.Boot.run();</zscript>"
                + "</language-addon>");

        assertEquals("com.example.Boot.run();", text(filtered, "/language-addon/zscript"));
        assertEquals("true", text(filtered, "/language-addon/zscript/@each-time"));
    }

    /**
     * ZK's {@code DefinitionLoaders.parseLang} throws on an empty {@code language} attribute, and it
     * parses zscript before components, so the add-on's components would be lost. The rest of the
     * file is kept.
     */
    @Test
    void zscriptWithAnEmptyLanguageIsDroppedWithAWarning() throws Exception {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter("<language-addon>" + IDENTITY
                + "<zscript language=\"\">com.example.Boot.run();</zscript>"
                + "<component><component-name>probebox</component-name><extends>div</extends></component>"
                + "</language-addon>");

        String xml = filtered.xml().orElseThrow(() -> new AssertionError("the rest of the file must be kept"));
        assertEquals(List.of("addon-name", "depends", "language-name", "component"), topLevelNames(xml), xml);
        assertWarningNamesTheFile(filtered, "zscript");
    }

    /**
     * ZK throws only on an empty {@code language}: without one it uses Java, and a blank one passes
     * its parser, so the preview keeps both as a real ZK app would.
     */
    @ParameterizedTest
    @ValueSource(strings = {"<zscript>run();</zscript>", "<zscript language=\" \">run();</zscript>"})
    void zscriptWithoutAnEmptyLanguageIsKept(String zscript) throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY + zscript + "</language-addon>");

        assertEquals("run();", text(filtered, "/language-addon/zscript"));
    }

    /** ZK only looks the named language definition up; it names no class. */
    @Test
    void componentExtendsLanguageIsKept() throws Exception {
        String filtered = filteredXml("<language-addon>" + IDENTITY
                + "<component-extends-language>xul/html</component-extends-language></language-addon>");

        assertEquals("xul/html", text(filtered, "/language-addon/component-extends-language"));
    }

    /**
     * ZK's {@code ClassLocator} reads every component's name while it orders the add-ons, outside any
     * try, so one nameless component in an add-on without {@code <depends>} aborts every classpath
     * add-on, ZK's own included. The rest of the file is kept.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<component><extends>div</extends></component>",
            "<component><component-name> </component-name><extends>div</extends></component>",
            "<component xmlns:x=\"urn:example\"><x:component-name>hidden</x:component-name></component>"})
    void componentWithoutANameIsDroppedWithAWarning(String nameless) throws Exception {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter("<language-addon>" + IDENTITY + nameless
                + "<component><component-name>probebox</component-name><extends>div</extends></component>"
                + "</language-addon>");

        String xml = filtered.xml().orElseThrow(() -> new AssertionError("the rest of the file must be kept"));
        assertEquals("probebox", text(xml, "/language-addon/component/component-name"));
        assertWarningNamesTheFile(filtered, "component-name");
    }

    /** ZK reads a {@code <?taglib?>} from the add-on's document; a fresh document carries none. */
    @Test
    void processingInstructionsAreDropped() throws Exception {
        String filtered = filteredXml("<?taglib uri=\"/WEB-INF/probe.tld\" prefix=\"p\"?>"
                + "<language-addon>" + IDENTITY + "</language-addon>");

        assertFalse(filtered.contains("taglib"), filtered);
    }

    /** Real add-ons declare the lang-addon namespace; ZK reads only unprefixed elements. */
    @Test
    void namespacedRootIsReadAndPrefixedElementsAreDropped() throws Exception {
        String filtered = filteredXml("<language-addon xmlns=\"http://www.zkoss.org/2005/zk/lang-addon\""
                + " xmlns:x=\"urn:example\">" + IDENTITY
                + "<component><component-name>probebox</component-name><extends>div</extends>"
                + "<x:property><property-name>sclass</property-name></x:property></component>"
                + "<x:component><component-name>hidden</component-name></x:component>"
                + "</language-addon>");

        assertEquals(List.of("addon-name", "depends", "language-name", "component"), topLevelNames(filtered),
                filtered);
        assertEquals(List.of("component-name", "extends"), childNames(filtered, "/language-addon/component"));
        assertFalse(filtered.contains("urn:example"), filtered);
    }

    /** ZK's {@code ClassLocator} throws on such a file, which aborts every classpath add-on. */
    @ParameterizedTest
    @ValueSource(strings = {
            "<language-addon><language-name>xul/html</language-name></language-addon>",
            "<language-addon><addon-name> </addon-name></language-addon>",
            "<language-addon xmlns:x=\"urn:example\"><x:addon-name>probe</x:addon-name></language-addon>"})
    void fileWithoutAnAddonNameIsDroppedWithAWarning(String project) {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter(project);

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheFile(filtered, "addon-name");
    }

    @Test
    void unparseableFileIsDroppedWithAWarning() {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered =
                filter("<language-addon><addon-name>probe</addon-name><component></language-addon>");

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheFile(filtered, "could not be read");
    }

    @Test
    void fileWithADoctypeIsDroppedWithAWarning() {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter("<!DOCTYPE language-addon ["
                + "<!ENTITY name SYSTEM \"file:///etc/hosts\">]>"
                + "<language-addon><addon-name>&name;</addon-name></language-addon>");

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheFile(filtered, "could not be read");
    }

    @Test
    void xml11FileIsDroppedWithAWarning() {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered =
                filter("<?xml version=\"1.1\"?><language-addon><addon-name>probe</addon-name></language-addon>");

        assertTrue(filtered.xml().isEmpty(), () -> "expected the file to be dropped: " + filtered.xml());
        assertWarningNamesTheFile(filtered, "1.1");
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static void assertWarningNamesTheFile(ProjectZkXmlOverlay.FilteredClasspathFile filtered,
            String problem) {
        String warning = filtered.warning().orElseThrow(() -> new AssertionError("expected a warning"));
        assertTrue(warning.contains(SOURCE), warning);
        assertTrue(warning.contains(problem), warning);
    }

    private static ProjectZkXmlOverlay.FilteredClasspathFile filter(String project) {
        return ProjectLangAddonOverlay.filter(SOURCE, project.getBytes(StandardCharsets.UTF_8));
    }

    private static String filteredXml(String project) {
        ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter(project);
        assertTrue(filtered.warning().isEmpty(), () -> "unexpected warning: " + filtered.warning());
        return filtered.xml().orElseThrow();
    }

    private static NodeList select(String xml, String xpath) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return (NodeList) XPathFactory.newInstance().newXPath().evaluate(xpath, doc, XPathConstants.NODESET);
    }

    private static String text(String xml, String xpath) throws Exception {
        NodeList nodes = select(xml, xpath);
        assertEquals(1, nodes.getLength(), () -> "expected exactly one " + xpath + " in:\n" + xml);
        return nodes.item(0).getTextContent().trim();
    }

    private static List<String> texts(String xml, String xpath) throws Exception {
        NodeList nodes = select(xml, xpath);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            texts.add(nodes.item(i).getTextContent().trim());
        }
        return texts;
    }

    private static String library(String name, String value) {
        return "<library-property><name>" + name + "</name><value>" + value + "</value></library-property>";
    }

    private static List<String> topLevelNames(String xml) throws Exception {
        return childNames(xml, "/language-addon");
    }

    private static List<String> childNames(String xml, String xpath) throws Exception {
        NodeList nodes = select(xml, xpath);
        assertEquals(1, nodes.getLength(), () -> "expected exactly one " + xpath + " in:\n" + xml);
        List<String> names = new ArrayList<>();
        for (Node n = nodes.item(0).getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                names.add(n.getNodeName());
            }
        }
        return names;
    }
}

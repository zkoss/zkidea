package org.zkoss.zkpreview.mockcore;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #143: the classes the filter names for a project's {@code lang.xml}. A project copy of one of ZK's
 * own languages replaces it (ZK keeps the later loaded language of a name, and the plugin puts
 * project directories last), so a class ZK's own {@code lang.xml} files name is kept; any other
 * class is replaced by the zul one or dropped. {@code ProjectZkXmlTest} T14 covers the same
 * through a real render.
 */
class ProjectLangXmlOverlayTest {

    private static final String SOURCE = "/project/target/classes/metainfo/zk/lang.xml";

    private static final String IDENTITY = "<language-name>probe/html</language-name>"
            + "<device-type>ajax</device-type><namespace>http://example.com/probe</namespace>"
            + "<extension>probe</extension>";

    @ParameterizedTest
    @CsvSource({
            "org.zkoss.zul.impl.PageRenderer",
            "org.zkoss.zhtml.impl.PageRenderer",
            "org.zkoss.zml.impl.PageRenderer"})
    void rendererClassZkNamesIsKept(String renderer) throws Exception {
        String xml = filteredXml(IDENTITY + "<renderer-class>" + renderer + "</renderer-class>");

        assertEquals(List.of(renderer), texts(xml, "/language/renderer-class"));
    }

    @Test
    void rendererClassZkDoesNotNameIsReplacedByTheZulOne() throws Exception {
        String xml = filteredXml(IDENTITY + "<renderer-class>com.example.Renderer</renderer-class>");

        assertEquals(List.of("org.zkoss.zul.impl.PageRenderer"), texts(xml, "/language/renderer-class"));
    }

    @Test
    void zulMessageLoaderIsKeptAndAnotherIsDropped() throws Exception {
        String xml = filteredXml(IDENTITY + "<renderer-class>org.zkoss.zul.impl.PageRenderer</renderer-class>"
                + "<message-loader-class>org.zkoss.zul.impl.ZulMessageLoader</message-loader-class>"
                + "<message-loader-class>com.example.Loader</message-loader-class>");

        assertEquals(List.of("org.zkoss.zul.impl.ZulMessageLoader"), texts(xml, "/language/message-loader-class"));
    }

    @ParameterizedTest
    @CsvSource({
            "macro-template,macro-class,org.zkoss.zk.ui.HtmlMacroComponent",
            "macro-template,macro-class,org.zkoss.zml.XmlMacroComponent",
            "native-template,native-class,org.zkoss.zk.ui.HtmlNativeComponent",
            "native-template,native-class,org.zkoss.zml.XmlNativeComponent",
            "shadow-template,shadow-class,org.zkoss.zk.ui.HtmlShadowElement"})
    void templateClassZkNamesIsKept(String element, String classElement, String stockClass) throws Exception {
        String xml = filteredXml(IDENTITY + "<renderer-class>org.zkoss.zul.impl.PageRenderer</renderer-class>"
                + "<" + element + "><" + classElement + ">" + stockClass + "</" + classElement + "></" + element + ">");

        assertEquals(List.of(stockClass), texts(xml, "/language/" + element + "/" + classElement));
    }

    @ParameterizedTest
    @CsvSource({
            "macro-template,macro-class,org.zkoss.zk.ui.HtmlMacroComponent",
            "native-template,native-class,org.zkoss.zk.ui.HtmlNativeComponent",
            "shadow-template,shadow-class,org.zkoss.zk.ui.HtmlShadowElement"})
    void templateClassZkDoesNotNameIsReplacedByTheHtmlOne(String element, String classElement, String stockClass)
            throws Exception {
        String xml = filteredXml(IDENTITY + "<renderer-class>org.zkoss.zul.impl.PageRenderer</renderer-class>"
                + "<" + element + "><" + classElement + ">com.example.Mine</" + classElement + "></" + element + ">");

        assertEquals(List.of(stockClass), texts(xml, "/language/" + element + "/" + classElement));
    }

    private static String filteredXml(String languageBody) {
        String project = "<language>" + languageBody + "</language>";
        ProjectZkXmlOverlay.FilteredClasspathFile filtered =
                ProjectLangXmlOverlay.filter(SOURCE, project.getBytes(StandardCharsets.UTF_8));
        assertTrue(filtered.warning().isEmpty(), () -> "unexpected warning: " + filtered.warning());
        return filtered.xml().orElseThrow();
    }

    private static List<String> texts(String xml, String xpath) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        NodeList nodes = (NodeList) XPathFactory.newInstance().newXPath().evaluate(xpath, doc, XPathConstants.NODESET);
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            texts.add(nodes.item(i).getTextContent().trim());
        }
        return texts;
    }
}

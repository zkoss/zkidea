package org.zkoss.zkidea.lang;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Issue #92: without network access the plugin falls back to its bundled {@code zul.xsd}
 * and {@code zk.xsd}, so those copies alone must know the ZK 11 components, attributes and
 * {@code zk.xml} CSP settings. Runs the real completion and highlighting pipelines.
 */
public class Zk11SchemaCompletionTest extends BasePlatformTestCase {

    public void testElementCompletion_offersZk11Components() {
        List<String> names = completionsIn("test.zul", "<zk>\n  <<caret>\n</zk>\n");

        assertContainsElements(names,
                "avatar", "avatargroup", "badge", "chip", "breadcrumb",
                "confirmpopup", "carousel", "codeeditor", "daterangebox");
    }

    public void testCodeeditorLanguageCompletion_offersLanguages() {
        List<String> values = completionsIn("test.zul",
                "<zk>\n  <codeeditor language=\"<caret>\"/>\n</zk>\n");

        assertContainsElements(values, "java", "sql", "javascript");
    }

    public void testDivAttributeCompletion_offersZk11Attributes() {
        List<String> names = completionsIn("test.zul", "<zk>\n  <div <caret>/>\n</zk>\n");

        assertContainsElements(names, "stubonlyDescendants", "skeleton");
    }

    // Passes on the ZK 10 schema too: zkAttrGroup's lax xs:anyAttribute admits any attribute,
    // so this only guards that the ZK 11 types accept these values.
    public void testZk11Attributes_areNotReportedAsErrors() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <div stubonlyDescendants=\"label\" skeleton=\"rect\"/>\n</zk>\n");

        assertEquals(List.of(), errorDescriptions());
    }

    public void testSystemConfigCompletion_offersCspElements() {
        List<String> names = completionsIn("zk.xml",
                "<zk>\n  <system-config>\n    <<caret>\n  </system-config>\n</zk>\n");

        assertContainsElements(names,
                "csp-enabled", "csp-policy", "csp-report-only", "csp-report-uri",
                "csp-strict-dynamic-enabled", "csp-header-generator-class");
    }

    public void testCspElement_isNotReportedAsError() {
        myFixture.configureByText("zk.xml",
                "<zk>\n  <system-config>\n" +
                "    <csp-enabled>true</csp-enabled>\n" +
                "  </system-config>\n</zk>\n");

        assertEquals(List.of(), errorDescriptions());
    }

    private List<String> completionsIn(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull("expected a completion popup, not one auto-inserted item", elements);
        return Arrays.stream(elements)
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
    }

    private List<String> errorDescriptions() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
                .map(HighlightInfo::getDescription)
                .collect(Collectors.toList());
    }
}

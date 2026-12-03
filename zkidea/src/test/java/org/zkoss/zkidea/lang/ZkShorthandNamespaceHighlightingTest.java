package org.zkoss.zkidea.lang;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Issue #79: the namespaces ZK itself accepts in a ZUL page must not be reported as
 * "URI is not registered". Runs the real highlighting pipeline, so it checks what the
 * user sees rather than only what {@link ZulSchemaProvider} registers.
 */
public class ZkShorthandNamespaceHighlightingTest extends BasePlatformTestCase {

    public void testShorthandNamespaces_areNotReportedAsUnregistered() {
        assertNoUnregisteredUri(
                "<zk xmlns=\"http://www.zkoss.org/2005/zul\"\n" +
                "    xmlns:n=\"native\" xmlns:w=\"client\" xmlns:ca=\"client/attribute\" xmlns:x=\"xhtml\">\n" +
                "  <window>\n" +
                "    <n:div>native content</n:div>\n" +
                "  </window>\n" +
                "</zk>\n");
    }

    public void testFullFormNamespaces_areNotReportedAsUnregistered() {
        assertNoUnregisteredUri(
                "<zk xmlns=\"http://www.zkoss.org/2005/zul\"\n" +
                "    xmlns:n=\"http://www.zkoss.org/2005/zk/native\"\n" +
                "    xmlns:w=\"http://www.zkoss.org/2005/zk/client\"\n" +
                "    xmlns:ca=\"http://www.zkoss.org/2005/zk/client/attribute\">\n" +
                "  <window>\n" +
                "    <n:div>native content</n:div>\n" +
                "  </window>\n" +
                "</zk>\n");
    }

    public void testUnknownNamespace_isStillReportedAsUnregistered() {
        myFixture.configureByText("test.zul",
                "<zk xmlns=\"http://www.zkoss.org/2005/zul\" xmlns:q=\"no-such-namespace\">\n" +
                "  <window/>\n" +
                "</zk>\n");
        assertFalse("an unknown namespace must still be reported", unregisteredUriErrors().isEmpty());
    }

    private void assertNoUnregisteredUri(String zul) {
        myFixture.configureByText("test.zul", zul);
        assertEquals(List.of(), unregisteredUriErrors());
    }

    private List<String> unregisteredUriErrors() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
                .map(HighlightInfo::getDescription)
                .filter(d -> d != null && d.contains("URI is not registered"))
                .collect(Collectors.toList());
    }
}

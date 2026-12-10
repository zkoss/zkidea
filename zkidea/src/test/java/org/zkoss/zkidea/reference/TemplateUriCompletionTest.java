package org.zkoss.zkidea.reference;

import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/**
 * Issue #103: template paths offered inside {@code templateURI="@load('/...')"}, through the real
 * completion pipeline. Paths resolve against the nearest ancestor directory that holds
 * {@code WEB-INF/web.xml}; without one, nothing is offered.
 */
public class TemplateUriCompletionTest extends BasePlatformTestCase {

    private static final String PAGE =
            "<zk>\n" +
            "  <apply templateURI=\"@load('/WEB-INF/template/<caret>')\"/>\n" +
            "</zk>\n";

    public void testUnderWebRoot_offersTemplateFiles() {
        addTemplates("app");
        myFixture.addFileToProject("app/WEB-INF/web.xml", "<web-app/>");

        List<String> names = completePage("app");

        assertTrue(names.toString(), names.containsAll(List.of("grid.zul", "item.zul")));
    }

    public void testWithoutWebRoot_offersNothing() {
        addTemplates("app");

        assertEquals(List.of(), completePage("app"));
    }

    private void addTemplates(String appDir) {
        myFixture.addFileToProject(appDir + "/WEB-INF/template/grid.zul", "<zk/>");
        myFixture.addFileToProject(appDir + "/WEB-INF/template/item.zul", "<zk/>");
    }

    private List<String> completePage(String appDir) {
        PsiFile page = myFixture.addFileToProject(appDir + "/index.zul", PAGE);
        myFixture.configureFromExistingVirtualFile(page.getVirtualFile());
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }
}

package org.zkoss.zkidea.marble;

import com.intellij.codeInsight.documentation.DocumentationManager;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.psi.PsiElement;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;

import static org.zkoss.zkidea.marble.ZulLibraries.MANIFEST;

/**
 * Issue #89: Quick Documentation for a utility class, on a completion item and on a class already
 * written in the value. Goes through the platform's lookup of the documentation element and of
 * the XML documentation providers, as Ctrl+Q does.
 */
public class UtilityClassDocumentationTest extends BasePlatformTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), MANIFEST);
    }

    public void testCompletionItem_showsCssAndInputs() {
        String doc = docForCompletionItem("z-grid-cols-auto");

        assertContains(doc, "grid-template-columns: auto");
        assertContains(doc, "--zk-cols");
        assertContains(doc, "--zk-col-min");
        assertContains(doc, "layout");
    }

    public void testCompletionItem_showsEscapedSelector() {
        String doc = docForCompletionItem("z-vstack");

        assertContains(doc, "margin-top: var(--zk-spacing-3)");
        assertContains(doc, ".z-vstack &gt; * + *");
    }

    public void testCompletionItem_showsMedia() {
        assertContains(docForCompletionItem("z-cq-lg-flex"), "(min-width: 992px)");
    }

    public void testCompletionItemWithoutOptionalFields_showsOnlyWhatIsThere() {
        String doc = docForCompletionItem("z-p-4");

        assertContains(doc, "padding: var(--zk-spacing-4)");
        assertFalse(doc, doc.contains("Media"));
        assertFalse(doc, doc.contains("Selector"));
        assertFalse(doc, doc.contains("Inputs"));
    }

    public void testCaretOnWrittenClass_showsItsDoc() {
        myFixture.configureByText("test.zul", "<div sclass=\"z-p-4 z-vst<caret>ack\"/>");

        assertContains(docAtCaret(), ".z-vstack &gt; * + *");
    }

    public void testCaretAtEndOfWrittenClass_showsItsDoc() {
        myFixture.configureByText("test.zul", "<div sclass=\"z-vstack z-p-4<caret>\"/>");

        assertContains(docAtCaret(), "padding: var(--zk-spacing-4)");
    }

    public void testCaretOnUnknownOrNonClassValue_noUtilityDoc() {
        myFixture.configureByText("test.zul", "<div sclass=\"my-c<caret>ard\"/>");
        assertNull(utilityClassTarget());

        myFixture.configureByText("test.zul", "<div style=\"z-p<caret>-4\"/>");
        assertNull(utilityClassTarget());
    }

    private String docForCompletionItem(String name) {
        myFixture.configureByText("test.zul", "<div sclass=\"<caret>\"/>");
        myFixture.completeBasic();
        LookupElement item = Arrays.stream(myFixture.getLookupElements())
                .filter(element -> element.getLookupString().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not offered"));

        PsiElement target = DocumentationManager.getElementFromLookup(getProject(), myFixture.getEditor(),
                myFixture.getFile(), item);

        assertNotNull("no documentation element for " + name, target);
        return generateDoc(target);
    }

    private String docAtCaret() {
        PsiElement target = utilityClassTarget();
        assertNotNull("no documentation element at the caret", target);
        return generateDoc(target);
    }

    private PsiElement utilityClassTarget() {
        PsiElement target = DocumentationManager.getInstance(getProject())
                .findTargetElement(myFixture.getEditor(), myFixture.getFile());
        return target instanceof UtilityClassDocumentationProvider.Target ? target : null;
    }

    private String generateDoc(PsiElement target) {
        PsiElement original = myFixture.getFile().findElementAt(myFixture.getCaretOffset());
        String doc = DocumentationManager.getProviderFromElement(target, original).generateDoc(target, original);
        assertNotNull("no documentation generated", doc);
        return doc;
    }

    private static void assertContains(String text, String part) {
        assertTrue(text, text.contains(part));
    }
}

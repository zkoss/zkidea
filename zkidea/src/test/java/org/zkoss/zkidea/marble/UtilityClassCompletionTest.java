package org.zkoss.zkidea.marble;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.zkoss.zkidea.marble.ZulLibraries.MANIFEST;
import static org.zkoss.zkidea.marble.ZulLibraries.ZK10;

/**
 * Issue #89: Marble utility classes are completed in {@code sclass}, {@code *Sclass} and the
 * {@code class} of native elements. Runs the real completion pipeline, with the plugin's other
 * XML contributors.
 */
public class UtilityClassCompletionTest extends BasePlatformTestCase {

    private static final Set<String> MANIFEST_NAMES =
            Set.of("z-d-flex", "z-p-4", "z-vstack", "z-cq-lg-flex", "z-grid-cols-auto");

    public void testEmptySclass_listsEveryManifestName() throws Exception {
        attachZk11(MANIFEST);

        assertEquals(MANIFEST_NAMES, utilityNames(complete("<div sclass=\"<caret>\"/>")));
    }

    public void testTypedPrefix_filtersTheList() throws Exception {
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-d-flex", "layout", "display: flex"),
                ZulLibraries.entry("z-d-flow-root", "layout", "display: flow-root"),
                ZulLibraries.entry("z-p-4", "spacing", "padding: 16px")));

        List<String> names = complete("<div sclass=\"z-d-fl<caret>\"/>");

        assertEquals(Set.of("z-d-flex", "z-d-flow-root"), utilityNames(names));
    }

    public void testListFollowsTheProjectManifest() throws Exception {
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-only-a", "layout", "a: 1"),
                ZulLibraries.entry("z-only-a2", "layout", "a: 2")));

        assertEquals(List.of("z-only-a", "z-only-a2"), complete("<div sclass=\"<caret>\"/>"));
    }

    public void testOtherSclassAttributes_listUtilityClasses() throws Exception {
        attachZk11(MANIFEST);

        assertTrue(complete("<window contentSclass=\"<caret>\"/>").contains("z-p-4"));
        assertTrue(complete("<groupbox headerSclass=\"<caret>\"/>").contains("z-p-4"));
        assertTrue(complete("<button iconSclass=\"<caret>\"/>").contains("z-p-4"));
    }

    public void testClassOnNativeAndXhtmlElements_listsUtilityClasses() throws Exception {
        attachZk11(MANIFEST);

        assertTrue(complete("<zk xmlns:n=\"native\"><n:div class=\"<caret>\"/></zk>").contains("z-p-4"));
        assertTrue(complete("<zk xmlns:x=\"xhtml\"><x:div class=\"<caret>\"/></zk>").contains("z-p-4"));
        assertTrue(complete("<zk xmlns:n=\"http://www.zkoss.org/2005/zk/native\"><n:span class=\"<caret>\"/></zk>")
                .contains("z-p-4"));
        assertTrue(complete("<zk xmlns:h=\"http://www.w3.org/1999/xhtml\"><h:p class=\"<caret>\"/></zk>")
                .contains("z-p-4"));
    }

    public void testZulSclassInZulNamespace_listsUtilityClasses() throws Exception {
        attachZk11(MANIFEST);

        assertTrue(complete("<zk xmlns=\"http://www.zkoss.org/2005/zul\"><div sclass=\"<caret>\"/></zk>")
                .contains("z-p-4"));
    }

    public void testZulSclassInZulShorthandNamespace_listsUtilityClasses() throws Exception {
        attachZk11(MANIFEST);

        assertTrue(complete("<zk xmlns=\"zul\"><div sclass=\"<caret>\"/></zk>").contains("z-p-4"));
    }

    public void testStyleZclassAndClassOnZulComponent_listNoUtilityClass() throws Exception {
        attachZk11(MANIFEST);

        assertNoUtilityClass(complete("<div style=\"<caret>\"/>"));
        assertNoUtilityClass(complete("<div zclass=\"<caret>\"/>"));
        assertNoUtilityClass(complete("<div class=\"<caret>\"/>"));
        assertNoUtilityClass(complete("<zk xmlns:n=\"native\"><n:div sclass=\"<caret>\"/></zk>"));
        assertNoUtilityClass(complete("<div><custom-attributes sclass=\"<caret>\"/></div>"));
    }

    public void testSelectedClass_replacesOnlyTheWordAtTheCaret() throws Exception {
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-d-flex", "layout", "display: flex"),
                ZulLibraries.entry("z-d-grid", "layout", "display: grid"),
                ZulLibraries.entry("z-p-4", "spacing", "padding: 16px")));
        myFixture.configureByText("test.zul", "<div sclass=\"z-p-4 z-d-<caret>\"/>");

        myFixture.completeBasic();
        myFixture.getLookup().setCurrentItem(lookupItem("z-d-flex"));
        myFixture.finishLookup('\n');

        myFixture.checkResult("<div sclass=\"z-p-4 z-d-flex\"/>");
    }

    public void testClassAlreadyInTheValue_isNotListedAgain() throws Exception {
        attachZk11(MANIFEST);

        List<String> names = complete("<div sclass=\"z-p-4 <caret> z-vstack\"/>");

        assertFalse(names.contains("z-p-4"));
        assertFalse(names.contains("z-vstack"));
        assertTrue(names.contains("z-d-flex"));
    }

    public void testItem_showsCategoryAndCss() throws Exception {
        attachZk11(MANIFEST);
        complete("<div sclass=\"<caret>\"/>");

        LookupElementPresentation presentation = LookupElementPresentation.renderElement(lookupItem("z-p-4"));

        assertEquals("spacing", presentation.getTypeText());
        assertTrue(presentation.getTailText(), presentation.getTailText().contains("padding: var(--zk-spacing-4)"));
    }

    public void testUnderViewModel_listsUtilityClasses() throws Exception {
        attachZk11(MANIFEST);

        List<String> names = complete("<window viewModel=\"@id('vm') @init('foo.VM')\">\n"
                + "  <div sclass=\"<caret>\"/>\n</window>");

        assertEquals(MANIFEST_NAMES, utilityNames(names));
    }

    public void testNoThemeOrMarbleTheme_listsUtilityClasses() throws Exception {
        attachZk11(MANIFEST);
        assertTrue(complete("<div sclass=\"<caret>\"/>").contains("z-p-4"));

        myFixture.addFileToProject("WEB-INF/zk.xml", UtilityClassCatalogsTest.zkXml("marble"));
        assertTrue(complete("<div sclass=\"<caret>\"/>").contains("z-p-4"));
    }

    public void testIceblueTheme_listsNoUtilityClass() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", UtilityClassCatalogsTest.zkXml("iceblue"));

        assertNoUtilityClass(complete("<div sclass=\"<caret>\"/>"));
    }

    public void testThemeEditedInZkXml_nextCompletionFollows() throws Exception {
        attachZk11(MANIFEST);
        PsiFile zkXml = myFixture.addFileToProject("WEB-INF/zk.xml", UtilityClassCatalogsTest.zkXml("marble"));
        assertTrue(complete("<div sclass=\"<caret>\"/>").contains("z-p-4"));

        Document document = PsiDocumentManager.getInstance(getProject()).getDocument(zkXml);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            String text = document.getText();
            int start = text.indexOf("marble");
            document.replaceString(start, start + "marble".length(), "iceblue");
        });
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();

        assertNoUtilityClass(complete("<div sclass=\"<caret>\"/>"));
    }

    public void testZkXmlAddedLater_nextCompletionFollows() throws Exception {
        attachZk11(MANIFEST);
        myFixture.configureByText("test.zul", "<div sclass=\"<caret>\"/>");
        assertTrue(completeInCurrentFile().contains("z-p-4"));

        myFixture.addFileToProject("WEB-INF/zk.xml", UtilityClassCatalogsTest.zkXml("iceblue"));

        assertNoUtilityClass(completeInCurrentFile());
    }

    public void testDeclaredZk11JarNotDownloaded_listsBundledClassesMarkedAsBundled() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-11.0.0.jar"));

        List<String> names = complete("<div sclass=\"<caret>\"/>");

        assertEquals(492, names.stream().filter(name -> name.startsWith("z-")).count());
        LookupElementPresentation presentation = LookupElementPresentation.renderElement(lookupItem("z-p-4"));
        assertTrue(presentation.getTypeText(), presentation.getTypeText().contains("bundled"));
    }

    public void testDeclaredZk10Jar_listsNoUtilityClass() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-10.0.0.jar"));
        assertNoUtilityClass(complete("<div sclass=\"<caret>\"/>"));
    }

    public void testZk10JarOnDisk_listsNoUtilityClass() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.zulJar("zul-10.0.0.jar", ZK10));
        assertNoUtilityClass(complete("<div sclass=\"<caret>\"/>"));
    }

    public void testZulJarWithoutManifest_listsNoUtilityClass() throws Exception {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), ZK10);
        assertNoUtilityClass(complete("<div sclass=\"<caret>\"/>"));
    }

    public void testBindingOrElValue_listsNoUtilityClass() throws Exception {
        attachZk11(MANIFEST);

        assertNoUtilityClass(complete("<window viewModel=\"@id('vm') @init('foo.VM')\">\n"
                + "  <div sclass=\"@load(vm.cls) <caret>\"/>\n</window>"));
        assertNoUtilityClass(complete("<div sclass=\"${cls} <caret>\"/>"));
    }

    public void testMvvmAnnotationCompletion_stillWorksInSclass() throws Exception {
        attachZk11(MANIFEST);

        List<String> names = complete("<window viewModel=\"@id('vm') @init('foo.VM')\">\n"
                + "  <div sclass=\"@<caret>\"/>\n</window>");

        assertTrue(names.toString(), names.contains("@load()"));
        assertNoUtilityClass(names);
    }

    public void testNonZulFiles_listNoUtilityClass() throws Exception {
        attachZk11(MANIFEST);

        assertNoUtilityClass(complete("zk.xml", "<zk><div sclass=\"<caret>\"/></zk>"));
        assertNoUtilityClass(complete("lang-addon.xml", "<language-addon><div sclass=\"<caret>\"/></language-addon>"));
    }

    public void testDumbMode_stillLists() throws Exception {
        attachZk11(MANIFEST);
        myFixture.configureByText("test.zul", "<div sclass=\"<caret>\"/>");

        List<String> names = DumbModeTestUtils.computeInDumbModeSynchronously(getProject(),
                this::completeInCurrentFile);

        assertEquals(MANIFEST_NAMES, utilityNames(names));
    }

    public void testLibrarySwapped_nextCompletionUsesNewList() throws Exception {
        Disposable first = ZulLibraries.attachZk11(getTestRootDisposable(), getModule(),
                ZulLibraries.manifest(ZulLibraries.entry("z-only-a", "layout", "a: 1"),
                        ZulLibraries.entry("z-only-a2", "layout", "a: 2")));
        assertEquals(List.of("z-only-a", "z-only-a2"), complete("<div sclass=\"<caret>\"/>"));

        Disposer.dispose(first);
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-only-b", "layout", "b: 1"),
                ZulLibraries.entry("z-only-b2", "layout", "b: 2")));

        assertEquals(List.of("z-only-b", "z-only-b2"), complete("<div sclass=\"<caret>\"/>"));
    }

    private void attachZk11(String manifest) throws Exception {
        ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), manifest);
    }

    private List<String> complete(String text) {
        return complete("test.zul", text);
    }

    private List<String> complete(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        return completeInCurrentFile();
    }

    private List<String> completeInCurrentFile() {
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }

    private LookupElement lookupItem(String name) {
        return Arrays.stream(myFixture.getLookupElements())
                .filter(element -> element.getLookupString().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not offered"));
    }

    private static Set<String> utilityNames(List<String> names) {
        return names == null ? Set.of()
                : names.stream().filter(name -> name.startsWith("z-")).collect(Collectors.toSet());
    }

    private static void assertNoUtilityClass(List<String> names) {
        assertEquals(Set.of(), utilityNames(names));
    }
}

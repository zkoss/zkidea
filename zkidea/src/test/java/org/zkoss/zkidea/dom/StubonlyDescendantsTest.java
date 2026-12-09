package org.zkoss.zkidea.dom;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.codeInsight.lookup.impl.LookupImpl;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.zkoss.zkidea.dom.ZkSchemaLibraries.OLD;

/**
 * Issue #94: completion and checking of the component names in the ZK 11
 * {@code stubonlyDescendants} attribute. Runs the real completion and highlighting pipelines.
 */
public class StubonlyDescendantsTest extends BasePlatformTestCase {

    private static final List<String> MANAGED_CHILDREN =
            List.of("row", "listitem", "treeitem", "tab", "comboitem");

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkSchemaLibraries.allowAccess(getTestRootDisposable());
    }

    // AC-1
    public void testEmptyValue_offersComponentNamesAndStar() {
        List<String> names = completionsIn("<zk>\n  <div stubonlyDescendants=\"<caret>\"/>\n</zk>\n");

        assertContainsElements(names, "label", "separator", "textbox", "*");
    }

    public void testEmptyValue_withZulNamespace_offersBareComponentNames() {
        List<String> names = completionsIn("<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n"
                + "  <div stubonlyDescendants=\"<caret>\"/>\n</zk>\n");

        assertContainsElements(names, "label", "separator", "*");
    }

    // AC-2: the completed name replaces only the last item, not the whole value.
    public void testAfterComma_completesTheLastItemOnly() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <div stubonlyDescendants=\"label, sep<caret>\"/>\n</zk>\n");

        LookupElement[] elements = myFixture.completeBasic();
        if (elements != null) {
            selectLookupItem("separator");
        }

        myFixture.checkResult("<zk>\n  <div stubonlyDescendants=\"label, separator<caret>\"/>\n</zk>\n");
    }

    // AC-3
    public void testAfterSpace_completesTheNextName() {
        List<String> names = completionsIn("<zk>\n  <div stubonlyDescendants=\"label <caret>\"/>\n</zk>\n");

        assertContainsElements(names, "separator", "textbox");
    }

    // Rule: names already in the list are not offered again; '*' makes sense only alone.
    public void testNamesAlreadyListed_areNotOfferedAgain() {
        List<String> names = completionsIn("<zk>\n  <div stubonlyDescendants=\"label, <caret>\"/>\n</zk>\n");

        assertContainsElements(names, "separator");
        assertDoesntContain(names, "label", "*");
    }

    // The MVVM annotation contributor runs first under a viewModel; component names still appear.
    public void testUnderViewModel_stillOffersComponentNames() {
        List<String> names = completionsIn("<zk>\n"
                + "  <div viewModel=\"@id('vm') @init('foo.Bar')\">\n"
                + "    <div stubonlyDescendants=\"<caret>\"/>\n"
                + "  </div>\n</zk>\n");

        assertContainsElements(names, "label", "separator");
    }

    // AC-4: only the misspelled item is marked, with its own range.
    public void testMisspelledName_isWarnedOnItsOwnRange() {
        List<String> warnings = highlights("label, lable", HighlightSeverity.WARNING);

        assertEquals(List.of("lable: Unknown ZUL component name 'lable'"), warnings);
    }

    public void testMisspelledName_withZulNamespace_isWarned() {
        myFixture.configureByText("test.zul", "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n"
                + "  <div stubonlyDescendants=\"label lable\"/>\n</zk>\n");

        assertEquals(List.of("lable: Unknown ZUL component name 'lable'"),
                highlightsWith(HighlightSeverity.WARNING));
    }

    // AC-5
    public void testNamesAreCaseSensitive() {
        List<String> warnings = highlights("Label", HighlightSeverity.WARNING);

        assertEquals(List.of("Label: Unknown ZUL component name 'Label'"), warnings);
    }

    // AC-6
    public void testStarNullAndEmpty_areNotMarked() {
        for (String value : List.of("*", "null", "")) {
            assertEquals("value '" + value + "'", List.of(), highlights(value, HighlightSeverity.WARNING));
            assertEquals("value '" + value + "'", List.of(), highlights(value, HighlightSeverity.WEAK_WARNING));
        }
    }

    // AC-7
    public void testManagedChildren_getAWeakWarning() {
        for (String name : MANAGED_CHILDREN) {
            assertEquals(List.of(), highlights(name, HighlightSeverity.WARNING));
            assertEquals(List.of(name + ": '" + name + "' is a managed child; "
                            + "stubonlyDescendants should not include managed children"),
                    highlights(name, HighlightSeverity.WEAK_WARNING));
        }
    }

    public void testOrdinaryName_getsNoWeakWarning() {
        assertEquals(List.of(), highlights("label, separator", HighlightSeverity.WEAK_WARNING));
    }

    // AC-8
    public void testBindingAndEl_areNotMarked() {
        for (String value : List.of("@load(vm.names)", "${names}")) {
            assertEquals("value '" + value + "'", List.of(), highlights(value, HighlightSeverity.WARNING));
        }
    }

    // Rule: candidates come from the same schema as tag completion, i.e. the module's ZK jar.
    public void testOldLibrary_namesFollowTheModuleSchema() {
        ZkSchemaLibraries.attach(getTestRootDisposable(), getModule(), OLD);

        List<String> warnings = highlights("button, label", HighlightSeverity.WARNING);

        assertEquals(List.of("label: Unknown ZUL component name 'label'"), warnings);
    }

    private List<String> completionsIn(String text) {
        myFixture.configureByText("test.zul", text);
        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull("expected a completion popup, not one auto-inserted item", elements);
        return Arrays.stream(elements)
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
    }

    private void selectLookupItem(String name) {
        LookupImpl lookup = (LookupImpl) LookupManager.getActiveLookup(myFixture.getEditor());
        assertNotNull(lookup);
        LookupElement item = lookup.getItems().stream()
                .filter(e -> e.getLookupString().equals(name))
                .findFirst()
                .orElse(null);
        assertNotNull("'" + name + "' not offered", item);
        lookup.setCurrentItem(item);
        myFixture.finishLookup(Lookup.NORMAL_SELECT_CHAR);
    }

    /** "highlighted text: description" for each highlight of {@code severity} on {@code value}. */
    private List<String> highlights(String value, HighlightSeverity severity) {
        myFixture.configureByText("test.zul",
                "<zk>\n  <div stubonlyDescendants=\"" + value + "\"/>\n</zk>\n");
        return highlightsWith(severity);
    }

    private List<String> highlightsWith(HighlightSeverity severity) {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == severity)
                .map(info -> info.getText() + ": " + info.getDescription())
                .collect(Collectors.toList());
    }
}

package org.zkoss.zkidea.completion;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/**
 * Issue #103: the scope variables offered at the start of a binding expression, through the real
 * completion pipeline. Each case keeps at least two candidates so the lookup is not auto-inserted.
 */
public class ZulScopeVarCompletionTest extends BasePlatformTestCase {

    public void testViewModelId_isOffered() {
        List<String> names = completeUnderViewModel(
                "<template name=\"model\" var=\"row\">\n" +
                "  <label value=\"@load(<caret>)\"/>\n" +
                "</template>");

        assertTrue(names.toString(), names.containsAll(List.of("vm", "row")));
    }

    public void testTemplateWithoutVar_offersEach() {
        List<String> names = completeUnderViewModel(
                "<template name=\"model\">\n" +
                "  <label value=\"@load(<caret>)\"/>\n" +
                "</template>");

        assertTrue(names.toString(), names.contains("each"));
    }

    public void testApplyAttributes_offerPassdownVariablesButNotSystemAttributes() {
        List<String> names = completeUnderViewModel(
                "<apply templateURI=\"/item.zul\" item=\"@load(vm.item)\">\n" +
                "  <label value=\"@load(<caret>)\"/>\n" +
                "</apply>");

        assertTrue(names.toString(), names.contains("item"));
        assertFalse(names.toString(), names.contains("templateURI"));
    }

    public void testAttributesOfTheTagBeingTyped_areNotOffered() {
        List<String> names = completeUnderViewModel(
                "<apply outer=\"@load(vm.outer)\">\n" +
                "  <apply inner=\"@load(<caret>)\"/>\n" +
                "</apply>");

        assertTrue(names.toString(), names.contains("outer"));
        assertFalse(names.toString(), names.contains("inner"));
    }

    private List<String> completeUnderViewModel(String child) {
        myFixture.configureByText("test.zul",
                "<window viewModel=\"@id('vm') @init('x.VM')\">\n" + child + "\n</window>\n");
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }
}

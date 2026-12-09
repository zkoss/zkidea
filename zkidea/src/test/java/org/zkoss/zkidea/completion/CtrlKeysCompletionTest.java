package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.zkoss.zkidea.lang.CtrlKeysSyntax;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Issue #95: navigation key names are completed after {@code #} in a ZUL {@code ctrlKeys} value.
 * Runs the real completion pipeline, including the other XML contributors of this plugin.
 */
public class CtrlKeysCompletionTest extends BasePlatformTestCase {

    private static final Set<String> FUNCTION_KEYS = Set.of(
            "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10", "f11", "f12");

    public void testHash_listsAllNavigationKeys() {
        assertTrue(complete("test.zul", "<window ctrlKeys=\"#<caret>\"/>")
                .containsAll(CtrlKeysSyntax.NAVIGATION_KEYS));
    }

    public void testHashAfterOtherTokens_listsNavigationKeys() {
        assertTrue(complete("test.zul", "<window ctrlKeys=\"^k$#<caret>\"/>")
                .containsAll(CtrlKeysSyntax.NAVIGATION_KEYS));
    }

    public void testHashUnderViewModel_listsNavigationKeys() {
        assertTrue(complete("test.zul",
                "<window viewModel=\"@id('vm') @init('foo.VM')\">\n" +
                "  <textbox ctrlKeys=\"^#<caret>\"/>\n" +
                "</window>")
                .containsAll(CtrlKeysSyntax.NAVIGATION_KEYS));
    }

    public void testFunctionKeyPrefix_listsOnlyFunctionKeys() {
        List<String> names = complete("test.zul", "<window ctrlKeys=\"^#f<caret>\"/>");

        assertEquals(FUNCTION_KEYS, Set.copyOf(names));
    }

    public void testUpperCaseFunctionKeyPrefix_listsOnlyFunctionKeys() {
        List<String> names = complete("test.zul", "<window ctrlKeys=\"^#F<caret>\"/>");

        assertEquals(FUNCTION_KEYS, Set.copyOf(names));
    }

    public void testSelectedKey_isInsertedAfterHash() {
        myFixture.configureByText("test.zul", "<window ctrlKeys=\"^#pg<caret>\"/>");
        myFixture.completeBasic();
        myFixture.getLookup().setCurrentItem(lookupItem("pgdn"));
        myFixture.finishLookup('\n');

        myFixture.checkResult("<window ctrlKeys=\"^#pgdn\"/>");
    }

    public void testLetterAfterModifier_offersNoNavigationKey() {
        assertNoNavigationKey(complete("test.zul", "<window ctrlKeys=\"^<caret>\"/>"));
    }

    public void testOtherAttribute_offersNoNavigationKey() {
        assertNoNavigationKey(complete("test.zul", "<window title=\"#<caret>\"/>"));
    }

    public void testNonZulFile_offersNoNavigationKey() {
        assertNoNavigationKey(complete("test.xml", "<window ctrlKeys=\"#<caret>\"/>"));
    }

    private List<String> complete(String fileName, String text) {
        myFixture.configureByText(fileName, text);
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

    private static void assertNoNavigationKey(List<String> names) {
        assertEquals(List.of(), names.stream()
                .filter(CtrlKeysSyntax.NAVIGATION_KEYS::contains)
                .collect(Collectors.toList()));
    }
}

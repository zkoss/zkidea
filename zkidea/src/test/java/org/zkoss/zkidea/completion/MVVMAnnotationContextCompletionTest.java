package org.zkoss.zkidea.completion;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/**
 * Issue #103: which MVVM annotations the real completion offers depends on the attribute being
 * typed and on where the caret sits in its value.
 */
public class MVVMAnnotationContextCompletionTest extends BasePlatformTestCase {

    public void testPlainAttribute_offersDataBindingAnnotations() {
        List<String> names = completeUnderViewModel("<label value=\"<caret>\"/>");

        assertTrue(names.toString(), names.containsAll(List.of("@load()", "@bind()", "@template()")));
    }

    public void testEventAttribute_offersOnlyCommandAnnotations() {
        List<String> names = completeUnderViewModel("<button onClick=\"<caret>\"/>");

        assertTrue(names.toString(), names.containsAll(List.of("@command()", "@global-command()")));
        assertFalse(names.toString(), names.contains("@load()"));
    }

    public void testViewModelAttribute_offersIdAndInit() {
        List<String> names = complete("<window viewModel=\"<caret>\"/>");

        assertTrue(names.toString(), names.containsAll(List.of("@id()", "@init()")));
        assertFalse(names.toString(), names.contains("@load()"));
    }

    public void testInsideAnnotationParentheses_offersNoAnnotation() {
        List<String> names = completeUnderViewModel("<button onClick=\"@command(<caret>)\"/>");

        assertFalse(names.toString(), names.contains("@global-command()"));
    }

    private List<String> completeUnderViewModel(String child) {
        return complete("<window viewModel=\"@id('vm') @init('x.VM')\">\n  " + child + "\n</window>\n");
    }

    private List<String> complete(String zul) {
        myFixture.configureByText("test.zul", zul);
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }
}

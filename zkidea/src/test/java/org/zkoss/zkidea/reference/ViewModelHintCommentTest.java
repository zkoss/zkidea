package org.zkoss.zkidea.reference;

import java.util.List;

import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for the ViewModel hint comment (issue #57).
 * <p>
 * When a component's {@code viewModel} creates its ViewModel from a runtime expression,
 * such as {@code @init(arg.viewModel)}, a first-child comment
 * {@code <!-- @init('com.example.UserViewModel') -->} names the class for the IDE only.
 * Binding navigation and completion then work through that class, and the class name in
 * the comment is itself a reference to the class.
 * <p>
 * Each negative case has a positive twin in the same fixture shape, so it passes only
 * because of the hint's position or precedence, not because nothing resolves at all.
 * Feature file: {@code viewmodel-hint-comment.feature}.
 */
public class ViewModelHintCommentTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String USER_VM = "com.example.UserViewModel";
    private static final String OTHER_VM = "com.example.OtherViewModel";
    private static final String RUNTIME_VIEW_MODEL = "@id('vm')@init(arg.viewModel)";

    private int fileCount;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command {\n" +
                "    String value() default \"\";\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "public class User {\n" +
                "    public String getName() { return null; }\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "public class UserViewModel {\n" +
                "    public String getGreetings() { return null; }\n" +
                "    public User getUser() { return null; }\n" +
                "    @Command public void save() { }\n" +
                "    @Command public void reset() { }\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "public class OtherViewModel {\n" +
                "    public String getTitle() { return null; }\n" +
                "}\n");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T1–T4: the customer's page, with a runtime @init and a hint comment
    // ─────────────────────────────────────────────────────────────────────────

    /** T1: {@code vm} resolves to the class named by the hint. */
    public void testViewModelIdResolvesThroughHint() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n");

        assertClass(USER_VM, target);
    }

    /** T2: a property resolves to its getter. */
    public void testPropertyResolvesThroughHint() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(vm.greet<caret>ings)\"/>\n" +
                "</window>\n");

        assertMethod("getGreetings", target);
    }

    /** T2: each segment of a two-segment chain resolves. */
    public void testPropertyChainResolvesThroughHint() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(vm.user.na<caret>me)\"/>\n" +
                "</window>\n");

        assertMethod("getName", target);
    }

    /** T3: property completion offers the hinted class's properties. */
    public void testPropertyCompletionThroughHint() {
        configure(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(vm.<caret>)\"/>\n" +
                "</window>\n");

        myFixture.completeBasic();

        List<String> lookups = myFixture.getLookupElementStrings();
        assertNotNull("expected a completion list", lookups);
        assertTrue("completion should offer 'greetings', got " + lookups,
                lookups.contains("greetings"));
        assertTrue("completion should offer 'user', got " + lookups, lookups.contains("user"));
    }

    /** T4: a command name resolves to its {@code @Command} method. */
    public void testCommandResolvesThroughHint() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <button onClick=\"@command('sa<caret>ve')\"/>\n" +
                "</window>\n");

        assertMethod("save", target);
    }

    /** T4: command name completion offers the hinted class's {@code @Command} methods. */
    public void testCommandCompletionThroughHint() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- %s -->\n" +
                "    <button onClick=\"@command(<caret>)\"/>\n" +
                "</window>\n";

        List<String> withoutHint = completeAtCaret(String.format(page, "no hint here"));
        assertFalse("twin: without a hint no command is offered, got " + withoutHint,
                withoutHint != null && withoutHint.contains("save"));

        String hint = "@init('com.example.UserViewModel')";
        List<String> lookups = completeAtCaret(String.format(page, hint));
        assertNotNull("expected a completion list", lookups);
        assertTrue("completion should offer 'save', got " + lookups, lookups.contains("save"));
        assertTrue("completion should offer 'reset', got " + lookups, lookups.contains("reset"));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T5–T6: hint syntax and scope
    // ─────────────────────────────────────────────────────────────────────────

    /** T5: double quotes and spaces inside the comment and the parentheses are allowed. */
    public void testDoubleQuotedHintWithInnerSpaces() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">" +
                "<!--   @init(  \"com.example.UserViewModel\"  )   -->" +
                "<label value=\"@load(v<caret>m.greetings)\"/>" +
                "</window>\n");

        assertClass(USER_VM, target);
    }

    /** T5: blank lines and tabs before the hint do not count as a first child. */
    public void testHintAfterBlankLinesAndTabs() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "\n" +
                "\t\t\n" +
                "\t<!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n");

        assertClass(USER_VM, target);
    }

    /** T6: each component reads its own hint. */
    public void testEachComponentUsesItsOwnHint() {
        String twoComponents =
                "<zk>\n" +
                "    <window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "        <!-- @init('com.example.UserViewModel') -->\n" +
                "        <label value=\"@load(%s.greetings)\"/>\n" +
                "    </window>\n" +
                "    <window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "        <!-- @init('com.example.OtherViewModel') -->\n" +
                "        <label value=\"@load(%s.title)\"/>\n" +
                "    </window>\n" +
                "</zk>\n";

        assertClass(USER_VM, resolveAtCaret(String.format(twoComponents, "v<caret>m", "vm")));
        assertClass(OTHER_VM, resolveAtCaret(String.format(twoComponents, "vm", "v<caret>m")));
    }

    /** A binding on the viewModel tag itself works with a hint and is silent without one. */
    public void testBindingOnViewModelTagItself() {
        String label = "<label viewModel=\"" + RUNTIME_VIEW_MODEL + "\""
                + " value=\"@load(v<caret>m.greetings)\"";
        String hint = "<!-- @init('com.example.UserViewModel') -->";

        assertNull("a self-closing tag has no hint", resolveAtCaret(label + "/>\n"));
        assertClass("twin: the same tag with a hint child resolves vm",
                USER_VM, resolveAtCaret(label + ">" + hint + "</label>\n"));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T7, T11: precedence between the @init literal and the hint
    // ─────────────────────────────────────────────────────────────────────────

    /** T7: a resolvable {@code @init} literal wins over the hint. */
    public void testInitLiteralWinsOverHint() {
        String page =
                "<window viewModel=\"@id('vm') %s\">\n" +
                "    <!-- @init('com.example.OtherViewModel') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n";

        assertClass(USER_VM,
                resolveAtCaret(String.format(page, "@init('com.example.UserViewModel')")));
        assertClass("twin: the same hint is used when @init is a runtime expression",
                OTHER_VM, resolveAtCaret(String.format(page, "@init(arg.viewModel)")));
    }

    /** T11: an {@code @init} literal whose class does not exist falls back to the hint. */
    public void testMissingInitLiteralFallsBackToHint() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"@id('vm') @init('com.example.Missing')\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n");

        assertClass(USER_VM, target);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T8–T10: what is not a hint
    // ─────────────────────────────────────────────────────────────────────────

    /** T8: a hint that is not the first child is ignored. */
    public void testHintNotFirstChildIsIgnored() {
        String hint = "<!-- @init('com.example.UserViewModel') -->";
        String label = "<label value=\"@load(v<caret>m.greetings)\"/>";
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    %s\n" +
                "    %s\n" +
                "</window>\n";

        assertNull("a hint after the first child must not resolve vm",
                resolveAtCaret(String.format(page, label, hint)));
        assertClass("twin: the same hint as the first child resolves vm",
                USER_VM, resolveAtCaret(String.format(page, hint, label)));
    }

    /** T8: text before the comment also makes it not the first child. */
    public void testHintAfterTextIsIgnored() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">%s" +
                "<!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n";

        assertNull("a hint after text must not resolve vm",
                resolveAtCaret(String.format(page, "Title")));
        assertClass("twin: without the text the hint resolves vm",
                USER_VM, resolveAtCaret(String.format(page, "")));
    }

    /** D20: a hint on a tag without a {@code viewModel} attribute is ignored. */
    public void testHintOnTagWithoutViewModelIsIgnored() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    %s\n" +
                "    <div>\n" +
                "        %s\n" +
                "        <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "    </div>\n" +
                "</window>\n";
        String hint = "<!-- @init('com.example.UserViewModel') -->";

        assertNull("a hint inside a child tag without viewModel must not resolve vm",
                resolveAtCaret(String.format(page, "", hint)));
        assertClass("twin: the same hint on the viewModel tag resolves vm",
                USER_VM, resolveAtCaret(String.format(page, hint, "")));
    }

    /** T9: a hint naming a missing class gives no reference and no error. */
    public void testHintWithMissingClassGivesNoReference() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('%s') -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n";

        configure(String.format(page, "com.example.Missing"));
        assertNull("no binding reference when the hinted class is missing",
                myFixture.getReferenceAtCaretPosition());
        assertClass("twin: an existing class in the same hint resolves vm",
                USER_VM, resolveAtCaret(String.format(page, USER_VM)));
    }

    /** T10: commented-out markup that contains {@code @init} is not a hint. */
    public void testCommentedOutMarkupIsNotAHint() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- %s -->\n" +
                "    <label value=\"@load(v<caret>m.greetings)\"/>\n" +
                "</window>\n";

        assertNull("commented-out markup must not resolve vm", resolveAtCaret(String.format(page,
                "<window viewModel=\"@init('com.example.UserViewModel')\"/>")));
        assertClass("twin: the bare @init in the same comment resolves vm",
                USER_VM, resolveAtCaret(String.format(page, "@init('com.example.UserViewModel')")));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // T12–T14: the class name inside the hint comment is a class reference
    // ─────────────────────────────────────────────────────────────────────────

    /** T12: Ctrl+Click on the class name in the hint opens the class. */
    public void testClassNameInHintResolvesToClass() {
        PsiElement target = resolveAtCaret(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserView<caret>Model') -->\n" +
                "    <label value=\"@load(vm.greetings)\"/>\n" +
                "</window>\n");

        assertClass(USER_VM, target);
    }

    /** D23: a misspelled class name in the hint is reported as an error. */
    public void testMisspelledClassNameInHintIsReported() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('%s') -->\n" +
                "    <label value=\"@load(vm.greetings)\"/>\n" +
                "</window>\n";

        configure(String.format(page, "com.example.UserViewModle"));
        assertTrue("the misspelled hint class must be highlighted as an error",
                hasErrorOn("UserViewModle"));
        configure(String.format(page, USER_VM));
        assertFalse("twin: an existing hint class is not an error", hasErrorOn("UserViewModel"));
    }

    private boolean hasErrorOn(String text) {
        String fileText = myFixture.getFile().getText();
        return myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
                .anyMatch(info -> fileText.substring(info.getStartOffset(), info.getEndOffset())
                        .contains(text));
    }

    /** T13: renaming the class rewrites the hint, and only the hint. */
    public void testRenamingClassUpdatesHint() {
        configure(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "    <label value=\"@load(vm.greetings)\"/>\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "</window>\n");

        myFixture.renameElement(findClass(USER_VM), "AccountViewModel");

        assertEquals(
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.AccountViewModel') -->\n" +
                "    <label value=\"@load(vm.greetings)\"/>\n" +
                "    <!-- @init('com.example.UserViewModel') -->\n" +
                "</window>\n",
                myFixture.getEditor().getDocument().getText());
    }

    /** T14: the hint pattern outside the hint position carries no class reference. */
    public void testHintPatternOutsideHintPositionHasNoClassReference() {
        String hint = "<!-- @init('com.example.UserView<caret>Model') -->";
        String label = "<label value=\"@load(vm.greetings)\"/>";
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    %s\n" +
                "    %s\n" +
                "</window>\n";

        configure(String.format(page, label, hint));
        assertNull("the pattern after the first child must not reference the class",
                myFixture.getReferenceAtCaretPosition());
        assertClass("twin: the same comment as the first child references the class",
                USER_VM, resolveAtCaret(String.format(page, hint, label)));
    }

    /** T14: an ordinary comment in the hint position carries no class reference. */
    public void testOrdinaryCommentHasNoClassReference() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- %s -->\n" +
                "    <label value=\"@load(vm.greetings)\"/>\n" +
                "</window>\n";

        configure(String.format(page, "see com.example.UserView<caret>Model"));
        assertNull("an ordinary comment must not reference the class",
                myFixture.getReferenceAtCaretPosition());
        String hint = "@init('com.example.UserView<caret>Model')";
        assertClass("twin: the hint pattern in the same place references the class",
                USER_VM, resolveAtCaret(String.format(page, hint)));
    }

    /** T14: a comment outside any tag carries no class reference. */
    public void testTopLevelCommentHasNoClassReference() {
        configure(
                "<!-- @init('com.example.UserView<caret>Model') -->\n" +
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\"/>\n");

        assertNull(myFixture.getReferenceAtCaretPosition());
    }

    /** The class reference is only added in ZK files. */
    public void testHintInNonZkFileHasNoClassReference() {
        String page =
                "<window viewModel=\"" + RUNTIME_VIEW_MODEL + "\">\n" +
                "    <!-- @init('com.example.UserView<caret>Model') -->\n" +
                "</window>\n";

        myFixture.configureByText("page.xml", page);
        assertNull("a plain XML file must not reference the class",
                myFixture.getReferenceAtCaretPosition());
        assertClass("twin: the same text in a .zul file references the class",
                USER_VM, resolveAtCaret(page));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void configure(String zul) {
        myFixture.configureByText("test" + fileCount++ + ".zul", zul);
    }

    private List<String> completeAtCaret(String zul) {
        configure(zul);
        myFixture.completeBasic();
        return myFixture.getLookupElementStrings();
    }

    /** @return the reference target at the caret, or null when there is none or it is unresolved */
    private PsiElement resolveAtCaret(String zul) {
        configure(zul);
        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        return ref == null ? null : ref.resolve();
    }

    private PsiClass findClass(String qualifiedName) {
        return JavaPsiFacade.getInstance(getProject())
                .findClass(qualifiedName, GlobalSearchScope.allScope(getProject()));
    }

    private static void assertClass(String expectedName, PsiElement target) {
        assertClass("expected the class " + expectedName, expectedName, target);
    }

    private static void assertClass(String message, String expectedName, PsiElement target) {
        assertTrue(message + ", got " + target, target instanceof PsiClass);
        assertEquals(message, expectedName, ((PsiClass) target).getQualifiedName());
    }

    private static void assertMethod(String expectedName, PsiElement target) {
        assertTrue("expected the method " + expectedName + ", got " + target,
                target instanceof PsiMethod);
        assertEquals(expectedName, ((PsiMethod) target).getName());
    }
}

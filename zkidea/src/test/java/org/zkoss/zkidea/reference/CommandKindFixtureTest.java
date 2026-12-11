package org.zkoss.zkidea.reference;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Issue #132: ZK runs a {@code @command} only on {@code @Command} methods and a
 * {@code @global-command} only on {@code @GlobalCommand} methods, so completion and navigation
 * keep the two apart. The {@code before}/{@code after} commands of {@code @save} and
 * {@code @load} run in the {@code @command} phases, so they name {@code @Command} methods.
 */
public class CommandKindFixtureTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface GlobalCommand { String[] value() default {}; }\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "import org.zkoss.bind.annotation.GlobalCommand;\n" +
                "public class OrderVM {\n" +
                "    private String name;\n" +
                "    public String getName() { return name; }\n" +
                "    public void setName(String name) { this.name = name; }\n" +
                "    @Command public void save() {}\n" +
                "    @Command public void submit() {}\n" +
                "    @GlobalCommand public void refresh() {}\n" +
                "    @GlobalCommand public void broadcast() {}\n" +
                "    @Command @GlobalCommand public void reload() {}\n" +
                "    @Command(\"reset\") @GlobalCommand(\"dataChanged\") public void clear() {}\n" +
                "}\n");
    }

    // ── completion ──────────────────────────────────────────────────────────

    public void testQuotedCommand_offersOnlyCommandNames() {
        List<String> names = complete(zul("onClick=\"@command('<caret>')\""));

        assertTrue(names.toString(),
                names.containsAll(List.of("save", "submit", "reload", "reset")));
        assertNoneOf(names, "refresh", "broadcast", "dataChanged");
    }

    public void testQuotedGlobalCommand_offersOnlyGlobalCommandNames() {
        List<String> names = complete(zul("onClick=\"@global-command('<caret>')\""));

        assertTrue(names.toString(),
                names.containsAll(List.of("refresh", "broadcast", "reload", "dataChanged")));
        assertNoneOf(names, "save", "submit", "reset");
    }

    public void testUnquotedCommand_offersOnlyCommandNames() {
        List<String> names = complete(zul("onClick=\"@command(<caret>)\""));

        assertTrue(names.toString(),
                names.containsAll(List.of("save", "submit", "reload", "reset")));
        assertNoneOf(names, "refresh", "broadcast", "dataChanged");
    }

    public void testUnquotedGlobalCommand_offersOnlyGlobalCommandNames() {
        List<String> names = complete(zul("onClick=\"@global-command(<caret>)\""));

        assertTrue(names.toString(),
                names.containsAll(List.of("refresh", "broadcast", "reload", "dataChanged")));
        assertNoneOf(names, "save", "submit", "reset");
    }

    public void testBeforeCommand_offersOnlyCommandNames() {
        List<String> names = complete(zul("value=\"@save(vm.name, before='<caret>')\""));

        assertTrue(names.toString(), names.containsAll(List.of("save", "submit", "reload")));
        assertNoneOf(names, "refresh", "broadcast", "dataChanged");
    }

    public void testAfterCommand_offersOnlyCommandNames() {
        List<String> names = complete(zul("value=\"@load(vm.name, after='<caret>')\""));

        assertTrue(names.toString(), names.containsAll(List.of("save", "submit", "reload")));
        assertNoneOf(names, "refresh", "broadcast", "dataChanged");
    }

    public void testGlobalCommandItem_showsGlobalCommandAsType() {
        complete(zul("onClick=\"@global-command('<caret>')\""));

        assertEquals("@GlobalCommand", typeTextOf("refresh"));
    }

    // ── navigation ──────────────────────────────────────────────────────────

    public void testCommandNamingAGlobalCommandOnly_hasNoTarget() {
        assertNoTarget(zul("onClick=\"@command('ref<caret>resh')\""));
        assertMethod("twin: @global-command reaches it", "refresh",
                resolveAtCaret(zul("onClick=\"@global-command('ref<caret>resh')\"")));
    }

    public void testGlobalCommandNamingACommandOnly_hasNoTarget() {
        assertNoTarget(zul("onClick=\"@global-command('sa<caret>ve')\""));
        assertMethod("twin: @command reaches it", "save",
                resolveAtCaret(zul("onClick=\"@command('sa<caret>ve')\"")));
    }

    public void testMethodWithBothAnnotations_isReachedFromBothKinds() {
        assertMethod("@command", "reload",
                resolveAtCaret(zul("onClick=\"@command('rel<caret>oad')\"")));
        assertMethod("@global-command", "reload",
                resolveAtCaret(zul("onClick=\"@global-command('rel<caret>oad')\"")));
    }

    public void testMethodWithBothAnnotations_isReachedUnderEachAnnotationsOwnName() {
        assertMethod("@command uses the @Command value", "clear",
                resolveAtCaret(zul("onClick=\"@command('re<caret>set')\"")));
        assertMethod("@global-command uses the @GlobalCommand value", "clear",
                resolveAtCaret(zul("onClick=\"@global-command('data<caret>Changed')\"")));
        assertNoTarget(zul("onClick=\"@command('data<caret>Changed')\""));
        assertNoTarget(zul("onClick=\"@global-command('re<caret>set')\""));
    }

    public void testBeforeCommandNamingAGlobalCommandOnly_hasNoTarget() {
        assertNoTarget(zul("value=\"@save(vm.name, before='ref<caret>resh')\""));
        assertMethod("twin: a @Command is reached", "save",
                resolveAtCaret(zul("value=\"@save(vm.name, before='sa<caret>ve')\"")));
    }

    public void testAfterCommandNamingAGlobalCommandOnly_hasNoTarget() {
        assertNoTarget(zul("value=\"@load(vm.name, after='ref<caret>resh')\""));
        assertMethod("twin: a @Command is reached", "submit",
                resolveAtCaret(zul("value=\"@load(vm.name, after='sub<caret>mit')\"")));
    }

    // ── unquoted names ──────────────────────────────────────────────────────
    // An unquoted name such as @command(save) is an EL variable: the command it names is
    // known only at run time, so it reaches no method and is never an unresolved symbol.

    public void testUnquotedCommandName_hasNoTarget() {
        assertNoTarget(zul("onClick=\"@command(sa<caret>ve)\""));
        assertCtrlClickTargets(List.of(), zul("onClick=\"@command(sa<caret>ve)\""));
        assertCtrlClickTargets("twin: the quoted name reaches the method", List.of("save"),
                zul("onClick=\"@command('sa<caret>ve')\""));
    }

    public void testUnquotedGlobalCommandName_hasNoTarget() {
        assertNoTarget(zul("onClick=\"@global-command(broad<caret>cast)\""));
        assertCtrlClickTargets(List.of(), zul("onClick=\"@global-command(broad<caret>cast)\""));
        assertCtrlClickTargets("twin: the quoted name reaches the method", List.of("broadcast"),
                zul("onClick=\"@global-command('broad<caret>cast')\""));
    }

    public void testUnquotedNameWithArguments_isNotAnError() {
        assertEquals(List.of(),
                errorsIn(zul("onClick=\"@command(save, index=each.index)\"")));
    }

    /** A ViewModel property that holds the command name is a real property access. */
    public void testViewModelPropertyNamingTheCommand_reachesItsGetter() {
        assertMethod("vm.name", "getName",
                resolveAtCaret(zul("onClick=\"@command(vm.na<caret>me)\"")));
    }

    public void testUnquotedBeforeAndAfterNames_haveNoTarget() {
        assertCtrlClickTargets(List.of(), zul("value=\"@save(vm.name, before=sa<caret>ve)\""));
        assertCtrlClickTargets(List.of(), zul("value=\"@load(vm.name, after=sub<caret>mit)\""));
    }

    public void testUnquotedUnknownCommandName_isNotAnError() {
        assertEquals(List.of(), errorsIn(zul("onClick=\"@command(nope)\"")));
    }

    public void testUnquotedUnknownGlobalCommandName_isNotAnError() {
        assertEquals(List.of(), errorsIn(zul("onClick=\"@global-command(nope)\"")));
    }

    public void testUnquotedUnknownBeforeName_isNotAnError() {
        assertEquals(List.of(), errorsIn(zul("value=\"@save(vm.name, before=nope)\"")));
    }

    // ── highlighting ────────────────────────────────────────────────────────

    public void testCommandNamingAGlobalCommandOnly_isAnError() {
        assertEquals(List.of("Cannot resolve symbol 'refresh'"),
                errorsIn(zul("onClick=\"@command('refresh')\"")));
    }

    /** Another ViewModel, on this page or another, may handle a global command. */
    public void testGlobalCommandUnknownToThisViewModel_isNotAnError() {
        assertEquals(List.of(), errorsIn(zul("onClick=\"@global-command('save')\"")));
        assertEquals(List.of(), errorsIn(zul("onClick=\"@global-command('elsewhere')\"")));
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private static String zul(String attribute) {
        return "<window viewModel=\"@id('vm') @init('com.example.OrderVM')\">\n" +
               "  <textbox " + attribute + "/>\n" +
               "</window>\n";
    }

    private List<String> complete(String zul) {
        myFixture.configureByText("test.zul", zul);
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        assertNotNull("expected a lookup with several items", names);
        return names;
    }

    private String typeTextOf(String lookupString) {
        LookupElement item = Arrays.stream(myFixture.getLookupElements())
                .filter(element -> lookupString.equals(element.getLookupString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(lookupString + " not offered"));
        LookupElementPresentation presentation = new LookupElementPresentation();
        item.renderElement(presentation);
        return presentation.getTypeText();
    }

    private PsiElement resolveAtCaret(String zul) {
        myFixture.configureByText("test.zul", zul);
        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        assertNotNull("expected a command reference at the caret", ref);
        return ref.resolve();
    }

    private void assertNoTarget(String zul) {
        assertNull("expected no target in " + zul, resolveAtCaret(zul));
    }

    private void assertCtrlClickTargets(List<String> expectedMethods, String zul) {
        assertCtrlClickTargets("Ctrl+Click targets in " + zul, expectedMethods, zul);
    }

    /** The methods that Ctrl+Click (Go to Declaration) at the caret opens. */
    private void assertCtrlClickTargets(String message, List<String> expectedMethods, String zul) {
        myFixture.configureByText("test.zul", zul);
        PsiElement[] targets = GotoDeclarationAction.findAllTargetElements(
                getProject(), myFixture.getEditor(), myFixture.getCaretOffset());
        List<String> methods = Arrays.stream(targets)
                .map(target -> target instanceof PsiMethod
                        ? ((PsiMethod) target).getName() : String.valueOf(target))
                .collect(Collectors.toList());
        assertEquals(message, expectedMethods, methods);
    }

    private List<String> errorsIn(String zul) {
        myFixture.configureByText("test.zul", zul);
        return myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
                .map(HighlightInfo::getDescription)
                .collect(Collectors.toList());
    }

    private static void assertNoneOf(List<String> names, String... unexpected) {
        for (String name : unexpected) {
            assertFalse(name + " must not be offered in " + names, names.contains(name));
        }
    }

    private static void assertMethod(String message, String expectedName, PsiElement target) {
        assertTrue(message + ": expected a method, got " + target, target instanceof PsiMethod);
        assertEquals(message, expectedName, ((PsiMethod) target).getName());
    }
}

package org.zkoss.zkidea.reference;

import java.util.Collections;
import java.util.List;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for the command names that {@code @Command} and {@code @GlobalCommand}
 * declare. ZK declares {@code value()} as {@code String[]}: each listed name is a command
 * name for the method, and an annotation without names uses the method name.
 * <p>
 * The annotation stubs below mirror ZK's real declarations ({@code String[] value() default {}}),
 * so array and constant values are valid Java in the fixture.
 */
public class CommandAnnotationNamesTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String PAGE =
            "<window viewModel=\"@id('vm')@init('com.example.CommandViewModel')\">\n" +
            "    <button onClick=\"%s\"/>\n" +
            "</window>\n";

    private int fileCount;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        // The light fixture's mock JDK does not resolve java.lang.String in this build, and a
        // String field whose type does not resolve is not a compile-time constant, so
        // Names.RESET would never evaluate without this stub.
        myFixture.addClass("package java.lang;\npublic final class String { }\n");
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command {\n" +
                "    String[] value() default {};\n" +
                "}\n");
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface GlobalCommand {\n" +
                "    String[] value() default {};\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "public class Names {\n" +
                "    public static final String RESET = \"reset\";\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "import org.zkoss.bind.annotation.GlobalCommand;\n" +
                "public class CommandViewModel {\n" +
                "    @Command public void saveItem() { }\n" +
                "    @Command(\"remove\") public void deleteItem() { }\n" +
                "    @Command({\"save\", \"store\"}) public void persist() { }\n" +
                "    @Command(Names.RESET) public void clearAll() { }\n" +
                "    @Command(\"\") public void emptyName() { }\n" +
                "    @Command({}) public void emptyArray() { }\n" +
                "    @Command(Names.MISSING) public void unknownConstant() { }\n" +
                "    @GlobalCommand public void broadcast() { }\n" +
                "    @GlobalCommand({\"refreshAll\", \"reloadAll\"}) public void refresh() { }\n" +
                "    @GlobalCommand(\"\") public void announce() { }\n" +
                "    public void plain() { }\n" +
                "}\n");
    }

    public void testCommandWithoutValueResolvesByMethodName() {
        assertMethod("saveItem", resolve("@command('save<caret>Item')"));
    }

    public void testCommandWithSingleNameResolvesByThatName() {
        assertMethod("deleteItem", resolve("@command('rem<caret>ove')"));
    }

    public void testGlobalCommandResolvesByMethodName() {
        assertMethod("broadcast", resolve("@global-command('broad<caret>cast')"));
    }

    public void testEveryNameInArrayResolvesToTheMethod() {
        assertMethod("persist", resolve("@command('sa<caret>ve')"));
        assertMethod("persist", resolve("@command('sto<caret>re')"));
        assertMethod("refresh", resolve("@global-command('reload<caret>All')"));
    }

    public void testConstantValueResolvesByTheConstantsValue() {
        assertMethod("clearAll", resolve("@command('res<caret>et')"));
    }

    public void testEmptyValueResolvesByMethodName() {
        assertMethod("emptyName", resolve("@command('empty<caret>Name')"));
        assertMethod("emptyArray", resolve("@command('empty<caret>Array')"));
    }

    public void testEmptyGlobalCommandValueResolvesByMethodName() {
        assertMethod("announce", resolve("@global-command('anno<caret>unce')"));
    }

    public void testValueThatDoesNotEvaluateResolvesByMethodName() {
        assertMethod("unknownConstant", resolve("@command('unknown<caret>Constant')"));
    }

    public void testUnknownNameDoesNotResolve() {
        assertNull(resolve("@command('miss<caret>ing')"));
        assertNull("a method without @Command is not a command",
                resolve("@command('pla<caret>in')"));
    }

    public void testCompletionListsEveryCommandNameOnce() {
        List<String> lookups = complete("@command(<caret>)");

        assertOfferedOnce(lookups, "saveItem", "remove", "save", "store", "reset",
                "emptyName", "emptyArray");
        assertFalse("global command names must not be offered, got " + lookups,
                lookups.contains("broadcast") || lookups.contains("refreshAll"));
        assertFalse("blank names must not be offered, got " + lookups, lookups.contains(""));
        assertFalse("method names replaced by an alias must not be offered, got " + lookups,
                lookups.contains("persist"));
        assertFalse("raw annotation text must not be offered, got " + lookups,
                lookups.stream().anyMatch(name -> name.contains("{") || name.contains("Names.")));
    }

    public void testGlobalCommandCompletionListsEveryGlobalCommandNameOnce() {
        List<String> lookups = complete("@global-command(<caret>)");

        assertOfferedOnce(lookups, "broadcast", "refreshAll", "reloadAll", "announce");
        assertFalse("command names must not be offered, got " + lookups,
                lookups.contains("saveItem") || lookups.contains("save"));
        assertFalse("method names replaced by an alias must not be offered, got " + lookups,
                lookups.contains("refresh"));
        assertFalse("blank names must not be offered, got " + lookups, lookups.contains(""));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * @return the target of the reference at the caret, or null when it is unresolved;
     *         fails when there is no reference at all
     */
    private PsiElement resolve(String onClick) {
        configure(onClick);
        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        assertNotNull("expected a command reference at the caret in " + onClick, ref);
        return ref.resolve();
    }

    private List<String> complete(String onClick) {
        configure(onClick);
        myFixture.completeBasic();
        return myFixture.getLookupElementStrings();
    }

    private void configure(String onClick) {
        myFixture.configureByText("test" + fileCount++ + ".zul", String.format(PAGE, onClick));
    }

    private static void assertOfferedOnce(List<String> lookups, String... names) {
        assertNotNull("expected a completion list", lookups);
        for (String name : names) {
            assertEquals("'" + name + "' should be offered once, got " + lookups,
                    1, Collections.frequency(lookups, name));
        }
    }

    private static void assertMethod(String expectedName, PsiElement target) {
        assertTrue("expected the method " + expectedName + ", got " + target,
                target instanceof PsiMethod);
        assertEquals(expectedName, ((PsiMethod) target).getName());
    }
}

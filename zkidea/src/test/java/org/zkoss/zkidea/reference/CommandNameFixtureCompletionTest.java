package org.zkoss.zkidea.reference;

import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.List;

/**
 * Issue #103: command names offered inside {@code @command('...')}, through the real completion
 * pipeline and a real ViewModel class. A {@code @Command} with an explicit value is offered under
 * that value, not under its method name.
 */
public class CommandNameFixtureCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "public class OrderVM {\n" +
                "    @Command(\"submitOrder\") public void submit() {}\n" +
                "    @Command public void cancel() {}\n" +
                "}\n");
    }

    public void testExplicitCommandValue_isOfferedInsteadOfMethodName() {
        List<String> names = complete(
                "<window viewModel=\"@id('vm') @init('com.example.OrderVM')\">\n" +
                "  <button onClick=\"@command('<caret>')\"/>\n" +
                "</window>\n");

        assertTrue(names.toString(), names.containsAll(List.of("submitOrder", "cancel")));
        assertFalse(names.toString(), names.contains("submit"));
    }

    private List<String> complete(String zul) {
        myFixture.configureByText("test.zul", zul);
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }
}

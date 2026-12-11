package org.zkoss.zkidea.reference;

import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.Arrays;

/**
 * Issue #128: the text left behind after picking a command name, through the real completion
 * pipeline. A name typed without quotes gets them; a name typed inside quotes keeps the
 * existing ones and gets no second pair.
 */
public class CommandNameInsertFixtureTest extends LightJavaCodeInsightFixtureTestCase {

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
                "    @Command public void saveAll() {}\n" +
                "    @GlobalCommand public void refresh() {}\n" +
                "}\n");
    }

    public void testEmptyQuotedCommand_enterKeepsTheQuotes() {
        pick(zul("onClick=\"@command('<caret>')\""), "save", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("onClick=\"@command('save<caret>')\""));
    }

    public void testQuotedCommandPrefix_enterKeepsTheQuotes() {
        pick(zul("onClick=\"@command('sa<caret>')\""), "save", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("onClick=\"@command('save<caret>')\""));
    }

    public void testQuotedCommandWithTextAfterCaret_tabReplacesTheRestOfTheName() {
        pick(zul("onClick=\"@command('sa<caret>ve')\""), "saveAll", Lookup.REPLACE_SELECT_CHAR);

        myFixture.checkResult(zul("onClick=\"@command('saveAll<caret>')\""));
    }

    public void testQuotedCommandPrefix_typingTheClosingQuoteSelectsWithoutDoublingIt() {
        myFixture.configureByText("test.zul", zul("onClick=\"@command('sa<caret>')\""));
        myFixture.completeBasic();
        myFixture.type('\'');

        myFixture.checkResult(zul("onClick=\"@command('save'<caret>)\""));
    }

    public void testEmptyQuotedGlobalCommand_enterKeepsTheQuotes() {
        pick(zul("onClick=\"@global-command('<caret>')\""), "refresh", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("onClick=\"@global-command('refresh<caret>')\""));
    }

    public void testSaveBeforeCommand_enterKeepsTheQuotes() {
        pick(zul("value=\"@save(vm.name, before='sa<caret>')\""),
                "save", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("value=\"@save(vm.name, before='save<caret>')\""));
    }

    public void testSaveAfterCommand_enterKeepsTheQuotes() {
        pick(zul("value=\"@save(vm.name, after='sa<caret>')\""),
                "saveAll", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("value=\"@save(vm.name, after='saveAll<caret>')\""));
    }

    public void testBareCommandName_enterAddsTheQuotes() {
        pick(zul("onClick=\"@command(sa<caret>)\""), "save", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(zul("onClick=\"@command('save'<caret>)\""));
    }

    private static String zul(String attribute) {
        return "<window viewModel=\"@id('vm') @init('com.example.OrderVM')\">\n" +
               "  <textbox " + attribute + "/>\n" +
               "</window>\n";
    }

    private void pick(String zul, String commandName, char completionChar) {
        myFixture.configureByText("test.zul", zul);
        LookupElement[] items = myFixture.completeBasic();
        assertNotNull("expected a lookup with several commands", items);
        LookupElement item = Arrays.stream(items)
                .filter(element -> commandName.equals(element.getLookupString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(commandName + " not offered in "
                        + myFixture.getLookupElementStrings()));
        myFixture.getLookup().setCurrentItem(item);
        myFixture.finishLookup(completionChar);
    }
}

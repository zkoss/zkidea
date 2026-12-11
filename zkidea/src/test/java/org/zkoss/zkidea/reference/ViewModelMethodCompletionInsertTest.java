package org.zkoss.zkidea.reference;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Issue #129: the parentheses a ViewModel method item inserts in a binding expression, for each
 * way of picking the item. A ZUL attribute value neither pairs a typed {@code (} nor types over a
 * {@code )}, so a typed {@code (} goes in as typed and the user closes it, as without the lookup.
 */
public class ViewModelMethodCompletionInsertTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String NO_PARAMETERS = "hasPermission";
    private static final String ONE_PARAMETER = "hasPermit";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package com.example;\n" +
                "public class OrderVM {\n" +
                "    public boolean hasPermission() { return true; }\n" +
                "    public boolean hasPermit(String role) { return true; }\n" +
                "}\n");
    }

    public void testEnter_noParameters_putsCaretAfterParentheses() {
        pick("vm.hasPerm<caret>", NO_PARAMETERS);
        myFixture.type('\n');
        myFixture.checkResult(zul("vm.hasPermission()<caret>"));
    }

    public void testEnter_withParameters_putsCaretInsideParentheses() {
        pick("vm.hasPerm<caret>", ONE_PARAMETER);
        myFixture.type('\n');
        myFixture.checkResult(zul("vm.hasPermit(<caret>)"));
    }

    public void testTypedOpenParenthesis_noParameters_isInsertedOnce() {
        pick("vm.hasPerm<caret>", NO_PARAMETERS);
        myFixture.type("(");
        myFixture.checkResult(zul("vm.hasPermission(<caret>"));
    }

    public void testTypedParentheses_noParameters_giveOnePair() {
        pick("vm.hasPerm<caret>", NO_PARAMETERS);
        myFixture.type("()");
        myFixture.checkResult(zul("vm.hasPermission()<caret>"));
    }

    public void testTypedOpenParenthesis_withParameters_isInsertedOnce() {
        pick("vm.hasPerm<caret>", ONE_PARAMETER);
        myFixture.type("(");
        myFixture.checkResult(zul("vm.hasPermit(<caret>"));
    }

    public void testTypedCall_withParameters_givesOnePair() {
        pick("vm.hasPerm<caret>", ONE_PARAMETER);
        myFixture.type("('admin')");
        myFixture.checkResult(zul("vm.hasPermit('admin')<caret>"));
    }

    public void testNameTypedIntoOpenLookup_thenParentheses_giveOnePair() {
        myFixture.configureByText("test.zul", zul("vm.<caret>"));
        myFixture.completeBasic();
        for (char c : "hasPerm".toCharArray()) {
            myFixture.type(c);
        }
        select(NO_PARAMETERS);
        myFixture.type("()");
        myFixture.checkResult(zul("vm.hasPermission()<caret>"));
    }

    public void testEnter_beforeExistingParentheses_reusesThem() {
        pick("vm.hasPerm<caret>()", NO_PARAMETERS);
        myFixture.type('\n');
        myFixture.checkResult(zul("vm.hasPermission()<caret>"));
    }

    public void testEnter_withParametersBeforeExistingArguments_putsCaretInsideThem() {
        pick("vm.hasPerm<caret>('admin')", ONE_PARAMETER);
        myFixture.type('\n');
        myFixture.checkResult(zul("vm.hasPermit(<caret>'admin')"));
    }

    public void testTypedOpenParenthesis_beforeExistingParentheses_reusesThem() {
        pick("vm.hasPerm<caret>()", NO_PARAMETERS);
        myFixture.type("(");
        myFixture.checkResult(zul("vm.hasPermission()<caret>"));
    }

    public void testTypedComma_noParameters_followsTheCall() {
        pick("vm.hasPerm<caret>", NO_PARAMETERS);
        myFixture.type(",");
        myFixture.checkResult(zul("vm.hasPermission(),<caret>"));
    }

    public void testTypedComma_beforeExistingParentheses_isKept() {
        pick("vm.hasPerm<caret>()", NO_PARAMETERS);
        myFixture.type(",");
        myFixture.checkResult(zul("vm.hasPermission(),<caret>"));
    }

    private void pick(String expression, String methodName) {
        myFixture.configureByText("test.zul", zul(expression));
        myFixture.completeBasic();
        select(methodName);
    }

    /** Fails unless the lookup is open, so the next typed character picks the item. */
    private void select(String lookupString) {
        assertNotNull("the lookup is not open", myFixture.getLookup());
        for (LookupElement item : myFixture.getLookupElements()) {
            if (item.getLookupString().equals(lookupString)) {
                myFixture.getLookup().setCurrentItem(item);
                return;
            }
        }
        fail(lookupString + " is not offered: " + myFixture.getLookupElementStrings());
    }

    private static String zul(String loadExpression) {
        return "<window viewModel=\"@id('vm') @init('com.example.OrderVM')\">\n" +
               "    <button disabled=\"@load(" + loadExpression + ")\"/>\n" +
               "</window>\n";
    }
}

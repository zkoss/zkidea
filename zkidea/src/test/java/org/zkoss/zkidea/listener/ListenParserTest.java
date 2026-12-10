package org.zkoss.zkidea.listener;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #97 step 7: how {@link ListenParser} reads a {@code @Listen} value. ZK's
 * {@code Selectors.splitListenAnnotationValues} and {@code wireEventListeners0} are the
 * reference (design rule R5(c)).
 */
class ListenParserTest {

    private static final ListenParser.SelectorSpec.Simple ID_A =
            new ListenParser.SelectorSpec.Simple(null, "a");

    @Test
    void semicolonSeparatesClauses() {
        List<ListenParser.ListenClause> clauses = parse("onClick=#a; onOK=textbox");

        assertEquals(List.of(
                new ListenParser.ListenClause("onClick", "#a", List.of(ID_A)),
                new ListenParser.ListenClause("onOK", "textbox",
                        List.of(new ListenParser.SelectorSpec.Simple("textbox", null)))),
                clauses);
    }

    @Test
    void clauseWithoutEventListensToOnClick() {
        assertEquals(List.of(new ListenParser.ListenClause("onClick", "#a", List.of(ID_A))),
                parse(" #a "));
    }

    @Test
    void priorityIsNotPartOfTheEventName() {
        assertEquals("onClick", parse("onClick(10)=#a").get(0).event());
    }

    @Test
    void commaListsSeveralSelectors() {
        ListenParser.ListenClause clause = parse("onClick=#a, button").get(0);

        assertEquals("#a, button", clause.selectorText());
        assertEquals(List.of(ID_A, new ListenParser.SelectorSpec.Simple("button", null)),
                clause.selectors());
    }

    @Test
    void typeWithIdIsSimple() {
        assertEquals(List.of(new ListenParser.SelectorSpec.Simple("button", "save")),
                parse("onClick=button#save").get(0).selectors());
    }

    @Test
    void quotesKeepSemicolonsAndEqualsInsideAClause() {
        List<ListenParser.ListenClause> clauses = parse("onClick=button[label='a;b=c']; onOK=#a");

        assertEquals(2, clauses.size());
        assertEquals("button[label='a;b=c']", clauses.get(0).selectorText());
        assertEquals(List.of(new ListenParser.SelectorSpec.Complex("button[label='a;b=c']")),
                clauses.get(0).selectors());
    }

    @Test
    void escapedQuoteDoesNotEndTheQuote() {
        List<ListenParser.ListenClause> clauses = parse("onClick=button[label='a\\';b']; onOK=#a");

        assertEquals(2, clauses.size());
        assertEquals("button[label='a\\';b']", clauses.get(0).selectorText());
    }

    @Test
    void bracketsKeepEqualsButNotSemicolonsAsZkDoes() {
        List<ListenParser.ListenClause> clauses = parse("onClick=button[label=a]; onOK=#a");

        assertEquals(2, clauses.size());
        assertEquals("button[label=a]", clauses.get(0).selectorText());
    }

    @Test
    void everyOtherSelectorFormIsComplex() {
        for (String selector : List.of("window > button", "window button", ".primary",
                "button:first-child", "*", "#host::shadow", "#a\\.b", "button.primary",
                "#a + #b", "#a ~ #b")) {
            assertEquals(List.of(new ListenParser.SelectorSpec.Complex(selector)),
                    parse("onClick=" + selector).get(0).selectors(), selector);
        }
    }

    @Test
    void complexMemberOfACommaListStaysComplex() {
        assertEquals(List.of(ID_A, new ListenParser.SelectorSpec.Complex("div > button")),
                parse("onClick=#a, div > button").get(0).selectors());
    }

    @Test
    void emptyMemberOfACommaListIsComplex() {
        assertEquals(List.of(ID_A, new ListenParser.SelectorSpec.Complex("")),
                parse("onClick=#a,").get(0).selectors());
    }

    @Test
    void trailingClauseWithoutSelectorIsDroppedAsZkDoes() {
        assertEquals(List.of(new ListenParser.ListenClause("onClick", "#a", List.of(ID_A))),
                parse("onClick=#a; onOK="));
    }

    @Test
    void valuesZkRejectsHaveNoClauses() {
        for (String value : List.of("onClick=#a=#b", "click=#a", "onClick=#a;;onOK=#b",
                "onClick=; onOK=#b")) {
            assertTrue(ListenParser.parse(value).isEmpty(), value);
        }
    }

    private static List<ListenParser.ListenClause> parse(String value) {
        return ListenParser.parse(value).orElseThrow();
    }
}

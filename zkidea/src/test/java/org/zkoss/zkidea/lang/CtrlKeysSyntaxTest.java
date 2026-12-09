package org.zkoss.zkidea.lang;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Issue #95: the rules {@link CtrlKeysSyntax#check} applies to a {@code ctrlKeys} value.
 * ZK's client parser ({@code zul.Widget#setCtrlKeys}) is the reference; where it stops at the
 * first error, this check reports one problem per invalid token and keeps scanning.
 */
class CtrlKeysSyntaxTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "^k^h#f1@x%s$#down",
            "^K",
            "#F1",
            "#Home",
            "^0@9%z",
            "#home#end#ins#del#left#right#up#down#pgup#pgdn#bak#tab#space",
            "#f1#f2#f3#f4#f5#f6#f7#f8#f9#f10#f11#f12",
            "$#f1",
            "^@k",
            "^$a",
            "@load(vm.keys)",
            "  @init(vm.keys)",
            "@load (vm.keys)",
            "@global-command('x')",
            "${keys}",
            "^k${more}",
    })
    void validOrDynamicValue_hasNoProblem(String value) {
        assertEquals(List.of(), CtrlKeysSyntax.check(value));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "$a       | $a      | Shift ($) supports only navigation keys",
            "#f13     | #f13    | Unknown navigation key \"#f13\"",
            "#f0      | #f0     | Unknown navigation key \"#f0\"",
            "#pageup  | #pageup | Unknown navigation key \"#pageup\"",
            "#homex   | #homex  | Unknown navigation key \"#homex\"",
            "^#pageup | ^#pageup | Unknown navigation key \"#pageup\"",
            "^        | ^       | \"^\" is missing a key",
            "k        | k       | \"k\" needs a modifier",
            "^^k      | ^^k     | Repeated modifier in \"^^k\"",
            "#        | #       | \"#\" needs a navigation key name",
            "-        | -       | Unexpected character \"-\"",
            "^k(      | (       | Unexpected character \"(\"",
    })
    void invalidToken_isReportedOverItsWholeText(String value, String token, String reason) {
        List<CtrlKeysSyntax.Problem> problems = CtrlKeysSyntax.check(value);

        assertEquals(1, problems.size(), () -> "problems: " + problems);
        CtrlKeysSyntax.Problem problem = problems.get(0);
        assertEquals(token, value.substring(problem.start(), problem.end()));
        assertTrue(problem.message().contains(reason), problem.message());
    }

    @Test
    void characterOutsideBmp_isOneToken() {
        String value = "^\uD83D\uDE00";

        assertEquals(List.of(new CtrlKeysSyntax.Problem(0, 3, "Unexpected character \"\uD83D\uDE00\"")),
                CtrlKeysSyntax.check(value));
    }

    @Test
    void danglingModifierAfterValidKey_isReportedAtTheEnd() {
        List<CtrlKeysSyntax.Problem> problems = CtrlKeysSyntax.check("^k@");

        assertEquals(List.of(new CtrlKeysSyntax.Problem(2, 3, "\"@\" is missing a key")), problems);
    }

    @Test
    void everyInvalidToken_isReported() {
        String value = "^k k$a#pageup^h";

        List<String> tokens = CtrlKeysSyntax.check(value).stream()
                .map(problem -> value.substring(problem.start(), problem.end()))
                .toList();

        assertEquals(List.of(" ", "k", "$a", "#pageup"), tokens);
    }

    @Test
    void spaceAfterModifier_joinsTheModifierToken() {
        List<CtrlKeysSyntax.Problem> problems = CtrlKeysSyntax.check("^ k");

        assertEquals(List.of(
                        new CtrlKeysSyntax.Problem(0, 2, "Unexpected character \" \""),
                        new CtrlKeysSyntax.Problem(2, 3, "\"k\" needs a modifier (^, @, $, %) or #")),
                problems);
    }

    @Test
    void navigationKeys_matchZkParser() {
        assertEquals(List.of(
                        "home", "end", "ins", "del", "left", "right", "up", "down", "pgup", "pgdn",
                        "bak", "tab", "space",
                        "f1", "f2", "f3", "f4", "f5", "f6", "f7", "f8", "f9", "f10", "f11", "f12"),
                List.copyOf(CtrlKeysSyntax.NAVIGATION_KEYS));
    }
}

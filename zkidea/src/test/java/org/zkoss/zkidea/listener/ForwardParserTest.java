package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.openapi.util.TextRange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #97 step 4: how {@link ForwardParser} reads a {@code forward} attribute value. ZK's
 * {@code ComponentsCtrl.applyForward} is the reference (design rule R8).
 */
class ForwardParserTest {

    @Test
    void itemWithoutEqualsForwardsOnClickToTheDefaultTarget() {
        ForwardParser.ForwardSpec spec = single("onSave");

        assertEquals("onClick", spec.orgEvent());
        assertNull(spec.path());
        assertEquals("onSave", spec.targetEvent());
    }

    @Test
    void eventWithoutPathForwardsToTheDefaultTarget() {
        ForwardParser.ForwardSpec spec = single("onOK=onCancel");

        assertEquals("onOK", spec.orgEvent());
        assertNull(spec.path());
        assertEquals("onCancel", spec.targetEvent());
    }

    @Test
    void commaSeparatesItems() {
        List<ForwardParser.ForwardSpec> specs = ForwardParser.parse("a=b.c, d=e.f");

        assertEquals(2, specs.size());
        assertSpec(specs.get(0), "a", "b", "c");
        assertSpec(specs.get(1), "d", "e", "f");
    }

    @Test
    void commaInsideEventDataDoesNotSeparateAndDataIsDropped() {
        assertSpec(single("onClick=lb.onDel('x,y')"), "onClick", "lb", "onDel");
    }

    @Test
    void pathWithElIsMarked() {
        ForwardParser.ForwardSpec spec = single("onClick=${x}.onY");

        assertEquals("${x}", spec.path().text());
        assertTrue(spec.path().isEl());
        assertEquals("onY", spec.targetEvent());
    }

    @Test
    void dotInsideElDoesNotEndThePath() {
        assertSpec(single("onClick=${a.b}.onY"), "onClick", "${a.b}", "onY");
    }

    @Test
    void slashSeparatedPathIsKept() {
        ForwardParser.ForwardSpec spec = single("onClick=w1/w2.onY");

        assertSpec(spec, "onClick", "w1/w2", "onY");
        assertFalse(spec.path().isEl());
    }

    @Test
    void selfIsAPath() {
        assertSpec(single("onClick=self.onY"), "onClick", "self", "onY");
    }

    @Test
    void emptyTargetKeepsTheOriginalEvent() {
        ForwardParser.ForwardSpec spec = single("onOK=");

        assertEquals("onOK", spec.orgEvent());
        assertNull(spec.path());
        assertEquals("onOK", spec.targetEvent());
    }

    @Test
    void quotedTargetIsUnquoted() {
        assertSpec(single("onOK='win.onSubmit'"), "onOK", "win", "onSubmit");
    }

    @Test
    void commaInsideQuotesDoesNotSeparate() {
        List<ForwardParser.ForwardSpec> specs =
                ForwardParser.parse("onSelect='lst.onPick(a,b)', onOK=win.onSubmit");

        assertEquals(2, specs.size());
        assertSpec(specs.get(0), "onSelect", "lst", "onPick");
        assertSpec(specs.get(1), "onOK", "win", "onSubmit");
    }

    @Test
    void pathRangeCoversThePathInTheValue() {
        String value = "onClick = win.onSubmit, onOK=lst.onDel";

        List<ForwardParser.ForwardSpec> specs = ForwardParser.parse(value);

        assertEquals("win", rangeText(value, specs.get(0).path().range()));
        assertEquals("lst", rangeText(value, specs.get(1).path().range()));
    }

    @Test
    void blankValueHasNoItems() {
        assertEquals(List.of(), ForwardParser.parse(" "));
        assertEquals(List.of(), ForwardParser.parse(" , "));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static ForwardParser.ForwardSpec single(String value) {
        List<ForwardParser.ForwardSpec> specs = ForwardParser.parse(value);
        assertEquals(1, specs.size(), "expected one item in " + value + ", got " + specs);
        return specs.get(0);
    }

    private static void assertSpec(ForwardParser.ForwardSpec spec,
                                   String orgEvent, String path, String targetEvent) {
        assertEquals(orgEvent, spec.orgEvent());
        assertEquals(path, spec.path().text());
        assertEquals(targetEvent, spec.targetEvent());
    }

    private static String rangeText(String value, TextRange range) {
        return range.substring(value);
    }
}

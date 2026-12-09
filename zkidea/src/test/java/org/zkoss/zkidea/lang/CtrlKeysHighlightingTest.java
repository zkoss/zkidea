package org.zkoss.zkidea.lang;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Issue #95: an invalid {@code ctrlKeys} token gets a warning over exactly that token.
 * Runs the real highlighting pipeline, so it checks what the user sees in the editor.
 */
public class CtrlKeysHighlightingTest extends BasePlatformTestCase {

    public void testValidSequence_noWarning() {
        assertNoWarning("test.zul", "<window ctrlKeys=\"^k^h#f1@x%s$#down\"/>");
    }

    public void testUpperCaseLetter_noWarning() {
        assertNoWarning("test.zul", "<window ctrlKeys=\"^K\"/>");
    }

    public void testShiftLetter_warns() {
        assertWarningsOn("<window ctrlKeys=\"$a\"/>", "$a");
        assertTrue(warnings().get(0).getDescription().contains("Shift ($) supports only navigation keys"));
    }

    public void testUnknownNavigationKeys_warn() {
        assertWarningsOn("<window ctrlKeys=\"#f13\"/>", "#f13");
        assertWarningsOn("<window ctrlKeys=\"#pageup\"/>", "#pageup");
        assertTrue(warnings().get(0).getDescription().contains("Unknown navigation key \"#pageup\""));
    }

    public void testDanglingModifier_warns() {
        assertWarningsOn("<window ctrlKeys=\"^\"/>", "^");
        assertWarningsOn("<window ctrlKeys=\"^k@\"/>", "@");
    }

    public void testKeyWithoutModifier_warns() {
        assertWarningsOn("<window ctrlKeys=\"k\"/>", "k");
        assertTrue(warnings().get(0).getDescription().contains("\"k\" needs a modifier"));
    }

    public void testBindingAndEl_skipped() {
        assertNoWarning("test.zul", "<window viewModel=\"@id('vm')\" ctrlKeys=\"@load(vm.keys)\"/>");
        assertNoWarning("test.zul", "<window ctrlKeys=\"${keys}\"/>");
    }

    public void testCheckedOnAnyComponent() {
        assertWarningsOn("<borderlayout ctrlKeys=\"k\"/>", "k");
        assertWarningsOn("<window ctrlKeys=\"k\"/>", "k");
        assertWarningsOn("<textbox ctrlKeys=\"k\"/>", "k");
    }

    public void testCheckedInZulNamespace() {
        assertWarningsOn("<zk xmlns=\"http://www.zkoss.org/2005/zul\"><window ctrlKeys=\"k\"/></zk>", "k");
    }

    public void testRepeatedModifier_unnamedKey_andTrailingName_warn() {
        assertWarningsOn("<window ctrlKeys=\"^^k\"/>", "^^k");
        assertWarningsOn("<window ctrlKeys=\"#homex\"/>", "#homex");
        assertWarningsOn("<window ctrlKeys=\"^k#\"/>", "#");
    }

    public void testEveryInvalidToken_warns() {
        assertWarningsOn("<window ctrlKeys=\"^kk$a#home\"/>", "k", "$a");
    }

    public void testZulShorthandNamespace_checked() {
        assertWarningsOn("<zk xmlns=\"zul\"><window ctrlKeys=\"k\"/></zk>", "k");
    }

    public void testUserDefinedAttributeOnDirectiveElement_notChecked() {
        assertNoWarning("test.zul", "<window><custom-attributes ctrlKeys=\"Save shortcut\"/></window>");
        assertNoWarning("test.zul", "<window><variables ctrlKeys=\"Save shortcut\"/></window>");
    }

    public void testCharacterReference_notChecked() {
        assertNoWarning("test.zul", "<window ctrlKeys=\"&#94;k\"/>");
    }

    public void testNonZulNamespaceTag_notChecked() {
        assertNoWarning("test.zul", "<zk xmlns:n=\"native\"><n:div ctrlKeys=\"k\"/></zk>");
    }

    public void testNonZulFile_notChecked() {
        assertNoWarning("test.xml", "<window ctrlKeys=\"k\"/>");
    }

    private void assertNoWarning(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        assertEquals("", describe(warnings()));
    }

    /** Asserts that the warnings cover exactly {@code tokens}, in order, within the value. */
    private void assertWarningsOn(String zul, String... tokens) {
        myFixture.configureByText("test.zul", zul);
        String text = myFixture.getEditor().getDocument().getText();
        List<String> covered = warnings().stream()
                .map(info -> text.substring(info.getStartOffset(), info.getEndOffset()))
                .collect(Collectors.toList());
        assertEquals(describe(warnings()), List.of(tokens), covered);
        int valueStart = text.indexOf("ctrlKeys=\"") + "ctrlKeys=\"".length();
        assertTrue("warning outside the value", warnings().get(0).getStartOffset() >= valueStart);
    }

    private List<HighlightInfo> warnings() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.WARNING)
                .collect(Collectors.toList());
    }

    private static String describe(List<HighlightInfo> infos) {
        return infos.stream().map(HighlightInfo::getDescription).collect(Collectors.joining("; "));
    }
}

package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for {@code @Listen} methods of a {@code SelectorComposer} (issue #97 step 8,
 * S5, design rule R5): a lone {@code #id} or {@code tag#id} selects a fellow of the applied
 * tag's ID space, anything else is matched over the applied tag's subtree, complex selectors
 * and misses that run-time content may explain are undetermined, and the remaining misses are
 * reported as unmatched selectors.
 */
public class ListenSelectorMatchTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String APPLY = " apply=\"com.example.OrderComposer\"";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkComposerStubs.addTo(myFixture);
        myFixture.addClass("package com.example;\n" +
                           "public class Names {\n" +
                           "    public static final String SAVE = \"onClick=#save\";\n" +
                           "    public static final String SAVE_ID = \"save\";\n" +
                           "}\n");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Fellow mode: a lone #id or tag#id
    // ─────────────────────────────────────────────────────────────────────────

    public void testIdSelectsASiblingOutsideTheSubtreeInTheSameSpace() {
        addComposer("@Listen(\"onClick=#save\") public void doSave() { }");
        configure("<window id=\"win\">\n" +
                  "    <div id=\"form\"" + APPLY + "/>\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("save"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.LISTEN, entry.source());
        assertSame(method("doSave"), entry.target());
        assertTrue(entry.determined());
        assertEquals("@Listen #save", entry.detail());
        assertEmpty(model().entriesOf(tag("form")));
    }

    public void testLoneIdDoesNotSelectInsideANestedWindow() {
        addComposer("@Listen(\"onClick=#x\") public void doX() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <window id=\"inner\">\n" +
                  "        <button id=\"x\"/>\n" +
                  "    </window>\n" +
                  "</window>\n");

        assertEmpty(model().entriesOf(tag("x")));
        assertEquals(1, model().unmatchedSelectors().size());
    }

    public void testIdSelectsTheAppliedTagItself() {
        addComposer("@Listen(\"onOK=#win\") public void doOk() { }");
        configure("<window id=\"win\"" + APPLY + "/>\n");

        assertEquals("onOK", single(tag("win")).event());
    }

    public void testTypeAndIdWithAnotherTypeSelectsNothing() {
        addComposer("@Listen(\"onClick=button#save\") public void doSave() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <toolbarbutton id=\"save\"/>\n" +
                  "</window>\n");

        assertEmpty(model().entriesOf(tag("save")));
        assertEquals("button#save", model().unmatchedSelectors().get(0).selector());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Traversal mode: a tag or a comma list
    // ─────────────────────────────────────────────────────────────────────────

    public void testCommaListSelectsInsideNestedWindowsOfTheSubtreeOnly() {
        addComposer("@Listen(\"onClick=#a, #b\") public void doAb() { }");
        configure("<window id=\"outer\">\n" +
                  "    <div id=\"form\"" + APPLY + ">\n" +
                  "        <window id=\"inner\">\n" +
                  "            <button id=\"a\"/>\n" +
                  "        </window>\n" +
                  "    </div>\n" +
                  "    <button id=\"b\"/>\n" +
                  "</window>\n");

        assertEquals("@Listen #a, #b", single(tag("a")).detail());
        assertEmpty(model().entriesOf(tag("b")));
    }

    public void testTagSelectsAcrossNestedWindowsAndTheAppliedTag() {
        addComposer("@Listen(\"onClick=window\") public void doWindow() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <window id=\"inner\"/>\n" +
                  "</window>\n");

        assertEquals("onClick", single(tag("win")).event());
        assertEquals("onClick", single(tag("inner")).event());
    }

    public void testTypeMatchesIgnoringCase() {
        addComposer("@Listen(\"onClick=Button\") public void doButton() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertEquals(ListenerSource.LISTEN, single(tag("btn")).source());
    }

    public void testTemplateContentIsNotSelected() {
        addComposer("@Listen(\"onClick=button\") public void doButton() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <listbox>\n" +
                  "        <template name=\"model\"><listitem><listcell>\n" +
                  "            <button id=\"btn\"/>\n" +
                  "        </listcell></listitem></template>\n" +
                  "    </listbox>\n" +
                  "</window>\n");

        assertEmpty(model().entriesOf(tag("btn")));
        assertFalse(single(tag("win")).determined());
        assertEmpty(model().unmatchedSelectors());
    }

    public void testNativeTagIsNotSelected() {
        addComposer("@Listen(\"onClick=#nb\") public void doId() { }\n" +
                    "@Listen(\"onClick=button\") public void doType() { }");
        configure("<window id=\"win\" xmlns:n=\"native\"" + APPLY + ">\n" +
                  "    <n:button id=\"nb\"/>\n" +
                  "</window>\n");

        assertEmpty(model().entriesOf(tag("nb")));
        assertEquals(2, model().unmatchedSelectors().size());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Which methods count
    // ─────────────────────────────────────────────────────────────────────────

    public void testListenOfAComposerThatIsNoSelectorComposerIsIgnored() {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "import org.zkoss.zk.ui.util.GenericForwardComposer;\n" +
                           "public class OrderComposer extends GenericForwardComposer {\n" +
                           "    @Listen(\"onClick=#save\") public void doSave() { }\n" +
                           "}\n");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        assertTrue(model().entriesByTag().isEmpty());
        assertEmpty(model().unmatchedSelectors());
    }

    public void testNonPublicAndStaticMethodsAreSkipped() {
        addComposer("@Listen(\"onClick=#save\") protected void doProtected() { }\n" +
                    "@Listen(\"onClick=#save\") public static void doStatic() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        assertTrue(model().entriesByTag().isEmpty());
        assertEmpty(model().unmatchedSelectors());
    }

    public void testOverridingMethodIsListedOnceAndOnlyWithItsOwnListen() {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "public class BaseComposer extends SelectorComposer {\n" +
                           "    @Listen(\"onClick=#save\") public void doSave() { }\n" +
                           "    @Listen(\"onClick=#save\") public void doCancel() { }\n" +
                           "}\n");
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "public class OrderComposer extends BaseComposer {\n" +
                           "    @Listen(\"onClick=#save\") public void doSave() { }\n" +
                           "    public void doCancel() { }\n" +
                           "}\n");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        assertSame(method("doSave"), single(tag("save")).target());
    }

    public void testConstantExpressionValuesAreEvaluated() {
        addComposer("@Listen(Names.SAVE) public void doSave() { }\n" +
                    "@Listen(\"onOK=#\" + Names.SAVE_ID) public void doOk() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        assertEquals(List.of("onClick", "onOK"),
                model().entriesOf(tag("save")).stream().map(ListenerEntry::event).toList());
    }

    public void testValueThatCannotBeEvaluatedIsUndeterminedOnTheAppliedTag() {
        addComposer("@Listen(Names.MISSING) public void doSave() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("win"));

        assertNull(entry.event());
        assertEquals(ListenerSource.LISTEN, entry.source());
        assertFalse(entry.determined());
        assertSame(method("doSave"), entry.target());
        assertEmpty(model().entriesOf(tag("save")));
        assertEmpty(model().unmatchedSelectors());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Complex selectors and misses
    // ─────────────────────────────────────────────────────────────────────────

    public void testComplexSelectorIsOneUndeterminedEntryOnTheAppliedTag() {
        addComposer("@Listen(\"onClick=#win > button\") public void doButton() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.LISTEN, entry.source());
        assertFalse(entry.determined());
        assertSame(method("doButton"), entry.target());
        assertEquals("@Listen #win > button", entry.detail());
        assertEmpty(model().entriesOf(tag("btn")));
        assertEmpty(model().unmatchedSelectors());
    }

    public void testMissWithRunTimeContentInScopeIsUndeterminedAndNotUnmatched() {
        addComposer("@Listen(\"onClick=#sav\") public void doSave() { }\n" +
                    "@Listen(\"onClick=textbox\") public void doText() { }");
        for (String content : List.of("<include src=\"part.zul\"/>",
                "<listbox><template name=\"model\"><listitem/></template></listbox>",
                "<groupbox fulfill=\"onOpen\"><button/></groupbox>")) {
            configure("<window id=\"win\"" + APPLY + ">\n" +
                      "    " + content + "\n" +
                      "</window>\n");

            List<ListenerEntry> entries = model().entriesOf(tag("win"));

            assertEquals(content, 2, entries.size());
            assertTrue(content, entries.stream().noneMatch(ListenerEntry::determined));
            assertEmpty(content, model().unmatchedSelectors());
        }
    }

    public void testMissWithAComputedIdInScopeIsUndeterminedAndNotUnmatched() {
        addComposer("@Listen(\"onClick=#sav\") public void doSave() { }\n" +
                    "@Listen(\"onClick=#sav, #other\") public void doBoth() { }");
        configure("<window id=\"win\">\n" +
                  "    <div id=\"form\"" + APPLY + ">\n" +
                  "        <button id=\"${name}\"/>\n" +
                  "    </div>\n" +
                  "</window>\n");

        List<ListenerEntry> entries = model().entriesOf(tag("form"));

        assertEquals(2, entries.size());
        assertTrue(entries.stream().noneMatch(ListenerEntry::determined));
        assertEmpty(model().unmatchedSelectors());
    }

    public void testMissOfAComposerThatRegistersListenersInCodeIsUndetermined() {
        addComposer("@Listen(\"onClick=#sav\") public void doSave() { }\n" +
                    "public void wire(org.zkoss.zk.ui.Component comp) {\n" +
                    "    comp.addEventListener(\"onX\", null);\n" +
                    "}");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        List<ListenerEntry> entries = model().entriesOf(tag("win"));

        assertEquals(List.of(ListenerSource.LISTEN, ListenerSource.PROGRAMMATIC),
                entries.stream().map(ListenerEntry::source).toList());
        assertTrue(entries.stream().noneMatch(ListenerEntry::determined));
        assertEmpty(model().unmatchedSelectors());
    }

    public void testMissWithoutRunTimeContentIsAnUnmatchedSelector() {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.util.GenericComposer;\n" +
                           "public class AuditComposer extends GenericComposer { }\n");
        addComposer("@Listen(\"onClick=#sav\") public void submit() { }");
        configure("<window id=\"win\"" +
                  " apply=\"com.example.AuditComposer, com.example.OrderComposer\">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        List<UnmatchedSelector> unmatched = model().unmatchedSelectors();

        assertEquals(1, unmatched.size());
        assertSame(tag("win").getAttribute("apply").getValueElement(), unmatched.get(0).apply());
        assertEquals("com.example.OrderComposer",
                unmatched.get(0).classRange().substring(unmatched.get(0).apply().getText()));
        assertSame(method("submit"), unmatched.get(0).method());
        assertEquals("#sav", unmatched.get(0).selector());
        assertTrue(model().entriesByTag().isEmpty());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Popup
    // ─────────────────────────────────────────────────────────────────────────

    public void testRowShowsTheSelectorAndTheMethod() {
        addComposer("@Listen(\"onClick=#save\") public void doSave() { }");
        configure("<window id=\"win\"" + APPLY + ">\n" +
                  "    <button id=\"save\"/>\n" +
                  "</window>\n");

        assertEquals("onClick  @Listen #save  → OrderComposer.doSave()",
                EventListenerPopup.rows(tag("save"), model()).get(0).text());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void addComposer(String body) {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "public class OrderComposer extends SelectorComposer {\n" +
                           body + "\n" +
                           "}\n");
    }

    private PsiMethod method(String name) {
        PsiClass composer = myFixture.findClass("com.example.OrderComposer");
        return composer.findMethodsByName(name, false)[0];
    }

    private void configure(String zul) {
        myFixture.configureByText("page.zul", zul);
    }

    private ZulListenerModel model() {
        return ZulListenerModel.of((XmlFile) myFixture.getFile());
    }

    private ListenerEntry single(XmlTag tag) {
        List<ListenerEntry> entries = model().entriesOf(tag);
        assertEquals("expected one listener, got " + entries, 1, entries.size());
        return entries.get(0);
    }

    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }
}

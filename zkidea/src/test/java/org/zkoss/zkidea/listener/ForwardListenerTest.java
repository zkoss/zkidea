package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for {@code forward} listeners (issue #97 step 5, S4): where each forward goes
 * (design rule R9), which forwards cannot be resolved, and the popup rows that follow a forward
 * to the listeners of its target.
 */
public class ForwardListenerTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String VIEW_MODEL = "@id('vm') @init('com.example.OrderViewModel')";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "public class OrderViewModel {\n" +
                "    @Command public void submit() { }\n" +
                "}\n");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Targets
    // ─────────────────────────────────────────────────────────────────────────

    public void testDefaultTargetIsTheEnclosingWindow() {
        configure("<window id=\"win\">\n" +
                  "    <div>\n" +
                  "        <button id=\"btn\" forward=\"onSave\"/>\n" +
                  "    </div>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.FORWARD, entry.source());
        assertSame(tag("win"), entry.target());
        assertEquals(new ForwardTarget(tag("win"), "onSave"), entry.forwardTo());
        assertTrue(entry.determined());
        assertEquals("forward → win.onSave", entry.detail());
    }

    public void testDefaultTargetOfAWindowIsItself() {
        configure("<window id=\"outer\">\n" +
                  "    <window id=\"inner\" forward=\"onOK=onSubmit\"/>\n" +
                  "</window>\n");

        assertEquals(new ForwardTarget(tag("inner"), "onSubmit"), single(tag("inner")).forwardTo());
    }

    public void testDefaultTargetWithoutIdIsLabelledByItsTagName() {
        configure("<window>\n" +
                  "    <button id=\"btn\" forward=\"onSave\"/>\n" +
                  "</window>\n");

        assertEquals("forward → <window>.onSave", single(tag("btn")).detail());
    }

    public void testSpaceOwnerOfThePageIsUndetermined() {
        configure("<div>\n" +
                  "    <button id=\"btn\" forward=\"onClick=spaceOwner.onPress\"/>\n" +
                  "</div>\n");

        assertFalse(single(tag("btn")).determined());
        assertEmpty(model().unresolvedForwards());
    }

    public void testDefaultTargetWithoutWindowIsTheTopmostAncestor() {
        configure("<zk>\n" +
                  "    <vlayout id=\"top\">\n" +
                  "        <div>\n" +
                  "            <button id=\"btn\" forward=\"onSave\"/>\n" +
                  "        </div>\n" +
                  "    </vlayout>\n" +
                  "</zk>\n");

        assertSame(tag("top"), single(tag("btn")).target());
    }

    public void testTargetInTheSameSpaceResolves() {
        configure("<window id=\"win\">\n" +
                  "    <listbox id=\"lst\"/>\n" +
                  "    <button id=\"btn\" forward=\"onClick=lst.onDelete\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(new ForwardTarget(tag("lst"), "onDelete"), entry.forwardTo());
        assertEquals("forward → lst.onDelete", entry.detail());
        assertEmpty(model().unresolvedForwards());
    }

    public void testTargetOnlyInAnOuterSpaceResolves() {
        configure("<window id=\"outer\">\n" +
                  "    <listbox id=\"lst\"/>\n" +
                  "    <window id=\"inner\">\n" +
                  "        <button id=\"btn\" forward=\"onClick=lst.onDelete\"/>\n" +
                  "    </window>\n" +
                  "</window>\n");

        assertSame(tag("lst"), single(tag("btn")).target());
    }

    public void testIdOnlyInsideANestedWindowIsNotFound() {
        configure("<window id=\"outer\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=lst.onDelete\"/>\n" +
                  "    <window id=\"inner\">\n" +
                  "        <listbox id=\"lst\"/>\n" +
                  "    </window>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));
        List<UnresolvedForward> unresolved = model().unresolvedForwards();

        assertNull(entry.target());
        assertNull(entry.forwardTo());
        assertFalse(entry.determined());
        assertEquals(1, unresolved.size());
        assertEquals("lst", unresolved.get(0).path());
        assertSame(tag("btn").getAttribute("forward").getValueElement(),
                unresolved.get(0).forward());
        assertEquals("lst", nameText(unresolved.get(0)));
    }

    public void testSlashPathResolvesInTheNamedSpace() {
        configure("<window id=\"outer\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=inner/lst.onDelete\"/>\n" +
                  "    <window id=\"inner\">\n" +
                  "        <listbox id=\"lst\"/>\n" +
                  "    </window>\n" +
                  "</window>\n");

        assertSame(tag("lst"), single(tag("btn")).target());
    }

    public void testMissingNameAfterSlashIsNotFound() {
        configure("<window id=\"outer\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=inner/nosuch.onDelete\"/>\n" +
                  "    <window id=\"inner\"/>\n" +
                  "</window>\n");

        assertEquals("nosuch", nameText(model().unresolvedForwards().get(0)));
    }

    public void testNameAfterAComponentThatOwnsNoSpaceIsNotFound() {
        configure("<window id=\"win\">\n" +
                  "    <div id=\"box\">\n" +
                  "        <label id=\"lbl\"/>\n" +
                  "    </div>\n" +
                  "    <button id=\"btn\" forward=\"onClick=box/lbl.onX\"/>\n" +
                  "</window>\n");

        assertNull(single(tag("btn")).target());
        assertEquals("lbl", nameText(model().unresolvedForwards().get(0)));
    }

    public void testElTargetIsUndeterminedAndNotReported() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=${target}.onDelete\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertFalse(entry.determined());
        assertNull(entry.forwardTo());
        assertEquals("forward → ${target}.onDelete", entry.detail());
        assertEmpty(model().unresolvedForwards());
    }

    public void testSelfAndSpaceOwnerResolveStatically() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"selfBtn\" forward=\"onClick=self.onPress\"/>\n" +
                  "    <button id=\"ownerBtn\" forward=\"onClick=spaceOwner.onPress\"/>\n" +
                  "</window>\n");

        assertSame(tag("selfBtn"), single(tag("selfBtn")).target());
        assertSame(tag("win"), single(tag("ownerBtn")).target());
    }

    public void testPathsZkResolvesAtRunTimeAreUndeterminedAndNotReported() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"absolute\" forward=\"onClick=/win.onX\"/>\n" +
                  "    <button id=\"parent\" forward=\"onClick=../win.onX\"/>\n" +
                  "    <button id=\"implicit\" forward=\"onClick=page.onX\"/>\n" +
                  "</window>\n");

        for (String id : List.of("absolute", "parent", "implicit")) {
            assertFalse(id, single(tag(id)).determined());
        }
        assertEmpty(model().unresolvedForwards());
    }

    public void testUnknownNameIsNotReportedWhenThePageCanDefineItAtRunTime() {
        assertNotReported("<window>\n" +
                          "    <zscript>Object lst = null;</zscript>\n" +
                          "    <button forward=\"onClick=lst.onDelete\"/>\n" +
                          "</window>\n");
        assertNotReported("<?variable-resolver class=\"com.example.Resolver\"?>\n" +
                          "<window>\n" +
                          "    <button forward=\"onClick=lst.onDelete\"/>\n" +
                          "</window>\n");
        assertNotReported("<window>\n" +
                          "    <custom-attributes lst=\"${x}\"/>\n" +
                          "    <div>\n" +
                          "        <button forward=\"onClick=lst.onDelete\"/>\n" +
                          "    </div>\n" +
                          "</window>\n");
        assertNotReported("<window>\n" +
                          "    <variables lst=\"${x}\"/>\n" +
                          "    <button forward=\"onClick=lst.onDelete\"/>\n" +
                          "</window>\n");
    }

    public void testNameMissingFromASpaceWithRunTimeContentIsNotReported() {
        assertNotReported("<window>\n" +
                          "    <include id=\"inc\" src=\"part.zul\"/>\n" +
                          "    <button forward=\"onClick=inc/lst.onDelete\"/>\n" +
                          "</window>\n");
        assertNotReported("<window>\n" +
                          "    <listbox>\n" +
                          "        <template name=\"model\">\n" +
                          "            <listitem>\n" +
                          "                <listcell>\n" +
                          "                    <textbox id=\"lst\"/>\n" +
                          "                    <button forward=\"onClick=lst.onX\"/>\n" +
                          "                </listcell>\n" +
                          "            </listitem>\n" +
                          "        </template>\n" +
                          "    </listbox>\n" +
                          "</window>\n");
        assertNotReported("<window>\n" +
                          "    <button forward=\"onClick=row.onX\"/>\n" +
                          "    <listbox>\n" +
                          "        <template name=\"model\"><listitem id=\"row\"/></template>\n" +
                          "    </listbox>\n" +
                          "</window>\n");
    }

    public void testNameMissingFromASpaceWithAComputedIdIsNotReported() {
        assertNotReported("<window>\n" +
                          "    <textbox id=\"${name}\"/>\n" +
                          "    <button forward=\"onClick=lst.onX\"/>\n" +
                          "</window>\n");
        assertNotReported("<window>\n" +
                          "    <window id=\"inner\">\n" +
                          "        <textbox id=\"@load(vm.id)\"/>\n" +
                          "    </window>\n" +
                          "    <button forward=\"onClick=inner/lst.onX\"/>\n" +
                          "</window>\n");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Popup rows
    // ─────────────────────────────────────────────────────────────────────────

    public void testRowFollowsTheForwardToTheHandlerOfItsTarget() {
        configure("<window id=\"win\" viewModel=\"" + VIEW_MODEL + "\"" +
                  " onSubmit=\"@command('submit')\">\n" +
                  "    <button id=\"btn\" forward=\"onOK=win.onSubmit\"/>\n" +
                  "</window>\n");

        List<EventListenerPopup.PopupRow> rows = EventListenerPopup.rows(tag("btn"), model());

        assertEquals(1, rows.size());
        assertEquals("onOK  forward → win.onSubmit → @command('submit')  → OrderViewModel.submit()",
                rows.get(0).text());
        assertTrue(rows.get(0).target() instanceof PsiMethod);
    }

    public void testRowOfAForwardWithoutHandlerShowsTheTarget() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"btn\" forward=\"onOK=win.onSubmit\"/>\n" +
                  "</window>\n");

        List<EventListenerPopup.PopupRow> rows = EventListenerPopup.rows(tag("btn"), model());

        assertEquals(1, rows.size());
        assertEquals("onOK  forward → win.onSubmit  (no handler)", rows.get(0).text());
        assertSame(tag("win"), rows.get(0).target());
    }

    public void testRowsOfAForwardCycleEnd() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"a\" forward=\"onClick=b.onPing\"/>\n" +
                  "    <button id=\"b\" forward=\"onPing=a.onClick\"/>\n" +
                  "</window>\n");

        List<EventListenerPopup.PopupRow> rows = EventListenerPopup.rows(tag("a"), model());

        assertEquals(1, rows.size());
        assertEquals("onClick  forward → b.onPing → forward → a.onClick  (cycle)",
                rows.get(0).text());
    }

    public void testRowsOfForwardsMeetingAtOneTargetAreNoCycle() {
        configure("<window id=\"win\">\n" +
                  "    <button id=\"a\" forward=\"onClick=b.onPing\"/>\n" +
                  "    <button id=\"b\" forward=\"onPing=c.onPong, onPing=d.onPong\"/>\n" +
                  "    <button id=\"c\" forward=\"onPong=d.onPong\"/>\n" +
                  "    <button id=\"d\" onPong=\"doIt()\"/>\n" +
                  "</window>\n");

        List<String> texts = EventListenerPopup.rows(tag("a"), model()).stream()
                .map(EventListenerPopup.PopupRow::text).toList();

        assertEquals(List.of(
                "onClick  forward → b.onPing → forward → c.onPong → forward → d.onPong → zscript",
                "onClick  forward → b.onPing → forward → d.onPong → zscript"), texts);
    }

    public void testClientListenerOfTheTargetIsNoHandlerOfAForward() {
        configure("<window id=\"win\" xmlns:w=\"client\" w:onSubmit=\"x()\">\n" +
                  "    <button id=\"btn\" forward=\"onOK=win.onSubmit\"/>\n" +
                  "</window>\n");

        assertEquals("onOK  forward → win.onSubmit  (no handler)",
                EventListenerPopup.rows(tag("btn"), model()).get(0).text());
    }

    public void testRowsListOwnListenersWithTheirHandlers() {
        configure("<window id=\"win\" viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('submit')\" onOK=\"doIt()\"/>\n" +
                  "</window>\n");

        List<String> texts = EventListenerPopup.rows(tag("btn"), model()).stream()
                .map(EventListenerPopup.PopupRow::text).toList();

        assertEquals(List.of("onClick  @command('submit')  → OrderViewModel.submit()",
                "onOK  zscript"), texts);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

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

    private void assertNotReported(String zul) {
        configure(zul);
        XmlTag button = PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> "button".equals(tag.getLocalName()))
                .findFirst().orElseThrow();
        assertFalse(single(button).determined());
        assertEmpty(zul, model().unresolvedForwards());
    }

    private static String nameText(UnresolvedForward unresolved) {
        return unresolved.nameRange().substring(unresolved.forward().getText());
    }

    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }
}

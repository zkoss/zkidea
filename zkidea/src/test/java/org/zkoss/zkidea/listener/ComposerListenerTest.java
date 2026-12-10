package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for the listeners a composer named by {@code apply} registers (issue #97
 * step 6): plain {@code onX} methods of a {@code GenericComposer} (design rule R7),
 * {@code onX$id} methods of a {@code GenericForwardComposer} (S6, R6), methods that call
 * {@code addEventListener} or {@code addForward} (S7), and the forms of {@code apply}.
 */
public class ComposerListenerTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkComposerStubs.addTo(myFixture);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // apply forms
    // ─────────────────────────────────────────────────────────────────────────

    public void testQualifiedClassNameResolvesAndItsOnXMethodListensOnTheAppliedTag() {
        addComposer("OrderComposer", "GenericComposer", "public void onOK() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"/>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals("onOK", entry.event());
        assertEquals(ListenerSource.COMPOSER_METHOD, entry.source());
        assertSame(method("OrderComposer", "onOK"), entry.target());
        assertTrue(entry.determined());
        assertEquals("composer", entry.detail());
    }

    public void testEveryComposerOfACommaListContributes() {
        addComposer("FirstComposer", "GenericComposer", "public void onOK() { }");
        addComposer("SecondComposer", "GenericComposer", "public void onCancel() { }");
        configure("<window id=\"win\"" +
                  " apply=\" com.example.FirstComposer ,com.example.SecondComposer\"/>\n");

        assertEquals(List.of("onOK", "onCancel"), events(tag("win")));
    }

    public void testElApplyIsOneUndeterminedEntryOnTheAppliedTag() {
        configure("<window id=\"win\" apply=\"${ctrl}\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("win"));

        assertNull(entry.event());
        assertEquals(ListenerSource.DYNAMIC, entry.source());
        assertFalse(entry.determined());
        assertSame(tag("win").getAttribute("apply"), entry.target());
        assertEquals("apply ${ctrl}", entry.detail());
        assertEmpty(model().entriesOf(tag("btn")));
    }

    public void testEmptyApplyItemsAreSkipped() {
        addComposer("OrderComposer", "GenericComposer", "public void onOK() { }");
        configure("<zk>\n" +
                  "    <window id=\"empty\" apply=\"\"/>\n" +
                  "    <window id=\"win\" apply=\"com.example.OrderComposer, \"/>\n" +
                  "</zk>\n");

        assertEmpty(model().entriesOf(tag("empty")));
        assertEquals(List.of("onOK"), events(tag("win")));
    }

    public void testUnknownClassIsOneUndeterminedEntry() {
        configure("<window id=\"win\" apply=\"com.example.Missing\"/>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals(ListenerSource.DYNAMIC, entry.source());
        assertFalse(entry.determined());
        assertSame(tag("win").getAttribute("apply"), entry.target());
        assertEquals("apply com.example.Missing (class not found)", entry.detail());
    }

    public void testComposerWhoseSuperclassDoesNotResolveIsOneUndeterminedEntry() {
        myFixture.addClass("package com.example;\n" +
                           "public class LegacyComposer extends com.vendor.Missing {\n" +
                           "    public void onOK() { }\n" +
                           "}\n");
        configure("<window id=\"win\" apply=\"com.example.LegacyComposer\"/>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals(ListenerSource.DYNAMIC, entry.source());
        assertFalse(entry.determined());
        assertSame(myFixture.findClass("com.example.LegacyComposer"), entry.target());
        assertEquals("apply com.example.LegacyComposer (superclass not found)", entry.detail());
    }

    public void testBindComposerGivesNothing() {
        configure("<window id=\"win\" apply=\"org.zkoss.bind.BindComposer\"/>\n");

        assertEmpty(model().entriesOf(tag("win")));
    }

    public void testApplicationComposerInAZkossPackageIsAnalysed() {
        myFixture.addClass("package org.zkoss.demo;\n" +
                           "import org.zkoss.zk.ui.util.GenericForwardComposer;\n" +
                           "public class DemoComposer extends GenericForwardComposer {\n" +
                           "    public void onOK() { }\n" +
                           "    public void onClick$btn() { }\n" +
                           "    public void init(org.zkoss.zk.ui.Component comp) {\n" +
                           "        comp.addEventListener(\"onClick\", null);\n" +
                           "    }\n" +
                           "}\n");
        configure("<window id=\"win\" apply=\"org.zkoss.demo.DemoComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertEquals(List.of(ListenerSource.COMPOSER_METHOD, ListenerSource.PROGRAMMATIC),
                model().entriesOf(tag("win")).stream().map(ListenerEntry::source).toList());
        assertEquals(ListenerSource.FORWARD_METHOD, single(tag("btn")).source());
    }

    public void testFrameworkOnEventMethodIsNoListener() {
        addComposer("OrderComposer", "GenericForwardComposer", "");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"/>\n");

        assertEmpty(model().entriesOf(tag("win")));
    }

    public void testSelectorComposerDoesNotBindOnXMethods() {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                           "public class OrderComposer extends SelectorComposer {\n" +
                           "    public void onOK() { }\n" +
                           "}\n");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"/>\n");

        assertEmpty(model().entriesOf(tag("win")));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // onX$id (S6)
    // ─────────────────────────────────────────────────────────────────────────

    public void testForwardMethodListensOnTheNamedComponent() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onClick$btn() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.FORWARD_METHOD, entry.source());
        assertSame(method("OrderComposer", "onClick$btn"), entry.target());
        assertTrue(entry.determined());
        assertEmpty("the forwarded event name is not listed on the applied tag",
                model().entriesOf(tag("win")));
    }

    public void testChainedForwardMethodResolvesFromRightToLeft() {
        addComposer("OrderComposer", "GenericForwardComposer",
                "public void onClick$btn$inner() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <window id=\"inner\">\n" +
                  "        <button id=\"btn\"/>\n" +
                  "    </window>\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        XmlTag innerButton = PsiTreeUtil.getChildOfType(tag("inner"), XmlTag.class);

        assertEquals("onClick", single(innerButton).event());
        assertEmpty(model().entriesOf(tag("inner")));
        assertEmpty(model().entriesOf(lastTag("btn")));
    }

    public void testForwardMethodFindsAnIdInAnOuterSpace() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onSelect$lst() { }");
        configure("<window id=\"outer\">\n" +
                  "    <listbox id=\"lst\"/>\n" +
                  "    <window id=\"win\" apply=\"com.example.OrderComposer\"/>\n" +
                  "</window>\n");

        assertEquals("onSelect", single(tag("lst")).event());
    }

    public void testNonPublicForwardMethodIsIgnored() {
        addComposer("OrderComposer", "GenericForwardComposer", "protected void onClick$btn() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertTrue(model().entriesByTag().isEmpty());
    }

    public void testForwardMethodOfAGenericComposerIsNoListener() {
        addComposer("OrderComposer", "GenericAutowireComposer", "public void onClick$btn() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertTrue(model().entriesByTag().isEmpty());
    }

    public void testForwardMethodWithAMissingIdIsSkippedAsZkDoes() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onClick$nosuch() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertTrue(model().entriesByTag().isEmpty());
    }

    public void testForwardMethodWithAnIdMissingFromASpaceWithRunTimeContentIsUndetermined() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onClick$btn() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <include src=\"part.zul\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.FORWARD_METHOD, entry.source());
        assertFalse(entry.determined());
        assertSame(method("OrderComposer", "onClick$btn"), entry.target());
    }

    public void testGenericForwardComposerOnXMethodListensOnTheAppliedTag() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onOK() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"/>\n");

        assertEquals(ListenerSource.COMPOSER_METHOD, single(tag("win")).source());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // addEventListener / addForward (S7)
    // ─────────────────────────────────────────────────────────────────────────

    public void testMethodCallingAddEventListenerIsOneUndeterminedEntryOnTheAppliedTag() {
        addComposer("OrderComposer", "GenericComposer",
                "public void doAfterCompose(org.zkoss.zk.ui.Component comp) throws Exception {\n" +
                "    super.doAfterCompose(comp);\n" +
                "    comp.addEventListener(\"onClick\", null);\n" +
                "    comp.addEventListener(\"onOK\", null);\n" +
                "}\n");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("win"));

        assertNull(entry.event());
        assertEquals(ListenerSource.PROGRAMMATIC, entry.source());
        assertFalse(entry.determined());
        assertSame(method("OrderComposer", "doAfterCompose"), entry.target());
        assertEquals("addEventListener", entry.detail());
        assertEmpty(model().entriesOf(tag("btn")));
    }

    public void testMethodCallingAddForwardIsProgrammatic() {
        addComposer("OrderComposer", "GenericComposer",
                "private void wire(org.zkoss.zk.ui.Component comp) {\n" +
                "    comp.addForward(\"onClick\", comp, \"onSave\");\n" +
                "}\n");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"/>\n");

        ListenerEntry entry = single(tag("win"));

        assertEquals(ListenerSource.PROGRAMMATIC, entry.source());
        assertEquals("addForward", entry.detail());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Model and popup
    // ─────────────────────────────────────────────────────────────────────────

    public void testTagsAreKeyedInDocumentOrder() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onClick$last() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"first\" onClick=\"x()\"/>\n" +
                  "    <button id=\"last\"/>\n" +
                  "</window>\n");

        assertEquals(List.of(tag("first"), tag("last")),
                List.copyOf(model().entriesByTag().keySet()));
    }

    public void testRowFollowsAForwardToTheComposerMethodOfItsTarget() {
        addComposer("OrderComposer", "GenericForwardComposer", "public void onSave() { }");
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=onSave\"/>\n" +
                  "</window>\n");

        List<EventListenerPopup.PopupRow> rows = EventListenerPopup.rows(tag("btn"), model());

        assertEquals(1, rows.size());
        assertEquals("onClick  forward → win.onSave → composer  → OrderComposer.onSave()",
                rows.get(0).text());
        assertSame(method("OrderComposer", "onSave"), rows.get(0).target());
    }

    public void testRowOfAForwardToATargetWithUndeterminedListenersDoesNotSayNoHandler() {
        configure("<window id=\"win\" apply=\"${ctrl}\">\n" +
                  "    <button id=\"btn\" forward=\"onClick=onSave\"/>\n" +
                  "</window>\n");

        List<EventListenerPopup.PopupRow> rows = EventListenerPopup.rows(tag("btn"), model());

        assertEquals(1, rows.size());
        assertEquals("onClick  forward → win.onSave → apply ${ctrl} (cannot be determined)",
                rows.get(0).text());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    /** Adds {@code com.example.<name>} extending {@code org.zkoss.zk.ui.util.<superclass>}. */
    private void addComposer(String name, String superclass, String body) {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.util." + superclass + ";\n" +
                           "public class " + name + " extends " + superclass + " {\n" +
                           body + "\n" +
                           "}\n");
    }

    private PsiMethod method(String className, String methodName) {
        PsiClass composer = myFixture.findClass("com.example." + className);
        return composer.findMethodsByName(methodName, false)[0];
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

    private List<String> events(XmlTag tag) {
        return model().entriesOf(tag).stream().map(ListenerEntry::event).toList();
    }

    private XmlTag tag(String id) {
        return tagsWithId(id).get(0);
    }

    private XmlTag lastTag(String id) {
        List<XmlTag> tags = tagsWithId(id);
        return tags.get(tags.size() - 1);
    }

    private List<XmlTag> tagsWithId(String id) {
        List<XmlTag> tags = PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class)
                .stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .toList();
        assertFalse("no tag with id " + id, tags.isEmpty());
        return tags;
    }
}

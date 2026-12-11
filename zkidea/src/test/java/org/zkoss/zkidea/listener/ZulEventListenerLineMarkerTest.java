package org.zkoss.zkidea.listener;

import java.util.List;
import java.util.Optional;

import com.intellij.codeInsight.daemon.GutterMark;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerInfo.LineMarkerGutterIconRenderer;
import com.intellij.codeInsight.daemon.LineMarkerProviders;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.navigation.GotoRelatedItem;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.xml.util.XmlTagUtil;

/**
 * Fixture tests for the event listener gutter icon (issue #97 step 9): which tags get one, its
 * icon and one-line tooltip, the Go to Related Symbol targets and the popup rows. The provider
 * is the one {@code plugin.xml} registers, so these are the markers users get.
 */
public class ZulEventListenerLineMarkerTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String VIEW_MODEL = "@id('vm') @init('com.example.OrderViewModel')";
    private static final String CLIENT_NAMESPACE = " xmlns:w=\"client\"";

    private int fileCount;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkComposerStubs.addTo(myFixture);
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "public class OrderViewModel {\n" +
                "    @Command public void save() { }\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                "public class OrderComposer extends SelectorComposer {\n" +
                "    @Listen(\"onClick=#save\") public void doSave() { }\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                "public class PairComposer extends SelectorComposer {\n" +
                "    @Listen(\"onClick=#a; onClick=button\") public void doA() { }\n" +
                "}\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.zk.ui.Component;\n" +
                "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                "public class AuditComposer extends SelectorComposer {\n" +
                "    @Listen(\"onClick=#win > button\") public void doButton() { }\n" +
                "    public void wire(Component comp) {\n" +
                "        comp.addEventListener(\"onAudit\", null);\n" +
                "    }\n" +
                "}\n");
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Which tags get an icon
    // ─────────────────────────────────────────────────────────────────────────

    public void testIconSitsOnTheStartTagNameOfTheListeningTag() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <bu<caret>tton id=\"save\" onClick=\"@command('save')\"/>\n" +
                  "</window>\n");

        LineMarkerInfo<?> marker = markerAtCaret();

        assertSame(XmlTagUtil.getStartTagNameElement(tag("save")), marker.getElement());
        assertSame(EventListenerIcons.LISTENER, marker.getIcon());
    }

    public void testTagWithoutListenerHasNoIcon() {
        configure("<win<caret>dow viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <label value=\"x\"/>\n" +
                  "</window>\n");

        assertEquals(Optional.empty(), findMarkerAtCaret());
    }

    public void testPlainXmlFileHasNoIcon() {
        myFixture.configureByText("page.xml",
                "<window>\n" +
                "    <bu<caret>tton onClick=\"doIt()\"/>\n" +
                "</window>\n");

        assertEquals(Optional.empty(), findMarkerAtCaret());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tooltip and icon
    // ─────────────────────────────────────────────────────────────────────────

    public void testTooltipCountsEventsAndMarksForwards() {
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"" +
                  " viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <bu<caret>tton id=\"save\" onClick=\"@command('save')\"" +
                  " forward=\"onOK=win.onSubmit\"/>\n" +
                  "</window>\n");

        assertEquals("onClick ×2, onOK (forwarded)", markerAtCaret().getLineMarkerTooltip());
    }

    public void testTooltipOfAClientOnlyTagSaysClient() {
        configure("<window" + CLIENT_NAMESPACE + ">\n" +
                  "    <bu<caret>tton w:onClick=\"alert('x')\"/>\n" +
                  "</window>\n");

        LineMarkerInfo<?> marker = markerAtCaret();

        assertEquals("onClick (client)", marker.getLineMarkerTooltip());
        assertSame(EventListenerIcons.LISTENER, marker.getIcon());
    }

    public void testAppliedTagWithOnlyUndeterminedListenersGetsTheHollowIcon() {
        configure("<win<caret>dow id=\"win\" apply=\"com.example.AuditComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        LineMarkerInfo<?> marker = markerAtCaret();

        assertSame(EventListenerIcons.UNDETERMINED, marker.getIcon());
        assertEquals("2 not determinable statically", marker.getLineMarkerTooltip());
    }

    public void testTagWithDeterminedAndUndeterminedListenersGetsTheFullIcon() {
        configure("<win<caret>dow id=\"win\" apply=\"com.example.AuditComposer\"" +
                  " onOK=\"doIt()\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        LineMarkerInfo<?> marker = markerAtCaret();

        assertSame(EventListenerIcons.LISTENER, marker.getIcon());
        assertEquals("onOK, 2 not determinable statically", marker.getLineMarkerTooltip());
    }

    public void testTagWhoseOnlyListenerIsAnUnresolvedForwardGetsTheHollowIcon() {
        configure("<window>\n" +
                  "    <bu<caret>tton forward=\"onClick=lst.onDel\"/>\n" +
                  "</window>\n");

        LineMarkerInfo<?> marker = markerAtCaret();

        assertSame(EventListenerIcons.UNDETERMINED, marker.getIcon());
        assertEquals("1 not determinable statically", marker.getLineMarkerTooltip());
    }

    public void testListenerFoundByTwoSelectorsOfOneMethodIsListedOnce() {
        configure("<window id=\"win\" apply=\"com.example.PairComposer\">\n" +
                  "    <bu<caret>tton id=\"a\"/>\n" +
                  "</window>\n");

        assertEquals("onClick", markerAtCaret().getLineMarkerTooltip());
        assertEquals(List.of("onClick  @Listen #a  → PairComposer.doA()"), rowTexts(tag("a")));
    }

    public void testForwardsOfOneEventToTwoEventsOfOneTargetAreBothListed() {
        configure("<window id=\"win\">\n" +
                  "    <bu<caret>tton id=\"btn\" forward=\"onClick=win.onA, onClick=win.onB\"/>\n" +
                  "</window>\n");

        assertEquals("onClick ×2 (forwarded)", markerAtCaret().getLineMarkerTooltip());
    }

    public void testUndeterminedListenersWithTheSameTargetAreBothCounted() {
        configure("<win<caret>dow id=\"win\" apply=\"${a}, ${b}\"/>\n");

        assertEquals("2 not determinable statically", markerAtCaret().getLineMarkerTooltip());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Navigation
    // ─────────────────────────────────────────────────────────────────────────

    public void testGotoRelatedItemsAreTheHandlers() {
        configure("<window id=\"win\" apply=\"com.example.OrderComposer\"" +
                  " viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <bu<caret>tton id=\"save\" onClick=\"@command('save')\"/>\n" +
                  "</window>\n");

        RelatedItemLineMarkerInfo<?> marker = (RelatedItemLineMarkerInfo<?>) markerAtCaret();

        List<String> targets = marker.createGotoRelatedItems().stream()
                .map(GotoRelatedItem::getElement)
                .map(ZulEventListenerLineMarkerTest::methodName)
                .toList();
        assertEquals(List.of("save", "doSave"), targets);
    }

    public void testTagsWithoutNavigableListenersStillOpenThePopup() {
        configure("<window" + CLIENT_NAMESPACE + ">\n" +
                  "    <bu<caret>tton w:onClick=\"alert('x')\"/>\n" +
                  "</window>\n");
        assertNotNull(markerAtCaret().getNavigationHandler());

        configure("<window>\n" +
                  "    <bu<caret>tton forward=\"onClick=lst.onDel\"/>\n" +
                  "</window>\n");
        assertNotNull(markerAtCaret().getNavigationHandler());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Popup
    // ─────────────────────────────────────────────────────────────────────────

    public void testClientRowHasNoTarget() {
        configure("<window" + CLIENT_NAMESPACE + ">\n" +
                  "    <button id=\"btn\" w:onClick=\"alert('x')\"/>\n" +
                  "</window>\n");

        EventListenerPopup.PopupRow row = EventListenerPopup.rows(tag("btn"), model()).get(0);

        assertEquals("onClick  client", row.text());
        assertNull(row.target());
    }

    public void testUndeterminedRowsAreMarked() {
        configure("<window id=\"win\" apply=\"com.example.AuditComposer\">\n" +
                  "    <button id=\"btn\"/>\n" +
                  "</window>\n");

        assertEquals(List.of(
                "onClick  @Listen #win > button (cannot be determined)" +
                "  → AuditComposer.doButton()",
                "addEventListener (cannot be determined)  → AuditComposer.wire()"),
                rowTexts(tag("win")));
    }

    public void testPopupTitleNamesTheTag() {
        configure("<window>\n" +
                  "    <button id=\"save\"/>\n" +
                  "    <textbox/>\n" +
                  "</window>\n");

        assertEquals("Event listeners of <button id=\"save\">",
                EventListenerPopup.title(tag("save")));
        assertEquals("Event listeners of <textbox>",
                EventListenerPopup.title(tag("save").getParentTag().getSubTags()[1]));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Registration
    // ─────────────────────────────────────────────────────────────────────────

    public void testProviderIsRegisteredWithANameForTheGutterSettings() {
        ZulEventListenerLineMarkerProvider provider =
                LineMarkerProviders.getInstance().allForLanguage(XMLLanguage.INSTANCE).stream()
                        .filter(ZulEventListenerLineMarkerProvider.class::isInstance)
                        .map(ZulEventListenerLineMarkerProvider.class::cast)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("provider is not registered"));

        assertNotNull(provider.getName());
        assertSame(EventListenerIcons.LISTENER, provider.getIcon());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void configure(String zul) {
        myFixture.configureByText("page" + fileCount++ + ".zul", zul);
    }

    private LineMarkerInfo<?> markerAtCaret() {
        return findMarkerAtCaret().orElseThrow(() -> new AssertionError(
                "no event listener icon at the caret line; gutters: "
                + myFixture.findGuttersAtCaret().stream()
                        .map(GutterMark::getTooltipText).toList()));
    }

    private Optional<LineMarkerInfo<?>> findMarkerAtCaret() {
        return myFixture.findGuttersAtCaret().stream()
                .filter(LineMarkerGutterIconRenderer.class::isInstance)
                .map(LineMarkerGutterIconRenderer.class::cast)
                .<LineMarkerInfo<?>>map(LineMarkerGutterIconRenderer::getLineMarkerInfo)
                .filter(info -> info.getIcon() == EventListenerIcons.LISTENER
                        || info.getIcon() == EventListenerIcons.UNDETERMINED)
                .findFirst();
    }

    private List<String> rowTexts(XmlTag tag) {
        return EventListenerPopup.rows(tag, model()).stream()
                .map(EventListenerPopup.PopupRow::text)
                .toList();
    }

    private ZulListenerModel model() {
        return ZulListenerModel.of((XmlFile) myFixture.getFile());
    }

    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }

    private static String methodName(PsiElement element) {
        return element instanceof PsiMethod method ? method.getName() : String.valueOf(element);
    }
}

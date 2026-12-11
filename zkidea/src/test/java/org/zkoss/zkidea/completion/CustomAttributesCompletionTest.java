package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.codeInsight.lookup.LookupFocusDegree;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.codeInsight.lookup.impl.LookupImpl;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.zkoss.zkidea.marble.ZulLibraries;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Issue #65: completion of attribute names and values in {@code <custom-attributes>}, filtered by
 * the module's ZK version. Runs the real completion and highlighting pipelines.
 */
public class CustomAttributesCompletionTest extends BasePlatformTestCase {

    private static final Set<String> ELEMENT_ATTRIBUTES = Set.of("scope", "composite", "if", "unless");
    private static final String LIBRARY_PROPERTY_PREFIX = "org.zkoss.";

    private static final String SELECTIVE_UPDATE = "org.zkoss.zul.model.selectiveComponentUpdate.enable";
    private static final List<String> RESPONSIVE = List.of(
            "org.zkoss.zul.grid.responsive", "org.zkoss.zul.grid.responsive.columns",
            "org.zkoss.zul.listbox.responsive", "org.zkoss.zul.listbox.responsive.columns");

    // T1
    public void testEmptyTag_offersElementAttributes() {
        List<String> names = completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n");

        assertSameElements(names.subList(0, ELEMENT_ATTRIBUTES.size()), ELEMENT_ATTRIBUTES);
    }

    public void testZulNamespaces_offerElementAttributes() {
        for (String namespace : List.of("http://www.zkoss.org/2005/zul", "zul")) {
            List<String> names = completionsIn("<zk xmlns=\"" + namespace + "\">\n"
                    + "  <custom-attributes <caret>/>\n</zk>\n");

            assertContainsElements(names, "scope", "org.zkoss.zul.listbox.rod");
        }
    }

    public void testNameItem_showsDefaultSinceEditionAndNote() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes <caret>/>\n</zk>\n");
        myFixture.completeBasic();

        assertEquals(" (since 11.0.0, EE)", presentationOf("org.zkoss.zul.grid.responsive").getTailText());
        LookupElementPresentation grouping = presentationOf("org.zkoss.zk.ui.input.grouping.allowed");
        assertEquals("true", grouping.getTypeText());
        assertEquals(" (since 5.0.5, page scope only)", grouping.getTailText());
    }

    // T2
    public void testEmptyTag_offersPageAndComponentPropertiesOnly() {
        List<String> names = completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n");

        assertContainsElements(names, "org.zkoss.zul.listbox.rod", "org.zkoss.zul.css.flex", SELECTIVE_UPDATE);
        assertDoesntContain(names, "org.zkoss.zk.ui.processMask.enabled",
                "org.zkoss.zul.progressbox.position", "org.zkoss.web.util.resource.dir",
                "org.zkoss.zkmax.touch.disabled", "org.zkoss.model.selectiveComponentUpdate.enable");
    }

    // T3
    public void testLastSegment_matchesEveryRodProperty() {
        List<String> names = completionsIn("<zk>\n  <custom-attributes rod<caret>/>\n</zk>\n");

        assertContainsElements(names,
                "org.zkoss.zul.grid.rod", "org.zkoss.zul.listbox.rod", "org.zkoss.zul.client.rod");
    }

    // T4
    public void testScopeValue_offersTheSixScopes() {
        List<String> values = completionsIn("<zk>\n  <custom-attributes scope=\"<caret>\"/>\n</zk>\n");

        assertSameElements(values, "component", "space", "page", "desktop", "session", "application");
    }

    // T5
    public void testCompositeValue_offersNoneListMap() {
        List<String> values = completionsIn("<zk>\n  <custom-attributes composite=\"<caret>\"/>\n</zk>\n");

        assertSameElements(values, "none", "list", "map");
    }

    // T6
    public void testBooleanPropertyValue_offersTrueFalse() {
        List<String> values = completionsIn(
                "<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod=\"<caret>\"/>\n</zk>\n");

        assertSameElements(values, "true", "false");
    }

    public void testEnumPropertyValue_offersItsValues() {
        List<String> values = completionsIn(
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.autoSort=\"<caret>\"/>\n</zk>\n");

        assertSameElements(values, "true", "false", "ignore.change");
    }

    // T7
    public void testUnknownNames_areNotErrors() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes myKey=\"x\" foo.bar=\"y\"/>\n</zk>\n");

        assertEquals(List.of(), errorDescriptions());
    }

    // T8
    public void testInsideListbox_listboxPropertiesComeRightAfterElementAttributes() {
        List<String> names = completionsIn(
                "<zk>\n  <listbox>\n    <custom-attributes <caret>/>\n  </listbox>\n</zk>\n");

        List<String> catalogNames = names.stream()
                .filter(name -> ELEMENT_ATTRIBUTES.contains(name) || name.startsWith(LIBRARY_PROPERTY_PREFIX))
                .collect(Collectors.toList());
        assertSameElements(catalogNames.subList(0, ELEMENT_ATTRIBUTES.size()), ELEMENT_ATTRIBUTES);
        List<String> properties = catalogNames.subList(ELEMENT_ATTRIBUTES.size(), catalogNames.size());
        long listboxCount = properties.stream().filter(CustomAttributesCompletionTest::isListboxProperty).count();
        assertTrue("some listbox properties: " + properties, listboxCount > 0);
        assertTrue("listbox properties first: " + properties, properties.subList(0, (int) listboxCount).stream()
                .allMatch(CustomAttributesCompletionTest::isListboxProperty));
    }

    // T9
    public void testSelectingName_insertsEqualsAndQuotesWithCaretInside() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes <caret>/>\n</zk>\n");
        myFixture.completeBasic();

        selectLookupItem("org.zkoss.zul.listbox.rod");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod=\"<caret>\"/>\n</zk>\n");
    }

    // T10
    public void testNativeCustomAttributes_offersNoLibraryProperty() {
        List<String> names = lookupStringsIn(
                "<zk xmlns:n=\"native\">\n  <n:custom-attributes <caret>/>\n</zk>\n");

        assertEquals(List.of(), libraryPropertiesAndElementAttributes(names));
    }

    public void testOrdinaryComponent_offersNoLibraryProperty() {
        List<String> names = lookupStringsIn("<zk>\n  <div <caret>/>\n</zk>\n");

        assertEquals(List.of(), names.stream()
                .filter(name -> name.startsWith(LIBRARY_PROPERTY_PREFIX))
                .collect(Collectors.toList()));
    }

    // T11
    public void testAttributeAlreadyOnTag_isNotOfferedAgain() {
        List<String> names = completionsIn(
                "<zk>\n  <custom-attributes scope=\"page\" <caret>/>\n</zk>\n");

        assertDoesntContain(names, "scope");
        assertContainsElements(names, "composite");
    }

    // T13
    public void testDottedPrefix_isReplacedNotRepeated() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes org.zkoss.zul.listbox.r<caret>/>\n</zk>\n");

        completeAndSelect("org.zkoss.zul.listbox.rod");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod=\"<caret>\"/>\n</zk>\n");
    }

    public void testLastSegmentPrefix_isReplacedByTheFullName() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes rod<caret>/>\n</zk>\n");

        completeAndSelect("org.zkoss.zul.listbox.rod");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod=\"<caret>\"/>\n</zk>\n");
    }

    public void testNameBeforeExistingValue_addsNoSecondEquals() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes rod<caret>=\"true\"/>\n</zk>\n");

        completeAndSelect("org.zkoss.zul.listbox.rod");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod<caret>=\"true\"/>\n</zk>\n");
    }

    // Typing '=' picks the highlighted item, as for any XML attribute; it must not add a second '='.
    public void testTypingEqualsAfterLastSegment_insertsOneEqualsAndQuotes() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes rod<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        String picked = currentLookupString();

        myFixture.type("=");

        myFixture.checkResult("<zk>\n  <custom-attributes " + picked + "=\"<caret>\"/>\n</zk>\n");
    }

    public void testTypingEqualsAfterFullName_insertsOneEqualsAndQuotes() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.responsive<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        selectCurrentItem("org.zkoss.zul.grid.responsive");

        myFixture.type("=");

        myFixture.checkResult(
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.responsive=\"<caret>\"/>\n</zk>\n");
    }

    // 'org.zkoss.zul.listbox.rod' also matches 'org.zkoss.zul.listbox.initRodSize', so a popup opens.
    public void testTypingEqualsAfterFullListboxRod_insertsOneEqualsAndQuotes() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        selectCurrentItem("org.zkoss.zul.listbox.rod");

        myFixture.type("=");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.rod=\"<caret>\"/>\n</zk>\n");
    }

    public void testTypingDotInName_keepsTheLookupOpen() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes org<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());

        myFixture.type(".zkoss.zul.listbox.r");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.r<caret>/>\n</zk>\n");
        assertActiveLookupOffers("org.zkoss.zul.listbox.rod");
    }

    // Without a CharFilter the platform selects the highlighted exact match on '.'.
    public void testTypingDotAfterExactName_keepsTypingTheLongerName() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.responsiv<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());

        myFixture.type("e.c");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.grid.responsive.c<caret>/>\n</zk>\n");
        assertActiveLookupOffers("org.zkoss.zul.grid.responsive.columns");
    }

    // The PSI is not committed while typing in the lookup: the name is not an XmlAttribute yet.
    public void testTypingDotAfterCompletingAnEmptyName_keepsTheLookupOpen() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes <caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());

        myFixture.type("org.zkoss.zul.listbox.r");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.r<caret>/>\n</zk>\n");
        assertActiveLookupOffers("org.zkoss.zul.listbox.rod");
    }

    // A lookup whose prefix starts inside the name, as one with a prefix cut at a dot would.
    public void testTypingDotInLookupStartedInsideName_keepsTyping() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes foo.ba<caret>/>\n</zk>\n");
        LookupManager.getInstance(getProject()).showLookup(myFixture.getEditor(),
                new LookupElement[] {LookupElementBuilder.create("bar")}, "ba");

        myFixture.type(".");

        myFixture.checkResult("<zk>\n  <custom-attributes foo.ba.<caret>/>\n</zk>\n");
    }

    // 'base' matches only the platform's xml:base; a user-defined dotted name must not pick it.
    public void testTypingDotAfterNameMatchingOnlyAPlatformItem_keepsTyping() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes <caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());

        myFixture.type("base.x");

        myFixture.checkResult("<zk>\n  <custom-attributes base.x<caret>/>\n</zk>\n");
    }

    // Text in the tag body is no name or value; such a lookup picks the item and drops the '.'.
    public void testTypingDotInTagBodyLookup_picksTheItem() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes a=\"b\">\n    ab<caret>\n  </custom-attributes>\n</zk>\n");
        LookupManager.getInstance(getProject()).showLookup(myFixture.getEditor(),
                new LookupElement[] {LookupElementBuilder.create("abc")}, "ab");

        myFixture.type(".");

        myFixture.checkResult(
                "<zk>\n  <custom-attributes a=\"b\">\n    abc<caret>\n  </custom-attributes>\n</zk>\n");
    }

    // Renaming the tag itself is tag-name completion, where '.' picks the item as usual.
    public void testTypingDotInTagNameLookup_picksTheItem() {
        myFixture.configureByText("test.zul", "<zk>\n  <c<caret>ustom-attributes a=\"b\"/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        String picked = currentLookupString();

        myFixture.type(".");

        myFixture.checkResult("<zk>\n  <" + picked + ".<caret>ustom-attributes a=\"b\"/>\n</zk>\n");
        assertNull(LookupManager.getActiveLookup(myFixture.getEditor()));
    }

    public void testTypingDotInOrdinaryTagAttributeLookup_picksTheItem() {
        myFixture.configureByText("test.zul", "<zk>\n  <div st<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        String picked = currentLookupString();

        myFixture.type(".");

        myFixture.checkResult("<zk>\n  <div " + picked + "=\"\".<caret>/>\n</zk>\n");
    }

    public void testTypingDotInCustomAttributesOfXmlFile_picksTheItem() {
        myFixture.configureByText("test.xml", "<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n"
                + "  <custom-attributes xml<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        String picked = currentLookupString();

        myFixture.type(".");

        myFixture.checkResult("<zk xmlns=\"http://www.zkoss.org/2005/zul\">\n"
                + "  <custom-attributes " + picked + "=\"\".<caret>/>\n</zk>\n");
    }

    // Nothing completes in a native tag, so the lookup is shown directly; '.' still runs every CharFilter.
    // Such a lookup is not a completion: it picks the item and drops the '.'.
    public void testTypingDotInNativeCustomAttributesLookup_picksTheItem() {
        myFixture.configureByText("test.zul",
                "<zk xmlns:n=\"native\">\n  <n:custom-attributes st<caret>/>\n</zk>\n");
        LookupManager.getInstance(getProject()).showLookup(myFixture.getEditor(),
                new LookupElement[] {LookupElementBuilder.create("style")}, "st");

        myFixture.type(".");

        myFixture.checkResult("<zk xmlns:n=\"native\">\n  <n:custom-attributes style<caret>/>\n</zk>\n");
    }

    // An auto-popup lookup is semi-focused; there the platform closes it on '.'.
    public void testTypingDotInAutoPopup_keepsTheLookupOpen() {
        myFixture.configureByText("test.zul", "<zk>\n  <custom-attributes org<caret>/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());
        ((LookupImpl) LookupManager.getActiveLookup(myFixture.getEditor()))
                .setLookupFocusDegree(LookupFocusDegree.SEMI_FOCUSED);

        myFixture.type(".zkoss.zul.listbox.r");

        myFixture.checkResult("<zk>\n  <custom-attributes org.zkoss.zul.listbox.r<caret>/>\n</zk>\n");
        assertActiveLookupOffers("org.zkoss.zul.listbox.rod");
    }

    public void testTypingDotInValue_keepsTheLookupOpen() {
        myFixture.configureByText("test.zul",
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.autoSort=\"<caret>\"/>\n</zk>\n");
        assertNotNull("expected a completion popup", myFixture.completeBasic());

        myFixture.type("ignore.c");

        myFixture.checkResult(
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.autoSort=\"ignore.c<caret>\"/>\n</zk>\n");
        assertActiveLookupOffers("ignore.change");
    }

    // T14
    public void testUnknownName_offersNoValue() {
        assertEquals(List.of(), lookupStringsIn("<zk>\n  <custom-attributes myKey=\"<caret>\"/>\n</zk>\n"));
    }

    public void testIntegerProperty_offersNoValue() {
        assertEquals(List.of(), lookupStringsIn(
                "<zk>\n  <custom-attributes org.zkoss.zul.grid.initRodSize=\"<caret>\"/>\n</zk>\n"));
    }

    // T16
    public void testZk10Module_hidesLaterProperties() throws IOException {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), "10.0.0");

        List<String> names = completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n");

        assertContainsElements(names, "org.zkoss.zul.listbox.rod", "org.zkoss.zul.css.flex");
        assertDoesntContain(names, SELECTIVE_UPDATE);
        assertDoesntContain(names, RESPONSIVE);
    }

    // T17
    public void testZk11FlModule_showsResponsiveProperties() throws IOException {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), "11.0.0.FL.20260812");

        List<String> names = completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n");

        assertContainsElements(names, RESPONSIVE);
        assertContainsElements(names, SELECTIVE_UPDATE);
    }

    // The manual-test-zk11 project's version: a pre-release counts as its release number.
    public void testZk11BetaModule_showsResponsiveProperties() throws IOException {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), "11.0.0-Beta");

        assertContainsElements(completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n"), RESPONSIVE);
    }

    // T18 (#65-D6=A): without a zul jar the version is unknown, so every property is offered.
    public void testModuleWithoutZulJar_showsEveryProperty() {
        List<String> names = completionsIn("<zk>\n  <custom-attributes <caret>/>\n</zk>\n");

        assertContainsElements(names, RESPONSIVE);
        assertContainsElements(names, SELECTIVE_UPDATE, "org.zkoss.zul.listbox.rod");
    }

    private LookupElementPresentation presentationOf(String name) {
        LookupElement item = LookupManager.getActiveLookup(myFixture.getEditor()).getItems().stream()
                .filter(e -> e.getLookupString().equals(name))
                .findFirst()
                .orElseThrow();
        return LookupElementPresentation.renderElement(item);
    }

    private List<String> completionsIn(String text) {
        myFixture.configureByText("test.zul", text);
        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull("expected a completion popup, not one auto-inserted item", elements);
        return Arrays.stream(elements)
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
    }

    /** The lookup strings, or none when no popup opened; fails if an item was inserted by itself. */
    private List<String> lookupStringsIn(String text) {
        myFixture.configureByText("test.zul", text);
        String before = myFixture.getEditor().getDocument().getText();
        LookupElement[] elements = myFixture.completeBasic();
        if (elements == null) {
            assertEquals("no item should be inserted", before, myFixture.getEditor().getDocument().getText());
            return List.of();
        }
        return Arrays.stream(elements)
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
    }

    private static List<String> libraryPropertiesAndElementAttributes(List<String> names) {
        return names.stream()
                .filter(name -> ELEMENT_ATTRIBUTES.contains(name) || name.startsWith(LIBRARY_PROPERTY_PREFIX))
                .collect(Collectors.toList());
    }

    /** Completes and picks {@code name}, or accepts it when it was the only match and got inserted. */
    private void completeAndSelect(String name) {
        if (myFixture.completeBasic() != null) {
            selectLookupItem(name);
        }
    }

    private void selectLookupItem(String name) {
        selectCurrentItem(name);
        myFixture.finishLookup(Lookup.NORMAL_SELECT_CHAR);
    }

    /** Highlights {@code name} in the open lookup without finishing it. */
    private void selectCurrentItem(String name) {
        LookupImpl lookup = (LookupImpl) LookupManager.getActiveLookup(myFixture.getEditor());
        assertNotNull(lookup);
        LookupElement item = lookup.getItems().stream()
                .filter(e -> e.getLookupString().equals(name))
                .findFirst()
                .orElse(null);
        assertNotNull("'" + name + "' not offered", item);
        lookup.setCurrentItem(item);
    }

    private String currentLookupString() {
        LookupElement current = LookupManager.getActiveLookup(myFixture.getEditor()).getCurrentItem();
        assertNotNull("expected a highlighted item", current);
        return current.getLookupString();
    }

    private void assertActiveLookupOffers(String lookupString) {
        Lookup lookup = LookupManager.getActiveLookup(myFixture.getEditor());
        assertNotNull("the lookup should still be open", lookup);
        List<String> offered = lookup.getItems().stream()
                .map(LookupElement::getLookupString)
                .collect(Collectors.toList());
        assertContainsElements(offered, lookupString);
    }

    private static boolean isListboxProperty(String name) {
        return name.startsWith("org.zkoss.zul.listbox.");
    }

    private List<String> errorDescriptions() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
                .map(HighlightInfo::getDescription)
                .collect(Collectors.toList());
    }
}

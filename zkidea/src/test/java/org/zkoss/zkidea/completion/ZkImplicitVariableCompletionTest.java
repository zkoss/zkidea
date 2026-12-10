package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Issue #4: implicit object names and visible component ids are completed at the start of a
 * name in zscript code (event handler attributes, {@code <attribute name="onXxx">} and
 * {@code <zscript>}). Runs the real completion pipeline, including the other XML contributors
 * of this plugin.
 */
public class ZkImplicitVariableCompletionTest extends BasePlatformTestCase {

    /** Every implicit object name of zscript, spelled out so that a missing one fails. */
    private static final Set<String> IMPLICIT_NAMES = Set.of(
            "log", "self", "spaceOwner", "page", "desktop", "session", "application",
            "componentScope", "spaceScope", "pageScope", "desktopScope", "sessionScope",
            "applicationScope", "executionScope", "requestScope", "execution", "arg", "param",
            "event");

    public void testEmptyEventHandler_listsImplicitObjectsAndEnclosingId() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\">\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "</window>");

        assertTrue(names.containsAll(IMPLICIT_NAMES));
        assertTrue(names.contains("mywin"));
    }

    public void testTypedPrefix_listsMatchingImplicitObjects() {
        List<String> names = complete("test.zul", "<button onClick=\"se<caret>\"/>");

        assertTrue(names.containsAll(List.of("self", "session")));
        assertFalse(names.contains("page"));
    }

    public void testPrefixAfterOtherCode_usesIdentifierBeforeCaret() {
        List<String> names = complete("test.zul", "<button onClick=\"alert(se<caret>\"/>");

        assertTrue(names.containsAll(List.of("self", "session")));
        assertFalse(names.contains("page"));
    }

    public void testImplicitObjectAndId_showTypeText() {
        complete("test.zul",
                "<window id=\"mywin\">\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "</window>");

        assertEquals("Component", typeText("self"));
        assertEquals("Event", typeText("event"));
        assertEquals("window", typeText("mywin"));
    }

    public void testIdInsideNestedIdSpace_isHiddenFromOutside() {
        List<String> names = complete("test.zul",
                "<window id=\"outer\">\n" +
                "  <button id=\"ok\" onClick=\"<caret>\"/>\n" +
                "  <window id=\"inner\">\n" +
                "    <button id=\"b1\"/>\n" +
                "  </window>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("outer", "ok", "inner")));
        assertFalse(names.contains("b1"));
    }

    public void testIdInsideIdspaceElement_isHiddenFromOutside() {
        List<String> names = complete("test.zul",
                "<zk>\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "  <idspace id=\"panel\">\n" +
                "    <button id=\"hidden\"/>\n" +
                "  </idspace>\n" +
                "</zk>");

        assertTrue(names.contains("panel"));
        assertFalse(names.contains("hidden"));
    }

    public void testInsideNestedIdSpace_listsNearerIdsFirst() {
        List<String> names = complete("test.zul",
                "<window id=\"outer\">\n" +
                "  <button id=\"alpha\"/>\n" +
                "  <window id=\"inner\">\n" +
                "    <button id=\"zulu\" onClick=\"<caret>\"/>\n" +
                "  </window>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("outer", "alpha", "inner", "zulu")));
        // Against alphabetical order, so that the test fails if the popup sorts the ids by name.
        assertTrue(names.indexOf("zulu") < names.indexOf("alpha"));
        assertTrue(names.indexOf("outer") < names.indexOf("self"));
    }

    public void testIdInTwoVisibleSpaces_comesFromTheNearerOne() {
        complete("test.zul",
                "<window>\n" +
                "  <textbox id=\"save\"/>\n" +
                "  <window>\n" +
                "    <button id=\"save\" onClick=\"<caret>\"/>\n" +
                "  </window>\n" +
                "</window>");

        assertEquals("button", typeText("save"));
    }

    public void testMvvmPage_keepsCommandAnnotationsAboveNames() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\" viewModel=\"@id('vm') @init('foo.VM')\">\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "</window>");

        assertTrue(names.indexOf("@command()") >= 0);
        assertTrue(names.indexOf("@command()") < names.indexOf("mywin"));
        assertTrue(names.indexOf("mywin") < names.indexOf("self"));
    }

    public void testIdThatIsNotAnIdentifier_isNotOffered() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button id=\"my-btn\"/>\n" +
                "  <button id=\"${dynamicId}\"/>\n" +
                "  <button id=\"good\" onClick=\"<caret>\"/>\n" +
                "</window>");

        assertTrue(names.contains("good"));
        assertFalse(names.contains("my-btn"));
        assertEquals(List.of(), names.stream()
                .filter(name -> name.contains("dynamicId"))
                .collect(Collectors.toList()));
    }

    public void testAfterDot_offersNoImplicitObject() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\">\n" +
                "  <button onClick=\"mywin.<caret>\"/>\n" +
                "</window>");

        assertNoImplicitName(names);
        assertFalse(names.contains("mywin"));
    }

    public void testMvvmCommand_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul", "<button onClick=\"@command(<caret>\"/>"));
    }

    public void testClientNamespaceHandler_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul",
                "<window xmlns:w=\"client\">\n" +
                "  <button w:onClick=\"<caret>\"/>\n" +
                "</window>"));
    }

    public void testNativeElementHandler_offersNoName() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\" xmlns:n=\"native\">\n" +
                "  <n:div onClick=\"<caret>\"/>\n" +
                "</window>");

        assertNoImplicitName(names);
        assertFalse(names.contains("mywin"));
    }

    public void testZscriptInOtherNamespace_offersNoName() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\" xmlns:n=\"native\">\n" +
                "  <n:zscript><caret></n:zscript>\n" +
                "</window>");

        assertNoImplicitName(names);
        assertFalse(names.contains("mywin"));
    }

    public void testZulShorthandNamespace_listsImplicitObjectsAndIds() {
        List<String> names = complete("test.zul",
                "<zk xmlns=\"zul\">\n" +
                "  <window id=\"w\">\n" +
                "    <button onClick=\"<caret>\"/>\n" +
                "  </window>\n" +
                "</zk>");

        assertTrue(names.containsAll(List.of("self", "w")));
    }

    /**
     * A native element is created as a {@code HtmlNativeComponent}, which is neither an ID space
     * nor a fellow ({@code Native extends NonFellow}), so its id cannot be named while the ids of
     * the ZUL components inside it can.
     */
    public void testNativeElement_isNeitherIdSpaceNorIdHolder() {
        List<String> names = complete("test.zul",
                "<window xmlns:n=\"native\">\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "  <n:window id=\"nw\">\n" +
                "    <button id=\"inside\"/>\n" +
                "  </n:window>\n" +
                "</window>");

        assertTrue(names.contains("inside"));
        assertFalse(names.contains("nw"));
    }

    public void testNonEventAttribute_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul", "<button label=\"<caret>\"/>"));
    }

    public void testOtherAttributeElementText_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul",
                "<button>\n" +
                "  <attribute name=\"label\"><caret></attribute>\n" +
                "</button>"));
    }

    public void testOtherElementText_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul", "<html><caret></html>"));
    }

    public void testNonZulFile_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.xml", "<button onClick=\"<caret>\"/>"));
    }

    public void testAttributeElementText_listsImplicitObjects() {
        List<String> names = complete("test.zul",
                "<button>\n" +
                "  <attribute name=\"onClick\"><caret></attribute>\n" +
                "</button>");

        assertTrue(names.containsAll(List.of("self", "event")));
    }

    public void testZscriptText_listsImplicitObjects() {
        List<String> names = complete("test.zul",
                "<window id=\"mywin\">\n" +
                "  <zscript><caret></zscript>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("self", "event", "mywin")));
    }

    public void testZscriptCdata_listsImplicitObjects() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <zscript><![CDATA[\n" +
                "    void greet() { alert(se<caret>); }\n" +
                "  ]]></zscript>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("self", "session")));
    }

    public void testZscriptInForEachElement_offersEachAndForEachStatus() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button forEach=\"${items}\">\n" +
                "    <zscript><caret></zscript>\n" +
                "  </button>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("each", "forEachStatus")));
    }

    public void testZscriptUnderForEachAncestor_offersEach() {
        List<String> names = complete("test.zul",
                "<div forEach=\"a, b\">\n" +
                "  <button>\n" +
                "    <zscript><caret></zscript>\n" +
                "  </button>\n" +
                "</div>");

        assertTrue(names.contains("each"));
    }

    /** ZK resets each and forEachStatus once the element is created, before any event arrives. */
    public void testEventHandlerInForEachElement_offersNoEach() {
        List<String> handlerNames = complete("test.zul",
                "<button forEach=\"${items}\" onClick=\"<caret>\"/>");
        List<String> attributeNames = complete("test.zul",
                "<button forEach=\"${items}\">\n" +
                "  <attribute name=\"onClick\"><caret></attribute>\n" +
                "</button>");

        assertTrue(handlerNames.contains("self"));
        assertFalse(handlerNames.contains("each"));
        assertFalse(handlerNames.contains("forEachStatus"));
        assertTrue(attributeNames.contains("self"));
        assertFalse(attributeNames.contains("each"));
    }

    public void testZscriptInListboxModelTemplate_offersEachAndForEachStatus() {
        List<String> names = complete("test.zul",
                "<listbox model=\"${m}\">\n" +
                "  <template name=\"model\">\n" +
                "    <listitem>\n" +
                "      <zscript><caret></zscript>\n" +
                "    </listitem>\n" +
                "  </template>\n" +
                "</listbox>");

        assertTrue(names.containsAll(List.of("each", "forEachStatus")));
    }

    public void testZscriptInGridModelTemplate_offersEach() {
        List<String> names = complete("test.zul",
                "<grid model=\"${m}\">\n" +
                "  <template name=\"model\">\n" +
                "    <row>\n" +
                "      <zscript><caret></zscript>\n" +
                "    </row>\n" +
                "  </template>\n" +
                "</grid>");

        assertTrue(names.contains("each"));
    }

    public void testZscriptInGroupModelTemplate_offersEach() {
        List<String> names = complete("test.zul",
                "<grid model=\"${m}\">\n" +
                "  <template name=\"model:group\">\n" +
                "    <group>\n" +
                "      <zscript><caret></zscript>\n" +
                "    </group>\n" +
                "  </template>\n" +
                "</grid>");

        assertTrue(names.contains("each"));
    }

    /** ZK removes the template's resolver of each once the items are created. */
    public void testEventHandlerInModelTemplate_offersNoEach() {
        List<String> handlerNames = complete("test.zul",
                "<listbox model=\"${m}\">\n" +
                "  <template name=\"model\">\n" +
                "    <listitem onClick=\"<caret>\"/>\n" +
                "  </template>\n" +
                "</listbox>");
        List<String> attributeNames = complete("test.zul",
                "<listbox model=\"${m}\">\n" +
                "  <template name=\"model\">\n" +
                "    <listitem>\n" +
                "      <attribute name=\"onClick\"><caret></attribute>\n" +
                "    </listitem>\n" +
                "  </template>\n" +
                "</listbox>");

        assertTrue(handlerNames.contains("self"));
        assertFalse(handlerNames.contains("each"));
        assertFalse(handlerNames.contains("forEachStatus"));
        assertTrue(attributeNames.contains("self"));
        assertFalse(attributeNames.contains("each"));
    }

    public void testZscriptInNonModelTemplate_offersNoEach() {
        List<String> namedNames = complete("test.zul",
                "<div>\n" +
                "  <template name=\"foo\">\n" +
                "    <zscript><caret></zscript>\n" +
                "  </template>\n" +
                "</div>");
        // ZK's Parser names a template without a name attribute "", not "model".
        List<String> namelessNames = complete("test.zul",
                "<listbox model=\"${m}\">\n" +
                "  <template>\n" +
                "    <listitem>\n" +
                "      <zscript><caret></zscript>\n" +
                "    </listitem>\n" +
                "  </template>\n" +
                "</listbox>");

        assertTrue(namedNames.contains("self"));
        assertFalse(namedNames.contains("each"));
        assertFalse(namedNames.contains("forEachStatus"));
        assertTrue(namelessNames.contains("self"));
        assertFalse(namelessNames.contains("each"));
    }

    public void testWithoutForEach_offersNoEach() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "</window>");

        assertFalse(names.contains("each"));
        assertFalse(names.contains("forEachStatus"));
    }

    public void testUniqueMatch_isInsertedIntoTheHandler() {
        myFixture.configureByText("test.zul", "<button onClick=\"sel<caret>\"/>");
        myFixture.completeBasic();

        myFixture.checkResult("<button onClick=\"self<caret>\"/>");
    }

    public void testItemPickedFromTheList_replacesThePrefix() {
        complete("test.zul",
                "<window>\n" +
                "  <zscript>alert(se<caret>);</zscript>\n" +
                "</window>");

        myFixture.getLookup().setCurrentItem(lookupElement("session"));
        myFixture.finishLookup(Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(
                "<window>\n" +
                "  <zscript>alert(session<caret>);</zscript>\n" +
                "</window>");
    }

    public void testInsideSingleQuotedStringOfHandler_offersNoName() {
        assertNoImplicitName(complete("test.zul",
                "<button onClick=\"alert('Hello se<caret>')\"/>"));
        assertNoImplicitName(complete("test.zul", "<button onClick=\"'se<caret>\"/>"));
    }

    public void testInsideDoubleQuotedStringOfHandler_offersNoName() {
        assertNoImplicitName(complete("test.zul",
                "<button onClick='alert(\"Hello se<caret>\")'/>"));
        assertNoImplicitName(complete("test.zul",
                "<button onClick=\"alert(&quot;Hello se<caret>&quot;)\"/>"));
    }

    public void testStringWithEscapedQuote_staysOpen() {
        assertNoImplicitName(complete("test.zul",
                "<button onClick='alert(\"a\\\" + se<caret>\")'/>"));
    }

    public void testAfterClosedString_listsNames() {
        assertTrue(complete("test.zul", "<button onClick=\"alert('a', se<caret>\"/>")
                .contains("self"));
        assertTrue(complete("test.zul", "<button onClick='alert(\"a\\\\\" + se<caret>'/>")
                .contains("self"));
        assertTrue(complete("test.zul", "<zscript>\"//\" + se<caret></zscript>").contains("self"));
    }

    public void testInsideZscriptStringOrComment_offersNoName() {
        assertNoImplicitName(complete("test.zul", "<zscript>alert(\"se<caret></zscript>"));
        assertNoImplicitName(complete("test.zul", "<zscript>x = 1; // se<caret></zscript>"));
        assertNoImplicitName(complete("test.zul", "<zscript>/* note\n  se<caret></zscript>"));
        assertNoImplicitName(complete("test.zul",
                "<zscript><![CDATA[\n" +
                "  alert(\"se<caret>\n" +
                "]]></zscript>"));
    }

    public void testAfterClosedZscriptComment_listsNames() {
        assertTrue(complete("test.zul", "<zscript>// don't\nse<caret></zscript>").contains("self"));
        assertTrue(complete("test.zul", "<zscript>/* c */ se<caret></zscript>").contains("self"));
        assertTrue(complete("test.zul", "<zscript>a / se<caret></zscript>").contains("self"));
    }

    public void testMvvmCommandInAttributeElement_offersNoName() {
        assertNoImplicitName(complete("test.zul",
                "<button>\n" +
                "  <attribute name=\"onClick\">@command('x', a=se<caret>)</attribute>\n" +
                "</button>"));
        assertNoImplicitName(complete("test.zul",
                "<button>\n" +
                "  <attribute name=\"onClick\">" +
                "<![CDATA[ @command('x', a=se<caret>)]]></attribute>\n" +
                "</button>"));
    }

    public void testWhitespaceBetweenDotAndName_offersNoName() {
        assertNoImplicitName(complete("test.zul", "<button onClick=\"mywin. se<caret>\"/>"));
        assertNoImplicitName(complete("test.zul", "<button onClick=\"mywin.\n  se<caret>\"/>"));
        assertNoImplicitName(complete("test.zul", "<zscript>mywin.\n  se<caret></zscript>"));
    }

    /** ZK's GenericInterpreter.getFromNamespace finds a fellow before an implicit object. */
    public void testIdNamedLikeImplicitObject_listsOnlyTheId() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button id=\"page\"/>\n" +
                "  <button id=\"event\" onClick=\"<caret>\"/>\n" +
                "</window>");

        assertEquals(1, Collections.frequency(names, "page"));
        assertEquals(1, Collections.frequency(names, "event"));
        assertEquals("button", typeText("page"));
        assertEquals("button", typeText("event"));
    }

    /**
     * Returns the offered names. A single match is inserted without a popup, which also leaves no
     * lookup, so this fails if completion changed the text rather than reporting "no names".
     */
    private List<String> complete(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        String textBeforeCompletion = myFixture.getEditor().getDocument().getText();
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        if (names == null) {
            assertEquals("completion inserted its only item", textBeforeCompletion,
                    myFixture.getEditor().getDocument().getText());
            return List.of();
        }
        return names;
    }

    private LookupElement lookupElement(String name) {
        return Arrays.stream(myFixture.getLookupElements())
                .filter(candidate -> candidate.getLookupString().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not offered"));
    }

    private String typeText(String name) {
        return LookupElementPresentation.renderElement(lookupElement(name)).getTypeText();
    }

    private static void assertNoImplicitName(List<String> names) {
        assertEquals(List.of(), names.stream()
                .filter(IMPLICIT_NAMES::contains)
                .collect(Collectors.toList()));
    }
}

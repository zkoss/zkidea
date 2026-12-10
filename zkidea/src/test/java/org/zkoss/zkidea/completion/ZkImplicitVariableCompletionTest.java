package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.Arrays;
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

    /** Every name ZK resolves as an implicit object in zscript, spelled out so that a missing one fails. */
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

    public void testInsideNestedIdSpace_listsNearerIdsFirst() {
        List<String> names = complete("test.zul",
                "<window id=\"outer\">\n" +
                "  <button id=\"ok\"/>\n" +
                "  <window id=\"inner\">\n" +
                "    <button id=\"b1\" onClick=\"<caret>\"/>\n" +
                "  </window>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("outer", "ok", "inner", "b1")));
        assertTrue(names.indexOf("b1") < names.indexOf("ok"));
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

    public void testNonEventAttribute_offersNoImplicitObject() {
        assertNoImplicitName(complete("test.zul", "<button label=\"<caret>\"/>"));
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

    public void testForEachElement_offersEachAndForEachStatus() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button forEach=\"${items}\" onClick=\"<caret>\"/>\n" +
                "</window>");

        assertTrue(names.containsAll(List.of("each", "forEachStatus")));
    }

    public void testWithoutForEach_offersNoEach() {
        List<String> names = complete("test.zul",
                "<window>\n" +
                "  <button onClick=\"<caret>\"/>\n" +
                "</window>");

        assertFalse(names.contains("each"));
        assertFalse(names.contains("forEachStatus"));
    }

    private List<String> complete(String fileName, String text) {
        myFixture.configureByText(fileName, text);
        myFixture.completeBasic();
        List<String> names = myFixture.getLookupElementStrings();
        return names == null ? List.of() : names;
    }

    private String typeText(String name) {
        LookupElement element = Arrays.stream(myFixture.getLookupElements())
                .filter(candidate -> candidate.getLookupString().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not offered"));
        return LookupElementPresentation.renderElement(element).getTypeText();
    }

    private static void assertNoImplicitName(List<String> names) {
        assertEquals(List.of(), names.stream()
                .filter(IMPLICIT_NAMES::contains)
                .collect(Collectors.toList()));
    }
}

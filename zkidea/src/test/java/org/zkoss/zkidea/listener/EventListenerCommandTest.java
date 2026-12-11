package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Fixture tests for MVVM command listeners (issue #97 step 2, S2):
 * {@code onClick="@command('save')"} and {@code @global-command}, resolved through the
 * existing command references.
 */
public class EventListenerCommandTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String VIEW_MODEL = "@id('vm') @init('com.example.OrderViewModel')";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass(
                "package org.zkoss.bind.annotation;\n" +
                "public @interface GlobalCommand { String[] value() default {}; }\n");
        myFixture.addClass(
                "package com.example;\n" +
                "import org.zkoss.bind.annotation.Command;\n" +
                "import org.zkoss.bind.annotation.GlobalCommand;\n" +
                "public class OrderViewModel {\n" +
                "    @Command public void save() { }\n" +
                "    @Command(\"remove\") public void deleteOrder() { }\n" +
                "    @Command({\"approve\", \"accept\"}) public void confirm() { }\n" +
                "    @GlobalCommand public void refresh() { }\n" +
                "}\n");
    }

    public void testCommandResolvesToTheMethod() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('save')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.COMMAND, entry.source());
        assertMethod("save", entry.target());
        assertTrue(entry.determined());
        assertEquals("@command('save')", entry.detail());
    }

    public void testCommandAliasResolvesToTheMethod() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('remove')\"/>\n" +
                  "</window>\n");

        assertMethod("deleteOrder", single(tag("btn")).target());
    }

    public void testGlobalCommandResolvesToTheMethod() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@global-command('refresh')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(ListenerSource.GLOBAL_COMMAND, entry.source());
        assertMethod("refresh", entry.target());
        assertEquals("@global-command('refresh')", entry.detail());
    }

    public void testGlobalCommandNamingACommandMethodIsListedWithoutTarget() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@global-command('save')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(ListenerSource.GLOBAL_COMMAND, entry.source());
        assertNull("ZK never runs a @Command method for a global command", entry.target());
        assertTrue(entry.determined());
    }

    public void testCommandNamingAGlobalCommandMethodIsListedWithoutTarget() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('refresh')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(ListenerSource.COMMAND, entry.source());
        assertNull("ZK never runs a @GlobalCommand method for a command", entry.target());
    }

    public void testSecondNameOfMultiNameCommandResolves() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('accept')\"/>\n" +
                  "</window>\n");

        assertMethod("confirm", single(tag("btn")).target());
    }

    public void testViewModelNamedByHintCommentResolves() {
        configure("<window viewModel=\"@id('vm') @init(arg.viewModel)\">\n" +
                  "    <!-- @init('com.example.OrderViewModel') -->\n" +
                  "    <button id=\"btn\" onClick=\"@command('save')\"/>\n" +
                  "</window>\n");

        assertMethod("save", single(tag("btn")).target());
    }

    public void testUnknownCommandIsListedWithoutTargetAndStaysAnError() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('nosuch')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(ListenerSource.COMMAND, entry.source());
        assertNull(entry.target());
        assertTrue("the binding is registered whether or not the method exists",
                entry.determined());
        assertTrue("the unresolved command keeps its error", hasErrorOn("nosuch"));
    }

    public void testCommandWithoutViewModelClassIsListedWithoutTarget() {
        configure("<window viewModel=\"@id('vm') @init('com.example.Missing')\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('save')\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals(ListenerSource.COMMAND, entry.source());
        assertNull(entry.target());
    }

    public void testCommandNamedByExpressionIsUndetermined() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command(vm.dyn)\"/>\n" +
                  "</window>\n");

        ListenerEntry entry = single(tag("btn"));

        assertEquals("onClick", entry.event());
        assertEquals(ListenerSource.COMMAND, entry.source());
        assertNull(entry.target());
        assertFalse(entry.determined());
        assertEquals("@command(vm.dyn)", entry.detail());
    }

    public void testEachEventAttributeIsOneEntry() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('save')\"" +
                  " onDoubleClick=\"@command('remove')\"/>\n" +
                  "</window>\n");

        List<ListenerEntry> entries = entries(tag("btn"));

        assertEquals(List.of("onClick", "onDoubleClick"),
                entries.stream().map(ListenerEntry::event).toList());
        assertMethod("save", entries.get(0).target());
        assertMethod("deleteOrder", entries.get(1).target());
    }

    public void testCommandParametersDoNotAddEntries() {
        configure("<window viewModel=\"" + VIEW_MODEL + "\">\n" +
                  "    <button id=\"btn\" onClick=\"@command('save', after='remove')\"/>\n" +
                  "</window>\n");

        assertMethod("save", single(tag("btn")).target());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void configure(String zul) {
        myFixture.configureByText("page.zul", zul);
    }

    private List<ListenerEntry> entries(XmlTag tag) {
        return ZulListenerModel.of((XmlFile) myFixture.getFile()).entriesOf(tag);
    }

    private ListenerEntry single(XmlTag tag) {
        List<ListenerEntry> entries = entries(tag);
        assertEquals("expected one listener, got " + entries, 1, entries.size());
        return entries.get(0);
    }

    private XmlTag tag(String id) {
        return PsiTreeUtil.findChildrenOfType(myFixture.getFile(), XmlTag.class).stream()
                .filter(tag -> id.equals(tag.getAttributeValue("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no tag with id " + id));
    }

    private boolean hasErrorOn(String text) {
        String fileText = myFixture.getFile().getText();
        return myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
                .anyMatch(info -> fileText.substring(info.getStartOffset(), info.getEndOffset())
                        .contains(text));
    }

    private static void assertMethod(String expectedName, PsiElement target) {
        assertTrue("expected the method " + expectedName + ", got " + target,
                target instanceof PsiMethod);
        assertEquals(expectedName, ((PsiMethod) target).getName());
    }
}

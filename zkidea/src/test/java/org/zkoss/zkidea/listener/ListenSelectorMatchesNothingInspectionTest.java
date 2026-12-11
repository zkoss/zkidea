package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.InspectionsKt;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

/**
 * Issue #97 step 10: a {@code @Listen} selector of an applied {@code SelectorComposer} that
 * selects no component is a warning on the composer's class name in {@code apply}, unless
 * something on the page or in the composer could supply the component at run time. The
 * inspection is enabled through its {@code plugin.xml} registration.
 */
public class ListenSelectorMatchesNothingInspectionTest
        extends LightJavaCodeInsightFixtureTestCase {

    private static final String APPLY = " apply=\"com.example.OrderComposer\"";
    private static final String MESSAGE_SUFFIX = "matches no component";

    private int fileCount;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkComposerStubs.addTo(myFixture);
        InspectionsKt.enableInspectionTool(getProject(),
                new LocalInspectionToolWrapper(registration()), getTestRootDisposable());
    }

    public void testRegistrationIsAnEnabledXmlWarningWithADescription() {
        LocalInspectionEP registration = registration();

        assertTrue(registration.enabledByDefault);
        assertEquals("WARNING", registration.level);
        assertEquals("XML", registration.language);
        assertNotNull(new LocalInspectionToolWrapper(registration).loadDescription());
    }

    public void testMisspelledIdIsReportedOnTheComposerClassName() {
        addComposer("OrderComposer", "@Listen(\"onClick=#sav\") public void submit() { }");

        assertWarningsOn("<window id=\"win\"" + APPLY + ">\n" +
                         "    <button id=\"save\"/>\n" +
                         "</window>\n", "com.example.OrderComposer");
        assertEquals("Selector '#sav' of OrderComposer.submit() matches no component",
                warnings().get(0).getDescription());
    }

    public void testOnlyTheComposerWithTheMissIsReported() {
        addComposer("AuditComposer", "@Listen(\"onClick=#save\") public void audit() { }");
        addComposer("OrderComposer", "@Listen(\"onClick=#sav\") public void submit() { }");

        assertWarningsOn("<window id=\"win\"" +
                         " apply=\"com.example.AuditComposer, com.example.OrderComposer\">\n" +
                         "    <button id=\"save\"/>\n" +
                         "</window>\n", "com.example.OrderComposer");
    }

    public void testMatchingSelectorsAreNotReported() {
        addComposer("OrderComposer",
                "@Listen(\"onClick=#save; onOK=textbox\") public void submit() { }");

        assertWarningsOn("<window id=\"win\"" + APPLY + ">\n" +
                         "    <button id=\"save\"/>\n" +
                         "    <textbox/>\n" +
                         "</window>\n");
    }

    public void testComplexSelectorIsNotReported() {
        addComposer("OrderComposer", "@Listen(\"onClick=#win > #sav\") public void submit() { }");

        assertWarningsOn("<window id=\"win\"" + APPLY + ">\n" +
                         "    <button id=\"save\"/>\n" +
                         "</window>\n");
    }

    public void testMissThatRunTimeContentMayExplainIsNotReported() {
        addComposer("OrderComposer", "@Listen(\"onClick=#sav\") public void submit() { }");

        for (String content : List.of("<include src=\"part.zul\"/>",
                "<groupbox fulfill=\"onOpen\"><button/></groupbox>",
                "<button id=\"${name}\"/>",
                "<button id=\"@load(vm.id)\"/>")) {
            assertWarningsOn("<window id=\"win\"" + APPLY + ">\n" +
                             "    " + content + "\n" +
                             "</window>\n");
        }
    }

    public void testMissOfAComposerThatRegistersListenersInCodeIsNotReported() {
        addComposer("OrderComposer", "@Listen(\"onClick=#sav\") public void submit() { }\n" +
                    "public void wire(org.zkoss.zk.ui.Component comp) {\n" +
                    "    comp.addEventListener(\"onX\", null);\n" +
                    "}");

        assertWarningsOn("<window id=\"win\"" + APPLY + ">\n" +
                         "    <button id=\"save\"/>\n" +
                         "</window>\n");
    }

    public void testComposersThatCannotBeAnalysedAreNotReported() {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "import org.zkoss.zk.ui.util.GenericForwardComposer;\n" +
                           "public class ForwardComposer extends GenericForwardComposer {\n" +
                           "    @Listen(\"onClick=#sav\") public void submit() { }\n" +
                           "}\n");

        for (String apply : List.of("${ctrl}", "com.example.Missing",
                "com.example.ForwardComposer")) {
            assertWarningsOn("<window id=\"win\" apply=\"" + apply + "\">\n" +
                             "    <button id=\"save\"/>\n" +
                             "</window>\n");
        }
    }

    public void testNonZulFileIsNotChecked() {
        addComposer("OrderComposer", "@Listen(\"onClick=#sav\") public void submit() { }");
        myFixture.configureByText("page.xml", "<window id=\"win\"" + APPLY + "/>\n");

        assertEquals(List.of(), warnings());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void addComposer(String name, String body) {
        myFixture.addClass("package com.example;\n" +
                           "import org.zkoss.zk.ui.select.SelectorComposer;\n" +
                           "import org.zkoss.zk.ui.select.annotation.Listen;\n" +
                           "public class " + name + " extends SelectorComposer {\n" +
                           body + "\n" +
                           "}\n");
    }

    /** Asserts that the warnings of this inspection cover exactly {@code texts}, in order. */
    private void assertWarningsOn(String zul, String... texts) {
        myFixture.configureByText("page" + fileCount++ + ".zul", zul);
        String text = myFixture.getEditor().getDocument().getText();
        List<String> covered = warnings().stream()
                .map(info -> text.substring(info.getStartOffset(), info.getEndOffset()))
                .toList();
        assertEquals(zul, List.of(texts), covered);
    }

    private List<HighlightInfo> warnings() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.WARNING)
                .filter(info -> info.getDescription() != null
                        && info.getDescription().endsWith(MESSAGE_SUFFIX))
                .toList();
    }

    private static LocalInspectionEP registration() {
        return LocalInspectionEP.LOCAL_INSPECTION.getExtensionList().stream()
                .filter(ep -> ListenSelectorMatchesNothingInspection.class.getName()
                        .equals(ep.implementationClass))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the inspection is not registered"));
    }
}

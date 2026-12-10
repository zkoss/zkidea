package org.zkoss.zkidea.listener;

import java.util.List;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.testFramework.InspectionsKt;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

/**
 * Issue #97 step 10: a {@code forward} target naming a component that the page cannot have is a
 * warning on that name, unless something on the page could supply the name at run time
 * (design rule R9). The inspection is enabled through its {@code plugin.xml} registration.
 */
public class ForwardTargetNotFoundInspectionTest extends BasePlatformTestCase {

    private static final String MESSAGE_SUFFIX = "not found in this ID space";

    private int fileCount;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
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

    public void testMissingTargetIsReportedOnItsName() {
        assertWarningsOn("<window>\n" +
                         "    <listbox id=\"list\"/>\n" +
                         "    <button forward=\"onClick=lst.onDel\"/>\n" +
                         "</window>\n", "lst");
        assertEquals("'lst' not found in this ID space", warnings().get(0).getDescription());
    }

    public void testEachMissingItemIsReported() {
        assertWarningsOn("<window>\n" +
                         "    <button forward=\"onClick=lst.onDel, onOK=box.onDel\"/>\n" +
                         "</window>\n", "lst", "box");
    }

    public void testMissingNameAfterSlashIsReported() {
        assertWarningsOn("<window>\n" +
                         "    <window id=\"inner\"/>\n" +
                         "    <button forward=\"onClick=inner/lst.onDel\"/>\n" +
                         "</window>\n", "lst");
    }

    public void testTargetsThatResolveAreNotReported() {
        assertWarningsOn("<window id=\"outer\">\n" +
                         "    <listbox id=\"list\"/>\n" +
                         "    <window id=\"inner\">\n" +
                         "        <button forward=\"onClick=list.onDel, onOK=onSubmit\"/>\n" +
                         "    </window>\n" +
                         "</window>\n");
    }

    public void testTargetsKnownOnlyAtRunTimeAreNotReported() {
        assertWarningsOn("<window>\n" +
                         "    <button forward=\"onClick=${x}.onY, onOK=self.onY\"/>\n" +
                         "    <button forward=\"onClick=spaceOwner.onY, onOK=desktop.onY\"/>\n" +
                         "</window>\n");
    }

    public void testNamesThePageCanDefineAreNotReported() {
        assertWarningsOn("<window>\n" +
                         "    <zscript>Object lst = null;</zscript>\n" +
                         "    <button forward=\"onClick=lst.onDel\"/>\n" +
                         "</window>\n");
        assertWarningsOn("<?variable-resolver class=\"com.example.Resolver\"?>\n" +
                         "<window>\n" +
                         "    <button forward=\"onClick=lst.onDel\"/>\n" +
                         "</window>\n");
        assertWarningsOn("<window>\n" +
                         "    <custom-attributes lst=\"x\"/>\n" +
                         "    <button forward=\"onClick=lst.onDel\"/>\n" +
                         "</window>\n");
        assertWarningsOn("<window>\n" +
                         "    <textbox id=\"${name}\"/>\n" +
                         "    <button forward=\"onClick=lst.onDel\"/>\n" +
                         "</window>\n");
    }

    public void testNonZulFileIsNotChecked() {
        myFixture.configureByText("page.xml",
                "<window>\n" +
                "    <button forward=\"onClick=lst.onDel\"/>\n" +
                "</window>\n");

        assertEquals(List.of(), warnings());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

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
                .filter(ep -> ForwardTargetNotFoundInspection.class.getName()
                        .equals(ep.implementationClass))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the inspection is not registered"));
    }
}

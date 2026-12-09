package org.zkoss.zkidea.marble;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.InspectionsKt;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import static org.zkoss.zkidea.marble.ZulLibraries.MANIFEST;
import static org.zkoss.zkidea.marble.ZulLibraries.ZK10;

/**
 * Issue #89: a {@code z-*} class one edit away from a manifest name gets a weak warning and a quick
 * fix. The inspection is enabled through its {@code plugin.xml} registration, so the severity seen
 * here is the one users get.
 */
public class UnknownUtilityClassInspectionTest extends BasePlatformTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        InspectionsKt.enableInspectionTool(getProject(), new LocalInspectionToolWrapper(registration()),
                getTestRootDisposable());
    }

    public void testRegistration_enabledByDefaultAsWeakWarning() {
        LocalInspectionEP registration = registration();

        assertTrue(registration.enabledByDefault);
        assertEquals("WEAK WARNING", registration.level);
        assertEquals("XML", registration.language);
        assertNotNull(new LocalInspectionToolWrapper(registration).loadDescription());
    }

    public void testMisspelledClass_weakWarningWithSuggestion() throws Exception {
        attachZk11(realManifest());

        assertWarningsOn("<div sclass=\"z-d-flx\"/>", "z-d-flx");
        assertEquals("Unknown utility class 'z-d-flx'. Did you mean 'z-d-flex'?", warnings().get(0).getDescription());
    }

    public void testQuickFix_replacesOnlyThatClass() throws Exception {
        attachZk11(realManifest());
        myFixture.configureByText("test.zul", "<div sclass=\"z-p-4 z-d-fl<caret>x z-vstack\"/>");

        IntentionAction fix = myFixture.findSingleIntention("Replace with 'z-d-flex'");
        myFixture.launchAction(fix);

        myFixture.checkResult("<div sclass=\"z-p-4 z-d-flex z-vstack\"/>");
    }

    public void testFixAll_replacesEveryMisspellingInOneValue() throws Exception {
        attachZk11(realManifest());
        myFixture.configureByText("test.zul", "<div sclass=\"z-p-55 z-d-fl<caret>x z-gap-22\"/>");

        myFixture.launchAction(myFixture.findSingleIntention("Fix all 'Unknown ZK utility class' problems in file"));

        myFixture.checkResult("<div sclass=\"z-p-5 z-d-flex z-gap-2\"/>");
    }

    public void testSwappedAdjacentLetters_countAsOneEdit() throws Exception {
        attachZk11(realManifest());

        assertWarningsOn("<div sclass=\"z-d-felx\"/>", "z-d-felx");
    }

    public void testTwoEditsAway_noWarning() throws Exception {
        attachZk11(realManifest());

        assertWarningsOn("<div sclass=\"z-d-flyy\"/>");
    }

    public void testKnownClasses_noWarning() throws Exception {
        attachZk11(realManifest());

        assertWarningsOn("<div sclass=\"z-p-4 z-d-flex\"/>");
    }

    public void testOtherZkClassesWithRealManifest_noWarning() throws Exception {
        attachZk11(realManifest());

        assertWarningsOn("<div sclass=\"my-card z-button z-grid z-panel z-menu z-a z-a-content\"/>");
        assertWarningsOn("<button iconSclass=\"z-icon-home\"/>");
    }

    public void testIconClassOneEditAway_noWarning() throws Exception {
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-icon-homes", "layout", "a: 1")));

        assertWarningsOn("<button iconSclass=\"z-icon-home\"/>");
    }

    public void testClassWithoutUtilityPrefixOneEditAway_noWarning() throws Exception {
        attachZk11(MANIFEST);

        assertWarningsOn("<div sclass=\"zp-4\"/>");
    }

    public void testOtherClassAttributes_warn() throws Exception {
        attachZk11(MANIFEST);

        assertWarningsOn("<window contentSclass=\"z-d-flx\"/>", "z-d-flx");
        assertWarningsOn("<zk xmlns:n=\"native\"><n:div class=\"z-d-flx\"/></zk>", "z-d-flx");
        assertWarningsOn("<zk xmlns:x=\"xhtml\"><x:div class=\"z-p-5 z-d-flx\"/></zk>", "z-p-5", "z-d-flx");
    }

    public void testNonClassAttributes_noWarning() throws Exception {
        attachZk11(MANIFEST);

        assertWarningsOn("<div class=\"z-d-flx\" zclass=\"z-d-flx\" style=\"z-d-flx\"/>");
    }

    public void testIceblueTheme_noWarning() throws Exception {
        attachZk11(MANIFEST);
        myFixture.addFileToProject("WEB-INF/zk.xml", UtilityClassCatalogsTest.zkXml("iceblue"));

        assertWarningsOn("<div sclass=\"z-d-flx\"/>");
    }

    public void testBundledList_noWarning() throws Exception {
        ZulLibraries.declareJar(getTestRootDisposable(), getModule(), ZulLibraries.missingJar("zul-11.0.0.jar"));

        assertWarningsOn("<div sclass=\"z-d-flx\"/>");
    }

    public void testNoManifest_noWarning() throws Exception {
        ZulLibraries.attachWithoutManifest(getTestRootDisposable(), getModule(), ZK10);

        assertWarningsOn("<div sclass=\"z-d-flx\"/>");
    }

    public void testBindingOrElValue_noWarning() throws Exception {
        attachZk11(MANIFEST);

        assertWarningsOn("<window viewModel=\"@id('vm') @init('foo.VM')\"><div sclass=\"@load(vm.cls)\"/></window>");
        assertWarningsOn("<div sclass=\"${cls} z-d-flx\"/>");
    }

    public void testNonZulFile_noWarning() throws Exception {
        attachZk11(MANIFEST);
        myFixture.configureByText("test.xml", "<div sclass=\"z-d-flx\"/>");

        assertEquals(List.of(), warnings());
    }

    public void testLibrarySwapped_nextCheckUsesNewList() throws Exception {
        Disposable zk11 = ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), MANIFEST);
        assertWarningsOn("<div sclass=\"z-d-flx\"/>", "z-d-flx");

        Disposer.dispose(zk11);
        attachZk11(ZulLibraries.manifest(ZulLibraries.entry("z-p-4", "spacing", "padding: 16px")));

        assertWarningsOn("<div sclass=\"z-d-flx z-p-5\"/>", "z-p-5");
    }

    private void attachZk11(String manifest) throws Exception {
        ZulLibraries.attachZk11(getTestRootDisposable(), getModule(), manifest);
    }

    /** Asserts that the weak warnings cover exactly {@code tokens}, in order. */
    private void assertWarningsOn(String zul, String... tokens) {
        myFixture.configureByText("test.zul", zul);
        String text = myFixture.getEditor().getDocument().getText();
        List<String> covered = warnings().stream()
                .map(info -> text.substring(info.getStartOffset(), info.getEndOffset()))
                .collect(Collectors.toList());
        assertEquals(List.of(tokens), covered);
    }

    /** Only weak warnings: a stronger severity would mean the registration's level is not applied. */
    private List<HighlightInfo> warnings() {
        List<HighlightInfo> infos = myFixture.doHighlighting();
        List<HighlightInfo> warnings = infos.stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.WEAK_WARNING)
                .collect(Collectors.toList());
        assertEquals("other warnings: " + infos, 0, infos.stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.WARNING
                        && info.getDescription() != null && info.getDescription().startsWith("Unknown utility class"))
                .count());
        return warnings;
    }

    private static LocalInspectionEP registration() {
        return LocalInspectionEP.LOCAL_INSPECTION.getExtensionList().stream()
                .filter(ep -> UnknownUtilityClassInspection.class.getName().equals(ep.implementationClass))
                .findFirst()
                .orElseThrow(() -> new AssertionError("UnknownUtilityClassInspection is not registered"));
    }

    private static String realManifest() throws IOException {
        try (InputStream stream = UtilityClassManifests.class.getResourceAsStream("utility-classes.json")) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

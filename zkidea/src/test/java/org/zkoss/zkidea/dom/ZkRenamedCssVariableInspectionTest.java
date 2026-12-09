package org.zkoss.zkidea.dom;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.zkoss.zkidea.inspection.ZkRenamedCssVariableInspection;

import java.util.List;

import static org.zkoss.zkidea.dom.ZkSchemaLibraries.NEW;
import static org.zkoss.zkidea.dom.ZkSchemaLibraries.OLD;

/**
 * Fixture tests for the ZK 11 renamed CSS variable inspection (issue #93). It lives in this package
 * to attach the package-private {@link ZkSchemaLibraries} as the module's ZK 10 or 11 library.
 */
public class ZkRenamedCssVariableInspectionTest extends BasePlatformTestCase {

    private static final String SHORT_NAME = "ZkRenamedCssVariable";
    private static final String FIX_ALL = "Fix all 'CSS variable renamed in ZK 11' problems in file";
    private static final String REPLACE_WITH_DISABLED_COLOR = "Replace with '--zk-input-disabled-color'";
    private static final String MESSAGE_PREFIX = "Renamed in ZK 11 to ";
    private static final String CSS_WITH_OLD_NAMES = ".a {\n"
            + "  --zk-input-disable-color: red;\n"
            + "  background: var(--zk-checked-color);\n"
            + "}\n";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkSchemaLibraries.allowAccess(getTestRootDisposable());
        myFixture.enableInspections(registeredInspection().instantiateTool());
    }

    public void testRegistration_isAWarningEnabledByDefault() {
        LocalInspectionEP registration = registeredInspection();

        assertEquals(ZkRenamedCssVariableInspection.class.getName(),
                registration.implementationClass);
        assertEquals("CSS variable renamed in ZK 11", registration.displayName);
        assertEquals("ZK", registration.groupDisplayName);
        assertTrue(registration.enabledByDefault);
        assertEquals("WARNING", registration.level);
        String description = new LocalInspectionToolWrapper(registration).loadDescription();
        assertNotNull(description);
        assertTrue(description, description.contains("ZK 11"));
    }

    public void testFixAllInCssFile_replacesEveryOldNameWhateverItsLengthChange() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a {\n"
                + "  background: var(<caret>--zk-checked-color);\n"
                + "  --zk-input-disable-color: red;\n"
                + "  color: var(--zk-input-disable-color);\n"
                + "  border-color: var(--zk-menu-popup-separator-border);\n"
                + "}\n");

        myFixture.launchAction(myFixture.findSingleIntention(FIX_ALL));

        myFixture.checkResult(".a {\n"
                + "  background: var(--zk-checked-accent-color);\n"
                + "  --zk-input-disabled-color: red;\n"
                + "  color: var(--zk-input-disabled-color);\n"
                + "  border-color: var(--zk-menu-popup-separator-border-color);\n"
                + "}\n");
    }

    /** Fix-all orders problems by line, so several on one line must not shift each other's ranges. */
    public void testFixAllOnOneCssLine_replacesEveryOldNameWhateverItsLengthChange() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a { color: var(<caret>--zk-text-color-default3);"
                + " background: var(--zk-checked-color); --zk-input-disable-color: red;"
                + " border-color: var(--zk-input-disable-color); }\n");

        myFixture.launchAction(myFixture.findSingleIntention(FIX_ALL));

        myFixture.checkResult(".a { color: var(--zk-text-color-inverse);"
                + " background: var(--zk-checked-accent-color); --zk-input-disabled-color: red;"
                + " border-color: var(--zk-input-disabled-color); }\n");
    }

    public void testFixAllInZulFile_replacesEveryOldNameInOneStyleAttribute() {
        attach(NEW);
        myFixture.configureByText("page.zul", "<zk>\n"
                + "  <div style=\"color: var(<caret>--zk-checked-color); --zk-menu-background: #fff;"
                + " border-color: var(--zk-input-disable-color); --zk-input-disable-color: red\"/>\n"
                + "  <div style=\"--zk-input-disable-color: gray\"/>\n"
                + "</zk>\n");

        myFixture.launchAction(myFixture.findSingleIntention(FIX_ALL));

        myFixture.checkResult("<zk>\n"
                + "  <div style=\"color: var(--zk-checked-accent-color); --zk-menu-background-color: #fff;"
                + " border-color: var(--zk-input-disabled-color); --zk-input-disabled-color: red\"/>\n"
                + "  <div style=\"--zk-input-disabled-color: gray\"/>\n"
                + "</zk>\n");
    }

    public void testDeclarationInCssFile_isWarnedWithTheNewName() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a { --zk-input-disable-color: red; }\n");

        List<HighlightInfo> warnings = renamedVariableWarnings();

        assertEquals(1, warnings.size());
        HighlightInfo warning = warnings.get(0);
        assertEquals("Renamed in ZK 11 to '--zk-input-disabled-color'", warning.getDescription());
        assertEquals(HighlightSeverity.WARNING, warning.getSeverity());
        assertEquals("--zk-input-disable-color", textOf(warning));
    }

    public void testReferenceInCssFile_isWarned() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a { background: var(--zk-checked-color); }\n");

        assertEquals(List.of("--zk-checked-color"), flaggedNames());
        assertEquals("Renamed in ZK 11 to '--zk-checked-accent-color'",
                renamedVariableWarnings().get(0).getDescription());
    }

    public void testSingleFix_replacesOnlyThatOldName() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a {\n"
                + "  --zk-input-disable-color: red;\n"
                + "  color: var(<caret>--zk-input-disable-color, black);\n"
                + "}\n");

        myFixture.launchAction(myFixture.findSingleIntention(REPLACE_WITH_DISABLED_COLOR));

        myFixture.checkResult(".a {\n"
                + "  --zk-input-disable-color: red;\n"
                + "  color: var(--zk-input-disabled-color, black);\n"
                + "}\n");
    }

    public void testComponentSpecificSourceVariable_isNotWarned() {
        attach(NEW);
        myFixture.configureByText("theme.css",
                ".a { border-radius: var(--zk-button-border-radius); color: var(--zk-checked-color); }\n");

        assertEquals(List.of("--zk-checked-color"), flaggedNames());
    }

    public void testNewNames_whoseOldNamesArePrefixes_areNotWarned() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a {\n"
                + "  --zk-input-disabled-color: red;\n"
                + "  background: var(--zk-menu-background-color);\n"
                + "  color: var(--zk-menu-background);\n"
                + "  --app--zk-menu-background: blue;\n"
                + "}\n");

        assertEquals(List.of("--zk-menu-background"), flaggedNames());
    }

    public void testZk10Module_isNotWarnedButTheSameFileIsInZk11() {
        Disposable zk10 = attach(OLD);
        myFixture.configureByText("theme.css", CSS_WITH_OLD_NAMES);
        assertEquals(List.of(), flaggedNames());

        Disposer.dispose(zk10);
        attach(NEW);
        myFixture.configureByText("theme.css", CSS_WITH_OLD_NAMES);
        assertEquals(List.of("--zk-input-disable-color", "--zk-checked-color"), flaggedNames());
    }

    public void testModuleWithoutZk_isNotWarned() {
        myFixture.configureByText("theme.css", CSS_WITH_OLD_NAMES);

        assertEquals(List.of(), flaggedNames());
    }

    public void testOtherFileTypes_areNotWarned() {
        attach(NEW);
        myFixture.configureByText("notes.txt", CSS_WITH_OLD_NAMES);
        assertEquals(List.of(), flaggedNames());

        myFixture.configureByText("theme.css", CSS_WITH_OLD_NAMES);
        assertEquals(2, flaggedNames().size());
    }

    public void testStyleAttributeInZul_isWarned() {
        attach(NEW);
        myFixture.configureByText("page.zul", "<zk>\n  <div style=\"--zk-menu-background: #fff\"/>\n</zk>\n");

        assertEquals(List.of("--zk-menu-background"), flaggedNames());
        assertEquals("Renamed in ZK 11 to '--zk-menu-background-color'",
                renamedVariableWarnings().get(0).getDescription());
    }

    public void testStyleElementContentInZul_isWarned() {
        attach(NEW);
        myFixture.configureByText("page.zul", "<zk>\n"
                + "  <style>.a { color: var(--zk-checked-color); }</style>\n"
                + "  <style><![CDATA[ .b > .c { --zk-input-disable-color: red; } ]]></style>\n"
                + "</zk>\n");

        assertEquals(List.of("--zk-checked-color", "--zk-input-disable-color"), flaggedNames());
    }

    public void testSingleFixInStyleAttribute_replacesOnlyThatOldName() {
        attach(NEW);
        myFixture.configureByText("page.zul", "<zk>\n"
                + "  <div style=\"--zk-input-disable-color: red; color: var(<caret>--zk-input-disable-color)\"/>\n"
                + "</zk>\n");

        myFixture.launchAction(myFixture.findSingleIntention(REPLACE_WITH_DISABLED_COLOR));

        myFixture.checkResult("<zk>\n"
                + "  <div style=\"--zk-input-disable-color: red; color: var(--zk-input-disabled-color)\"/>\n"
                + "</zk>\n");
    }

    public void testOtherZulPlaces_areNotWarned() {
        attach(NEW);
        myFixture.configureByText("page.zul", "<zk>\n"
                + "  <div sclass=\"--zk-menu-background\" style=\"color: var(--zk-checked-color)\"/>\n"
                + "  <label value=\"var(--zk-input-disable-color)\"/>\n"
                + "  <zscript>String name = \"--zk-menu-background\";</zscript>\n"
                + "  <!-- --zk-menu-background -->\n"
                + "  <style><!-- --zk-input-disable-color --> .a { color: var(--zk-checked-color); }</style>\n"
                + "</zk>\n");

        assertEquals(List.of("--zk-checked-color", "--zk-checked-color"), flaggedNames());
    }

    public void testZulInZk10Module_isNotWarnedButTheSamePageIsInZk11() {
        String page = "<zk>\n  <div style=\"--zk-menu-background: #fff\"/>\n"
                + "  <style>.a { color: var(--zk-checked-color); }</style>\n</zk>\n";
        Disposable zk10 = attach(OLD);
        myFixture.configureByText("page.zul", page);
        assertEquals(List.of(), flaggedNames());

        Disposer.dispose(zk10);
        attach(NEW);
        myFixture.configureByText("page.zul", page);
        assertEquals(List.of("--zk-menu-background", "--zk-checked-color"), flaggedNames());
    }

    public void testZkXmlFiles_areNotWarned() {
        attach(NEW);
        String content = "<language-addon>\n  <style>.a { color: var(--zk-checked-color); }</style>\n"
                + "  <div style=\"--zk-menu-background: #fff\"/>\n</language-addon>\n";
        myFixture.configureByText("lang-addon.xml", content);
        assertEquals(List.of(), flaggedNames());

        myFixture.configureByText("zk.xml", content);
        assertEquals(List.of(), flaggedNames());
    }

    public void testPreviewInCssFile_showsTheReplacement() {
        attach(NEW);
        myFixture.configureByText("theme.css", ".a { color: var(<caret>--zk-input-disable-color); }\n");

        String preview = myFixture.getIntentionPreviewText(
                myFixture.findSingleIntention(REPLACE_WITH_DISABLED_COLOR));

        assertEquals(".a { color: var(--zk-input-disabled-color); }\n", preview);
    }

    public void testPreviewInStyleAttribute_showsTheReplacement() {
        attach(NEW);
        myFixture.configureByText("page.zul",
                "<zk>\n  <div style=\"color: var(<caret>--zk-input-disable-color)\"/>\n</zk>\n");

        String preview = myFixture.getIntentionPreviewText(
                myFixture.findSingleIntention(REPLACE_WITH_DISABLED_COLOR));

        assertEquals("<zk>\n  <div style=\"color: var(--zk-input-disabled-color)\"/>\n</zk>\n", preview);
    }

    private static LocalInspectionEP registeredInspection() {
        return LocalInspectionEP.LOCAL_INSPECTION.getExtensionList().stream()
                .filter(registration -> SHORT_NAME.equals(registration.getShortName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(SHORT_NAME + " is not in plugin.xml"));
    }

    private Disposable attach(String version) {
        return ZkSchemaLibraries.attach(getTestRootDisposable(), getModule(), version);
    }

    private List<HighlightInfo> renamedVariableWarnings() {
        return myFixture.doHighlighting().stream()
                .filter(info -> info.getDescription() != null
                        && info.getDescription().startsWith(MESSAGE_PREFIX))
                .toList();
    }

    /** The highlighted text of each warning, in file order. */
    private List<String> flaggedNames() {
        return renamedVariableWarnings().stream()
                .sorted((a, b) -> Integer.compare(a.getStartOffset(), b.getStartOffset()))
                .map(this::textOf)
                .toList();
    }

    private String textOf(HighlightInfo info) {
        return myFixture.getFile().getText().substring(info.getStartOffset(), info.getEndOffset());
    }
}

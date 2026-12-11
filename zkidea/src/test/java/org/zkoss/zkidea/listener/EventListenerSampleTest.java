package org.zkoss.zkidea.listener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerInfo.LineMarkerGutterIconRenderer;
import com.intellij.codeInspection.LocalInspectionEP;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.InspectionsKt;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.zkoss.zkidea.preview.RepoRoot;

/**
 * The issue #97 sample in {@code manual-test/} shows what its manual check steps promise: the
 * gutter icon and tooltip of every listening tag, and exactly the two warnings. The sample's own
 * Java sources are analysed against the ZK stubs, so an edit to the sample that silences a
 * warning (a {@code <zscript>}, an include, an {@code addEventListener} call) fails here.
 */
public class EventListenerSampleTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String SAMPLE_ZUL = "manual-test/src/main/webapp/event-listeners.zul";
    private static final String SAMPLE_JAVA =
            "manual-test/src/main/java/com/example/plugin/test/listener/";
    private static final String HOLLOW = "hollow: ";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ZkComposerStubs.addTo(myFixture);
        myFixture.addClass("package org.zkoss.bind.annotation;\n" +
                           "public @interface Command { String[] value() default {}; }\n");
        myFixture.addClass("package org.zkoss.bind.annotation;\n" +
                           "public @interface GlobalCommand { String[] value() default {}; }\n");
        for (String name : List.of("OrderComposer", "LegacyComposer", "OrderViewModel")) {
            myFixture.addClass(read(SAMPLE_JAVA + name + ".java"));
        }
        enable(ListenSelectorMatchesNothingInspection.class);
        enable(ForwardTargetNotFoundInspection.class);
        myFixture.configureByText("event-listeners.zul", read(SAMPLE_ZUL));
    }

    public void testEveryListeningTagHasItsIconAndTooltip() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("orderWin", "onSubmit, 1 not determinable statically");
        expected.put("keyword", "onOK");
        expected.put("save", "onClick");
        expected.put("export", "onClick");
        expected.put("print", "onClick (client)");
        expected.put("help", "onClick");
        expected.put("submitBtn", "onClick (forwarded)");
        expected.put("delete", HOLLOW + "1 not determinable statically");
        expected.put("legacyWin", "onSubmit, 1 not determinable statically");
        expected.put("cancel", "onClick");
        expected.put("ok", "onClick (forwarded)");
        expected.put("vmSave", "onClick");
        expected.put("vmRefresh", "onClick");
        expected.put("dynamicArea", HOLLOW + "1 not determinable statically");

        assertEquals(expected, markersById());
    }

    public void testTheTypoAndTheMissingForwardTargetAreTheOnlyWarnings() {
        String text = myFixture.getEditor().getDocument().getText();

        List<String> warnings = myFixture.doHighlighting().stream()
                .filter(info -> info.getSeverity() == HighlightSeverity.WARNING)
                .map(info -> text.substring(info.getStartOffset(), info.getEndOffset())
                        + ": " + info.getDescription())
                .toList();

        assertEquals(List.of(
                "com.example.plugin.test.listener.OrderComposer: "
                + "Selector '#sav' of OrderComposer.submit() matches no component",
                "lst: 'lst' not found in this ID space"), warnings);
    }

    /** The tooltip of each event listener icon by tag id, prefixed when the icon is hollow. */
    private Map<String, String> markersById() {
        Map<String, String> markers = new LinkedHashMap<>();
        for (Object gutter : myFixture.findAllGutters()) {
            if (gutter instanceof LineMarkerGutterIconRenderer<?> renderer) {
                LineMarkerInfo<?> info = renderer.getLineMarkerInfo();
                String prefix = info.getIcon() == EventListenerIcons.UNDETERMINED ? HOLLOW : "";
                if (info.getIcon() == EventListenerIcons.LISTENER || !prefix.isEmpty()) {
                    XmlTag tag = (XmlTag) info.getElement().getParent();
                    markers.put(tag.getAttributeValue("id"), prefix + info.getLineMarkerTooltip());
                }
            }
        }
        return markers;
    }

    private void enable(Class<?> inspection) {
        LocalInspectionEP registration = LocalInspectionEP.LOCAL_INSPECTION.getExtensionList()
                .stream()
                .filter(ep -> inspection.getName().equals(ep.implementationClass))
                .findFirst()
                .orElseThrow(() -> new AssertionError(inspection + " is not registered"));
        InspectionsKt.enableInspectionTool(getProject(),
                new LocalInspectionToolWrapper(registration), getTestRootDisposable());
    }

    private static String read(String path) throws IOException {
        return Files.readString(RepoRoot.resolve(path).toPath(), StandardCharsets.UTF_8);
    }
}

package org.zkoss.zkpreview;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The {@code data-zkpreview-placeholder} attribute that lets a consumer of the rendered page tell
 * placeholder text from the page's own. Read from the live DOM, because the ZK client builds the
 * elements: the served HTML only shows that the server sent the attribute to a widget, and some
 * widgets (a treeitem) have no element to put it on.
 */
class PlaceholderMarkerTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final String MARKER = "data-zkpreview-placeholder";

    static Stream<Variants.Named> releases() {
        return Variants.pinnedReleases();
    }

    @ParameterizedTest(name = "every placeholder kind is marked in the live DOM [{0}]")
    @MethodSource("releases")
    void everyPlaceholderIsMarked(Variants.Named variant) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(jars(variant), FIXTURES, null)) {
            inBrowser(engine, "/binding-marker.zul", page -> assertAll(
                    () -> assertMarkers(page, ".mWindow", "title=vm.pageTitle"),
                    () -> assertMarkers(page, ".mLabel", "value=vm.greeting"),
                    () -> assertMarkers(page, ".mQuoted", "value=vm.on ? 'yes' : \"a<b\""),
                    () -> assertMarkers(page, ".mTextbox", "placeholder=vm.hint\nvalue=vm.name"),
                    () -> assertMarkers(page, "span.mCombobox", "value=vm.choice"),
                    () -> assertMarkers(page, ".mBandbox", "value=vm.band"),
                    () -> assertMarkers(page, ".mButton", "label=vm.action"),
                    () -> assertMarkers(page, ".mCheckbox", "label=vm.agree"),
                    () -> assertMarkers(page, ".mZhtml", "title=vm.tip\nvalue=vm.markup"),
                    () -> assertMarkers(page, ".mListheader", "label=vm.head"),
                    () -> assertMarkers(page, ".mListbox .z-listcell", "label=vm.item"),
                    () -> assertMarkers(page, ".mTree .z-treecell", "label=vm.node"),
                    () -> assertMarkers(page, ".mGrid.z-grid", "model=vm.rows"),
                    () -> assertMarkers(page, ".mCell",
                            "value=each.name", "value=each.name", "value=each.name"),
                    () -> assertMarkers(page, ".mPlainRows", "model=vm.plainRows"),
                    () -> assertMarkers(page, ".mSelectbox", "model=vm.options")));
        }
    }

    @ParameterizedTest(name = "static text and an unset src are not marked [{0}]")
    @MethodSource("releases")
    void onlyPlaceholdersAreMarked(Variants.Named variant) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(jars(variant), FIXTURES, null)) {
            inBrowser(engine, "/binding-marker.zul", page -> {
                assertMarkers(page, ".mStatic", (String) null);
                assertMarkers(page, ".mImage", (String) null);
            });
        }
    }

    @ParameterizedTest(name = "a page whose controllers ran carries no marker [{0}]")
    @MethodSource("releases")
    void controllersOnRenderHasNoMarker(Variants.Named variant) throws Exception {
        try (RenderEngine engine = RenderEngineFactory.create(jars(variant), FIXTURES, null,
                ControllerPolicy.of(true, 30))) {
            RenderResult r = engine.renderZul("/binding-model.zul");
            assertEquals(ControllerOutcome.EXECUTED, r.getControllers(), r::getControllerFailure);
            inBrowser(engine, "/binding-model.zul", page -> {
                assertTrue(page.content().contains("CANARY-ROW-A"), "the ViewModel's rows must be shown");
                assertEquals(0, page.locator("[" + MARKER + "]").count(), page::content);
            });
        }
    }

    private static List<File> jars(Variants.Named variant) {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        return res.jars;
    }

    /**
     * The marker of each element {@code selector} matches, in document order; null is "no marker".
     * Its lines are sorted, because their order is not part of the contract.
     */
    private static void assertMarkers(Page page, String selector, String... expected) {
        Object actual = page.locator(selector)
                .evaluateAll("(els, name) => els.map(e => e.getAttribute(name))"
                        + ".map(v => v && v.split('\\n').sort().join('\\n'))", MARKER);
        List<String> wanted = expected.length == 1 ? Collections.singletonList(expected[0]) : List.of(expected);
        assertEquals(wanted, actual, selector);
    }

    private static void inBrowser(RenderEngine engine, String zulPath, Consumer<Page> check)
            throws Exception {
        PreviewHttpServer server = new PreviewHttpServer(engine, 0);
        server.start();
        try (Playwright playwright = Playwright.create(); Browser browser = launch(playwright)) {
            Page page = browser.newPage();
            page.navigate("http://127.0.0.1:" + server.getPort() + zulPath);
            page.waitForFunction("() => window.zk && zk.mounting === false && !zk.loading"
                    + " && document.querySelector('.z-grid')");
            check.accept(page);
        } finally {
            server.stop();
        }
    }

    /** Skips only when there is no browser to launch; a failure after that is a real one. */
    private static Browser launch(Playwright playwright) {
        try {
            return playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
        } catch (PlaywrightException e) {
            return Assumptions.abort("no Playwright browser: " + e.getMessage());
        }
    }
}

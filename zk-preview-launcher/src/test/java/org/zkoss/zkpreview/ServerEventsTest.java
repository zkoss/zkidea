package org.zkoss.zkpreview;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Server events with controllers on (FR-34): a render whose controllers ran keeps its desktop, so
 * the browser's {@code POST /zkau} reaches the page's Composer or ViewModel and the DOM shows the
 * page after the event. Isolated renders keep answering the empty AU envelope.
 */
class ServerEventsTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final String COMPOSER_PAGE = "/au/composer.zul";
    private static final String VIEWMODEL_PAGE = "/au/viewmodel.zul";
    private static final String AU_HEADER = "x-zk-preview-au";
    private static final int TIMEOUT_MS = 15000;

    private static Playwright playwright;
    private static Browser browser;

    static Stream<Variants.Named> versions() {
        return Variants.pinnedReleases();
    }

    @BeforeAll
    static void launchBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
    }

    @AfterAll
    static void closeBrowser() {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    @ParameterizedTest(name = "a click reaches the Composer @Listen [{0}]")
    @MethodSource("versions")
    void clickReachesComposer(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(true, 60)); Page page = browser.newPage()) {
            Response response = page.navigate(server.url(COMPOSER_PAGE));
            assertEquals("live", response.headers().get(AU_HEADER), () -> "headers: " + response.headers());
            awaitWidgets(page);

            click(page, "go");

            assertEquals("clicked", text(page, "status"));
        }
    }

    @ParameterizedTest(name = "a change reaches the Composer @Listen [{0}]")
    @MethodSource("versions")
    void changeReachesComposer(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(true, 60)); Page page = browser.newPage()) {
            page.navigate(server.url(COMPOSER_PAGE));
            awaitWidgets(page);

            String input = "#" + uuid(page, "name");
            page.fill(input, "Ann 王小明");
            page.waitForResponse(r -> r.url().endsWith("/zkau"), () -> page.press(input, "Tab"));
            awaitSettled(page);

            assertEquals("hello Ann 王小明", text(page, "status"));
        }
    }

    @ParameterizedTest(name = "a click reaches the ViewModel @Command [{0}]")
    @MethodSource("versions")
    void clickReachesViewModel(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(true, 60)); Page page = browser.newPage()) {
            page.navigate(server.url(VIEWMODEL_PAGE));
            awaitWidgets(page);
            assertEquals("0", text(page, "count"));

            click(page, "inc");
            click(page, "inc");

            assertEquals("2", text(page, "count"));
        }
    }

    @ParameterizedTest(name = "isolated: no live desktop, the click changes nothing [{0}]")
    @MethodSource("versions")
    void isolatedRenderStaysInert(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(false, 60)); Page page = browser.newPage()) {
            Response response = page.navigate(server.url(COMPOSER_PAGE));
            assertNull(response.headers().get(AU_HEADER), () -> "headers: " + response.headers());
            awaitWidgets(page);

            // Isolated, the Composer never registered its listener, so the click may send nothing.
            page.click("#" + uuid(page, "go"));
            page.waitForTimeout(500);
            awaitSettled(page);

            assertEquals("idle", text(page, "status"));
        }
    }

    // A render whose controllers failed is retried isolated: the browser holds the isolated
    // desktop, which no session keeps, so the page must not claim server events.
    @ParameterizedTest(name = "a controller failure fallback claims no server events [{0}]")
    @MethodSource("versions")
    void fallbackRenderClaimsNoServerEvents(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(true, 60))) {
            HttpResponse<String> r = server.get("/controllers-failing.zul");

            assertEquals("failed", r.headers().firstValue("x-zk-preview-controllers").orElse(null));
            assertTrue(r.headers().firstValue(AU_HEADER).isEmpty(), () -> "headers: " + r.headers().map());
        }
    }

    // Live desktops are capped; the oldest is let go, and its clicks fall back to the empty
    // envelope without an error in the browser.
    @ParameterizedTest(name = "the oldest live desktop is let go past the cap [{0}]")
    @MethodSource("versions")
    void oldestDesktopIsEvicted(Variants.Named version) throws Exception {
        try (Running server = start(version, ControllerPolicy.of(true, 60)); Page page = browser.newPage()) {
            page.navigate(server.url(COMPOSER_PAGE));
            awaitWidgets(page);
            for (int i = 0; i < AbstractRenderEngine.LIVE_DESKTOP_LIMIT; i++) {
                assertEquals(200, server.get(COMPOSER_PAGE).statusCode());
            }

            click(page, "go");

            assertEquals("idle", text(page, "status"));
        }
    }

    // ------------------------------------------------------------------------------- helpers

    private static void awaitWidgets(Page page) {
        page.waitForFunction("() => window.zk && zk.Desktop && zk.Desktop._dt && !zk.loading",
                null, new Page.WaitForFunctionOptions().setTimeout(TIMEOUT_MS));
    }

    /** Clicks the widget with ZK id {@code id}; returns once ZK answered and applied the AU response. */
    private static void click(Page page, String id) {
        String selector = "#" + uuid(page, id);
        page.waitForResponse(r -> r.url().endsWith("/zkau"), () -> page.click(selector));
        awaitSettled(page);
    }

    private static void awaitSettled(Page page) {
        page.waitForFunction("() => !zAu.processing()", null,
                new Page.WaitForFunctionOptions().setTimeout(TIMEOUT_MS));
    }

    private static String uuid(Page page, String id) {
        return (String) page.evaluate("id => zk.$('$' + id).uuid", id);
    }

    private static String text(Page page, String id) {
        return ((String) page.evaluate("id => zk.$('$' + id).$n().textContent", id)).trim();
    }

    private static Running start(Variants.Named version, ControllerPolicy policy) throws Exception {
        ZkClasspathResolver.Resolution res = version.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        List<File> classpath = new ArrayList<>(res.jars);
        File fixtures = new File(System.getProperty("zkpreview.listenerFixtureClasses", "build/listener-fixture-classes"));
        assertTrue(new File(fixtures, "com/example/zkpreview/listeners/ClickComposer.class").isFile(),
                "run through Gradle, which builds the listener fixtures first: " + fixtures);
        classpath.add(fixtures);
        RenderEngine engine = RenderEngineFactory.create(classpath, FIXTURES, null, policy);
        PreviewHttpServer server = new PreviewHttpServer(engine, 0);
        server.start();
        return new Running(engine, server);
    }

    /** A started server over its engine, stopped and closed together. */
    private static final class Running implements AutoCloseable {
        private final RenderEngine engine;
        private final PreviewHttpServer server;
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        Running(RenderEngine engine, PreviewHttpServer server) {
            this.engine = engine;
            this.server = server;
        }

        String url(String path) {
            return "http://127.0.0.1:" + server.getPort() + path;
        }

        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder().uri(URI.create(url(path)))
                    .timeout(Duration.ofSeconds(60)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        @Override
        public void close() throws Exception {
            try {
                server.stop();
            } finally {
                engine.close();
            }
        }
    }
}

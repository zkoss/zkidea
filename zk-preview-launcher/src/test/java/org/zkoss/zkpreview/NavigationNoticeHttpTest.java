package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the pane sees when the previewed page leads it somewhere the preview cannot serve (#68).
 *
 * <p>Before, a page that redirected during its first paint was served as a "successful" render
 * whose bootstrap then sent the pane to the target, and every path the preview does not route
 * answered with an empty 404, so the pane dead-ended on Chromium's own "page can't be found". Now:
 * <ul>
 *   <li>a redirect to another {@code .zul} of this origin is a {@code 302}, and the pane renders
 *       that page as before;</li>
 *   <li>any other redirect is answered on the first paint with a notice card naming the target,
 *       with the render-error card's report link, and an {@code X-ZK-Preview-Redirect} header;</li>
 *   <li>a document navigation ({@code Sec-Fetch-Dest: document}) to an unrouted path, or to a
 *       {@code .zul} that is not there, gets a card instead of an empty 404. Every other request
 *       keeps a plain-text answer, so a missing image is still a broken image and a non-document
 *       request (curl, an HTTP client) still gets the plain-text miss; {@code preview-zul.py} loads
 *       pages as document navigations and reads only the status.</li>
 * </ul>
 */
class NavigationNoticeHttpTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");
    private static final String DOCUMENT = "document";

    // ------------------------------------------------------- redirect: notice card or 302

    @Test
    void aRedirectAwayIsANoticeCardOnTheFirstPaint(@TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.redirected("/app/home"), base -> {
            HttpResponse<String> r = get(base + "/error.zul", null, null);
            assertEquals(200, r.statusCode(), "the page rendered its notice; it is not a failure");
            assertTrue(header(r, "content-type").startsWith("text/html"));
            assertEquals("/app/home", header(r, "x-zk-preview-redirect"));
            assertEquals("no-store, no-cache, must-revalidate", header(r, "cache-control"));
            assertNotNull(header(r, "x-zk-preview-controllers"), "the controller header is still reported");
            assertTrue(r.body().contains("<pre class=\"msg\">/app/home</pre>"), r::body);
            assertTrue(r.body().contains("/error.zul") && r.body().contains("no application routing"), r::body);
            assertTrue(r.body().contains("Report this issue on GitHub"), r::body);
            return null;
        });
    }

    @ParameterizedTest(name = "{0} is followed with a 302")
    @ValueSource(strings = {"/a.zul", "/a.zul?x=1", "other.zul", "/redirect/landing.zul"})
    void aRedirectToAZulOfThisOriginIsA302(String target, @TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.redirected(target), base -> {
            HttpResponse<String> r = get(base + "/error.zul", null, null);
            assertEquals(302, r.statusCode());
            assertEquals(target, header(r, "location"));
            assertEquals("", r.body());
            return null;
        });
    }

    @ParameterizedTest(name = "{0} gets the notice card")
    @ValueSource(strings = {"/", "/index.jsp", "https://example.com/a.zul", "//evil.example/a.zul",
            "///evil.example/a.zul", "/\\evil.example/a.zul", "javascript:alert(1)//.zul", "/foo?next=a.zul",
            "/\u012Fevil.example/a.zul", "https://example.com/error.zul",
            "//evil.example/error.zul"})
    void anyOtherTargetGetsTheCardAndNeverALocation(String target, @TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.redirected(target), base -> {
            HttpResponse<String> r = get(base + "/error.zul", null, null);
            assertEquals(200, r.statusCode(), () -> target + " must not be followed");
            assertNull(header(r, "location"));
            assertTrue(r.body().contains("no application routing"), r::body);
            return null;
        });
    }

    /**
     * Following would render the page again, without its query, and redirect again: Chromium gives
     * up after about 20 rounds.
     */
    @ParameterizedTest(name = "{0} gets the redirects-to-itself card")
    @ValueSource(strings = {"/error.zul", "/error.zul?lang=en", "error.zul", "./error.zul?x=1", "?lang=en"})
    void aRedirectToThePageItselfGetsItsOwnCard(String target, @TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.redirected(target), base -> {
            HttpResponse<String> r = get(base + "/error.zul", null, null);
            assertEquals(200, r.statusCode(), () -> target + " must not be followed");
            assertNull(header(r, "location"));
            assertEquals(target, header(r, "x-zk-preview-redirect"));
            assertTrue(r.body().contains("redirects to itself"), r::body);
            assertTrue(r.body().contains("<pre class=\"msg\">" + target + "</pre>"), r::body);
            assertFalse(r.body().contains("nothing is served there"), r::body);
            return null;
        });
    }

    @Test
    void aHostileTargetIsEscapedInTheCardAndFlattenedInTheHeader(@TempDir Path docroot) throws Exception {
        String target = "/\"><script>x</script>\r\nSet-Cookie: a=b";
        withServer(docroot, RenderResult.redirected(target), base -> {
            HttpResponse<String> r = get(base + "/error.zul", null, null);
            assertFalse(r.body().contains("<script>x"), r::body);
            assertTrue(r.body().contains("&quot;&gt;&lt;script&gt;x&lt;/script&gt;"), r::body);
            assertNull(header(r, "set-cookie"), "a CR/LF in the target must not split the header");
            assertEquals("/\"><script>x</script>  Set-Cookie: a=b", header(r, "x-zk-preview-redirect"));
            return null;
        });
    }

    /**
     * The JDK's HTTP server writes each header char as its low byte, so U+010D U+010A in a target
     * would reach the wire as CR LF. Read the raw response: a client may reject or hide a split header.
     */
    @Test
    void aTargetWhoseCharsWouldBecomeCrLfAddsNoHeaderLine(@TempDir Path docroot) throws Exception {
        String target = "/a\u010D\u010ASet-Cookie:a=b\u010D\u010AX-Injected:1.zul";
        withServer(docroot, RenderResult.redirected(target), base -> {
            List<String> head = rawResponseHead(base, "/error.zul");
            for (String line : head) {
                String name = line.toLowerCase(Locale.ROOT);
                assertFalse(name.startsWith("location:") || name.startsWith("set-cookie:")
                        || name.startsWith("x-injected:"), () -> "unexpected header line: " + head);
            }
            assertEquals("HTTP/1.1 200 OK", head.get(0));
            assertTrue(head.contains("X-zk-preview-redirect: /a??Set-Cookie:a=b??X-Injected:1.zul"), head::toString);
            return null;
        });
    }

    static Stream<Variants.Named> variants() {
        return Variants.both();
    }

    /** End to end: the issue's own case, an Initiator redirect, shows the card on the first paint. */
    @ParameterizedTest(name = "a real Initiator redirect shows the card [{0}]")
    @MethodSource("variants")
    void aRealInitiatorRedirectShowsTheCard(Variants.Named variant) throws Exception {
        withRealEngine(variant, base -> {
            HttpResponse<String> r = get(base + "/redirect/init-redirect.zul", null, null);
            assertEquals(200, r.statusCode());
            assertEquals("/app/home", header(r, "x-zk-preview-redirect"));
            assertTrue(r.body().contains("<pre class=\"msg\">/app/home</pre>"), r::body);
            assertFalse(r.body().contains("zkmx("), () -> "the redirecting bootstrap is not served: " + r.body());
            return null;
        });
    }

    @ParameterizedTest(name = "a real redirect to another .zul still renders that page [{0}]")
    @MethodSource("variants")
    void aRealRedirectToAnotherZulStillRendersThatPage(Variants.Named variant) throws Exception {
        withRealEngine(variant, base -> {
            HttpResponse<String> r = get(base + "/redirect/zul-redirect.zul", null, null);
            assertEquals(302, r.statusCode());
            assertEquals("/redirect/landing.zul", header(r, "location"));
            HttpResponse<String> landing = get(base + header(r, "location"), null, null);
            assertEquals(200, landing.statusCode());
            assertTrue(landing.body().contains("LANDINGPAGEBODY"), landing::body);
            return null;
        });
    }

    @ParameterizedTest(name = "a real redirect to the page itself shows its own card [{0}]")
    @MethodSource("variants")
    void aRealRedirectToThePageItselfShowsItsOwnCard(Variants.Named variant) throws Exception {
        withRealEngine(variant, base -> {
            for (String page : new String[]{"/redirect/self-redirect.zul", "/redirect/query-redirect.zul"}) {
                HttpResponse<String> r = get(base + page, null, null);
                assertEquals(200, r.statusCode(), page);
                assertNull(header(r, "location"), page);
                assertTrue(r.body().contains("redirects to itself"), r::body);
            }
            return null;
        });
    }

    // ------------------------------------------------------- unrouted paths

    @Test
    void aDocumentNavigationToAnUnroutedPathGetsACard(@TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/app/home", DOCUMENT, null);
            assertEquals(404, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/html"));
            assertTrue(r.body().contains("<pre class=\"msg\">/app/home</pre>"), r::body);
            assertTrue(r.body().contains("no application routing"), r::body);
            return null;
        });
    }

    @Test
    void aFormPostToAnUnroutedPathGetsTheCardToo(@TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = send(HttpRequest.newBuilder(URI.create(base + "/login"))
                    .header("Sec-Fetch-Dest", DOCUMENT)
                    .POST(HttpRequest.BodyPublishers.ofString("user=a")));
            assertEquals(404, r.statusCode());
            assertTrue(r.body().contains("<pre class=\"msg\">/login</pre>"), r::body);
            return null;
        });
    }

    @ParameterizedTest(name = "Sec-Fetch-Dest: {0} keeps the plain-text 404")
    @ValueSource(strings = {"", "image", "script", "style"})
    void anyOtherRequestKeepsThePlainText404(String dest, @TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/assets/missing.png", dest.isEmpty() ? null : dest, null);
            assertEquals(404, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/plain"));
            assertTrue(r.body().startsWith("Not found. This server answers:"), r::body);
            return null;
        });
    }

    @Test
    void anExistingFileIsStillServedToADocumentNavigation(@TempDir Path docroot) throws Exception {
        Files.writeString(docroot.resolve("readme.txt"), "DOCROOTFILE");
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/readme.txt", DOCUMENT, null);
            assertEquals(200, r.statusCode());
            assertEquals("DOCROOTFILE", r.body());
            return null;
        });
    }

    @Test
    void theUnroutedPathIsEscaped(@TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/%3Cscript%3Ex", DOCUMENT, null);
            assertFalse(r.body().contains("<script>x"), r::body);
            assertTrue(r.body().contains("/&lt;script&gt;x"), r::body);
            return null;
        });
    }

    /** Refusing a path must not tell a reader more than a path that does not exist (#68, plan D). */
    @Test
    void aRefusedPathGetsTheSameCardAsAMissingOne(@TempDir Path docroot) throws Exception {
        Files.createDirectories(docroot.resolve("WEB-INF"));
        Files.writeString(docroot.resolve("WEB-INF/web.xml"), "<web-app/>");
        Files.writeString(docroot.resolve(".env"), "SECRET=1");
        Files.createDirectories(docroot.resolve("assets"));
        withServer(docroot, null, base -> {
            String missing = cardFor(base, "/nothing/here.xml", "/nothing/here.xml");
            for (String refused : new String[]{"/WEB-INF/web.xml", "/.env", "/assets"}) {
                assertEquals(missing, cardFor(base, refused, "/nothing/here.xml"),
                        () -> refused + " must read exactly like a missing path");
            }
            return null;
        });
    }

    @Test
    void aSameOriginZulRefererIsLinkedBack(@TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/app/home", DOCUMENT, base + "/pages/a.zul?x=1&y=2");
            assertTrue(r.body().contains("href=\"/pages/a.zul?x=1&amp;y=2\""), r::body);
            return null;
        });
    }

    @ParameterizedTest(name = "Referer {0} gets no link")
    @ValueSource(strings = {"http://evil.example/a.zul", "http://127.0.0.1:1/a.zul", "{base}/index.html",
            "javascript:alert(1)//a.zul", "not a url", "/pages/a.zul"})
    void anyOtherRefererGetsNoLink(String referer, @TempDir Path docroot) throws Exception {
        withServer(docroot, null, base -> {
            HttpResponse<String> r = get(base + "/app/home", DOCUMENT, referer.replace("{base}", base));
            assertEquals(404, r.statusCode());
            assertFalse(r.body().contains("<a "), () -> referer + " must not be linked: " + r.body());
            return null;
        });
    }

    // ------------------------------------------------------- a .zul that is not there

    @Test
    void aDocumentNavigationToAMissingZulGetsANotFoundCard(@TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.notServed(404, "no such page: /nope.zul"), base -> {
            HttpResponse<String> r = get(base + "/nope.zul", DOCUMENT, null);
            assertEquals(404, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/html"));
            assertTrue(r.body().contains("<pre class=\"msg\">/nope.zul</pre>"), r::body);
            assertTrue(r.body().contains("not found in this docroot"), r::body);
            assertTrue(r.body().contains(docroot.toAbsolutePath().normalize().toString()), r::body);
            assertEquals("skipped", header(r, "x-zk-preview-controllers"));
            return null;
        });
    }

    @Test
    void anyOtherRequestForAMissingZulKeepsThePlainTextLine(@TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.notServed(404, "no such page: /nope.zul"), base -> {
            HttpResponse<String> r = get(base + "/nope.zul", null, null);
            assertEquals(404, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/plain"));
            assertEquals("HTTP 404: no such page: /nope.zul\ndocroot: "
                    + docroot.toAbsolutePath().normalize() + "\n", r.body());
            return null;
        });
    }

    /** "Not found in this docroot" is only true of a 404; ZK's other statuses keep the plain line. */
    @Test
    void aNonNotFoundStatusKeepsThePlainTextLineEvenForADocument(@TempDir Path docroot) throws Exception {
        withServer(docroot, RenderResult.notServed(503, "busy"), base -> {
            HttpResponse<String> r = get(base + "/busy.zul", DOCUMENT, null);
            assertEquals(503, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/plain"), () -> header(r, "content-type"));
            return null;
        });
    }

    // ------------------------------------------------------- helpers

    private interface Check {
        Object run(String base) throws Exception;
    }

    private static void withServer(Path docroot, RenderResult canned, Check body) throws Exception {
        PreviewHttpServer server = new PreviewHttpServer(new CannedEngine(canned), 0, null, docroot);
        server.start();
        try {
            body.run("http://127.0.0.1:" + server.getPort());
        } finally {
            server.stop();
        }
    }

    private static void withRealEngine(Variants.Named variant, Check body) throws Exception {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, FIXTURES, null)) {
            PreviewHttpServer server = new PreviewHttpServer(engine, 0, null, FIXTURES);
            server.start();
            try {
                body.run("http://127.0.0.1:" + server.getPort());
            } finally {
                server.stop();
            }
        }
    }

    /** The card for {@code path}, with the path itself replaced so two cards can be compared. */
    private static String cardFor(String base, String path, String replacement) throws Exception {
        HttpResponse<String> r = get(base + path, DOCUMENT, null);
        assertEquals(404, r.statusCode(), path);
        return r.body().replace(path, replacement);
    }

    private static HttpResponse<String> get(String url, String secFetchDest, String referer) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).GET();
        if (secFetchDest != null) {
            b.header("Sec-Fetch-Dest", secFetchDest);
        }
        if (referer != null) {
            b.header("Referer", referer);
        }
        return send(b);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                .send(request.timeout(Duration.ofSeconds(60)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The status line and header lines exactly as they came over the socket, split at CR LF. */
    private static List<String> rawResponseHead(String base, String path) throws Exception {
        URI uri = URI.create(base);
        try (Socket socket = new Socket(uri.getHost(), uri.getPort())) {
            socket.setSoTimeout(60_000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\nHost: " + uri.getAuthority() + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
            return List.of(response.substring(0, response.indexOf("\r\n\r\n")).split("\r\n"));
        }
    }

    private static String header(HttpResponse<?> r, String name) {
        return r.headers().firstValue(name).orElse(null);
    }

    /** Answers every page with one canned result; a null one means "nothing is rendered here". */
    private static final class CannedEngine implements RenderEngine {
        private final RenderResult canned;

        CannedEngine(RenderResult canned) {
            this.canned = canned;
        }

        @Override
        public RenderResult renderZul(String zulPath) {
            return canned != null ? canned : RenderResult.notServed(404, "no such page: " + zulPath);
        }

        @Override
        public RenderResult renderZul(String zulPath, Map<String, String> headers) {
            return renderZul(zulPath);
        }

        @Override
        public ResourceResult resource(String pathInfo) {
            return ResourceResult.notFound();
        }

        @Override
        public byte[] auStub() {
            return new byte[0];
        }

        @Override
        public void close() {
        }
    }
}

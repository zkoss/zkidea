package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The preview serves ZK's page HTML with a white "canvas" default injected at the top of
 * {@code <head>}. Rationale: ZK's layout output sets no html/body background, so a real
 * browser paints the white UA canvas -- but {@link com.intellij.ui.jcef.JBCefBrowser}
 * initializes its base paint to the IDE theme color (dark under Darcula), which shows
 * through and makes the preview look black. The injected rule reproduces the browser
 * default and stays overridable by any explicit background a real page/theme sets (those
 * come later in the cascade), so faithfulness is preserved.
 */
class PreviewHttpServerTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");

    @Test
    void withCanvasBackground_insertsWhiteCanvasImmediatelyAfterHead() {
        String out = PreviewHttpServer.withCanvasBackground(
                "<!DOCTYPE html><html><head><title>x</title></head><body>hi</body></html>");
        assertTrue(out.contains("html{background:#fff}"), out);
        // Immediately after the <head> opening tag, before anything else in the head.
        assertTrue(out.contains("<head><style>html{background:#fff}</style><title>"), out);
    }

    @Test
    void withCanvasBackground_precedesPageStylesSoTheyCanOverrideIt() {
        String out = PreviewHttpServer.withCanvasBackground(
                "<html><head><link rel=\"stylesheet\" href=\"/zkau/web/x.wcs\"/></head><body/></html>");
        int injected = out.indexOf("html{background:#fff}");
        int firstLink = out.indexOf("<link");
        assertTrue(injected >= 0 && firstLink >= 0, out);
        assertTrue(injected < firstLink,
                "injected canvas default must precede page stylesheets so they win: " + out);
    }

    @Test
    void withCanvasBackground_matchesHeadWithAttributesButNotHeader() {
        String withAttrs = PreviewHttpServer.withCanvasBackground(
                "<html><head lang=\"en\"><meta/></head><body><header>nav</header></body></html>");
        assertTrue(withAttrs.contains("<head lang=\"en\"><style>html{background:#fff}</style><meta/>"), withAttrs);
        // The <header> body element must be untouched.
        assertTrue(withAttrs.contains("<header>nav</header>"), withAttrs);
        assertEquals(1, countOccurrences(withAttrs, "html{background:#fff}"), withAttrs);
    }

    @Test
    void withCanvasBackground_noHead_returnsUnchanged() {
        String in = "<html><body>no head here</body></html>";
        assertEquals(in, PreviewHttpServer.withCanvasBackground(in));
    }

    /** End-to-end: the white canvas default is present in the page the server actually serves. */
    @Test
    void servedPageCarriesWhiteCanvasDefault() throws Exception {
        ZkClasspathResolver.Resolution res = ZkClasspathResolver.resolveJakarta();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);

        RenderEngine engine = RenderEngineFactory.create(res.jars, FIXTURES, null);
        PreviewHttpServer server = new PreviewHttpServer(engine, 0);
        server.start();
        try {
            String html = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder()
                            .uri(URI.create("http://127.0.0.1:" + server.getPort() + "/plain.zul"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).body();
            assertTrue(html.contains("<head><style>html{background:#fff}</style>"),
                    "served page must carry the white canvas default right after <head>: " + html);
        } finally {
            server.stop();
            engine.close();
        }
    }

    /** #81: a zk.xml the preview could not fully apply is named on the page, not only on stderr. */
    @Test
    void withConfigNotice_putsTheEscapedWarningAtTheStartOfBody() {
        String out = PreviewHttpServer.withConfigNotice(
                "<html><head></head><body class=\"x\"><div>page</div></body></html>",
                Optional.of("WEB-INF/zk.xml line 3: <desktop-config> & more"));

        int notice = out.indexOf("id=\"zkpreviewConfigWarning\"");
        assertTrue(notice > out.indexOf("<body class=\"x\">"), out);
        assertTrue(notice < out.indexOf("<div>page</div>"), out);
        assertTrue(out.contains("line 3: &lt;desktop-config&gt; &amp; more"), out);
        assertFalse(out.contains("<desktop-config>"), out);
    }

    /**
     * A project's {@code <embed>} renders in {@code <head>} and may itself contain the strings
     * {@code <body} and {@code </head>}, in a script, a style or a comment; the bar must still go
     * into the document's real body.
     */
    @Test
    void withConfigNotice_skipsBodyTagsInsideHeadScriptsStylesAndComments() {
        String out = PreviewHttpServer.withConfigNotice("<html><head>"
                        + "<script>var s = '</head><body class=\"fake1\">';</script>"
                        + "<STYLE>/* <body class=\"fake2\"> */</STYLE>"
                        + "<!-- </head><body class=\"fake3\"> -->"
                        + "</head>\n<body class=\"real\"><div>page</div></body></html>",
                Optional.of("warning"));

        int notice = out.indexOf("id=\"zkpreviewConfigWarning\"");
        assertTrue(notice > out.indexOf("<body class=\"real\">"), out);
        assertTrue(notice < out.indexOf("<div>page</div>"), out);
        assertEquals(1, countOccurrences(out, "zkpreviewConfigWarning"), out);
    }

    /** Fail-open: with no real body to put it in, the page is served as it is. */
    @Test
    void withConfigNotice_noRealBodyLeavesThePageUnchanged() {
        String noBody = "<html><head></head><div>page</div></html>";
        String unterminatedScript = "<html><head><script>var s = '<body>';</head><body>page</body></html>";

        assertEquals(noBody, PreviewHttpServer.withConfigNotice(noBody, Optional.of("warning")));
        assertEquals(unterminatedScript, PreviewHttpServer.withConfigNotice(unterminatedScript, Optional.of("warning")));
    }

    @Test
    void withConfigNotice_noWarningLeavesThePageUnchanged() {
        String in = "<html><head></head><body><div>page</div></body></html>";
        assertEquals(in, PreviewHttpServer.withConfigNotice(in, Optional.empty()));
    }

    /** A rendered page is served as the engine produced it, plus only the canvas default (#68 lock). */
    @Test
    void aRenderedPageIsServedByteForByte() throws Exception {
        String rendered = "<html><head><title>t</title></head><body>RENDEREDBODY redirect</body></html>";
        PreviewHttpServer server = new PreviewHttpServer(new FixedEngine(RenderResult.success(rendered)), 0);
        server.start();
        try {
            HttpResponse<String> r = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + "/page.zul"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, r.statusCode());
            assertEquals("<html><head><style>html{background:#fff}</style><title>t</title></head>"
                    + "<body>RENDEREDBODY redirect</body></html>", r.body());
            assertTrue(r.headers().firstValue("X-ZK-Preview-Redirect").isEmpty(),
                    "a page that rendered carries no redirect header");
        } finally {
            server.stop();
        }
    }

    // --- #101: header values and connection handling ---

    @Test
    void headerSafe_replacesDelLikeEveryOtherNonPrintableChar() {
        assertEquals("a?b?c", PreviewHttpServer.headerSafe("a\u007fb\u0001c"),
                "DEL (0x7f) is a control character, not a printable one");
    }

    @Test
    void headerSafe_capsAnOverlongValue() {
        assertEquals("x".repeat(300), PreviewHttpServer.headerSafe("x".repeat(1000)),
                "a header value is capped at the engine's own one-line limit");
    }

    /**
     * An {@code Error} from a render ({@code NoClassDefFoundError} from a project classpath, a
     * {@code StackOverflowError}) is not caught by the engine. The JDK server answers an escaping
     * {@code Error} by rethrowing it without closing the connection, so only the handler's own
     * {@code finally} keeps the client from waiting forever (#101).
     */
    @Test
    void aRenderThatThrowsAnErrorStillClosesTheConnection() throws Exception {
        PreviewHttpServer server = new PreviewHttpServer(new ThrowingEngine(), 0);
        server.start();
        try (Socket socket = new Socket("127.0.0.1", server.getPort())) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write("GET /page.zul HTTP/1.1\r\nHost: x\r\n\r\n"
                    .getBytes(StandardCharsets.ISO_8859_1));
            assertEquals(-1, socket.getInputStream().read(),
                    "the connection must be closed, not left open with no answer");
        } catch (SocketTimeoutException e) {
            fail("the client was left waiting on a connection nobody will answer");
        } finally {
            server.stop();
        }
    }

    private static final class FixedEngine implements RenderEngine {
        private final RenderResult result;

        FixedEngine(RenderResult result) {
            this.result = result;
        }

        @Override
        public RenderResult renderZul(String zulPath) {
            return result;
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

    private static final class ThrowingEngine implements RenderEngine {
        @Override
        public RenderResult renderZul(String zulPath) {
            throw new NoClassDefFoundError("org/example/MissingFromTheProjectClasspath");
        }

        @Override
        public RenderResult renderZul(String zulPath, java.util.Map<String, String> headers) {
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

    private static int countOccurrences(String haystack, String needle) {
        int n = 0, i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }
}

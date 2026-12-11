package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The HTTP contract of {@code GET /<page>.zul?listeners=json}: which engine call answers it, its
 * status, content type and headers in each of a result's three states, and that a plain page
 * request is untouched. The engine is a stub; what the listing says is {@link ListenerListingTest}'s.
 */
class ListenersHttpTest {

    private static final String BODY = "{\"page\":\"/a.zul\",\"components\":[],\"undetermined\":[],\"warnings\":[]}";

    @Test
    void listenersJsonIsAnsweredWithTheListing() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY).withControllers(ControllerOutcome.FAILED, "boom"));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?listeners=json");
            assertEquals(200, r.statusCode());
            assertEquals("application/json;charset=UTF-8", header(r, "content-type"));
            assertEquals("{\"schemaVersion\":1,\"controllers\":\"failed\",\"page\":\"/a.zul\","
                    + "\"components\":[],\"undetermined\":[],\"warnings\":[]}", r.body());
            assertEquals("failed", header(r, "x-zk-preview-controllers"));
            assertEquals("boom", header(r, "x-zk-preview-controller-failure"));
            assertTrue(header(r, "cache-control").contains("no-store"), header(r, "cache-control"));
            assertEquals(List.of("listeners /a.zul"), engine.calls);
        });
    }

    @Test
    void otherQueryParametersDoNotHideTheListingRequest() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY));
        withServer(engine, base -> {
            assertEquals(200, get(base + "/a.zul?t=123&listeners=json").statusCode());
            assertEquals(List.of("listeners /a.zul"), engine.calls);
        });
    }

    @Test
    void aPlainPageRequestStillRendersThePage() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?t=123");
            assertEquals(200, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/html"), header(r, "content-type"));
            assertEquals(List.of("page /a.zul"), engine.calls);
        });
    }

    @Test
    void anotherListingFormatIsRefused() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?listeners=xml");
            assertEquals(400, r.statusCode());
            assertTrue(r.body().contains("listeners=json"), r.body());
            assertEquals(List.of(), engine.calls);
        });
    }

    @Test
    void aRenderFailureIsAnsweredWithTheStructuredErrorAsJson() throws Exception {
        RenderError error = new RenderError(RenderPhase.COMPOSE, "Unsupported parent for row", "/a.zul", 3, null);
        StubEngine engine = new StubEngine(RenderResult.failure(error));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?listeners=json");
            assertEquals(500, r.statusCode());
            assertEquals("application/json;charset=UTF-8", header(r, "content-type"));
            assertEquals(RenderResult.failure(error).toJson(), r.body());
        });
    }

    @Test
    void aMissingPageIsTheSame404AsForThePage() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.notServed(404, "no such page: /a.zul"));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?listeners=json");
            assertEquals(404, r.statusCode());
            assertTrue(header(r, "content-type").startsWith("text/plain"), header(r, "content-type"));
            assertTrue(r.body().contains("no such page: /a.zul"), r.body());
        });
    }

    // ------------------------------------------------------------------------------- helpers

    private static final class StubEngine implements RenderEngine {
        private final RenderResult listing;
        final List<String> calls = new CopyOnWriteArrayList<>();

        StubEngine(RenderResult listing) {
            this.listing = listing;
        }

        @Override
        public RenderResult renderZul(String zulPath) {
            calls.add("page " + zulPath);
            return RenderResult.success("<html><head></head><body>page</body></html>");
        }

        @Override
        public RenderResult renderListeners(String zulPath, Map<String, String> headers) {
            calls.add("listeners " + zulPath);
            return listing;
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

    private interface ServerBody {
        void run(String base) throws Exception;
    }

    private static void withServer(RenderEngine engine, ServerBody body) throws Exception {
        PreviewHttpServer server = new PreviewHttpServer(engine, 0);
        server.start();
        try {
            body.run("http://127.0.0.1:" + server.getPort());
        } finally {
            server.stop();
        }
    }

    private static HttpResponse<String> get(String url) throws Exception {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build().send(
                HttpRequest.newBuilder(URI.create(url)).GET().timeout(Duration.ofSeconds(30)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String header(HttpResponse<?> r, String name) {
        return r.headers().firstValue(name).orElse(null);
    }
}

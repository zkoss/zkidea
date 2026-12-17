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

/** The HTTP side of {@code ?bindings=json} (FR-33, #159), against a stub engine. */
class BindingsHttpTest {

    private static final String BODY = "{\"mvvm\":true,\"problems\":[]}";

    @Test
    void bindingsJsonIsAnsweredWithTheCheck() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY).withControllers(ControllerOutcome.SKIPPED, null));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?t=1&bindings=json");
            assertEquals(200, r.statusCode());
            assertEquals("application/json;charset=UTF-8", header(r, "content-type"));
            assertEquals("{\"schemaVersion\":1,\"controllers\":\"skipped\",\"mvvm\":true,\"problems\":[]}", r.body());
            assertEquals("skipped", header(r, "x-zk-preview-controllers"));
            assertTrue(header(r, "cache-control").contains("no-store"), header(r, "cache-control"));
            assertEquals(List.of("bindings /a.zul"), engine.calls);
        });
    }

    @Test
    void anotherBindingsFormatIsRefused() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.listing(BODY));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?bindings=xml");
            assertEquals(400, r.statusCode());
            assertTrue(r.body().contains("bindings=json"), r.body());
            assertEquals(List.of(), engine.calls);
        });
    }

    @Test
    void anUnparsablePageIsAnsweredWithTheStructuredErrorAsJson() throws Exception {
        RenderError error = new RenderError(RenderPhase.PARSE, "Unexpected end tag", "/a.zul", 3, null);
        StubEngine engine = new StubEngine(RenderResult.failure(error));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?bindings=json");
            assertEquals(500, r.statusCode());
            assertEquals(RenderResult.failure(error).toJson(), r.body());
        });
    }

    @Test
    void aMissingPageIsTheSame404AsForThePage() throws Exception {
        StubEngine engine = new StubEngine(RenderResult.notServed(404, "no such page: /a.zul"));
        withServer(engine, base -> {
            HttpResponse<String> r = get(base + "/a.zul?bindings=json");
            assertEquals(404, r.statusCode());
            assertTrue(r.body().contains("no such page: /a.zul"), r.body());
        });
    }

    // ------------------------------------------------------------------------------- helpers

    private static final class StubEngine implements RenderEngine {
        private final RenderResult check;
        final List<String> calls = new CopyOnWriteArrayList<>();

        StubEngine(RenderResult check) {
            this.check = check;
        }

        @Override
        public RenderResult renderZul(String zulPath) {
            calls.add("page " + zulPath);
            return RenderResult.success("<html><head></head><body>page</body></html>");
        }

        @Override
        public RenderResult renderListeners(String zulPath, Map<String, String> headers) {
            calls.add("listeners " + zulPath);
            return check;
        }

        @Override
        public RenderResult checkBindings(String zulPath) {
            calls.add("bindings " + zulPath);
            return check;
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

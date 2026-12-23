package org.zkoss.zkpreview;

import java.io.Closeable;
import java.util.Map;
import java.util.Optional;

/**
 * Servlet-API-specific bridge between the HTTP server and a target ZK version.
 * One instance owns one {@link ScopedZkClassLoader} (one target ZK classpath).
 */
public interface RenderEngine extends Closeable {

    /** @param zulPath servlet path of the ZUL, e.g. {@code "/plain.zul"} */
    RenderResult renderZul(String zulPath);

    /**
     * Same render, plus the headers of the HTTP request that asked for it (P2-8), copied into the
     * mock request so ZK's server-side reads -- {@code Executions.getCurrent().getHeader(...)},
     * {@code getBrowser()}, device resolution -- see a genuine browser request instead of an empty
     * header map.
     *
     * <p>The map is a <em>parameter</em> and deliberately not a {@code ThreadLocal}: with
     * {@code --run-controllers} the render is submitted to a one-shot executor thread created
     * inside {@code renderZul} itself, so a thread-local set by the HTTP handler would not be
     * visible to the thread that actually builds the request. It is the same reason
     * {@code IsolationScope} is set <em>inside</em> {@code renderOnce} rather than around it.
     *
     * <p>{@code default} rather than abstract, and it drops the headers: a stub engine that does
     * not care about them (the plugin's own callers, the concurrency test's latch engine, every
     * one-argument call site) keeps exactly today's behaviour without implementing anything.
     *
     * @param zulPath servlet path of the ZUL, e.g. {@code "/plain.zul"}
     * @param headers one value per header name; never {@code null}, may be empty
     */
    default RenderResult renderZul(String zulPath, Map<String, String> headers) {
        return renderZul(zulPath);
    }

    /**
     * Renders the page exactly as {@link #renderZul(String, Map)} does -- same mode, controller
     * budget and fail-soft retry -- and answers with the event listeners of the rendered component
     * tree ({@link RenderResult#getListing()}) instead of its HTML. Serves
     * {@code GET /<path>.zul?listeners=json}; the schema is in README.md.
     *
     * <p>An optional operation: only {@link AbstractRenderEngine} can collect a listing, and the
     * stub engines of the HTTP tests never serve one.
     *
     * @param zulPath servlet path of the ZUL, e.g. {@code "/plain.zul"}
     * @param headers one value per header name; never {@code null}, may be empty
     * @throws UnsupportedOperationException if this engine cannot list listeners
     */
    default RenderResult renderListeners(String zulPath, Map<String, String> headers) {
        throw new UnsupportedOperationException(getClass().getName() + " does not list listeners");
    }

    /**
     * The page's binding problems (FR-33): the MVVM annotations ZK would reject or silently ignore,
     * read from the page definition ZK parses. Nothing is rendered and no controller runs, so the
     * answer ({@link RenderResult#getListing()}) always reports the controllers as skipped. A page
     * ZK cannot parse is a failure, a missing one is not served, as for a render. Serves
     * {@code GET /<path>.zul?bindings=json}; the schema is in README.md.
     *
     * @param zulPath servlet path of the ZUL, e.g. {@code "/plain.zul"}
     * @throws UnsupportedOperationException if this engine cannot check bindings
     */
    default RenderResult checkBindings(String zulPath) {
        throw new UnsupportedOperationException(getClass().getName() + " does not check bindings");
    }

    /** @param pathInfo the part of the URL after the {@code /zkau} prefix, e.g. {@code "/web/foo/js/zk/zk.wpd"} */
    ResourceResult resource(String pathInfo);

    /** Benign stub for the AU (async-update) POST channel. First paint never needs it: the initial
     *  response embeds the whole widget tree in its {@code zkmx([...])} bootstrap, so the client
     *  builds the DOM from that plus the {@code /zkau/web/*} resources alone -- the AU channel only
     *  carries post-load interactions. (Note {@code /zkau/web/*} GET resources are NOT optional:
     *  without them nothing paints at all.) */
    byte[] auStub();

    /**
     * {@code POST /zkau}: a server event for a page this engine rendered with the controllers
     * running is processed by ZK against that page's desktop (FR-34); any other gets {@link #auStub()}.
     *
     * @param body the request body ZK's client posted, a URL-encoded form naming the desktop as {@code dtid}
     * @param contentType the request's {@code Content-Type}, or null
     * @param headers the browser's request headers
     */
    default ResourceResult au(byte[] body, String contentType, Map<String, String> headers) {
        return ResourceResult.of(200, "text/plain;charset=UTF-8", auStub());
    }

    /** Why the project's {@code WEB-INF/zk.xml} was not fully applied, if it was not. */
    default Optional<String> configWarning() {
        return Optional.empty();
    }
}

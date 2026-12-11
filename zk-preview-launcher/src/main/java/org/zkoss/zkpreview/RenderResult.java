package org.zkoss.zkpreview;

import java.util.Optional;

/**
 * Outcome of rendering one ZUL page: the rendered HTML, a structured error, or -- when there was
 * no page to render at all -- the HTTP status ZK answered with. Plus which controller mode
 * produced it.
 *
 * <p>The controller fields default to {@link ControllerOutcome#SKIPPED} (isolated) and are set
 * by {@link #withControllers} on the way out of the engine, because this object is the only thing
 * that already travels from the engine to the HTTP layer that reports them. {@link #toJson()} is
 * deliberately unchanged for the first two states -- a {@code controllers} field there is P2-5's
 * job, and {@code StructuredFailureTest} asserts on today's shape.
 *
 * <p><b>Three states, not two.</b> {@link #notServed} exists because a page that is not there is
 * neither a render nor a render failure, and conflating it with either loses the reader's answer:
 * as a success it became an empty {@code 200} that no caller could tell from a page that rendered
 * blank (zkoss/zkidea#71), and as a {@link RenderError} failure it would arrive as a {@code 500}
 * error page with a phase, a message and a stack trace invented for a file that does not exist.
 * Consumers must therefore test {@link #isNotServed()} <em>before</em> reading {@link #getError()},
 * which is null in this state.
 *
 * <p><b>A fourth: {@link #redirected}</b> (#68). The page navigated away during its own first
 * paint ({@code Executions.sendRedirect} from an Initiator, a zscript or a controller, or a
 * servlet-level {@code sendRedirect}). There is nothing to show at this URL, nothing went wrong,
 * and the page exists, so it is none of the other three; {@link #getError()} is null here too.
 *
 * <p>A success carries either the page ({@link #getHtml()}) or, for {@code ?listeners=json}, the
 * page's listener listing ({@link #getListing()}); the caller knows which one it asked for.
 */
public final class RenderResult {

    /** Version of the {@code ?listeners=json} schema; README.md documents it. */
    static final int LISTING_SCHEMA_VERSION = 1;

    private enum Kind { RENDERED, FAILED, NOT_SERVED, REDIRECTED }

    private final Kind kind;
    private final String html;
    /** The hooks' listener JSON object, without the fields only this side knows; or null. */
    private final String listingBody;
    private final RenderError error;
    /** The status ZK answered with when no page was served; {@code 0} in the other states. */
    private final int notServedStatus;
    /** One line naming what was not served and why, or null when a page was served. */
    private final String notServedReason;
    /** Where the page navigated to, or null unless {@link Kind#REDIRECTED}. */
    private final String redirectTarget;
    private final ControllerOutcome controllers;
    /** One line naming the controller failure (exception class + first cause message), or null. */
    private final String controllerFailure;

    private RenderResult(Kind kind, String html, String listingBody, RenderError error, int notServedStatus,
            String notServedReason, String redirectTarget) {
        this.kind = kind;
        this.html = html;
        this.listingBody = listingBody;
        this.error = error;
        this.notServedStatus = notServedStatus;
        this.notServedReason = notServedReason;
        this.redirectTarget = redirectTarget;
        this.controllers = ControllerOutcome.SKIPPED;
        this.controllerFailure = null;
    }

    private RenderResult(RenderResult outcome, ControllerOutcome controllers, String controllerFailure) {
        this.kind = outcome.kind;
        this.html = outcome.html;
        this.listingBody = outcome.listingBody;
        this.error = outcome.error;
        this.notServedStatus = outcome.notServedStatus;
        this.notServedReason = outcome.notServedReason;
        this.redirectTarget = outcome.redirectTarget;
        this.controllers = controllers;
        this.controllerFailure = controllerFailure;
    }

    public static RenderResult success(String html) {
        return new RenderResult(Kind.RENDERED, html, null, null, 0, null, null);
    }

    /**
     * A successful render whose answer is the page's listener listing instead of its HTML.
     *
     * @param listingBody the JSON object {@code ListenerCollector.collect} returned
     */
    public static RenderResult listing(String listingBody) {
        if (listingBody == null || !listingBody.startsWith("{")) {
            throw new IllegalArgumentException("a listing must be a JSON object: " + listingBody);
        }
        return new RenderResult(Kind.RENDERED, null, listingBody, null, 0, null, null);
    }

    public static RenderResult failure(RenderError error) {
        return new RenderResult(Kind.FAILED, null, null, error, 0, null, null);
    }

    /**
     * No page was served: ZK's renderer answered {@code status} instead of producing HTML.
     *
     * @param status the error status ZK set on the response, {@code >= 400}
     * @param reason one line for the log and the response body; must not be empty
     */
    public static RenderResult notServed(int status, String reason) {
        if (status < 400) {
            throw new IllegalArgumentException("notServed status must be an error status, got " + status);
        }
        if (reason == null || reason.isEmpty()) {
            throw new IllegalArgumentException("reason must not be empty");
        }
        return new RenderResult(Kind.NOT_SERVED, null, null, null, status, reason, null);
    }

    /**
     * The page navigated away during its first paint (#68).
     *
     * @param target the URL it navigated to, as the page wrote it; must not be empty
     */
    public static RenderResult redirected(String target) {
        if (target == null || target.isEmpty()) {
            throw new IllegalArgumentException("redirect target must not be empty");
        }
        return new RenderResult(Kind.REDIRECTED, null, null, null, 0, null, target);
    }

    /** Copy of this result carrying the controller outcome of the render that produced it. */
    public RenderResult withControllers(ControllerOutcome outcome, String failure) {
        return new RenderResult(this, outcome == null ? ControllerOutcome.SKIPPED : outcome, failure);
    }

    public boolean isSuccess() {
        return kind == Kind.RENDERED;
    }

    /** True when there was no page to render; {@link #getError()} is null in this state. */
    public boolean isNotServed() {
        return kind == Kind.NOT_SERVED;
    }

    /** True when the page navigated away during its first paint; {@link #getError()} is null. */
    public boolean isRedirected() {
        return kind == Kind.REDIRECTED;
    }

    /** Where the page navigated to, present only when {@link #isRedirected()}. */
    public Optional<String> getRedirectTarget() {
        return Optional.ofNullable(redirectTarget);
    }

    public String getHtml() {
        return html;
    }

    /**
     * The {@code ?listeners=json} answer, or null when this result is not a listing. The schema
     * version and the controller outcome are added here because the hooks cannot know them: the
     * outcome is decided after the render, by {@code AbstractRenderEngine}'s fail-soft retry, and
     * an agent keeps the body rather than the response headers.
     */
    public String getListing() {
        if (listingBody == null) {
            return null;
        }
        return "{\"schemaVersion\":" + LISTING_SCHEMA_VERSION + ",\"controllers\":\"" + controllers.token() + "\","
                + listingBody.substring(1);
    }

    public RenderError getError() {
        return error;
    }

    /** The status to answer with when {@link #isNotServed()}; {@code 0} otherwise. */
    public int getNotServedStatus() {
        return notServedStatus;
    }

    /** One line naming what was not served, or null when a page was served. */
    public String getNotServedReason() {
        return notServedReason;
    }

    public ControllerOutcome getControllers() {
        return controllers;
    }

    public String getControllerFailure() {
        return controllerFailure;
    }

    public String toJson() {
        switch (kind) {
            case RENDERED:
                return "{\"status\":\"SUCCESS\"}";
            case NOT_SERVED:
                // Status only. The reason is request-derived text, and it already reaches the reader
                // on the response body and on stderr -- carrying it here would buy nothing and oblige
                // this class to escape it. The redirect target below is left out for the same reason.
                return "{\"status\":\"NOT_SERVED\",\"httpStatus\":" + notServedStatus + "}";
            case REDIRECTED:
                return "{\"status\":\"REDIRECTED\"}";
            case FAILED:
                return "{\"status\":\"FAILURE\",\"error\":" + error.toJson() + "}";
            default:
                throw new IllegalStateException("unknown render result kind: " + kind);
        }
    }

}

package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * L-10 (doc/zul_preview_product_positioning.md §3, P0): a broken ZUL must show a
 * formatted, human-readable error in the pane — never the raw HTTP-500 JSON. This locks
 * the HTML the launcher serves in place of that JSON. The structured {@link RenderError}
 * object is unchanged (see {@link StructuredFailureTest}); only the browser-facing
 * presentation is added here.
 */
class ErrorPageRendererTest {

    private static RenderError composeError(String message) {
        return new RenderError(RenderPhase.COMPOSE, message, "/cases/tree-mvvm.zul", null, null);
    }

    @Test
    void rendersHtmlDocument_notJson() {
        String html = ErrorPageRenderer.render(composeError("Class not found: com.example.MyViewModel"));
        String trimmed = html.trim();

        assertFalse(trimmed.startsWith("{"),
                () -> "error page must be HTML, not the raw JSON the browser used to paint: " + trimmed);
        assertTrue(trimmed.startsWith("<"), () -> "error page must be an HTML document: " + trimmed);
        assertTrue(trimmed.toLowerCase(Locale.ROOT).contains("<html"),
                () -> "error page must be a full HTML document: " + trimmed);
    }

    @Test
    void showsPhaseMessageAndFile() {
        String html = ErrorPageRenderer.render(composeError("Class not found: com.example.MyViewModel"));

        assertTrue(html.contains("COMPOSE"), () -> "error page must show the render phase: " + html);
        assertTrue(html.contains("com.example.MyViewModel"),
                () -> "error page must show the failure message (incl. the missing FQCN): " + html);
        assertTrue(html.contains("/cases/tree-mvvm.zul"),
                () -> "error page must show which .zul failed: " + html);
    }

    @Test
    void framesItAsLayoutPreview_viewModelNotExecuted() {
        String html = ErrorPageRenderer.render(composeError("boom")).toLowerCase(Locale.ROOT);

        assertTrue(html.contains("viewmodel"),
                () -> "error page must reassure the user their ViewModel isn't the cause of a render gap");
        assertTrue(
                html.contains("not executed") || html.contains("isn't executed")
                        || html.contains("doesn't run") || html.contains("does not run")
                        || html.contains("never runs"),
                () -> "error page must state the ViewModel does not run in the Layout Preview: " + html);
    }

    @Test
    void escapesHtmlInMessage_noRawMarkupInjected() {
        String html = ErrorPageRenderer.render(composeError("bad <script>alert(1)</script> & <b>x</b>"));

        assertFalse(html.contains("<script>alert(1)</script>"),
                () -> "message markup must be HTML-escaped, not injected raw: " + html);
        assertTrue(html.contains("&lt;script&gt;"), () -> "message '<' must be escaped: " + html);
        assertTrue(html.contains("&amp;"), () -> "message '&' must be escaped: " + html);
    }

    @Test
    void showsLineWhenPresent() {
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", 42, null));

        assertTrue(html.contains("42"), () -> "error page must show the source line when known: " + html);
    }

    @Test
    void showsStackTraceInCollapsedDetailsWhenPresent() {
        String trace = "org.zkoss.zk.ui.UiException: boom\n"
                + "\tat org.zkoss.zk.Foo.compose(Foo.java:10)\n"
                + "Caused by: java.lang.IllegalState<T>\n";
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", null, null, trace));

        assertTrue(html.contains("<details"), () -> "full trace must live in a <details> disclosure: " + html);
        assertFalse(html.matches("(?s).*<details[^>]*\\bopen\\b.*"),
                () -> "the stack trace <details> must be collapsed by default (no 'open'): " + html);
        assertTrue(html.toLowerCase(Locale.ROOT).contains("stack trace"),
                () -> "the disclosure must be labelled so users know what it is: " + html);
        assertTrue(html.contains("org.zkoss.zk.Foo.compose(Foo.java:10)"),
                () -> "the full trace text must be present: " + html);
        // Trace is HTML-escaped like the message (guard against markup in a frame).
        assertFalse(html.contains("IllegalState<T>"), () -> "trace must be HTML-escaped: " + html);
        assertTrue(html.contains("IllegalState&lt;T&gt;"), () -> "trace '<' must be escaped: " + html);
    }

    @Test
    void noStackTraceDetailsWhenAbsent() {
        String html = ErrorPageRenderer.render(composeError("boom")); // 5-arg -> null trace

        assertFalse(html.contains("<details"),
                () -> "no stack-trace disclosure when there is no trace to show: " + html);
    }

    @Test
    void offersReportToGithubLinkCarryingEnvironment() {
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", null, null, "trace here"),
                "Plugin: ZKIdea 0.8.0\nIDE: IU-243");

        assertTrue(html.contains("github.com/zkoss/zkidea/issues/new"),
                () -> "a failed render must offer a one-click GitHub report: " + html);
        assertTrue(html.toLowerCase(Locale.ROOT).contains("report"),
                () -> "the report link must be labelled: " + html);
        // The environment string is URL-encoded into the issue body; "ZKIdea" survives
        // encoding verbatim, so its presence proves the env reached the report URL.
        assertTrue(html.contains("ZKIdea"),
                () -> "report URL must carry the environment (plugin/IDE): " + html);
        // The href is a valid HTML attribute (query '&' escaped as '&amp;').
        assertTrue(html.contains("issues/new?") && html.contains("&amp;body="),
                () -> "report href must be a valid, HTML-escaped GitHub new-issue URL: " + html);
    }

    @Test
    void offersReportLinkEvenWithoutEnvironment() {
        String html = ErrorPageRenderer.render(composeError("boom")); // 1-arg -> null env

        assertTrue(html.contains("github.com/zkoss/zkidea/issues/new"),
                () -> "report link should be offered even when no env was supplied: " + html);
    }

    @Test
    void reportLinkCarriesTheZulSource() {
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.PARSE, "bad tag", "/a.zul", 7, null, "trace"),
                "Plugin: ZKIdea 0.8.0",
                "<zk><label value='SOURCE_MARKER'/></zk>");

        // The source is URL-encoded into the issue body; "SOURCE_MARKER" survives verbatim.
        assertTrue(html.contains("SOURCE_MARKER"),
                () -> "report URL must carry the .zul source so it can be debugged later: " + html);
    }

    @Test
    void smallReport_usesDirectPrefilledLink_noClipboardButton() {
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", null, null, "short trace"),
                "Plugin: ZKIdea 0.8.0", "<zk/>");

        assertTrue(html.contains("issues/new?") && html.contains("&amp;body="),
                () -> "a small report must stay a one-click prefilled link: " + html);
        assertFalse(html.contains("id=\"copyReport\""),
                () -> "a small report must not need the clipboard fallback: " + html);
    }

    @Test
    void overlongReport_copiesToClipboard_withTheInstructionInTheIssueBodyNotThePane() {
        // A report far past the ~8 KB URL limit (a large .zul); it must NOT be truncated.
        String huge = "<zk>\n" + "  <label value=\"SRC_MARKER\"/>\n".repeat(1500) + "</zk>";
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.PARSE, "bad", "/a.zul", null, null, "trace"),
                "Plugin: ZKIdea 0.8.0", huge);

        // The action is a copy-to-clipboard report link...
        assertTrue(html.contains("id=\"copyReport\""),
                () -> "an over-long report must use the copy-to-clipboard report action: " + html);
        // ...but the IDE pane stays clean -- no explanatory paragraph (user feedback: a
        // non-reporter shouldn't have to read it; it belongs in the issue).
        assertFalse(html.contains("class=\"report-note\""),
                () -> "the 'too large / paste' guidance must NOT appear in the IDE pane: " + html);
        // The guidance is pre-filled into the opened GitHub issue's body instead.
        String encodedNote = URLEncoder.encode(ErrorPageRenderer.CLIPBOARD_NOTE, StandardCharsets.UTF_8);
        assertTrue(html.contains(encodedNote),
                () -> "the paste instruction must be pre-filled into the issue body: " + html);
        // The full report rides on the clipboard, untruncated.
        assertTrue(html.contains("SRC_MARKER"),
                () -> "the full source must be carried in the clipboard payload: " + html);
        assertFalse(html.contains("(truncated)"),
                () -> "the fallback must not truncate -- carrying the full report is the point: " + html);
    }

    // --- the reminder under the report link (user request): before clicking, the reader must
    // know what rides along and that they still get to edit it. ---

    @Test
    void reportLink_isFollowedByAnEditableDraftReminder() {
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", null, null, "short trace"),
                "Plugin: ZKIdea 0.8.0", "<zk/>");

        int link = html.indexOf("Report this issue on GitHub");
        int hint = html.indexOf(ErrorPageRenderer.REPORT_HINT);
        assertTrue(link >= 0, () -> "the report link must still be there: " + html);
        assertTrue(hint > link,
                () -> "the reminder must sit under the report link, not above it: " + html);
        String lower = ErrorPageRenderer.REPORT_HINT.toLowerCase(Locale.ROOT);
        assertTrue(lower.contains("stack trace"),
                () -> "the reminder must say the stack trace is carried: " + ErrorPageRenderer.REPORT_HINT);
        assertTrue(lower.contains("draft") && lower.contains("submit"),
                () -> "the reminder must say it is a draft the user submits: " + ErrorPageRenderer.REPORT_HINT);
    }

    @Test
    void overlongReport_alsoGetsTheReminder_butStillNotThePasteGuidance() {
        String huge = "<zk>\n" + "  <label value=\"SRC_MARKER\"/>\n".repeat(1500) + "</zk>";
        String html = ErrorPageRenderer.render(
                new RenderError(RenderPhase.PARSE, "bad", "/a.zul", null, null, "trace"),
                "Plugin: ZKIdea 0.8.0", huge);

        assertTrue(html.contains("id=\"copyReport\""),
                () -> "precondition: this report must take the clipboard path: " + html);
        assertTrue(html.contains(ErrorPageRenderer.REPORT_HINT),
                () -> "the reminder must appear on the clipboard path too: " + html);
        // Unchanged from before: the "too large / paste it" guidance still belongs in the issue
        // body, not in the pane -- the reminder is a different, always-applicable line.
        assertFalse(html.contains("class=\"report-note\""),
                () -> "the paste guidance must still stay out of the IDE pane: " + html);
    }

    /** The error card is byte-for-byte what it was before the #68 notice cards shared its shell. */
    @ParameterizedTest(name = "{0}")
    @EnumSource(ErrorPageGolden.class)
    void errorCardMatchesItsStoredOutput(ErrorPageGolden golden) throws Exception {
        String expected = Files.readString(Paths.get("src/test/resources/golden", golden.fileName()));
        assertEquals(expected, golden.render());
    }

    // --- #68: the notice cards share the error card's page and report section. ---

    @Test
    void redirectCard_namesTheTargetAndThePageAndSaysWhyNothingIsServed() {
        String html = ErrorPageRenderer.renderRedirect(
                new ErrorPageRenderer.Redirect("/error.zul", "/app/home"), "Plugin: ZKIdea 0.8.0", "<zk/>");

        assertTrue(html.contains("<pre class=\"msg\">/app/home</pre>"), () -> "the target must be named: " + html);
        assertTrue(html.contains("/error.zul"), () -> "the page that navigated must be named: " + html);
        assertTrue(html.contains("no application routing"), () -> "the card must say why: " + html);
        assertTrue(html.contains("Report this issue on GitHub"), () -> "the report link must be offered: " + html);
        assertTrue(html.contains(ErrorPageRenderer.REDIRECT_REPORT_HINT),
                () -> "the hint must say what this report carries: " + html);
        assertTrue(html.contains(URLEncoder.encode("Redirect target: /app/home", StandardCharsets.UTF_8)),
                () -> "the report must carry the target: " + html);
    }

    @Test
    void redirectCard_escapesTheTargetAndThePage() {
        String html = ErrorPageRenderer.renderRedirect(
                new ErrorPageRenderer.Redirect("/<b>p.zul", "\"/><script>x</script>"), null, null);

        assertFalse(html.contains("<script>x") || html.contains("<b>p"), () -> "nothing may be injected: " + html);
        assertTrue(html.contains("&quot;/&gt;&lt;script&gt;x&lt;/script&gt;"), () -> "target escaped: " + html);
        assertTrue(html.contains("/&lt;b&gt;p.zul"), () -> "page escaped: " + html);
    }

    @Test
    void redirectToItselfCard_namesTheTargetAndSaysWhyItIsNotFollowed() {
        String html = ErrorPageRenderer.renderRedirectToItself(
                new ErrorPageRenderer.Redirect("/self.zul", "?lang=en"), null, "<zk/>");

        assertTrue(html.contains("<pre class=\"msg\">?lang=en</pre>"), () -> "the target must be named: " + html);
        assertTrue(html.contains("from /self.zul"), () -> "the page must be named: " + html);
        assertTrue(html.contains("redirects to itself"), () -> "the card must say why: " + html);
        assertFalse(html.contains("nothing is served there"), () -> "the page itself is served: " + html);
        assertTrue(html.contains(URLEncoder.encode("Redirect target: ?lang=en", StandardCharsets.UTF_8)),
                () -> "the report must carry the target: " + html);
    }

    @Test
    void redirectToItselfCard_escapesTheTargetAndThePage() {
        String html = ErrorPageRenderer.renderRedirectToItself(
                new ErrorPageRenderer.Redirect("/<b>p.zul", "?\"/><script>x</script>"), null, null);

        assertFalse(html.contains("<script>x") || html.contains("<b>p"), () -> "nothing may be injected: " + html);
        assertTrue(html.contains("?&quot;/&gt;&lt;script&gt;x&lt;/script&gt;"), () -> "target escaped: " + html);
        assertTrue(html.contains("/&lt;b&gt;p.zul"), () -> "page escaped: " + html);
    }

    @Test
    void unroutedCard_namesThePathAndLinksBackOnlyWhenGivenALink() {
        String withLink = ErrorPageRenderer.renderUnrouted("/app/home", Optional.of("/pages/a.zul?x=1&y=2"));
        String without = ErrorPageRenderer.renderUnrouted("/app/home", Optional.empty());

        assertTrue(withLink.contains("<pre class=\"msg\">/app/home</pre>"), withLink);
        assertTrue(withLink.contains("no application routing"), withLink);
        assertTrue(withLink.contains("href=\"/pages/a.zul?x=1&amp;y=2\""), () -> "escaped back link: " + withLink);
        assertFalse(without.contains("<a "), () -> "no link without a page to go back to: " + without);
        assertFalse(withLink.contains("github.com"), () -> "nothing to report about an address: " + withLink);
    }

    @Test
    void unroutedCard_escapesThePath() {
        String html = ErrorPageRenderer.renderUnrouted("/<script>x", Optional.of("/a\"><b>.zul"));

        assertFalse(html.contains("<script>x") || html.contains("<b>.zul"), html);
        assertTrue(html.contains("/&lt;script&gt;x"), html);
    }

    @Test
    void notFoundCard_namesThePathAndTheDocroot() {
        String html = ErrorPageRenderer.renderNotFound("/no-such-page.zul", Optional.of("/home/u/<app>"));

        assertTrue(html.contains("<pre class=\"msg\">/no-such-page.zul</pre>"), html);
        assertTrue(html.contains("not found in this docroot"), html);
        assertTrue(html.contains("/home/u/&lt;app&gt;"), () -> "the docroot must be named, escaped: " + html);
        assertFalse(html.contains("github.com"), html);
        assertFalse(ErrorPageRenderer.renderNotFound("/x.zul", Optional.empty()).contains("docroot:"),
                "no docroot line when the docroot is unknown");
    }

    // --- #101: the clipboard report is a JS string literal inside an inline <script>; report
    // text must never end that script or that literal, and must still copy back unchanged. ---

    /** Text a hostile or merely unlucky .zul can carry into the report. */
    private static final String SCRIPT_BREAKERS =
            "</script><b>&amp;</b>     \u0015 \u0001 \"quoted\" back\\slash";

    @Test
    void clipboardReport_isAJsLiteralThatCannotEndTheScriptAndCopiesBackUnchanged() {
        String source = "<zk>\n" + ("  <label value=\"" + SCRIPT_BREAKERS + "\"/>\n").repeat(400) + "</zk>";
        RenderError error = new RenderError(RenderPhase.PARSE, "bad", "/a.zul", null, null, "trace");
        String html = ErrorPageRenderer.render(error, "Plugin: ZKIdea 0.8.0", source);
        assertTrue(html.contains("id=\"copyReport\""),
                () -> "precondition: this report must take the clipboard path: " + html);

        String literal = reportLiteral(html);
        for (char c : literal.toCharArray()) {
            assertFalse(c == '<' || c == '>' || c == '&' || c == ' ' || c == ' ' || c < 0x20,
                    () -> String.format("the report literal carries a raw U+%04X: %s", (int) c, literal));
        }
        assertEquals(ErrorPageRenderer.reportBody(error, "Plugin: ZKIdea 0.8.0", source), unquoteJs(literal),
                "the clipboard must receive the report exactly as written");
    }

    /** The double-quoted literal assigned to {@code REPORT} in the clipboard script. */
    private static String reportLiteral(String html) {
        String start = "var REPORT=";
        int from = html.indexOf(start) + start.length();
        int to = html.indexOf(";\nvar a=", from);
        assertTrue(from >= start.length() && to > from, () -> "no REPORT literal in: " + html);
        return html.substring(from, to);
    }

    /** Reads a JS string literal back, for the escapes {@code jsString} writes. */
    private static String unquoteJs(String literal) {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < literal.length() - 1; i++) {
            char c = literal.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char e = literal.charAt(++i);
            switch (e) {
                case 'n': out.append('\n'); break;
                case 'r': out.append('\r'); break;
                case 't': out.append('\t'); break;
                case 'u': out.append((char) Integer.parseInt(literal.substring(i + 1, i + 5), 16)); i += 4; break;
                default: out.append(e);
            }
        }
        return out.toString();
    }

    // --- report body layout (user feedback): source -> environment -> full stack trace,
    // no redundant "Message:" header (the trace carries it), no empty "Steps to reproduce". ---

    @Test
    void reportBody_ordersSourceThenEnvironmentThenStackTrace() {
        String body = ErrorPageRenderer.reportBody(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", 7, null, "TRACE_MARKER\n\tat x"),
                "ENV_MARKER",
                "<zk>SRC_MARKER</zk>");

        int src = body.indexOf("SRC_MARKER");
        int env = body.indexOf("ENV_MARKER");
        int trace = body.indexOf("TRACE_MARKER");
        assertTrue(src >= 0 && env >= 0 && trace >= 0, () -> "all three sections must be present: " + body);
        assertTrue(src < env && env < trace,
                () -> "report body order must be source -> environment -> stack trace: " + body);
    }

    @Test
    void reportBody_dropsRedundantMessageHeaderAndEmptyStepsSection() {
        String body = ErrorPageRenderer.reportBody(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", 7, null, "trace text"),
                "env", "<zk/>");

        // The full stack trace already carries the complete exception message, so the
        // partial "Message:" header is redundant; phase + file stay in the issue title.
        assertFalse(body.contains("Message: boom"),
                () -> "the redundant 'Message:' header must be gone: " + body);
        assertFalse(body.toLowerCase(Locale.ROOT).contains("steps to reproduce"),
                () -> "the empty 'Steps to reproduce' section must be gone: " + body);
    }

    @Test
    void reportBody_keepsTheFullStackTrace_notTruncatedAtAFixedBudget() {
        // A trace far larger than the old fixed 1500-char trace budget, but within the
        // overall body cap -- it must be carried in full (the user wants the complete trace).
        String trace = "org.zkoss.zk.ui.UiException: boom\n"
                + "\tat frame.method(File.java:10)\n".repeat(60);
        String body = ErrorPageRenderer.reportBody(
                new RenderError(RenderPhase.COMPOSE, "boom", "/a.zul", null, null, trace), null, null);

        assertTrue(body.contains(trace),
                () -> "the complete stack trace must be carried (no per-field truncation): " + body);
        assertFalse(body.contains("(truncated)"),
                () -> "a trace within the body cap must not be truncated: " + body);
    }
}

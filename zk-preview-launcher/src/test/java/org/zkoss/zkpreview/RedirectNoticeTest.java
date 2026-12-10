package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.zkoss.zkpreview.testcanary.RedirectingViewModel;
import org.zkoss.zkpreview.testutil.Variants;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A page that navigates away during its own first paint is reported as {@link RenderResult#redirected}
 * with the target it navigated to (#68), instead of a "successful" page whose only effect in the
 * pane is a client-side jump to a URL the preview cannot serve.
 *
 * <p>Detection reads ZK's own aborting reason ({@code RedirectRecorder} in the hooks) rather than
 * the bootstrap script: the {@code redirect} command is escaped differently by ZK 9 and ZK 10/11,
 * and a page's own text may contain the word. A zscript redirect still composes and serializes the
 * page, so "the component tree is empty" is not a usable signal either; only an Initiator aborts
 * before compose. The servlet-level case ({@code response.sendRedirect}) is the 3xx and
 * {@code Location} the mock response records.
 */
class RedirectNoticeTest {

    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures");

    static Stream<Variants.Named> variants() {
        return Variants.both();
    }

    @ParameterizedTest(name = "an Initiator redirect names its target [{0}]")
    @MethodSource("variants")
    void anInitiatorRedirectIsReportedWithItsTarget(Variants.Named variant) throws Exception {
        RenderResult r = renderIsolated(variant, "/redirect/init-redirect.zul");
        assertRedirectedTo("/app/home", r);
        assertEquals(ControllerOutcome.SKIPPED, r.getControllers());
    }

    @ParameterizedTest(name = "a zscript redirect names its target [{0}]")
    @MethodSource("variants")
    void aZscriptRedirectIsReportedWithItsTarget(Variants.Named variant) throws Exception {
        assertRedirectedTo("/", renderIsolated(variant, "/redirect/zscript-redirect.zul"));
    }

    @ParameterizedTest(name = "a servlet level redirect names its Location [{0}]")
    @MethodSource("variants")
    void aServletRedirectIsReportedWithItsLocation(Variants.Named variant) throws Exception {
        assertRedirectedTo("/x", renderIsolated(variant, "/redirect/servlet-redirect.zul"));
    }

    @ParameterizedTest(name = "a redirect to another .zul names it [{0}]")
    @MethodSource("variants")
    void aRedirectToAnotherZulIsReportedWithItsTarget(Variants.Named variant) throws Exception {
        assertRedirectedTo("/redirect/landing.zul", renderIsolated(variant, "/redirect/zul-redirect.zul"));
    }

    /** A fragment-only target is a jump inside the page a browser already shows: no navigation. */
    @ParameterizedTest(name = "a fragment-only target is not a redirect [{0}]")
    @MethodSource("variants")
    void aFragmentOnlyTargetRendersThePage(Variants.Named variant) throws Exception {
        RenderResult r = renderIsolated(variant, "/redirect/fragment-redirect.zul");
        assertTrue(r.isSuccess(), () -> describe(r));
        assertTrue(r.getHtml().contains("FRAGMENTPAGEBODY"), r::getHtml);
    }

    @ParameterizedTest(name = "a redirect to the page itself names it as written [{0}]")
    @MethodSource("variants")
    void aRedirectToThePageItselfIsReportedAsWritten(Variants.Named variant) throws Exception {
        assertRedirectedTo("/redirect/self-redirect.zul", renderIsolated(variant, "/redirect/self-redirect.zul"));
        assertRedirectedTo("?lang=en", renderIsolated(variant, "/redirect/query-redirect.zul"));
    }

    /** {@code _blank} opens another window; this page composes and stays where it is. */
    @ParameterizedTest(name = "a redirect into another window is not a redirect of this page [{0}]")
    @MethodSource("variants")
    void aRedirectIntoAnotherWindowRendersThePage(Variants.Named variant) throws Exception {
        RenderResult r = renderIsolated(variant, "/redirect/new-window-redirect.zul");
        assertTrue(r.isSuccess(), () -> describe(r));
        assertTrue(r.getHtml().contains("NEWWINDOWPAGEBODY"), r::getHtml);
    }

    @ParameterizedTest(name = "a redirect that names this window still navigates it [{0}]")
    @MethodSource("variants")
    void aRedirectThatNamesThisWindowIsReported(Variants.Named variant) throws Exception {
        assertRedirectedTo("/x", renderIsolated(variant, "/redirect/self-window-redirect.zul"));
    }

    /** Control: the detector is not a text match, so a page about redirects still renders. */
    @ParameterizedTest(name = "a page that only mentions redirect still renders [{0}]")
    @MethodSource("variants")
    void aPageThatMentionsRedirectStillRenders(Variants.Named variant) throws Exception {
        RenderResult r = renderIsolated(variant, "/redirect/mentions-redirect.zul");
        assertTrue(r.isSuccess(), () -> describe(r));
        assertEquals(Optional.empty(), r.getRedirectTarget());
        assertTrue(r.getHtml().contains("MENTIONSPAGEBODY"), r::getHtml);
    }

    @ParameterizedTest(name = "controllers on: a redirect is not a controller failure [{0}]")
    @MethodSource("variants")
    void withControllersOnARedirectIsReportedAndTheControllersRan(Variants.Named variant) throws Exception {
        RenderResult r = renderWithControllers(variant, "/redirect/zscript-redirect.zul");
        assertRedirectedTo("/", r);
        assertEquals(ControllerOutcome.EXECUTED, r.getControllers(),
                () -> "a redirect is the page's own outcome, not a reason to retry isolated: " + describe(r));
    }

    @ParameterizedTest(name = "controllers on: a ViewModel redirect names its target [{0}]")
    @MethodSource("variants")
    void aViewModelRedirectIsReportedWhenControllersRun(Variants.Named variant) throws Exception {
        RenderResult r = renderWithControllers(variant, "/redirect/viewmodel-redirect.zul");
        assertRedirectedTo(RedirectingViewModel.TARGET, r);
        assertEquals(ControllerOutcome.EXECUTED, r.getControllers(), () -> describe(r));
    }

    /** Isolated, the ViewModel is never built, so its redirect never happens. */
    @ParameterizedTest(name = "isolated: a ViewModel that would redirect renders the page [{0}]")
    @MethodSource("variants")
    void aViewModelRedirectDoesNotHappenIsolated(Variants.Named variant) throws Exception {
        RenderResult r = renderIsolated(variant, "/redirect/viewmodel-redirect.zul");
        assertTrue(r.isSuccess(), () -> describe(r));
        assertTrue(r.getHtml().contains("VIEWMODELPAGEBODY"), r::getHtml);
        assertFalse(r.getHtml().contains("REDIRECTINGVIEWMODELVALUE"), r::getHtml);
    }

    /**
     * The controllers-on attempt fails in the ViewModel, and the isolated retry then redirects. The
     * retry did not fail, so the failure was the controller's and is reported as such.
     */
    @ParameterizedTest(name = "controllers on: a failed controller is still named when the retry redirects [{0}]")
    @MethodSource("variants")
    void aControllerFailureIsKeptWhenTheIsolatedRetryRedirects(Variants.Named variant) throws Exception {
        RenderResult r = renderWithControllers(variant, "/redirect/controller-failing-redirect.zul");
        assertRedirectedTo("/", r);
        assertEquals(ControllerOutcome.FAILED, r.getControllers(), () -> describe(r));
        assertTrue(r.getControllerFailure() != null && r.getControllerFailure().contains("canary controller failure"),
                () -> describe(r));
    }

    // ------------------------------------------------------- helpers

    private static void assertRedirectedTo(String target, RenderResult r) {
        assertTrue(r.isRedirected(), () -> "expected REDIRECTED to " + target + ", got " + describe(r));
        assertEquals(Optional.of(target), r.getRedirectTarget());
    }

    private static RenderResult renderIsolated(Variants.Named variant, String zulPath) throws Exception {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, FIXTURES, null)) {
            return engine.renderZul(zulPath);
        }
    }

    private static RenderResult renderWithControllers(Variants.Named variant, String zulPath) throws Exception {
        ZkClasspathResolver.Resolution res = variant.resolve();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);
        try (RenderEngine engine = RenderEngineFactory.create(res.jars, FIXTURES, null,
                ControllerPolicy.of(true, 30))) {
            return engine.renderZul(zulPath);
        }
    }

    private static String describe(RenderResult r) {
        String state = r.isSuccess() ? "SUCCESS" : r.isRedirected() ? "REDIRECTED " + r.getRedirectTarget()
                : r.toJson();
        return state + " controllers=" + r.getControllers() + " failure=" + r.getControllerFailure();
    }
}

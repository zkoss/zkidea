package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.zkoss.zkpreview.PreviewNavigation.RedirectRoute.FOLLOW;
import static org.zkoss.zkpreview.PreviewNavigation.RedirectRoute.NOT_SERVED;
import static org.zkoss.zkpreview.PreviewNavigation.RedirectRoute.TO_ITSELF;

/**
 * The URL rules behind the #68 notices: redirect targets, and for the back link the inputs a browser
 * does not send but a caller could -- a relative {@code Referer}, a request without {@code Host},
 * and absent values.
 * {@link NavigationNoticeHttpTest} covers what a browser does send.
 */
class PreviewNavigationTest {

    private static final String PAGE = "/pages/self.zul";

    /**
     * A browser always sends an absolute {@code Referer}; a relative one would resolve against the
     * wrong page.
     */
    @Test
    void aRefererWithoutASchemeIsNeverLinked() {
        assertEquals(Optional.empty(), PreviewNavigation.backLink("pages/a.zul?x=1", "127.0.0.1:1"));
        assertEquals(Optional.empty(), PreviewNavigation.backLink("/pages/a.zul", "127.0.0.1:1"));
    }

    @Test
    void anAbsoluteRefererIsNeverLinkedWithoutAHostToCompareWith() {
        assertEquals(Optional.empty(), PreviewNavigation.backLink("http://127.0.0.1:1/a.zul", null));
    }

    @Test
    void anHttpsRefererOnTheSameHostIsAnotherOrigin() {
        assertEquals(Optional.empty(), PreviewNavigation.backLink("https://127.0.0.1:1/a.zul", "127.0.0.1:1"));
    }

    @Test
    void absentValuesAreNeitherFollowedNorLinked() {
        assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, null));
        assertEquals(Optional.empty(), PreviewNavigation.backLink(null, "127.0.0.1:1"));
        assertFalse(PreviewNavigation.isDocumentNavigation(null));
    }

    /** A path starting with {@code //} is read by a browser as another host's address. */
    @Test
    void aPathThatABrowserReadsAsAnotherHostIsNeverLinked() {
        assertEquals(Optional.empty(), PreviewNavigation.backLink("http://127.0.0.1:1//evil.example/a.zul", "127.0.0.1:1"));
        assertEquals(Optional.empty(), PreviewNavigation.backLink("///evil.example/a.zul", "127.0.0.1:1"));
    }

    /**
     * The JDK's HTTP server writes each header char as its low byte, so U+012F goes out as {@code /}
     * and U+010D U+010A as CR LF: such a target would become another host's address or extra header
     * lines in a {@code Location}.
     */
    @Test
    void aTargetOutsidePrintableAsciiIsNeverFollowed() {
        assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, "/\u012Fevil.example/a.zul"));
        assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, "/a\u010D\u010ASet-Cookie:a=b.zul"));
        assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, "/a b.zul"));
    }

    @Test
    void anotherZulOfThisOriginIsFollowed() {
        assertEquals(FOLLOW, PreviewNavigation.redirectRoute(PAGE, "/other.zul?x=1"));
        assertEquals(FOLLOW, PreviewNavigation.redirectRoute(PAGE, "other.zul"));
        assertEquals(FOLLOW, PreviewNavigation.redirectRoute(PAGE, "../a.zul"));
    }

    /**
     * Following a redirect to the requested page would render it again, without its query, and so
     * redirect again. A query-only target names the same page too: {@link java.net.URI#resolve}
     * would drop the page's last segment there, where a browser keeps it.
     */
    @Test
    void aTargetThatNamesTheRequestedPageGoesToItself() {
        for (String target : new String[]{"/pages/self.zul", "/pages/self.zul?lang=en", "self.zul",
                "./self.zul?x=1", "../pages/self.zul", "?lang=en", "?next=a.zul"}) {
            assertEquals(TO_ITSELF, PreviewNavigation.redirectRoute(PAGE, target), target);
        }
    }

    /** Only the path is compared, so the same path on another origin must not count as this page. */
    @Test
    void theSamePathOnAnotherOriginIsNotThisPage() {
        for (String target : new String[]{"https://example.com/pages/self.zul", "//evil.example/pages/self.zul",
                "///evil.example/pages/self.zul", "http://127.0.0.1:1/pages/self.zul"}) {
            assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, target), target);
        }
    }

    @Test
    void aQueryThatMerelyEndsInZulOnAnotherPathIsNotAZulPage() {
        assertEquals(NOT_SERVED, PreviewNavigation.redirectRoute(PAGE, "/foo?next=a.zul"));
    }

    /** A target that is only a fragment is a jump inside the page a browser already shows. */
    @Test
    void onlyAFragmentOnlyTargetIsASameDocumentJump() {
        assertTrue(PreviewNavigation.isSameDocumentJump("#x"));
        assertTrue(PreviewNavigation.isSameDocumentJump("#"));
        assertFalse(PreviewNavigation.isSameDocumentJump("/pages/self.zul#x"));
        assertFalse(PreviewNavigation.isSameDocumentJump("?lang=en#x"));
        assertFalse(PreviewNavigation.isSameDocumentJump(null));
    }
}

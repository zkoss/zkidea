package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The URL rules behind the #68 notices, for the inputs a browser does not send but a caller could:
 * a relative {@code Referer}, a request without {@code Host}, and absent values.
 * {@link NavigationNoticeHttpTest} covers what a browser does send.
 */
class PreviewNavigationTest {

    @Test
    void aRelativeZulRefererIsLinkedAsIs() {
        assertEquals(Optional.of("pages/a.zul?x=1"), PreviewNavigation.backLink("pages/a.zul?x=1", "127.0.0.1:1"));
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
        assertFalse(PreviewNavigation.isSameOriginZul(null));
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
        assertFalse(PreviewNavigation.isSameOriginZul("/įevil.example/a.zul"));
        assertFalse(PreviewNavigation.isSameOriginZul("/ačĊSet-Cookie:a=b.zul"));
        assertFalse(PreviewNavigation.isSameOriginZul("/a b.zul"));
    }

    @Test
    void aQueryThatMerelyEndsInZulIsNotAZulPage() {
        assertFalse(PreviewNavigation.isSameOriginZul("?next=a.zul"));
    }
}

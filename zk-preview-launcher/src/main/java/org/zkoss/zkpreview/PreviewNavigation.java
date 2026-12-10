package org.zkoss.zkpreview;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

/**
 * What a navigation inside the preview's own origin means (#68). The launcher serves one origin --
 * whatever {@code Host} the pane loaded it by, {@code http://localhost:<port>} in the plugin -- and
 * routes only {@code .zul} pages, ZK's resources and the docroot's files; these rules decide when a
 * navigation the previewed page started can be followed there and when the pane is told what
 * happened instead.
 *
 * <p>URLs are read with {@link URI}, never by string tests: a browser treats {@code //host/a.zul}
 * and {@code /\host/a.zul} as another origin, and {@code javascript:x.zul} as no page at all, yet
 * each of them ends with {@code .zul}. A value {@link URI} cannot parse is never followed or linked.
 * {@link URI} reads {@code ///host/a.zul} as the path {@code /host/a.zul} with no authority, where a
 * browser sees another host, so anything starting with {@code //} counts as naming a host.
 */
final class PreviewNavigation {

    private static final String ZUL_SUFFIX = ".zul";
    /** How a browser starts another host's address when no scheme precedes it. */
    private static final String NETWORK_PATH_PREFIX = "//";
    private static final String FRAGMENT_PREFIX = "#";
    /** {@code !} to {@code ~}: no space, no control char, nothing a header could carry as another byte. */
    private static final char FIRST_PRINTABLE_ASCII = 0x21;
    private static final char LAST_PRINTABLE_ASCII = 0x7E;

    private PreviewNavigation() {
    }

    /** True for a browser's top-level navigation, the only request a notice card is meant for. */
    static boolean isDocumentNavigation(String secFetchDest) {
        return "document".equalsIgnoreCase(secFetchDest);
    }

    /** What the server does with a redirect a page made during its first paint. */
    enum RedirectRoute {
        /** Another {@code .zul} of this origin: answered with a {@code 302}, so the pane renders it. */
        FOLLOW,
        /** The requested page itself: following would load the page and redirect again, without end. */
        TO_ITSELF,
        /** Anywhere else: the preview has nothing to serve there. */
        NOT_SERVED
    }

    /**
     * True when a target is only a fragment ({@code #x}): a browser jumps inside the page it already
     * shows, so the page did not navigate away at all.
     */
    static boolean isSameDocumentJump(String target) {
        return target != null && target.startsWith(FRAGMENT_PREFIX);
    }

    /**
     * Where a redirect from {@code requestPath} (the decoded request path) to {@code target} leads.
     * Only a target of this origin -- no scheme, no authority -- leads anywhere the preview serves.
     * When it names the requested page, whatever its query, it goes {@link RedirectRoute#TO_ITSELF};
     * else a path ending in {@code .zul}, absolute or relative, is followed.
     *
     * <p>Only a target made of printable ASCII is followed. The JDK's HTTP server writes each
     * header char as its low byte, so in a {@code Location} U+012F would go out as {@code /} and
     * U+010D U+010A as CR LF: another host's address, or extra header lines.
     */
    static RedirectRoute redirectRoute(String requestPath, String target) {
        Optional<URI> sameOrigin = parse(target).filter(PreviewNavigation::hasNoOrigin);
        if (sameOrigin.isEmpty()) {
            return RedirectRoute.NOT_SERVED;
        }
        if (namesThePage(requestPath, sameOrigin.get())) {
            return RedirectRoute.TO_ITSELF;
        }
        boolean followable = isPrintableAscii(target) && isZulPathOfThisHost(sameOrigin.get().getRawPath());
        return followable ? RedirectRoute.FOLLOW : RedirectRoute.NOT_SERVED;
    }

    /**
     * Where a notice card may link back to: the {@code Referer}'s path and query when it is an
     * absolute {@code http} URL of this origin ({@code host} is the request's {@code Host} header)
     * naming a {@code .zul}, else nothing. A browser always sends an absolute {@code Referer}; a
     * relative one would resolve against the card's own address, not the page it came from. Only
     * the path and query are kept, so the link can never point at another origin.
     */
    static Optional<String> backLink(String referer, String host) {
        return parse(referer)
                .filter(uri -> isSameOrigin(uri, host))
                .filter(uri -> isZulPathOfThisHost(uri.getRawPath()))
                .map(uri -> uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery());
    }

    /**
     * True when a target without an origin resolves to the requested page; only the paths are
     * compared. A target with no path ({@code ?q}) keeps the page: {@link URI#resolve} follows
     * RFC 2396 there and drops the page's last segment, where a browser keeps it.
     */
    private static boolean namesThePage(String requestPath, URI target) {
        if (target.getRawPath().isEmpty()) {
            return true;
        }
        return pathAsUri(requestPath)
                .map(page -> page.resolve(target).normalize().getPath().equals(page.normalize().getPath()))
                .orElse(false);
    }

    private static boolean hasNoOrigin(URI uri) {
        return uri.getScheme() == null && !namesAHost(uri);
    }

    private static boolean isPrintableAscii(String text) {
        return text.chars().allMatch(c -> c >= FIRST_PRINTABLE_ASCII && c <= LAST_PRINTABLE_ASCII);
    }

    private static boolean namesAHost(URI uri) {
        return uri.getRawAuthority() != null || uri.getRawSchemeSpecificPart().startsWith(NETWORK_PATH_PREFIX);
    }

    private static boolean isZulPathOfThisHost(String rawPath) {
        return rawPath != null && rawPath.endsWith(ZUL_SUFFIX) && !rawPath.startsWith(NETWORK_PATH_PREFIX);
    }

    private static boolean isSameOrigin(URI uri, String host) {
        return "http".equalsIgnoreCase(uri.getScheme()) && host != null
                && host.equalsIgnoreCase(uri.getRawAuthority());
    }

    /** A decoded path as a URI, quoting what a URI cannot hold; empty when it cannot be one. */
    private static Optional<URI> pathAsUri(String path) {
        try {
            return Optional.of(new URI(null, null, path, null));
        } catch (URISyntaxException unusable) {
            return Optional.empty();
        }
    }

    /** The value as a URI, or empty when it is absent or not a URI: such a value is never used. */
    private static Optional<URI> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new URI(value));
        } catch (URISyntaxException unparsable) {
            return Optional.empty();
        }
    }
}

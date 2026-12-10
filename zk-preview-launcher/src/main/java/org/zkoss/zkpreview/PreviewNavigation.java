package org.zkoss.zkpreview;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

/**
 * What a navigation inside the preview's own origin means (#68). The launcher serves one origin,
 * {@code http://127.0.0.1:<port>}, and routes only {@code .zul} pages, ZK's resources and the
 * docroot's files; these rules decide when a navigation the previewed page started can be followed
 * there and when the pane is told what happened instead.
 *
 * <p>URLs are read with {@link URI}, never by string tests: a browser treats {@code //host/a.zul}
 * and {@code /\host/a.zul} as another origin, and {@code javascript:x.zul} as no page at all, yet
 * each of them ends with {@code .zul}. A value {@link URI} cannot parse is never followed or linked.
 */
final class PreviewNavigation {

    private static final String ZUL_SUFFIX = ".zul";

    private PreviewNavigation() {
    }

    /** True for a browser's top-level navigation, the only request a notice card is meant for. */
    static boolean isDocumentNavigation(String secFetchDest) {
        return "document".equalsIgnoreCase(secFetchDest);
    }

    /**
     * True when a redirect target is a {@code .zul} on this origin: no scheme, no authority, and a
     * path ending in {@code .zul}, absolute or relative, with or without a query. The preview can
     * render such a page, so the redirect is followed.
     */
    static boolean isSameOriginZul(String target) {
        return parse(target)
                .filter(uri -> uri.getScheme() == null && uri.getRawAuthority() == null)
                .map(URI::getRawPath)
                .filter(path -> path.endsWith(ZUL_SUFFIX))
                .isPresent();
    }

    /**
     * Where a notice card may link back to: the {@code Referer}'s path and query when it is a
     * {@code .zul} of this origin ({@code host} is the request's {@code Host} header), else nothing.
     * Only the path and query are kept, so the link can never point at another origin.
     */
    static Optional<String> backLink(String referer, String host) {
        return parse(referer)
                .filter(uri -> isSameOrigin(uri, host))
                .filter(uri -> uri.getRawPath() != null && uri.getRawPath().endsWith(ZUL_SUFFIX))
                .map(uri -> uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery());
    }

    private static boolean isSameOrigin(URI uri, String host) {
        if (uri.getScheme() == null) {
            return uri.getRawAuthority() == null;
        }
        return "http".equalsIgnoreCase(uri.getScheme()) && host != null
                && host.equalsIgnoreCase(uri.getRawAuthority());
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

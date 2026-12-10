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
 * {@link URI} reads {@code ///host/a.zul} as the path {@code /host/a.zul} with no authority, where a
 * browser sees another host, so anything starting with {@code //} counts as naming a host.
 */
final class PreviewNavigation {

    private static final String ZUL_SUFFIX = ".zul";
    /** How a browser starts another host's address when no scheme precedes it. */
    private static final String NETWORK_PATH_PREFIX = "//";
    /** {@code !} to {@code ~}: no space, no control char, nothing a header could carry as another byte. */
    private static final char FIRST_PRINTABLE_ASCII = 0x21;
    private static final char LAST_PRINTABLE_ASCII = 0x7E;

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
     *
     * <p>Only a target made of printable ASCII is followed. The JDK's HTTP server writes each
     * header char as its low byte, so in a {@code Location} U+012F would go out as {@code /} and
     * U+010D U+010A as CR LF: another host's address, or extra header lines.
     */
    static boolean isSameOriginZul(String target) {
        return Optional.ofNullable(target)
                .filter(PreviewNavigation::isPrintableAscii)
                .flatMap(PreviewNavigation::parse)
                .filter(uri -> uri.getScheme() == null && !namesAHost(uri))
                .map(URI::getRawPath)
                .filter(PreviewNavigation::isZulPathOfThisHost)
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
                .filter(uri -> isZulPathOfThisHost(uri.getRawPath()))
                .map(uri -> uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery());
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
        if (uri.getScheme() == null) {
            return !namesAHost(uri);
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

package org.zkoss.zkidea.marble;

import java.util.Map;

/**
 * The utility classes a {@code .zul} file may use, and where the list came from.
 *
 * @param source where the list came from
 * @param byName every class by name, in manifest order
 */
record UtilityClassCatalog(Source source, Map<String, UtilityClass> byName) {

    enum Source {
        /** The manifest in the module's own {@code zul} jar. */
        PROJECT_JAR,
        /** The copy bundled in the plugin, while the module's ZK 11 jar is not downloaded yet. */
        BUNDLED
    }

    /**
     * Whether unknown names may be reported as misspellings. The bundled list may not match the
     * project's ZK version, so only the project's own manifest is trusted for that.
     */
    boolean checksSpelling() {
        return source == Source.PROJECT_JAR;
    }
}

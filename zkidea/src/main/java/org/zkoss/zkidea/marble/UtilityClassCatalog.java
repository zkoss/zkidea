package org.zkoss.zkidea.marble;

import java.util.Map;
import java.util.Optional;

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

    /**
     * The suggested name for a class not in this catalog: the first, in manifest order, that is one
     * edit away ({@link EditDistance}). One edit, not two, so that ZK component classes such as
     * {@code z-grid} or {@code z-panel} are not taken for typos of {@code z-d-grid} or {@code z-paper}.
     */
    Optional<UtilityClass> closestMatch(String className) {
        if (byName.containsKey(className)) {
            return Optional.empty();
        }
        return byName.values().stream()
                .filter(utilityClass -> EditDistance.isOneEditApart(className, utilityClass.name()))
                .findFirst();
    }
}

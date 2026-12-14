package org.zkoss.zkpreview.mockcore;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The copies of a project's classpath {@code metainfo/zk/zk.xml} (#116), {@code config.xml},
 * {@code lang-addon.xml} (#118) and {@code lang.xml} (#143) that ZK reads in the preview. ZK loads
 * these files through the class loader, not the servlet context, so the filter that
 * {@code WEB-INF/zk.xml} gets in {@link MockServletContextCore} never sees them; the scoped class
 * loader hands ZK these copies instead.
 */
public final class ClasspathZkXml {

    private ClasspathZkXml() {
    }

    /**
     * {@code projectFile}, a {@code zk.xml} or {@code config.xml}, reduced to the settings
     * {@link ProjectZkXmlOverlay#filterClasspathFile} keeps, in a temp file, or empty when the
     * preview drops the file. Each problem is reported on stderr, the launcher's diagnostics channel.
     */
    public static Optional<URL> filteredCopy(URL projectFile) {
        return filteredCopy(projectFile, ProjectZkXmlOverlay::filterClasspathFile,
                MockServletContextCore::writeTempFile);
    }

    /** As {@link #filteredCopy(URL)}, for a {@code lang-addon.xml} ({@link ProjectLangAddonOverlay}). */
    public static Optional<URL> filteredLangAddonCopy(URL projectFile) {
        return filteredCopy(projectFile, ProjectLangAddonOverlay::filter, MockServletContextCore::writeTempFile);
    }

    /** As {@link #filteredCopy(URL)}, for a {@code lang.xml} ({@link ProjectLangXmlOverlay}). */
    public static Optional<URL> filteredLangCopy(URL projectFile) {
        return filteredCopy(projectFile, ProjectLangXmlOverlay::filter, MockServletContextCore::writeTempFile);
    }

    /** {@code projectFile} reduced by {@code filter}, written with {@code writer}. */
    static Optional<URL> filteredCopy(URL projectFile,
            BiFunction<String, byte[], ProjectZkXmlOverlay.FilteredClasspathFile> filter,
            Function<String, URL> writer) {
        String source = projectFile.toExternalForm();
        byte[] projectXml;
        try (InputStream in = projectFile.openStream()) {
            projectXml = in.readAllBytes();
        } catch (IOException e) {
            warn(source + " could not be read (" + e + "), so the preview ignores it");
            return Optional.empty();
        }
        // A failure here must not reach ZK: it would skip every classpath file of that name, its own included.
        try {
            ProjectZkXmlOverlay.FilteredClasspathFile filtered = filter.apply(source, projectXml);
            filtered.warning().ifPresent(ClasspathZkXml::warn);
            return filtered.xml().map(writer);
        } catch (RuntimeException e) {
            warn("the filtered copy of " + source + " could not be made (" + e + "), so the preview ignores it");
            return Optional.empty();
        }
    }

    private static void warn(String warning) {
        System.err.println("[zk-preview] " + warning);
    }
}

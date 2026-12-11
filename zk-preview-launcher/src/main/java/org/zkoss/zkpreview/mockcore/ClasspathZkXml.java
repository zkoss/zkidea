package org.zkoss.zkpreview.mockcore;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Optional;
import java.util.function.Function;

/**
 * The copy of a project's classpath {@code metainfo/zk/zk.xml} that ZK reads in the preview (#116).
 * ZK loads these files through the class loader, not the servlet context, so the filter that
 * {@code WEB-INF/zk.xml} gets in {@link MockServletContextCore} never sees them; the scoped class
 * loader hands ZK this copy instead.
 */
public final class ClasspathZkXml {

    private ClasspathZkXml() {
    }

    /**
     * {@code projectFile} reduced to the settings {@link ProjectZkXmlOverlay#filterClasspathFile}
     * keeps, in a temp file, or empty when the preview drops the file. Each problem is reported on
     * stderr, the launcher's diagnostics channel.
     */
    public static Optional<URL> filteredCopy(URL projectFile) {
        return filteredCopy(projectFile, MockServletContextCore::writeTempFile);
    }

    /** {@link #filteredCopy(URL)}, writing the copy with {@code writer}. */
    static Optional<URL> filteredCopy(URL projectFile, Function<String, URL> writer) {
        String source = projectFile.toExternalForm();
        byte[] projectXml;
        try (InputStream in = projectFile.openStream()) {
            projectXml = in.readAllBytes();
        } catch (IOException e) {
            warn(source + " could not be read (" + e + "), so the preview ignores it");
            return Optional.empty();
        }
        // A failure here must not reach ZK: it would skip every classpath zk.xml, its own included.
        try {
            ProjectZkXmlOverlay.FilteredClasspathZkXml filtered =
                    ProjectZkXmlOverlay.filterClasspathFile(source, projectXml);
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

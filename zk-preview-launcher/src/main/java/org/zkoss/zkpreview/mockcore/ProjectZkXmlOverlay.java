package org.zkoss.zkpreview.mockcore;

import java.util.Optional;

/** Merges the launcher's bundled {@code /preview/zk.xml} with the project's own {@code WEB-INF/zk.xml}. */
final class ProjectZkXmlOverlay {

    private ProjectZkXmlOverlay() {
    }

    record MergedZkXml(String xml, Optional<String> warning) {
    }

    static MergedZkXml merge(String bundledXml, Optional<String> projectXml) {
        return new MergedZkXml(bundledXml, Optional.empty());
    }
}

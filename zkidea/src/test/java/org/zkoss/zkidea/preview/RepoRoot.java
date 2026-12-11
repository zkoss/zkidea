package org.zkoss.zkidea.preview;

import java.io.File;

/**
 * The repository root, which holds manual-test/ and zk-preview-launcher/ as siblings of this
 * plugin's own project directory. Gradle passes it as {@code zkidea.repoRoot}; outside Gradle
 * (an IDE run) it is found by walking up to the directory that holds settings.gradle.
 */
public final class RepoRoot {

    private RepoRoot() {
    }

    public static File resolve(String relativePath) {
        return new File(dir(), relativePath);
    }

    private static File dir() {
        String prop = System.getProperty("zkidea.repoRoot");
        if (prop != null) return new File(prop);
        File dir = new File("").getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) return dir;
            dir = dir.getParentFile();
        }
        return new File("").getAbsoluteFile();
    }
}

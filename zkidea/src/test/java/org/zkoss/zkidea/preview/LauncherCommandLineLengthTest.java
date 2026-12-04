package org.zkoss.zkidea.preview;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #75: Windows refuses a process command line over 32767 characters ("CreateProcess
 * error=206"), and a Gradle WAR webapp resolves hundreds of jars. The helper JVM's command line
 * must therefore stay short however large the classpath is.
 */
class LauncherCommandLineLengthTest {

    private static final int WINDOWS_COMMAND_LINE_LIMIT = 32767;
    private static final int LARGE_CLASSPATH_SIZE = 500;

    @Test
    void commandLineStaysWithinTheWindowsLimitForALargeClasspath() throws IOException {
        List<File> classpath = new ArrayList<>();
        for (int i = 0; i < LARGE_CLASSPATH_SIZE; i++) {
            classpath.add(new File("C:\\Users\\someone\\.gradle\\caches\\modules-2\\files-2.1\\org.example"
                    + "\\library-" + i + "\\1.0.0\\0123456789abcdef0123456789abcdef01234567\\library-" + i + "-1.0.0.jar"));
        }

        Path classpathFile = ZulPreviewServerService.writeClasspathFile(classpath);
        List<String> parameters = ZulPreviewServerService.launcherParameters(
                Path.of("zk-preview-launcher.jar"), classpathFile, Path.of("webapp"), List.of());
        Files.delete(classpathFile);

        int length = String.join(" ", parameters).length();
        assertTrue(length < WINDOWS_COMMAND_LINE_LIMIT,
                "command line is " + length + " chars for " + LARGE_CLASSPATH_SIZE + " classpath entries");
    }
}

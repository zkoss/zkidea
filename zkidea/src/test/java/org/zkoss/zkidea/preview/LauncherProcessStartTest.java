package org.zkoss.zkidea.preview;

import com.intellij.execution.configurations.GeneralCommandLine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Issue #75, checked by the operating system rather than by counting characters: the helper JVM's
 * command line for a large classpath must actually start. Only Windows rejects a long command line
 * ("CreateProcess error=206"), so this is meaningful on the Windows CI job; elsewhere it confirms
 * the command still starts.
 */
class LauncherProcessStartTest {

    private static final int LARGE_CLASSPATH_SIZE = 500;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    private final List<Process> started = new ArrayList<>();
    private Path classpathFile;

    @AfterEach
    void cleanUp() throws IOException {
        started.forEach(Process::destroyForcibly);
        if (classpathFile != null) {
            Files.deleteIfExists(classpathFile);
        }
    }

    @Test
    void launcherCommandForALargeClasspathStarts() throws Exception {
        classpathFile = ZulPreviewServerService.writeClasspathFile(largeClasspath());
        List<String> parameters = ZulPreviewServerService.launcherParameters(
                Path.of("zk-preview-launcher.jar"), classpathFile, Path.of("webapp"), List.of());

        // The jar does not exist, so java exits at once; starting it at all is what is under test.
        start(parameters);
    }

    /**
     * Control: the pre-#75 inline form of the same classpath. On Windows it must fail with
     * error=206, which proves this environment can reproduce the bug the test above guards.
     */
    @Test
    void inlineClasspathOfTheSameSizeIsRejectedOnWindows() throws Exception {
        String inline = largeClasspath().stream().map(File::getPath)
                .collect(Collectors.joining(File.pathSeparator));
        List<String> parameters = List.of("-jar", "zk-preview-launcher.jar", "--classpath", inline);
        if (!WINDOWS) {
            start(parameters);
            return;
        }
        try {
            start(parameters);
            fail("Windows started a command line of " + String.join(" ", parameters).length() + " chars");
        } catch (Exception e) {
            assertTrue(String.valueOf(e.getMessage()).contains("206"), "unexpected failure: " + e);
        }
    }

    private void start(List<String> parameters) throws Exception {
        Process process = new GeneralCommandLine()
                .withExePath(javaExecutable())
                .withParameters(parameters)
                .createProcess();
        started.add(process);
        process.waitFor(30, TimeUnit.SECONDS);
    }

    private static List<File> largeClasspath() {
        List<File> classpath = new ArrayList<>();
        for (int i = 0; i < LARGE_CLASSPATH_SIZE; i++) {
            classpath.add(new File("C:\\Users\\someone\\.gradle\\caches\\modules-2\\files-2.1\\org.example"
                    + "\\library-" + i + "\\1.0.0\\0123456789abcdef0123456789abcdef01234567\\library-" + i + "-1.0.0.jar"));
        }
        return classpath;
    }

    private static String javaExecutable() {
        return ProcessHandle.current().info().command()
                .orElse(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
    }
}

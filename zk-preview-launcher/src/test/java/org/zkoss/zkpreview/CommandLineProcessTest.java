package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code --help} and usage errors through the packaged jar, as an agent meets them: the exit code,
 * which stream carries what, and no stack trace for a mistake in the call. None of these start a
 * server, so each run takes well under a second.
 */
class CommandLineProcessTest {

    private static final File LAUNCHER_JAR = new File(System.getProperty("zkpreview.moduleDir", "."),
            "build/libs/zk-preview-launcher.jar");

    @TempDir
    Path outputDir;

    @Test
    void helpPrintsTheUsageToStdoutAndExitsZero() throws Exception {
        Run run = launch("--help");

        assertEquals(0, run.exitCode, run::describe);
        assertEquals(CommandLine.usage(), run.stdout);
        assertEquals("", run.stderr, run::describe);
    }

    @Test
    void anUnknownFlagIsAUsageErrorWithTheReasonLast() throws Exception {
        Run run = launch("--classpath", "a.jar", "--webapp", ".", "--isolaton", "off");

        assertUsageError(run, "error: unknown flag '--isolaton'");
    }

    @Test
    void aNonNumericPortIsAUsageError() throws Exception {
        Run run = launch("--classpath", "a.jar", "--webapp", ".", "--port", "abc");

        assertUsageError(run, "error: --port expects a TCP port number from 0 to 65535, got 'abc'");
    }

    @Test
    void noArgumentsIsAUsageError() throws Exception {
        assertUsageError(launch(), "error: missing required --webapp <dir>");
    }

    /**
     * The reason comes after the usage because the IntelliJ plugin keeps only the last 2000
     * characters of a failed launcher's stderr for its error card ({@code ManagedPreviewServer}).
     */
    private static void assertUsageError(Run run, String expectedLastLine) {
        assertEquals(CommandLine.USAGE_ERROR_EXIT_CODE, run.exitCode, run::describe);
        assertEquals("", run.stdout, "no PREVIEW_PORT= or anything else on stdout: " + run.describe());
        assertTrue(run.stderr.startsWith(CommandLine.usage()), run::describe);
        assertEquals(expectedLastLine, lastLine(run.stderr), run::describe);
        assertFalse(run.stderr.contains("Exception"), () -> "a usage error is not a crash: " + run.describe());
    }

    private Run launch(String... args) throws Exception {
        Assumptions.assumeTrue(LAUNCHER_JAR.isFile(), "skip: " + LAUNCHER_JAR + " not built (run the jar task)");
        String java = ProcessHandle.current().info().command()
                .orElse(System.getProperty("java.home") + "/bin/java");
        List<String> command = new ArrayList<>(List.of(java, "-jar", LAUNCHER_JAR.getAbsolutePath()));
        command.addAll(List.of(args));
        Path stdout = outputDir.resolve("stdout.txt");
        Path stderr = outputDir.resolve("stderr.txt");
        Process process = new ProcessBuilder(command)
                .redirectOutput(stdout.toFile())
                .redirectError(stderr.toFile())
                .start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("the launcher is still running: it started instead of stopping at "
                    + List.of(args));
        }
        return new Run(process.exitValue(), Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }

    private static String lastLine(String text) {
        String[] lines = text.strip().split("\\R");
        return lines[lines.length - 1];
    }

    private static final class Run {
        final int exitCode;
        final String stdout;
        final String stderr;

        Run(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }

        String describe() {
            return "exit " + exitCode + "\n--- stdout\n" + stdout + "\n--- stderr\n" + stderr;
        }
    }
}

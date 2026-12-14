package org.zkoss.zkpreview;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.File;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code --help}, usage errors and startup failures through the packaged jar, as an agent meets
 * them: the exit code, which stream carries what, and no stack trace for a mistake in the call.
 * A usage error starts no server, so each of those runs takes well under a second.
 */
class CommandLineProcessTest {

    private static final File LAUNCHER_JAR = new File(System.getProperty("zkpreview.moduleDir", "."),
            "build/libs/zk-preview-launcher.jar");
    /** Far above a ZK boot, so a run still alive at this point has hung rather than being slow. */
    private static final int EXIT_TIMEOUT_SECONDS = 60;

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
     * Issue #139: ZK EE evaluation jars start non-daemon threads while the engine boots, so a
     * failure after that boot hung the JVM instead of exiting. The port is taken on 127.0.0.1,
     * the address the launcher binds; a wildcard socket need not collide with it.
     */
    @ParameterizedTest
    @ValueSource(strings = {"10.1.0-jakarta-Eval", "11.0.0-Beta"})
    void aPortAlreadyInUseExitsOneWithTheReasonLast(String zkVersion) throws Exception {
        ZkClasspathResolver.Resolution zk = ZkClasspathResolver.resolveManualTest(zkVersion);
        Assumptions.assumeTrue(zk.jars != null, () -> "skip: " + zk.skipReason);

        Run run;
        try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            run = launch("--classpath", joinPaths(zk.jars), "--webapp", outputDir.toString(),
                    "--port", Integer.toString(taken.getLocalPort()));
        }

        assertStartupFailure(run, "BindException");
    }

    @Test
    void aMissingClasspathFileExitsOneWithTheReasonLast() throws Exception {
        Run run = launch("--classpath-file", outputDir.resolve("absent.txt").toString(),
                "--webapp", outputDir.toString());

        assertStartupFailure(run, "absent.txt");
    }

    private static void assertStartupFailure(Run run, String expectedInReason) {
        assertEquals(CommandLine.STARTUP_FAILURE_EXIT_CODE, run.exitCode, run::describe);
        assertFalse(run.stdout.contains("PREVIEW_PORT="), run::describe);
        String lastLine = lastLine(run.stderr);
        assertTrue(lastLine.startsWith("error: ") && lastLine.contains(expectedInReason), run::describe);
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
        try {
            if (!process.waitFor(EXIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("the launcher is still running after " + EXIT_TIMEOUT_SECONDS
                        + " s instead of stopping at " + List.of(args) + "\n--- stderr\n"
                        + Files.readString(stderr, StandardCharsets.UTF_8));
            }
        } finally {
            process.destroyForcibly();
        }
        return new Run(process.exitValue(), Files.readString(stdout, StandardCharsets.UTF_8),
                Files.readString(stderr, StandardCharsets.UTF_8));
    }

    private static String joinPaths(List<File> files) {
        return files.stream().map(File::getAbsolutePath).collect(Collectors.joining(File.pathSeparator));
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

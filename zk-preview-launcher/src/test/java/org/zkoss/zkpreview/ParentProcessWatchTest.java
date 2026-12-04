package org.zkoss.zkpreview;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.zkoss.zkpreview.testutil.ZkClasspathResolver;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The helper JVM must not outlive the IDE that started it. Stopping {@code runIde} (or the IDE
 * crashing, or being killed) skips the plugin's project-close cleanup, so the launcher watches
 * the process named by {@code --parent-pid} and exits on its own when that process is gone.
 */
class ParentProcessWatchTest {

    private static final String LAUNCHER_JAR = System.getProperty("zkpreview.moduleDir", ".")
            + "/build/libs/zk-preview-launcher.jar";
    private static final int EXIT_TIMEOUT_SECONDS = 10;

    private Process standInParent;
    private Process launcher;

    @AfterEach
    void killProcesses() {
        for (Process p : new Process[] {standInParent, launcher}) {
            if (p != null && p.isAlive()) {
                p.destroyForcibly();
            }
        }
    }

    @Test
    void runsTheExitActionWhenTheWatchedProcessIsKilled() throws Exception {
        standInParent = startStandInParent();
        CountDownLatch exited = new CountDownLatch(1);

        ParentProcessWatch.onExit(standInParent.pid(), exited::countDown);
        assertFalse(exited.await(500, TimeUnit.MILLISECONDS), "fired while the watched process was alive");

        standInParent.destroyForcibly();
        assertTrue(exited.await(EXIT_TIMEOUT_SECONDS, TimeUnit.SECONDS), "did not fire after the kill");
    }

    @Test
    void runsTheExitActionAtOnceWhenTheProcessIsAlreadyGone() throws Exception {
        Process finished = new ProcessBuilder(javaExecutable(), "-version").start();
        finished.waitFor();
        CountDownLatch exited = new CountDownLatch(1);

        ParentProcessWatch.onExit(finished.pid(), exited::countDown);

        assertTrue(exited.await(EXIT_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    @Test
    void realLauncherExitsWhenItsParentIsKilled() throws Exception {
        File jar = new File(LAUNCHER_JAR);
        Assumptions.assumeTrue(jar.isFile(), "skip: " + jar.getAbsolutePath() + " not built (run the jar task)");
        ZkClasspathResolver.Resolution res = ZkClasspathResolver.resolveJakarta();
        Assumptions.assumeTrue(res.jars != null, "skip: " + res.skipReason);

        standInParent = startStandInParent();
        Path fixturesDir = Paths.get("src/test/resources/fixtures").toAbsolutePath();
        launcher = new ProcessBuilder(javaExecutable(), "-jar", jar.getAbsolutePath(),
                "--classpath", joinClasspath(res.jars), "--webapp", fixturesDir.toString(), "--port", "0",
                "--parent-pid", Long.toString(standInParent.pid()))
                .redirectErrorStream(true)
                .start();
        assertTrue(waitForReadyLine(launcher, 60), "launcher did not print PREVIEW_PORT");
        assertTrue(launcher.isAlive(), "launcher exited while its parent was alive");

        standInParent.destroyForcibly();

        assertTrue(launcher.waitFor(EXIT_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                "launcher still running " + EXIT_TIMEOUT_SECONDS + "s after its parent was killed");
    }

    /** A long-lived process standing in for the IDE; only its pid is used. */
    private static Process startStandInParent() throws IOException {
        return new ProcessBuilder(javaExecutable(), "-cp", System.getProperty("java.class.path"),
                StandInParent.class.getName()).start();
    }

    private static String javaExecutable() {
        return ProcessHandle.current().info().command()
                .orElse(System.getProperty("java.home") + "/bin/java");
    }

    private static String joinClasspath(java.util.List<File> jars) {
        StringBuilder cp = new StringBuilder();
        for (File f : jars) {
            if (cp.length() > 0) cp.append(File.pathSeparator);
            cp.append(f.getAbsolutePath());
        }
        return cp.toString();
    }

    /** Drains output on a daemon thread so the launcher never blocks on a full pipe. */
    private static boolean waitForReadyLine(Process process, int timeoutSeconds) throws InterruptedException {
        CountDownLatch ready = new CountDownLatch(1);
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("PREVIEW_PORT=")) {
                        ready.countDown();
                    }
                }
            } catch (IOException ignored) {
                // the process ended; nothing more to read
            }
        });
        reader.setDaemon(true);
        reader.start();
        return ready.await(timeoutSeconds, TimeUnit.SECONDS);
    }

    /** Stand-in for the IDE: sleeps until killed. */
    public static final class StandInParent {
        public static void main(String[] args) throws InterruptedException {
            Thread.sleep(TimeUnit.MINUTES.toMillis(5));
        }
    }
}

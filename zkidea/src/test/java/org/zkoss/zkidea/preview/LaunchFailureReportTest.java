package org.zkoss.zkidea.preview;

import com.intellij.execution.configurations.GeneralCommandLine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #75's report said only "CreateProcess error=206, The filename or extension is too long":
 * the root message, with the "Cannot run program ..." wrapper that showed it was the helper JVM's
 * launch (not a .zul file name) cut away, and nothing about the command line it rejected. A
 * start failure's report must carry the whole cause chain and the launch facts.
 */
class LaunchFailureReportTest {

    private static final String ROOT = "CreateProcess error=206, The filename or extension is too long";
    private static final String WRAPPER = "Cannot run program \"C:\\jdk\\bin\\java.exe\": " + ROOT;

    @Test
    void failureDetailLeadsWithTheRootCauseAndKeepsEveryWrapper() {
        Throwable failure = new RuntimeException("start failed", new IOException(WRAPPER, new IOException(ROOT)));

        String detail = ZulPreviewServerService.failureDetail(failure);

        assertTrue(detail.startsWith(ROOT), "the first line stays the root cause: " + detail);
        assertTrue(detail.contains("java.lang.RuntimeException: start failed"), detail);
        assertTrue(detail.contains("java.io.IOException: " + WRAPPER), detail);
    }

    @Test
    void failureDetailShowsWhereTheOutermostFailureWasThrown() {
        Throwable failure = new IllegalStateException("boom");

        String detail = ZulPreviewServerService.failureDetail(failure);

        assertTrue(detail.contains("at " + LaunchFailureReportTest.class.getName()), detail);
    }

    @Test
    void launchFactsNameTheHelperJavaAndTheCommandLineLength() {
        GeneralCommandLine commandLine = new GeneralCommandLine()
                .withExePath("/opt/jdk/bin/java").withParameters(List.of("-jar", "launcher.jar"));

        String facts = ZulPreviewServerService.launchFacts(
                new ZulPreviewServerService.LaunchCommand(commandLine, "17.0.9"));

        assertEquals("Helper JVM: /opt/jdk/bin/java (17.0.9)\nCommand line: "
                + commandLine.getCommandLineString().length() + " chars", facts);
    }

    @Test
    void aProcessThatCannotStartStillCarriesItsLaunchFacts() throws Exception {
        GeneralCommandLine commandLine = new GeneralCommandLine().withExePath("/no/such/dir/java");

        ManagedPreviewServer server = ZulPreviewServerService.startGuarded(
                () -> new ZulPreviewServerService.LaunchCommand(commandLine, "17.0.9"));

        assertFalse(server.isAlive());
        assertTrue(server.portFuture().handle((port, failure) -> failure != null).get(5, TimeUnit.SECONDS));
        assertTrue(server.launchFacts().contains("Helper JVM: /no/such/dir/java (17.0.9)"),
                server.launchFacts());
    }

    @Test
    void launchFactsFollowTheEnvironmentBlock() {
        assertEquals("OS: Windows 11\nHelper JVM: java (17)",
                ZulPreviewServerService.withLaunchFacts("OS: Windows 11", "Helper JVM: java (17)"));
        assertEquals("OS: Windows 11", ZulPreviewServerService.withLaunchFacts("OS: Windows 11", ""));
        assertEquals("Helper JVM: java (17)", ZulPreviewServerService.withLaunchFacts(null, "Helper JVM: java (17)"));
    }

    @Test
    void theReportReplacesTheHomeDirectoryWithATilde() {
        String body = "Helper JVM: C:\\Users\\alice\\.jdks\\bin\\java.exe (17)";

        assertEquals("Helper JVM: ~\\.jdks\\bin\\java.exe (17)",
                PreviewIssueReporter.redactHome(body, "C:\\Users\\alice"));
    }
}

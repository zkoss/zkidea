package org.zkoss.zkpreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The launcher is driven by agents that read its error output to correct their call, so a mistyped
 * or malformed argument must be refused with a reason instead of being ignored and running with
 * defaults. Nothing the two real callers pass today may be refused.
 */
class CommandLineTest {

    // ---------------------------------------------------------------- what the callers pass today

    /**
     * Shape of {@code ZulPreviewServerService.launcherParameters} + {@code reportArguments} (the
     * IntelliJ plugin). {@code ZulPreviewLauncherSeamTest} runs the production builder against the
     * real jar; this keeps the same set visible on the launcher side.
     */
    @Test
    void acceptsTheIntellijPluginsArguments() {
        Map<String, String> opts = CommandLine.parse(new String[]{
                "--classpath-file", "/tmp/zkidea-preview-classpath-1.txt",
                "--webapp", "/work/app/src/main/webapp",
                "--port", "0",
                "--parent-pid", "4242",
                "--report-plugin", "ZKIdea 2.0.0",
                "--report-ide", "IntelliJ IDEA 2024.3 (IU-243.1)",
                "--report-build", "Gradle",
                "--report-layout", "Spring Boot classpath web",
                "--report-zkjars", "zk-10.0.0.jar [24 classpath entries]"});

        assertEquals("4242", opts.get("parent-pid"));
        assertEquals("zk-10.0.0.jar [24 classpath entries]", opts.get("report-zkjars"));
    }

    /** Shapes of {@code Launcher.__enter__} / {@code _classpath_args} in zul-writer's preview-zul.py. */
    @Test
    void acceptsTheZulWriterSkillsArguments() {
        CommandLine.parse(new String[]{"--classpath", "a.jar:b.jar", "--webapp", "/w", "--port", "0"});
        CommandLine.parse(new String[]{"--classpath-file", "/tmp/cp.txt", "--webapp", "/w", "--port", "0"});
        Map<String, String> opts = CommandLine.parse(new String[]{"--classpath", "a.jar", "--webapp", "/w",
                "--port", "0", "--isolation", "off", "--controller-timeout", "10"});

        assertEquals("off", opts.get("isolation"));
        assertEquals("10", opts.get("controller-timeout"));
    }

    @Test
    void stillAcceptsWhatWasToleratedBefore() {
        Map<String, String> opts = CommandLine.parse(new String[]{
                "--classpath", "a.jar", "--classpath-file", "/tmp/cp.txt",
                "--webapp", "/old", "--webapp", "/new",
                "--isolation", "false",
                "--controller-timeout", " 5 ",
                "--report-build", "",
                "--report-layout", "-odd value"});

        assertEquals("/new", opts.get("webapp"), "a repeated flag keeps its last value");
        assertEquals("", opts.get("report-build"));
        assertEquals("-odd value", opts.get("report-layout"), "a value may start with a dash");
    }

    // ---------------------------------------------------------------- refused, with a reason

    @Test
    void refusesAnUnknownFlag() {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--isolaton", "off");

        assertEquals("unknown flag '--isolaton'", e.getMessage());
    }

    @Test
    void refusesAnArgumentThatIsNotAFlag() {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "page.zul");

        assertEquals("unexpected argument 'page.zul': every value must follow its flag", e.getMessage());
    }

    @Test
    void refusesATrailingFlagWithoutItsValue() {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--port");

        assertEquals("--port needs a value: <n>", e.getMessage());
    }

    @Test
    void refusesAFlagWhoseValueIsTheNextFlag() {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "--port", "0");

        assertEquals("--webapp needs a value: <dir>", e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "-1", "65536", " 0"})
    void refusesAPortThatIsNotAPortNumber(String port) {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--port", port);

        assertEquals("--port expects a TCP port number from 0 to 65535, got '" + port + "'", e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ten", "0", "-3"})
    void refusesAControllerTimeoutThatIsNotAPositiveNumber(String seconds) {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--controller-timeout", seconds);

        assertEquals("--controller-timeout expects a positive number of seconds, got '" + seconds + "'",
                e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"self", "0", "-7"})
    void refusesAParentPidThatIsNotAProcessId(String pid) {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--parent-pid", pid);

        assertEquals("--parent-pid expects a process id (a positive number), got '" + pid + "'", e.getMessage());
    }

    @Test
    void refusesAnIsolationThatIsNeitherOnNorOff() {
        UsageException e = refused("--classpath", "a.jar", "--webapp", "/w", "--isolation", "maybe");

        assertEquals("Invalid --isolation value 'maybe'. Expected one of: on, off (true/false accepted).",
                e.getMessage());
    }

    @Test
    void refusesAMissingWebapp() {
        assertEquals("missing required --webapp <dir>", refused("--classpath", "a.jar").getMessage());
    }

    @Test
    void refusesAMissingClasspath() {
        assertEquals("missing required --classpath <entries> or --classpath-file <file>",
                refused("--webapp", "/w").getMessage());
    }

    @Test
    void refusesNoArgumentsAtAll() {
        assertEquals("missing required --webapp <dir>", refused().getMessage());
    }

    // ---------------------------------------------------------------- help

    @ParameterizedTest
    @ValueSource(strings = {"--help", "-h"})
    void recognisesAHelpRequestAnywhere(String help) {
        assertTrue(CommandLine.asksForHelp(new String[]{help}));
        assertTrue(CommandLine.asksForHelp(new String[]{"--isolaton", "off", help}),
                "help wins over arguments that would otherwise be refused");
    }

    @Test
    void anOrdinaryCommandLineIsNotAHelpRequest() {
        assertFalse(CommandLine.asksForHelp(new String[]{"--classpath", "a.jar", "--webapp", "/w"}));
    }

    @Test
    void usageDocumentsEveryFlag() {
        for (CommandLine.Option option : CommandLine.Option.values()) {
            assertTrue(CommandLine.usage().contains(option.flag() + " "),
                    () -> "--help omits " + option.flag() + ":\n" + CommandLine.usage());
        }
        assertTrue(CommandLine.usage().contains("--help"));
    }

    @Test
    void usageDocumentsTheHandshakeEveryEndpointAndTheExitCodes() {
        String usage = CommandLine.usage();

        assertTrue(usage.contains("PREVIEW_PORT=<n>"), usage);
        assertFalse(usage.matches("(?s).*PREVIEW_PORT=\\d.*"),
                "a digit after PREVIEW_PORT= would match the plugin's port pattern");
        for (String endpoint : new String[]{"GET /<path>.zul ", "GET /<path>.zul?listeners=json",
                "GET /zkau/web/*", "POST /zkau"}) {
            assertTrue(usage.contains(endpoint), () -> "--help omits " + endpoint + ":\n" + usage);
        }
        assertTrue(usage.contains("Exit codes"), usage);
    }

    /** The README details each flag; it must not fall behind what the launcher accepts. */
    @Test
    void readmeDocumentsEveryFlag() throws IOException {
        Path readme = Path.of(System.getProperty("zkpreview.moduleDir", "."), "README.md");
        String text = Files.readString(readme, StandardCharsets.UTF_8);

        for (CommandLine.Option option : CommandLine.Option.values()) {
            assertTrue(text.contains("`" + option.flag() + "`"),
                    () -> readme + " does not document `" + option.flag() + "`");
        }
    }

    private static UsageException refused(String... args) {
        return assertThrows(UsageException.class, () -> CommandLine.parse(args));
    }
}

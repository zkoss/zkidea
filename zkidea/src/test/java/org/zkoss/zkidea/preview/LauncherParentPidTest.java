package org.zkoss.zkidea.preview;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The helper JVM is told which process started it, so it can exit when the IDE is stopped
 * without running the plugin's project-close cleanup (e.g. Stop on a {@code runIde} run, a crash).
 */
class LauncherParentPidTest {

    @Test
    void commandLinePassesThisProcessAsTheLauncherParent() {
        List<String> parameters = ZulPreviewServerService.launcherParameters(
                Path.of("zk-preview-launcher.jar"), Path.of("classpath.txt"), Path.of("webapp"), List.of());

        int flag = parameters.indexOf("--parent-pid");
        assertTrue(flag >= 0, "no --parent-pid in " + parameters);
        assertEquals(Long.toString(ProcessHandle.current().pid()), parameters.get(flag + 1));
    }
}

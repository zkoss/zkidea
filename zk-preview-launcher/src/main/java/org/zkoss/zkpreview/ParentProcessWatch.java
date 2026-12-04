package org.zkoss.zkpreview;

import java.util.Optional;

/**
 * Lets the helper JVM end itself when the IDE that started it is gone. The plugin stops its
 * servers when the project closes, but a forced stop (Stop on a {@code runIde} run, a crash, a
 * kill) skips that cleanup and would leave this JVM running with no owner.
 */
final class ParentProcessWatch {

    /**
     * Runs {@code action} once the process {@code pid} has exited, or right away when no such
     * process exists (it ended before the watch started).
     */
    static void onExit(long pid, Runnable action) {
        Optional<ProcessHandle> parent = ProcessHandle.of(pid);
        if (parent.isEmpty()) {
            action.run();
            return;
        }
        parent.get().onExit().thenRun(action);
    }

    private ParentProcessWatch() {
    }
}

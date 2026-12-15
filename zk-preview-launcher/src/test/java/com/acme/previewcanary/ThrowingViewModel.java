package com.acme.previewcanary;

/**
 * A ViewModel that fails while executing, in a package outside {@code org.zkoss.}.
 *
 * <p>{@code org.zkoss.zkpreview.testcanary.FailingViewModel} cannot prove that the failure line
 * names the throwing project frame: the launcher treats every {@code org.zkoss.} frame as ZK's own,
 * so that canary never appears as the culprit. This one stands where an application's class does.
 */
public class ThrowingViewModel {

    public ThrowingViewModel() {
        throw new IllegalStateException("project controller failure");
    }

    public String getGreeting() {
        return "NEVER-REACHED";
    }
}

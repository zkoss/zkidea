package org.zkoss.zkidea.preview;

import com.intellij.util.messages.Topic;

/**
 * Told when {@link ZulPreviewServerService} stops a launcher that a newer one superseded, so every
 * open pane still showing its page can prepare again: nothing else tells those panes that the page
 * they show is gone.
 */
interface PreviewServerStoppedListener {

    @Topic.ProjectLevel
    Topic<PreviewServerStoppedListener> TOPIC =
            Topic.create("ZUL preview server stopped", PreviewServerStoppedListener.class);

    /** Called after the service lock is released, on the thread that stopped the launcher. */
    void stopped(int port);
}

package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zul.Window;

/**
 * Tells the test, through a system property (this class lives in another classloader), whether
 * anything initialized it. Listing a page's listeners must never do so while isolation is on.
 */
public class ProbeComposer extends SelectorComposer<Window> {

    public static final String INITIALIZED_PROPERTY = "zkpreview.listenerFixture.initialized";

    static {
        System.setProperty(INITIALIZED_PROPERTY + ".ProbeComposer", "true");
    }

    @Listen("onClick = #probe")
    public void go(Event event) {
        System.out.println("probe");
    }
}

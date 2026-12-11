package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.util.Composer;

/** Implements Composer itself: ZK wires none of its methods by convention. */
public class DirectComposer implements Composer<Component> {

    @Override
    public void doAfterCompose(Component comp) {
        System.out.println("composed");
    }

    public void onClick(Event event) {
        System.out.println("never wired");
    }
}

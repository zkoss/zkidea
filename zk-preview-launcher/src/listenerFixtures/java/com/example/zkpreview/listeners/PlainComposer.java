package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.util.GenericComposer;

/** S6b on a plain GenericComposer; overloads and a static method count once and not at all. */
public class PlainComposer extends GenericComposer<Component> {

    public void onOpen(Event event) {
        System.out.println("open");
    }

    public void onOpen() {
        System.out.println("open, no event");
    }

    public static void onClose(Event event) {
        System.out.println("static, not wired here");
    }
}

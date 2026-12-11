package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.util.GenericForwardComposer;
import org.zkoss.zul.Window;

/** S5 with ids read right to left across an ID space, and one whose id names nothing. */
public class NestedForwardComposer extends GenericForwardComposer<Window> {

    public void onClick$inner$innerWin(Event event) {
        System.out.println("inner");
    }

    public void onClick$ghost(Event event) {
        System.out.println("never wired");
    }
}

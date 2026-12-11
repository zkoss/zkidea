package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zul.Window;

/** {@code @Listen} values with a priority, several clauses, and a selector ZK cannot parse. */
public class ClauseComposer extends SelectorComposer<Window> {

    @Listen("onClick(10) = #first; onDoubleClick = #first, #second")
    public void several(Event event) {
        System.out.println("several");
    }

    @Listen("onClick = #first[")
    public void broken(Event event) {
        System.out.println("broken");
    }
}

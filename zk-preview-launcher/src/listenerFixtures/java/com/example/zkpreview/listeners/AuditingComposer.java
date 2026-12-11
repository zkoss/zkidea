package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zul.Window;

/** A non-ZK superclass: its {@code @Listen} method is reported with this class as the handler's owner. */
public abstract class AuditingComposer extends SelectorComposer<Window> {

    @Listen("onClick = #orderWin > hlayout > button")
    public void audit(Event event) {
        System.out.println("audit");
    }
}

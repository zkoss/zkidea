package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.annotation.Listen;

/** S4: {@code @Listen} in fellow mode, traversal mode, on the apply component, and a typo. */
public class OrderComposer extends AuditingComposer {

    @Listen("onClick = #save")
    public void doSave(Event event) {
        System.out.println("save");
    }

    @Listen("onOK = textbox")
    public void search(Event event) {
        System.out.println("search");
    }

    @Listen("onSubmit = #orderWin")
    public void submitOrder(Event event) {
        System.out.println("submit");
    }

    @Listen("onClick = #sav")
    public void submit(Event event) {
        System.out.println("never runs");
    }
}

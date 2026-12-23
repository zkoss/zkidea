package com.example.zkpreview.listeners;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zk.ui.select.annotation.Wire;
import org.zkoss.zul.Label;
import org.zkoss.zul.Textbox;

/** Server events: a click and a change that only reach this class through a live desktop. */
public class ClickComposer extends SelectorComposer<Component> {

    @Wire
    private Label status;
    @Wire
    private Textbox name;

    @Listen("onClick = #go")
    public void go() {
        status.setValue("clicked");
    }

    @Listen("onChange = #name")
    public void rename() {
        status.setValue("hello " + name.getValue());
    }
}

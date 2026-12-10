package com.example.plugin.test.listener;

import org.zkoss.zk.ui.event.Event;
import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.select.annotation.Listen;
import org.zkoss.zk.ui.util.Clients;
import org.zkoss.zul.Window;

/**
 * Issue #97 fixture: the {@code @Listen} methods that {@code event-listeners.zul} applies to
 * {@code orderWin}. Keep it free of {@code addEventListener} calls: a composer that registers
 * listeners in code suppresses the {@code #sav} warning.
 */
public class OrderComposer extends SelectorComposer<Window> {

    /** S5, fellow mode: the {@code save} button. */
    @Listen("onClick = #save")
    public void doSave(Event event) {
        Clients.showNotification("save");
    }

    /** S5, traversal mode: every textbox under {@code orderWin}. */
    @Listen("onOK = textbox")
    public void search(Event event) {
        Clients.showNotification("search");
    }

    /** The handler that {@code submitBtn} forwards to. */
    @Listen("onSubmit = #orderWin")
    public void submitOrder(Event event) {
        Clients.showNotification("submit");
    }

    /** Typo: no component has the id {@code sav}, so the plugin warns on {@code apply}. */
    @Listen("onClick = #sav")
    public void submit(Event event) {
        Clients.showNotification("never runs");
    }

    /** A combinator: cannot be matched statically, listed on {@code orderWin} as undetermined. */
    @Listen("onClick = #orderWin > hlayout > button")
    public void audit(Event event) {
        Clients.showNotification("audit");
    }
}

package com.example.plugin.test.listener;

import org.zkoss.bind.annotation.Command;
import org.zkoss.bind.annotation.GlobalCommand;
import org.zkoss.zk.ui.util.Clients;

/** Issue #97 fixture: the MVVM commands (S2) of {@code event-listeners.zul}. */
public class OrderViewModel {

    @Command
    public void save() {
        Clients.showNotification("vm save");
    }

    @GlobalCommand
    public void refresh() {
        Clients.showNotification("refresh");
    }
}

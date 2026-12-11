package com.example.zkpreview.listeners;

import org.zkoss.bind.annotation.Command;
import org.zkoss.bind.annotation.GlobalCommand;

/** S2: a default-named command, a global command, and one method answering two command names. */
public class OrderViewModel {

    @Command
    public void save() {
        System.out.println("vm save");
    }

    @GlobalCommand
    public void refresh() {
        System.out.println("refresh");
    }

    @Command({"approve", "reject"})
    public void decide() {
        System.out.println("decide");
    }
}

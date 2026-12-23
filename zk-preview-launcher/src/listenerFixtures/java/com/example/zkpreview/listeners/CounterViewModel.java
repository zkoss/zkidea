package com.example.zkpreview.listeners;

import org.zkoss.bind.annotation.Command;
import org.zkoss.bind.annotation.NotifyChange;

/** Server events: a {@code @Command} that only runs through a live desktop. */
public class CounterViewModel {

    private int count;

    public int getCount() {
        return count;
    }

    @Command
    @NotifyChange("count")
    public void increment() {
        count++;
    }
}

package com.example.zkpreview.listeners;

import org.zkoss.bind.annotation.Command;

/** Overruns any controller budget while being constructed; restores the interrupt so it ends. */
public class SlowViewModel {

    private static final long SLEEP_MILLIS = 60_000L;

    public SlowViewModel() {
        try {
            Thread.sleep(SLEEP_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Command
    public void go() {
        System.out.println("go");
    }
}

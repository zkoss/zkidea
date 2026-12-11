package com.example.zkpreview.listeners;

import org.zkoss.bind.annotation.Command;

/** The ViewModel half of {@link ProbeComposer}. */
public class ProbeViewModel {

    static {
        System.setProperty(ProbeComposer.INITIALIZED_PROPERTY + ".ProbeViewModel", "true");
    }

    @Command
    public void probeCommand() {
        System.out.println("probe command");
    }
}

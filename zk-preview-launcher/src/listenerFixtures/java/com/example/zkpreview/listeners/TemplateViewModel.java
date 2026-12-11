package com.example.zkpreview.listeners;

import org.zkoss.bind.annotation.Command;

import java.util.List;

/** A model-bound grid whose template rows carry a command, for the placeholder-row question. */
public class TemplateViewModel {

    public List<String> getItems() {
        return List.of("one", "two");
    }

    @Command
    public void pick() {
        System.out.println("pick");
    }
}

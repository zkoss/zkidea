package com.example.zkpreview.listeners;

/** A {@code <?xel-method?>} target: records being called, so a check can prove it never calls it. */
public final class XelFunctions {

    public static final String CALLED_PROPERTY = "zkpreview.xelFunction.called";

    private XelFunctions() {
    }

    public static String shout(String text) {
        System.setProperty(CALLED_PROPERTY, "true");
        return text == null ? null : text.toUpperCase();
    }
}

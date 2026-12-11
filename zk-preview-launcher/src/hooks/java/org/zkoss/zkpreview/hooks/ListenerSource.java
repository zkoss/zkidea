package org.zkoss.zkpreview.hooks;

/** How a listener is declared: the {@code source} token of a listing row (README.md, S1-S8). */
enum ListenerSource {
    /** S1: an {@code onX} attribute or {@code <attribute name="onX">}, run as zscript. */
    ZSCRIPT("zscript"),
    /** S2: {@code @command(...)}. */
    COMMAND("command"),
    /** S2: {@code @global-command(...)}. */
    GLOBAL_COMMAND("global-command"),
    /** S3: {@code forward="onX=target.onY"}. */
    FORWARD("forward"),
    /** S4: a {@code SelectorComposer}'s {@code @Listen}. */
    LISTEN("listen"),
    /** S5: a {@code GenericForwardComposer}'s {@code onX$id} method. */
    FORWARD_COMPOSER("forwardComposer"),
    /** S6b: a {@code GenericComposer}'s plain {@code onX} method. */
    COMPOSER_METHOD("composerMethod"),
    /** S7: added in code ({@code addEventListener}); only a render that ran the code shows it. */
    CODE("code"),
    /** S8: {@code w:onX}, a client-side listener. */
    CLIENT("client");

    private final String token;

    ListenerSource(String token) {
        this.token = token;
    }

    String token() {
        return token;
    }
}

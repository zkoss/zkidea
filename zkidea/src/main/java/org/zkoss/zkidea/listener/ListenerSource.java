package org.zkoss.zkidea.listener;

/**
 * Where a ZUL component's event listener is declared (issue #97).
 * {@link #PROGRAMMATIC} and {@link #DYNAMIC} only ever appear on entries that cannot be
 * determined statically.
 */
public enum ListenerSource {
    /** {@code onClick="doSave()"}: a zscript or EL event attribute. */
    EVENT_ATTRIBUTE,
    /** {@code onClick="@command('save')"}. */
    COMMAND,
    /** {@code onClick="@global-command('refresh')"}. */
    GLOBAL_COMMAND,
    /** {@code <attribute name="onClick">} child element. */
    ATTRIBUTE_ELEMENT,
    /** The {@code forward} attribute. */
    FORWARD,
    /** A {@code @Listen} method of a {@code SelectorComposer}. */
    LISTEN,
    /** An {@code onClick$id} method of a {@code GenericForwardComposer}. */
    FORWARD_METHOD,
    /** A plain {@code onX} method of a {@code GenericComposer}, registered on the applied tag. */
    COMPOSER_METHOD,
    /** A composer method that calls {@code addEventListener} or {@code addForward}. */
    PROGRAMMATIC,
    /** An EL {@code apply}, or a composer class that cannot be found. */
    DYNAMIC,
    /** {@code w:onClick} in the client namespace: runs in the browser, nothing to navigate to. */
    CLIENT
}

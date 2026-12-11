package org.zkoss.zkidea.listener;

import org.jetbrains.annotations.Nullable;

/** Which ZK convention a composer class follows to register event listeners. */
enum ComposerKind {
    /** {@code @Listen} methods (design rule R5). */
    SELECTOR("org.zkoss.zk.ui.select.SelectorComposer"),
    /** {@code onX$id} methods (R6) and plain {@code onX} methods (R7). */
    FORWARD("org.zkoss.zk.ui.util.GenericForwardComposer"),
    /** Plain {@code onX} methods, registered on the applied component (R7). */
    GENERIC("org.zkoss.zk.ui.util.GenericComposer"),
    /** A composer that follows none of the conventions. */
    OTHER(null),
    /** A superclass does not resolve, so the convention is not known. */
    UNKNOWN(null);

    private final @Nullable String baseClass;

    ComposerKind(@Nullable String baseClass) {
        this.baseClass = baseClass;
    }

    /** The ZK class whose subclasses follow this convention; null for no ZK class. */
    @Nullable String baseClass() {
        return baseClass;
    }

    /** Whether ZK registers every public {@code onX} method on the applied component. */
    boolean bindsEventMethods() {
        return this == FORWARD || this == GENERIC;
    }
}

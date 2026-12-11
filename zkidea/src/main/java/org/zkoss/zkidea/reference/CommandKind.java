package org.zkoss.zkidea.reference;

import org.jetbrains.annotations.Nullable;

/**
 * The two kinds of command a ZUL binding can send. ZK looks each kind up under its own
 * annotation only ({@code BinderImpl}'s command and global-command method providers), so
 * a {@code @command} never reaches a {@code @GlobalCommand} method and vice versa.
 */
public enum CommandKind {
    COMMAND("command", "org.zkoss.bind.annotation.Command", false),
    /** Any ViewModel on the desktop may handle a global command, not only the page's own. */
    GLOBAL_COMMAND("global-command", "org.zkoss.bind.annotation.GlobalCommand", true);

    private final String bindingName;
    private final String annotationName;
    private final boolean canBeHandledElsewhere;

    CommandKind(String bindingName, String annotationName, boolean canBeHandledElsewhere) {
        this.bindingName = bindingName;
        this.annotationName = annotationName;
        this.canBeHandledElsewhere = canBeHandledElsewhere;
    }

    /**
     * Returns the kind a binding annotation sends, such as {@code "global-command"} for
     * {@code @global-command(...)}, or {@code null} for a binding that sends no command.
     */
    @Nullable
    static CommandKind ofBinding(String bindingName) {
        for (CommandKind kind : values()) {
            if (kind.bindingName.equals(bindingName)) return kind;
        }
        return null;
    }

    /** The qualified name of the annotation that marks a method handling this kind. */
    String annotationName() {
        return annotationName;
    }

    /** The annotation as a developer writes it, e.g. {@code @GlobalCommand}. */
    String annotationLabel() {
        return "@" + annotationName.substring(annotationName.lastIndexOf('.') + 1);
    }

    /** Whether a name the current ViewModel does not handle may still be valid. */
    boolean canBeHandledElsewhere() {
        return canBeHandledElsewhere;
    }
}

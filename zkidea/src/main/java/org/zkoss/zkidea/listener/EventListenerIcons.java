package org.zkoss.zkidea.listener;

import javax.swing.Icon;

import com.intellij.openapi.util.IconLoader;

/**
 * The gutter icons of event listeners. The plugin ships its own SVGs (with {@code _dark}
 * variants that {@link IconLoader} picks for dark themes) instead of an {@code AllIcons} constant,
 * which may move between IDE versions.
 */
final class EventListenerIcons {

    /** A component with at least one listener that is known statically. */
    static final Icon LISTENER = IconLoader.getIcon("/icons/eventListener.svg",
            EventListenerIcons.class);

    /** A component whose listeners all cannot be determined statically (plan decision D7). */
    static final Icon UNDETERMINED = IconLoader.getIcon("/icons/eventListenerUndetermined.svg",
            EventListenerIcons.class);

    private EventListenerIcons() {
    }
}

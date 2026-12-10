package org.zkoss.zkidea.listener;

import java.util.Objects;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.Nullable;

/**
 * One event listener of a ZUL component.
 *
 * @param event      the event name such as {@code onClick}, or null when it is not known
 * @param source     where the listener is declared
 * @param target     what to navigate to: the handler method, the event attribute, the
 *                   {@code <attribute>} tag or the forward's target tag; null for a client
 *                   listener and for a handler that does not resolve
 * @param determined false when the listener cannot be determined statically
 * @param detail     the middle column of the popup, e.g. {@code @command('save')}
 * @param forwardTo  the component and event a {@code forward} sends to; null when the
 *                   listener is not a forward or its target cannot be found
 */
public record ListenerEntry(@Nullable String event,
                            ListenerSource source,
                            @Nullable PsiElement target,
                            boolean determined,
                            String detail,
                            @Nullable ForwardTarget forwardTo) {

    static ListenerEntry determined(String event, ListenerSource source,
                                    @Nullable PsiElement target, String detail) {
        return new ListenerEntry(event, source, target, true, detail, null);
    }

    /**
     * Whether {@code other} is the same known handler for the same event, as when two
     * selectors of one {@code @Listen} value select the same component. Entries without a
     * target, or that cannot be determined, are never the same: each says something different.
     */
    boolean isSameListenerAs(ListenerEntry other) {
        return determined && other.determined && target != null && target == other.target
                && source == other.source && Objects.equals(event, other.event)
                && Objects.equals(forwardTo, other.forwardTo);
    }

    static ListenerEntry undetermined(@Nullable String event, ListenerSource source,
                                      @Nullable PsiElement target, String detail) {
        return new ListenerEntry(event, source, target, false, detail, null);
    }
}

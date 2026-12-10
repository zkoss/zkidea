package org.zkoss.zkidea.completion;

import java.util.List;

/**
 * A name that zscript code resolves without a declaration, with the short name of its type for the
 * completion popup (issue #4).
 */
record ImplicitObject(String name, String typeShortName) {

    /**
     * The names {@code org.zkoss.zk.ui.Components.getImplicit} resolves, plus {@code event}, which
     * ZK's {@code EventProcessor} sets while an event listener runs.
     */
    static final List<ImplicitObject> EVERYWHERE = List.of(
            new ImplicitObject("self", "Component"),
            new ImplicitObject("event", "Event"),
            new ImplicitObject("spaceOwner", "IdSpace"),
            new ImplicitObject("page", "Page"),
            new ImplicitObject("desktop", "Desktop"),
            new ImplicitObject("session", "Session"),
            new ImplicitObject("application", "WebApp"),
            new ImplicitObject("execution", "Execution"),
            new ImplicitObject("arg", "Map"),
            new ImplicitObject("param", "Map"),
            new ImplicitObject("componentScope", "Map"),
            new ImplicitObject("spaceScope", "Map"),
            new ImplicitObject("pageScope", "Map"),
            new ImplicitObject("desktopScope", "Map"),
            new ImplicitObject("sessionScope", "Map"),
            new ImplicitObject("applicationScope", "Map"),
            new ImplicitObject("executionScope", "Map"),
            new ImplicitObject("requestScope", "Map"),
            new ImplicitObject("log", "Logger"));

    /**
     * The names ZK sets only while it creates the components of a {@code forEach} element, so only
     * a {@code <zscript>} inside one can use them.
     */
    static final List<ImplicitObject> IN_FOR_EACH = List.of(
            new ImplicitObject("each", "Object"),
            new ImplicitObject("forEachStatus", "ForEachStatus"));
}

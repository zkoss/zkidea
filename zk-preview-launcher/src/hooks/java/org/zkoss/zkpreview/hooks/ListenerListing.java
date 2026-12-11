package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.Path;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The listing being collected: one entry per component in document order, each with its
 * listener rows, plus what could not be determined and what looks wrong. Only components that
 * end up with a listener are written out. README.md documents the JSON it becomes.
 */
final class ListenerListing {

    /** Why a listener's handler, or a whole source, could not be determined. */
    enum Reason {
        /** S7 under isolation: a composer class calls {@code addEventListener}; what it adds is unknown. */
        ADD_EVENT_LISTENER_CALL("addEventListenerCall"),
        /** No class file for a composer, ViewModel or one of their superclasses. */
        CLASS_NOT_FOUND("classNotFound"),
        /** A class file this launcher cannot parse (e.g. a class-file version newer than its ASM). */
        CLASS_UNREADABLE("classUnreadable"),
        /** {@code @init(expr)}: the ViewModel is an object only a run evaluates. */
        NON_LITERAL_VIEW_MODEL("nonLiteralViewModel"),
        /** {@code @command(expr)}: the command name is evaluated at run time. */
        NON_LITERAL_COMMAND("nonLiteralCommand"),
        /** A {@code @Listen} selector ZK's selector parser rejects. */
        SELECTOR_UNPARSABLE("selectorUnparsable"),
        /** A ZK field or method this source reads by reflection is missing in this ZK version (D20). */
        ZK_INTERNALS_UNREADABLE("zkInternalsUnreadable"),
        /** The collector itself failed; the listing is incomplete. */
        COLLECTOR_FAILED("collectorFailed");

        private final String token;

        Reason(String token) {
            this.token = token;
        }
    }

    /** Something ZK accepts that will not do what it says: the same two warnings as issue #97. */
    enum WarningKind {
        LISTEN_SELECTOR_MATCHES_NOTHING("listenSelectorMatchesNothing"),
        FORWARD_TARGET_NOT_FOUND("forwardTargetNotFound");

        private final String token;

        WarningKind(String token) {
            this.token = token;
        }
    }

    private final Map<Component, Map<String, Object>> entries = new LinkedHashMap<>();
    private final Map<Component, List<Map<String, Object>>> rows = new LinkedHashMap<>();
    private final List<Map<String, Object>> undetermined = new ArrayList<>();
    private final List<Map<String, Object>> warnings = new ArrayList<>();

    /** Registers {@code comp} at its place in document order, before any row is added to it. */
    void index(Component comp, String treePath, int line) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("tag", tagOf(comp));
        if (hasId(comp)) {
            entry.put("id", comp.getId());
            entry.put("idPath", Path.getPath(comp));
        }
        entry.put("treePath", treePath);
        if (line > 0) {
            entry.put("line", line);
        }
        entries.put(comp, entry);
        rows.put(comp, new ArrayList<>());
    }

    void add(Component comp, ListenerRow row) {
        rows.get(comp).add(row.toMap());
    }

    /** @param on the component it concerns, or {@code null} for the whole page */
    void undetermined(Component on, Reason reason, String detail) {
        Map<String, Object> entry = new LinkedHashMap<>();
        if (on != null) {
            entry.put("on", locator(on));
        }
        entry.put("reason", reason.token);
        entry.put("detail", detail);
        if (!undetermined.contains(entry)) {
            undetermined.add(entry);
        }
    }

    void warning(WarningKind kind, String detail, String subject) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("kind", kind.token);
        entry.put("detail", detail);
        entry.put("subject", subject);
        warnings.add(entry);
    }

    /** How the listing names a component: its id path, or its tree path when it has no id. */
    String locator(Component comp) {
        Map<String, Object> entry = entries.get(comp);
        if (entry != null) {
            return (String) entry.getOrDefault("idPath", entry.get("treePath"));
        }
        return hasId(comp) ? Path.getPath(comp) : tagOf(comp);
    }

    /** The ZUL tag name of a component; its class's simple name when it has no definition. */
    static String tagOf(Component comp) {
        return comp.getDefinition() == null ? comp.getClass().getSimpleName() : comp.getDefinition().getName();
    }

    /** @param page the request path of the rendered page, or {@code null} if unknown */
    String toJson(String page) {
        List<Map<String, Object>> listed = new ArrayList<>();
        for (Map.Entry<Component, Map<String, Object>> entry : entries.entrySet()) {
            List<Map<String, Object>> componentRows = rows.get(entry.getKey());
            if (!componentRows.isEmpty()) {
                Map<String, Object> component = new LinkedHashMap<>(entry.getValue());
                component.put("listeners", componentRows);
                listed.add(component);
            }
        }
        Map<String, Object> listing = new LinkedHashMap<>();
        listing.put("page", page);
        listing.put("components", listed);
        listing.put("undetermined", undetermined);
        listing.put("warnings", warnings);
        return JsonWriter.write(listing);
    }

    private static boolean hasId(Component comp) {
        return !comp.getId().isEmpty();
    }
}

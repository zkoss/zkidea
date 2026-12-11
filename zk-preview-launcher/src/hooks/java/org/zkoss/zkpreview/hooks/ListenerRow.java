package org.zkoss.zkpreview.hooks;

import java.util.LinkedHashMap;
import java.util.Map;

/** One listener of one component, in the field order the listing writes. */
final class ListenerRow {

    private final Map<String, Object> fields = new LinkedHashMap<>();

    ListenerRow(String event, ListenerSource source) {
        fields.put("event", event);
        fields.put("source", source.token());
    }

    ListenerRow detail(String detail) {
        fields.put("detail", detail);
        return this;
    }

    /** The resolved forward target, {@code <locator>.<event>}. */
    ListenerRow target(String target) {
        fields.put("target", target);
        return this;
    }

    ListenerRow handler(ControllerMethod handler) {
        fields.put("handler", handler.handler());
        if (handler.method().hasLine()) {
            fields.put("handlerLine", handler.method().firstLine());
        }
        return this;
    }

    /** The ZUL line a zscript handler's text sits on. */
    ListenerRow line(int line) {
        fields.put("line", line);
        return this;
    }

    Map<String, Object> toMap() {
        return fields;
    }
}

package org.zkoss.zkpreview.hooks;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Writes the listener listing as compact JSON. Not zcommon's {@code JSONValue}: that escapes every
 * {@code /} as {@code \/}, and the listing is mostly paths ({@code /orderWin/save}) read by agents
 * that pay per character.
 */
final class JsonWriter {

    private static final char LAST_CONTROL_CHAR = 0x1f;

    private JsonWriter() {
    }

    /**
     * @param value a {@code Map} with {@code String} keys, a {@code List}, a {@code String}, a
     *              {@code Number}, a {@code Boolean} or {@code null}
     */
    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        append(out, value);
        return out.toString();
    }

    private static void append(StringBuilder out, Object value) {
        if (value instanceof Map) {
            appendObject(out, (Map<?, ?>) value);
        } else if (value instanceof List) {
            appendArray(out, (List<?>) value);
        } else if (value instanceof String) {
            appendString(out, (String) value);
        } else if (value == null || value instanceof Number || value instanceof Boolean) {
            out.append(value);
        } else {
            throw new IllegalArgumentException("not a JSON value: " + value.getClass().getName());
        }
    }

    private static void appendObject(StringBuilder out, Map<?, ?> object) {
        out.append('{');
        Iterator<? extends Map.Entry<?, ?>> entries = object.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<?, ?> entry = entries.next();
            appendString(out, (String) entry.getKey());
            out.append(':');
            append(out, entry.getValue());
            if (entries.hasNext()) {
                out.append(',');
            }
        }
        out.append('}');
    }

    private static void appendArray(StringBuilder out, List<?> array) {
        out.append('[');
        for (int i = 0; i < array.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            append(out, array.get(i));
        }
        out.append(']');
    }

    private static void appendString(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> out.append(ch <= LAST_CONTROL_CHAR ? String.format("\\u%04x", (int) ch)
                        : String.valueOf(ch));
            }
        }
        out.append('"');
    }
}

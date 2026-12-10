package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The one-line summary of a component's listeners shown as the gutter tooltip, e.g.
 * {@code onClick ×2, onOK (forwarded), 1 not determinable statically}.
 */
final class ListenerSummary {

    private static final String SEPARATOR = ", ";
    private static final String COUNT_PREFIX = " ×";
    private static final String FORWARDED = " (forwarded)";
    private static final String CLIENT = " (client)";
    private static final String UNDETERMINED_SUFFIX = " not determinable statically";

    private ListenerSummary() {
    }

    /** Groups the known listeners by event and kind in order of appearance; counts the rest. */
    static String of(List<ListenerEntry> entries) {
        Map<Group, Integer> countByGroup = new LinkedHashMap<>();
        int undeterminedCount = 0;
        for (ListenerEntry entry : entries) {
            if (entry.determined()) {
                countByGroup.merge(new Group(entry.event(), qualifierOf(entry)), 1, Integer::sum);
            } else {
                undeterminedCount++;
            }
        }
        List<String> parts = new ArrayList<>();
        countByGroup.forEach((group, count) -> parts.add(group.label(count)));
        if (undeterminedCount > 0) {
            parts.add(undeterminedCount + UNDETERMINED_SUFFIX);
        }
        return String.join(SEPARATOR, parts);
    }

    /** Marks the listeners that run elsewhere: on the forward's target, or in the browser. */
    private static String qualifierOf(ListenerEntry entry) {
        return switch (entry.source()) {
            case FORWARD -> FORWARDED;
            case CLIENT -> CLIENT;
            default -> "";
        };
    }

    private record Group(String event, String qualifier) {

        String label(int count) {
            String times = count > 1 ? COUNT_PREFIX + count : "";
            return event + times + qualifier;
        }
    }
}

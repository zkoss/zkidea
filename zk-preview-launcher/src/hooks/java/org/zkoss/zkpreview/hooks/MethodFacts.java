package org.zkoss.zkpreview.hooks;

import java.util.List;
import java.util.Map;

/**
 * What a class file says about one method: enough to place its listeners without loading the class.
 *
 * @param annotations annotations by descriptor (e.g. {@code Lorg/zkoss/zk/ui/select/annotation/Listen;}),
 *                    each with the strings of its {@code value} element (empty when it has none)
 * @param firstLine   the first line of the method's code in its source file, or {@link #NO_LINE}
 */
record MethodFacts(String name, String descriptor, int access, Map<String, List<String>> annotations,
                   int firstLine, boolean callsAddEventListener) {

    static final int NO_LINE = 0;

    boolean hasLine() {
        return firstLine != NO_LINE;
    }

    /** The {@code value} strings of the annotation {@code descriptor}, or {@code null} when absent. */
    List<String> annotationValues(String descriptor) {
        return annotations.get(descriptor);
    }
}

package org.zkoss.zkidea.completion;

import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZkVersion;

import java.util.List;
import java.util.Optional;

/**
 * An attribute name {@code <custom-attributes>} accepts (issue #65): one of the element's own
 * attributes or a ZK library property that can be set at page or component scope.
 *
 * @param values       the values to offer; empty when any text is allowed
 * @param defaultValue the value ZK uses when the attribute is not set, as the documentation gives it
 * @param since        the first ZK version that reads the property
 * @param ee           whether only ZK EE acts on it
 * @param note         a restriction worth showing, such as "page scope only"
 */
record CustomAttribute(@NotNull String name, @NotNull ValueKind kind, @NotNull List<String> values,
                       @NotNull Optional<String> defaultValue, @NotNull Optional<String> since,
                       boolean ee, @NotNull Optional<String> note) {

    enum ValueKind { BOOLEAN, ENUM, INTEGER, STRING }

    /** Whether ZK {@code version} reads it; one without a known {@code since} always counts. */
    boolean isAvailableIn(@NotNull ZkVersion version) {
        return since.flatMap(ZkVersion::parse).map(version::isAtLeast).orElse(true);
    }
}

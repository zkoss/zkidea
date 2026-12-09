package org.zkoss.zkidea.marble;

import java.util.List;
import java.util.Optional;

/**
 * One entry of a Marble utility-class manifest ({@code web/zul/css/utility-classes.json}, ZK 11+).
 * The manifest has no prose description, so {@code css} and the optional fields are what tells a
 * user what the class does.
 *
 * @param name     the class name, e.g. {@code z-p-4}
 * @param category e.g. {@code spacing}
 * @param css      the declarations the class applies
 * @param media    the condition the rule applies under, when it has one
 * @param selector the full selector, when it is not just {@code .name}
 * @param inputs   the CSS variables a user sets to tune the class; empty when there are none
 */
record UtilityClass(String name, String category, String css,
                    Optional<String> media, Optional<String> selector, List<String> inputs) {
}

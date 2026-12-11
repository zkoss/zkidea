package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.select.SelectorComposer;
import org.zkoss.zk.ui.util.GenericComposer;
import org.zkoss.zk.ui.util.GenericForwardComposer;

/** Which ZK base class a composer extends, which decides how ZK wires its methods. */
enum ControllerKind {
    /** {@code @Listen} methods ({@code Selectors.wireEventListeners}). */
    SELECTOR,
    /** {@code onX$id} methods ({@code ConventionWires.addForwards}) plus the plain {@code onX} of {@link #GENERIC}. */
    FORWARD,
    /** Plain {@code onX} methods, on the apply component ({@code GenericEventListener.bindComponent}). */
    GENERIC,
    /** None of those: ZK wires no method by convention. */
    OTHER;

    /** @param frameworkAncestor the first superclass outside the project, loaded (a ZK or JDK class) */
    static ControllerKind of(Class<?> frameworkAncestor) {
        if (SelectorComposer.class.isAssignableFrom(frameworkAncestor)) {
            return SELECTOR;
        }
        if (GenericForwardComposer.class.isAssignableFrom(frameworkAncestor)) {
            return FORWARD;
        }
        if (GenericComposer.class.isAssignableFrom(frameworkAncestor)) {
            return GENERIC;
        }
        return OTHER;
    }
}

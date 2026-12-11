package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.util.Composer;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which project composer classes a component's {@code apply} named, in either isolation mode.
 * ZK keeps no {@code ComponentInfo} on a component, so the name has to be caught on the way:
 * isolated, {@link PreviewComposer} records the name it stands in for; with controllers on, ZK's
 * {@code ConventionWires.wireController} has stored the real composer as a component attribute
 * ({@code $composer}, {@code <id>$composer}, {@code <id>$<Class>}).
 */
final class AppliedComposers {

    private static final String ATTRIBUTE = "zkpreview.appliedClasses";

    private AppliedComposers() {
    }

    /** Called by the isolated stand-in composer for the class name {@code apply} named. */
    @SuppressWarnings("unchecked")
    static void record(Component comp, String className) {
        List<String> names = (List<String>) comp.getAttribute(ATTRIBUTE);
        if (names == null) {
            names = new ArrayList<>();
            comp.setAttribute(ATTRIBUTE, names);
        }
        names.add(className);
    }

    /** The project's (not ZK's) composer class names applied to {@code comp}, without repeats. */
    @SuppressWarnings("unchecked")
    static List<String> of(Component comp) {
        Set<String> names = new LinkedHashSet<>();
        List<String> recorded = (List<String>) comp.getAttribute(ATTRIBUTE);
        if (recorded != null) {
            names.addAll(recorded);
        }
        for (Object attribute : comp.getAttributes().values()) {
            if (attribute instanceof Composer) {
                names.add(attribute.getClass().getName());
            }
        }
        names.removeIf(ControllerClasses::isFrameworkClass);
        return List.copyOf(names);
    }
}

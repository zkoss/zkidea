package org.zkoss.zkpreview.hooks;

import org.zkoss.zk.ui.Component;
import org.zkoss.zk.ui.Desktop;
import org.zkoss.zk.ui.Page;
import org.zkoss.zk.ui.metainfo.Annotation;
import org.zkoss.zk.ui.sys.ComponentCtrl;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists the event listeners of a rendered page for {@code GET /<page>.zul?listeners=json}, from
 * the live component tree ZK leaves on the render's desktop. Composer and ViewModel classes are
 * read as class files and never loaded (D24), so isolation holds while listing.
 *
 * <p>Reached by reflection from the launcher's {@code AbstractRenderEngine.renderOnce}, right
 * after the render and on its thread, with {@link IsolationScope} still telling the mode. Only JDK
 * types cross the classloader boundary: a desktop in, a JSON string out.
 */
public final class ListenerCollector {

    /** ZK adds this annotation, carrying the start tag's last line, to components that have other annotations. */
    private static final String LOCATION_ANNOTATION = "ZKLOC";
    private static final int NO_LINE = 0;

    private final ListenerListing listing = new ListenerListing();

    private ListenerCollector() {
    }

    /**
     * Never throws: a failure becomes a {@code collectorFailed} entry in an otherwise partial listing,
     * so a listing defect can never pass for a controller failure in the launcher's fail-soft retry.
     *
     * @param desktop the render's {@code org.zkoss.zk.ui.Desktop}, or {@code null} if ZK left none
     * @return a JSON object: {@code page}, {@code components}, {@code undetermined}, {@code warnings}
     */
    public static String collect(Object desktop) {
        ListenerCollector collector = new ListenerCollector();
        if (desktop == null) {
            collector.listing.undetermined(null, ListenerListing.Reason.COLLECTOR_FAILED,
                    "ZK left no desktop on the request");
            return collector.listing.toJson(null);
        }
        Desktop rendered = (Desktop) desktop;
        try {
            collector.collect(rendered);
        } catch (RuntimeException | LinkageError e) {
            collector.listing.undetermined(null, ListenerListing.Reason.COLLECTOR_FAILED, e.toString());
        }
        return collector.listing.toJson(rendered.getRequestPath());
    }

    /** Three passes, so every component lists its declared listeners before any composer's. */
    private void collect(Desktop desktop) {
        List<Component> components = indexComponents(desktop);
        ControllerClasses classes = new ControllerClasses(ListenerCollector.class.getClassLoader());
        ZkInternals internals = new ZkInternals(listing);
        DeclaredListeners declared = new DeclaredListeners(listing, classes, internals);
        ComposerListeners composers = new ComposerListeners(listing, classes, internals, IsolationScope.isEnabled());
        CodeListeners code = new CodeListeners(listing, internals);

        components.forEach(declared::add);
        for (Component comp : components) {
            for (String composerClass : AppliedComposers.of(comp)) {
                composers.add(comp, composerClass);
            }
        }
        components.forEach(code::add);
    }

    /** Every component in document order, each registered with its tree path ({@code /window[0]/button[1]}). */
    private List<Component> indexComponents(Desktop desktop) {
        List<Component> components = new ArrayList<>();
        for (Page page : desktop.getPages()) {
            int index = 0;
            for (Component root : page.getRoots()) {
                index(root, "/" + ListenerListing.tagOf(root) + "[" + index++ + "]", components);
            }
        }
        return components;
    }

    private void index(Component comp, String treePath, List<Component> components) {
        listing.index(comp, treePath, locationLine(comp));
        components.add(comp);
        int index = 0;
        for (Component child : comp.getChildren()) {
            index(child, treePath + "/" + ListenerListing.tagOf(child) + "[" + index++ + "]", components);
        }
    }

    private static int locationLine(Component comp) {
        Annotation location = ((ComponentCtrl) comp).getAnnotation(null, LOCATION_ANNOTATION);
        return location == null || location.getLocation() == null ? NO_LINE : location.getLocation().getLineNumber();
    }
}

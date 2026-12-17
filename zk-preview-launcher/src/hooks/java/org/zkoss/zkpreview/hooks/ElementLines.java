package org.zkoss.zkpreview.hooks;

import org.zkoss.idom.Attribute;
import org.zkoss.util.resource.Location;
import org.zkoss.xml.Locators;
import org.zkoss.zk.ui.metainfo.Annotation;
import org.zkoss.zk.ui.metainfo.AnnotationMap;
import org.zkoss.zk.ui.metainfo.ComponentInfo;
import org.zkoss.zk.ui.metainfo.NamespaceParser;
import org.zkoss.zk.ui.metainfo.PageDefinition;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Where each parsed ZUL element was declared (FR-31, #155). ZK's {@code ComponentInfo} keeps no
 * source position, so this collects one while ZK parses the page.
 *
 * <p>Two sources, in this order:
 * <ol>
 *   <li>the {@code ZKLOC} annotation, which ZK's {@code Parser} adds to an element that has other
 *       annotations;</li>
 *   <li>the locator of the element's first plain attribute. ZK's {@code Parser} offers each plain
 *       attribute to the registered {@link NamespaceParser}s with the idom {@link Attribute}, whose
 *       locator is the element's start tag. This class is registered as one (bundled {@code zk.xml}
 *       {@code <listener>}), records the position, and declines the attribute, so ZK handles it as
 *       it would without this class.</li>
 * </ol>
 * An element with neither (no attributes at all) has no known position. Both sources give the
 * line of the start tag's closing {@code >}, which is where SAX reports a start tag.
 *
 * <p>Keyed by {@code ComponentInfo} identity and held weakly: a parsed page definition lives in
 * ZK's cache for as long as ZK keeps it, and is parsed (and recorded) again after it is evicted.
 */
public class ElementLines implements NamespaceParser {

    private static final String LOCATION_ANNOTATION = "ZKLOC";
    /** The namespace ZK reports for an attribute written without a prefix. */
    private static final String NO_NAMESPACE = "";

    private static final Map<ComponentInfo, Location> PLAIN_ATTRIBUTE_LOCATIONS =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public boolean isMatched(String nsURI) {
        return NO_NAMESPACE.equals(nsURI);
    }

    @Override
    public boolean parse(Attribute attr, ComponentInfo compInfo, PageDefinition pgdef) {
        Location location = Locators.toLocation(attr.getLocator());
        if (location != null) {
            PLAIN_ATTRIBUTE_LOCATIONS.putIfAbsent(compInfo, location);
        }
        return false;
    }

    @Override
    public int getPriority() {
        return 0;
    }

    /** Where {@code compInfo}'s element was declared; empty when ZK gave no position for it. */
    static Optional<Location> locationOf(ComponentInfo compInfo) {
        AnnotationMap annotations = compInfo.getAnnotationMap();
        Annotation zkloc = annotations == null ? null : annotations.getAnnotation(null, LOCATION_ANNOTATION);
        if (zkloc != null && zkloc.getLocation() != null) {
            return Optional.of(zkloc.getLocation());
        }
        return Optional.ofNullable(PLAIN_ATTRIBUTE_LOCATIONS.get(compInfo));
    }
}

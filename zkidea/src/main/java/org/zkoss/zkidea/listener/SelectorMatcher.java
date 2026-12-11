package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.Nullable;

/**
 * Matches the simple selectors of one {@code @Listen} clause against a page, rooted at the
 * tag that applies the composer, the way ZK's {@code ComponentIterator} does (design rule R5):
 * <ul>
 *   <li>fellow mode: when the clause has one distinct selector and it names an id, the id is
 *       looked up among the fellows of the root's own space ({@code getFellowIfAny}), which may
 *       lie outside the root's subtree, and then the type is checked;</li>
 *   <li>traversal mode: otherwise the root and all its descendants are visited, nested ID
 *       spaces included; types match the tag name ignoring case.</li>
 * </ul>
 * Template contents and native tags are never selected.
 */
final class SelectorMatcher {

    private static final String ID = "id";
    private static final String TEMPLATE = "template";

    private final IdSpaceIndex index;

    SelectorMatcher(IdSpaceIndex index) {
        this.index = index;
    }

    /** The component tags that {@code selectors}, rooted at {@code root}, select. */
    List<XmlTag> select(XmlTag root, List<ListenParser.SelectorSpec.Simple> selectors) {
        if (isFellowMode(selectors)) {
            return selectFellow(root, selectors.get(0));
        }
        List<XmlTag> selected = new ArrayList<>();
        collectSelected(root, selectors, selected);
        return selected;
    }

    /** Whether components created at run time could be selected even though none is now. */
    boolean mayMatchRunTimeContent(XmlTag root, List<ListenParser.SelectorSpec.Simple> selectors) {
        return isFellowMode(selectors)
                ? index.mayGainFellows(index.spaceOf(root))
                : index.hasDynamicContent(root);
    }

    /** {@code ComponentIterator.getCommonSeqLength}: every selector is the same id selector. */
    private static boolean isFellowMode(List<ListenParser.SelectorSpec.Simple> selectors) {
        return new HashSet<>(selectors).size() == 1 && selectors.get(0).id() != null;
    }

    private List<XmlTag> selectFellow(XmlTag root, ListenParser.SelectorSpec.Simple selector) {
        return index.spaceOf(root).fellow(selector.id())
                .filter(fellow -> isSelectable(fellow) && matchesType(fellow, selector.type()))
                .map(List::of)
                .orElse(List.of());
    }

    private void collectSelected(XmlTag tag, List<ListenParser.SelectorSpec.Simple> selectors,
                                 List<XmlTag> selected) {
        ProgressManager.checkCanceled();
        if (TEMPLATE.equals(tag.getLocalName())) {
            return;
        }
        if (isSelectable(tag) && selectors.stream().anyMatch(selector -> matches(tag, selector))) {
            selected.add(tag);
        }
        for (XmlTag child : tag.getSubTags()) {
            collectSelected(child, selectors, selected);
        }
    }

    private static boolean isSelectable(XmlTag tag) {
        return ComponentTags.isComponent(tag) && !ComponentTags.isNative(tag);
    }

    private static boolean matches(XmlTag tag, ListenParser.SelectorSpec.Simple selector) {
        String id = selector.id();
        return (id == null || id.equals(tag.getAttributeValue(ID)))
                && matchesType(tag, selector.type());
    }

    private static boolean matchesType(XmlTag tag, @Nullable String type) {
        return type == null
                || tag.getLocalName().toLowerCase(Locale.ENGLISH)
                        .equals(type.toLowerCase(Locale.ENGLISH));
    }
}

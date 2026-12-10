package org.zkoss.zkidea.dom;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

/**
 * Which component ids zscript code can use by name, following ZK's
 * {@code AbstractComponent.getAttributeOrFellow}: the lookup walks up the parents and searches the
 * fellows of every ID space it passes, ending at the page. Ids in the current ID space and in every
 * outer one are visible; ids inside a nested ID space are not, although the nested owner's own id
 * is, since it belongs to the outer space. Only ZUL tags ({@link ZulDomUtil#isZulTag}) own an ID
 * space or hold an id: a native element such as {@code <n:div id="x">} becomes an
 * {@code HtmlNativeComponent}, which implements {@code NonFellow}, so its id cannot be named, while
 * the ZUL tags inside it still belong to the enclosing ID space.
 */
public final class IdSpaceScope {

    /**
     * ZUL built-in tags whose component class implements {@code org.zkoss.zk.ui.IdSpace}. A macro
     * component declared with {@code <?component macroURI?>}, or a {@code use} class that
     * implements {@code IdSpace}, is not known here.
     */
    private static final Set<String> ID_SPACE_OWNER_TAGS =
            Set.of("window", "idspace", "include", "macro");

    /** An id zscript can name; {@code my-btn} or {@code ${...}} cannot be used as a variable. */
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    /** A component id and the tag that declares it. */
    public record ComponentId(String id, String tagName) {
    }

    private IdSpaceScope() {
    }

    /**
     * Returns the ids visible to code inside {@code codeTag} (the tag that holds the code, such as
     * the tag with the {@code onClick} attribute or a {@code <zscript>}), nearest ID space first.
     * An id declared in more than one visible space is listed once, from the nearest space, which
     * is the one ZK finds.
     */
    @NotNull
    public static List<ComponentId> visibleIds(@NotNull XmlTag codeTag) {
        Map<String, ComponentId> idsByName = new LinkedHashMap<>();
        XmlTag outermost = codeTag;
        for (XmlTag tag = codeTag; tag != null; tag = tag.getParentTag()) {
            if (isIdSpaceOwner(tag)) {
                addSpaceMembers(tag.getSubTags(), idsByName);
            }
            outermost = tag;
        }
        addSpaceMembers(new XmlTag[]{outermost}, idsByName);
        return List.copyOf(idsByName.values());
    }

    /** Adds the ids of {@code tags} and their descendants, stopping at nested ID space owners. */
    private static void addSpaceMembers(XmlTag[] tags, Map<String, ComponentId> idsByName) {
        for (XmlTag tag : tags) {
            String id = tag.getAttributeValue("id");
            if (id != null && IDENTIFIER.matcher(id).matches() && ZulDomUtil.isZulTag(tag)) {
                idsByName.putIfAbsent(id, new ComponentId(id, tag.getLocalName()));
            }
            if (!isIdSpaceOwner(tag)) {
                addSpaceMembers(tag.getSubTags(), idsByName);
            }
        }
    }

    private static boolean isIdSpaceOwner(XmlTag tag) {
        return ZulDomUtil.isZulTag(tag) && ID_SPACE_OWNER_TAGS.contains(tag.getLocalName());
    }
}

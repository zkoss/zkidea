package org.zkoss.zkidea.listener;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.Nullable;

/**
 * The ZK ID spaces of one ZUL page, built in one pass over its tags (design rules R1–R4).
 * <ul>
 *   <li>R1: {@code window}, {@code idspace}, {@code include}, a macro that is not inline, and a
 *       component extending one of them own a space; otherwise the page is the space.</li>
 *   <li>R2: an owner with an id is a fellow of its own space and of the enclosing space.</li>
 *   <li>R3: a tag looks fellows up in its own space when it is an owner, else in the space of
 *       its nearest owner ancestor.</li>
 *   <li>R4: an id written as EL or a binding is not a fellow, nor is a tag inside a
 *       {@code <template>}; templates, includes, macros, {@code <apply template...>} and
 *       {@code fulfill} hold content that only exists at run time, and a computed id may name
 *       any component.</li>
 * </ul>
 */
final class IdSpaceIndex {

    private static final String ID = "id";
    private static final String TEMPLATE = "template";
    private static final String INCLUDE = "include";
    private static final String APPLY = "apply";
    private static final String FULFILL = "fulfill";
    private static final Set<String> APPLY_TEMPLATE_ATTRIBUTES = Set.of("templateURI", TEMPLATE);

    private final ComponentDirectives directives;
    private final Space pageSpace = new Space(null, null);
    private final Map<XmlTag, Space> spaceByTag = new HashMap<>();
    private final Set<XmlTag> dynamicSubtrees = new HashSet<>();

    private IdSpaceIndex(ComponentDirectives directives) {
        this.directives = directives;
    }

    static IdSpaceIndex of(XmlFile file) {
        IdSpaceIndex index = new IdSpaceIndex(ComponentDirectives.of(file));
        XmlTag root = file.getRootTag();
        if (root != null) {
            index.visit(root, index.pageSpace, false);
        }
        return index;
    }

    /** R3: the space in which {@code tag} looks its fellows up. */
    Space spaceOf(XmlTag tag) {
        return spaceByTag.getOrDefault(tag, pageSpace);
    }

    /** Whether the subtree rooted at {@code tag} has content that only exists at run time. */
    boolean hasDynamicContent(XmlTag tag) {
        return dynamicSubtrees.contains(tag);
    }

    /** Whether components created at run time may add fellows to {@code space}. */
    boolean mayGainFellows(Space space) {
        return space.owner().map(this::hasDynamicContent).orElse(!dynamicSubtrees.isEmpty());
    }

    /** Whether {@code start} or any space enclosing it may gain fellows at run time. */
    boolean mayGainFellowsInChain(Space start) {
        for (Space space = start; space != null; space = space.parent) {
            if (mayGainFellows(space)) {
                return true;
            }
        }
        return false;
    }

    private void visit(XmlTag tag, Space enclosing, boolean insideTemplate) {
        ProgressManager.checkCanceled();
        boolean inTemplate = insideTemplate || TEMPLATE.equals(tag.getLocalName());
        Space space = isSpaceOwner(tag) ? new Space(tag, enclosing) : enclosing;
        spaceByTag.put(tag, space);
        if (!inTemplate) {
            registerFellow(tag, space, enclosing);
        }
        boolean dynamic = createsDynamicContent(tag);
        for (XmlTag child : tag.getSubTags()) {
            visit(child, space, inTemplate);
            dynamic |= hasDynamicContent(child);
        }
        if (dynamic) {
            dynamicSubtrees.add(tag);
        }
    }

    private void registerFellow(XmlTag tag, Space space, Space enclosing) {
        String id = tag.getAttributeValue(ID);
        if (!ComponentTags.isComponent(tag) || !isStaticId(id)) {
            return;
        }
        // R2; for a tag that owns no space, both are the same space.
        space.addFellow(id, tag);
        enclosing.addFellow(id, tag);
    }

    private boolean isSpaceOwner(XmlTag tag) {
        String name = tag.getLocalName();
        return ComponentTags.isComponent(tag) && !ComponentTags.isNative(tag)
                && (ComponentTags.isSpaceOwnerName(name) || directives.isSpaceOwner(name));
    }

    private boolean createsDynamicContent(XmlTag tag) {
        String name = tag.getLocalName();
        return TEMPLATE.equals(name) || INCLUDE.equals(name) || directives.isMacro(name)
                || (APPLY.equals(name) && appliesTemplate(tag))
                || tag.getAttribute(FULFILL) != null
                || hasComputedId(tag);
    }

    /** {@code id="${name}"} or {@code id="@load(vm.id)"}: the id is only known at run time. */
    private static boolean hasComputedId(XmlTag tag) {
        String id = tag.getAttributeValue(ID);
        return ComponentTags.isComponent(tag) && id != null && !id.isBlank() && !isStaticId(id);
    }

    private static boolean appliesTemplate(XmlTag applyTag) {
        return APPLY_TEMPLATE_ATTRIBUTES.stream()
                .anyMatch(attribute -> applyTag.getAttribute(attribute) != null);
    }

    private static boolean isStaticId(@Nullable String id) {
        return id != null && !id.isBlank() && !id.contains("${") && !id.startsWith("@");
    }

    /** One ID space: its owner (none for the page), the enclosing space and its fellows. */
    static final class Space {
        @Nullable private final XmlTag owner;
        @Nullable private final Space parent;
        private final Map<String, XmlTag> fellows = new HashMap<>();

        private Space(@Nullable XmlTag owner, @Nullable Space parent) {
            this.owner = owner;
            this.parent = parent;
        }

        /** The owner tag; empty for the page. */
        Optional<XmlTag> owner() {
            return Optional.ofNullable(owner);
        }

        /** The enclosing space; empty for the page. */
        Optional<Space> parent() {
            return Optional.ofNullable(parent);
        }

        Optional<XmlTag> fellow(String id) {
            return Optional.ofNullable(fellows.get(id));
        }

        /** Looks {@code id} up in this space, then in each enclosing space. */
        Optional<XmlTag> findInChain(String id) {
            for (Space space = this; space != null; space = space.parent) {
                XmlTag fellow = space.fellows.get(id);
                if (fellow != null) {
                    return Optional.of(fellow);
                }
            }
            return Optional.empty();
        }

        /** ZK rejects a duplicate id in one space; the first tag keeps it. */
        private void addFellow(String id, XmlTag tag) {
            fellows.putIfAbsent(id, tag);
        }
    }
}

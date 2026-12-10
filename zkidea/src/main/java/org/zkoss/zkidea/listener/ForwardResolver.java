package org.zkoss.zkidea.listener;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlProcessingInstruction;
import com.intellij.psi.xml.XmlTag;

/**
 * Finds the component a {@code forward} sends its event to (design rule R9).
 * <p>
 * ZK first evaluates the path as EL, which finds a fellow of the component's own space or of
 * any enclosing space, a zscript variable, an implicit object or a variable-resolver bean;
 * otherwise it looks the path up from the component's own space when the event happens. A
 * path with no component of that name is therefore reported as not found only when nothing on
 * the page could supply the name at run time.
 */
final class ForwardResolver {

    private static final String SELF = "self";
    private static final String CURRENT_PATH = ".";
    private static final String SPACE_OWNER = "spaceOwner";
    private static final String PARENT = "..";
    private static final String PATH_SEPARATOR = "/";
    private static final String ZSCRIPT = "zscript";
    private static final String VARIABLE_RESOLVER = "<?variable-resolver";
    private static final Set<String> NAME_DECLARATIONS = Set.of("variables", "custom-attributes");

    /** ZK's {@code Components.getImplicitObjectNames()}. */
    private static final Set<String> IMPLICIT_NAMES = Set.of(
            "application", "applicationScope", "arg", "componentScope", "desktop", "desktopScope",
            "execution", "event", "self", "session", "sessionScope", "spaceOwner", "spaceScope",
            "page", "pageScope", "requestScope", "param");

    private final IdSpaceIndex index;
    private final boolean pageDefinesVariables;

    private ForwardResolver(IdSpaceIndex index, boolean pageDefinesVariables) {
        this.index = index;
        this.pageDefinesVariables = pageDefinesVariables;
    }

    static ForwardResolver of(XmlFile file, IdSpaceIndex index) {
        return new ForwardResolver(index, hasZscript(file) || hasVariableResolver(file));
    }

    /** Where {@code spec}, declared on {@code source}, sends its event. */
    Resolution resolve(XmlTag source, ForwardParser.ForwardSpec spec) {
        ForwardParser.TargetPath path = spec.path();
        if (path == null) {
            return new Resolution.Found(defaultTarget(source));
        }
        String pathText = path.text();
        if (CURRENT_PATH.equals(pathText) || SELF.equals(pathText)) {
            return new Resolution.Found(source);
        }
        if (SPACE_OWNER.equals(pathText)) {
            return index.spaceOf(source).owner()
                    .<Resolution>map(Resolution.Found::new)
                    .orElse(Resolution.UNDETERMINED);
        }
        if (isResolvedAtRunTime(path)) {
            return Resolution.UNDETERMINED;
        }
        return resolveFellowPath(source, path);
    }

    /** The space owner, or the topmost component when the page is the space. */
    private XmlTag defaultTarget(XmlTag source) {
        return index.spaceOf(source).owner().orElseGet(() -> topmostComponent(source));
    }

    private static XmlTag topmostComponent(XmlTag tag) {
        XmlTag topmost = tag;
        for (XmlTag ancestor = tag.getParentTag(); ancestor != null;
             ancestor = ancestor.getParentTag()) {
            if (ComponentTags.isComponent(ancestor)) {
                topmost = ancestor;
            }
        }
        return topmost;
    }

    /** EL, an absolute path, a parent step or an implicit object: only known at run time. */
    private static boolean isResolvedAtRunTime(ForwardParser.TargetPath path) {
        List<String> names = Arrays.asList(path.text().split(PATH_SEPARATOR, -1));
        String firstName = names.get(0);
        return path.isEl() || firstName.isEmpty() || names.contains(PARENT)
                || IMPLICIT_NAMES.contains(firstName);
    }

    /**
     * {@code a/b}: fellow {@code a}, then fellow {@code b} of the space {@code a} owns. A name
     * after a component that owns no space is not found, as in ZK's {@code Path}.
     */
    private Resolution resolveFellowPath(XmlTag source, ForwardParser.TargetPath path) {
        String[] names = path.text().split(PATH_SEPARATOR, -1);
        int nameStart = path.range().getStartOffset();
        Optional<XmlTag> first = index.spaceOf(source).findInChain(names[0]);
        if (first.isEmpty()) {
            return canBeDefinedAtRunTime(source, names[0])
                    ? Resolution.UNDETERMINED
                    : new Resolution.NotFound(TextRange.from(nameStart, names[0].length()));
        }
        XmlTag component = first.get();
        for (int i = 1; i < names.length; i++) {
            nameStart += names[i - 1].length() + PATH_SEPARATOR.length();
            String name = names[i];
            Optional<IdSpaceIndex.Space> space = ownedSpaceOf(component);
            Optional<XmlTag> fellow = space.flatMap(owned -> owned.fellow(name));
            if (fellow.isEmpty()) {
                return space.filter(index::mayGainFellows).isPresent()
                        ? Resolution.UNDETERMINED
                        : new Resolution.NotFound(TextRange.from(nameStart, name.length()));
            }
            component = fellow.get();
        }
        return new Resolution.Found(component);
    }

    private Optional<IdSpaceIndex.Space> ownedSpaceOf(XmlTag component) {
        IdSpaceIndex.Space space = index.spaceOf(component);
        return space.owner().filter(owner -> owner == component).map(owner -> space);
    }

    /**
     * A zscript, a variable resolver or an enclosing {@code <variables>} may define the name,
     * and a template, include or macro may add a fellow of that name to a searched space.
     */
    private boolean canBeDefinedAtRunTime(XmlTag source, String name) {
        return pageDefinesVariables || isDeclaredAround(source, name)
                || anySearchedSpaceMayGainFellows(index.spaceOf(source));
    }

    private boolean anySearchedSpaceMayGainFellows(IdSpaceIndex.Space start) {
        for (Optional<IdSpaceIndex.Space> space = Optional.of(start); space.isPresent();
             space = space.get().parent()) {
            if (index.mayGainFellows(space.get())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDeclaredAround(XmlTag source, String name) {
        for (XmlTag tag = source; tag != null; tag = tag.getParentTag()) {
            for (XmlTag child : tag.getSubTags()) {
                if (NAME_DECLARATIONS.contains(child.getLocalName())
                        && child.getAttribute(name) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasZscript(XmlFile file) {
        return PsiTreeUtil.findChildrenOfType(file, XmlTag.class).stream()
                .anyMatch(tag -> ZSCRIPT.equals(tag.getLocalName()));
    }

    private static boolean hasVariableResolver(XmlFile file) {
        return PsiTreeUtil.findChildrenOfType(file, XmlProcessingInstruction.class).stream()
                .anyMatch(instruction -> instruction.getText().startsWith(VARIABLE_RESOLVER));
    }

    /** Where a forward goes: a component, nowhere this page can have, or unknown until run time. */
    sealed interface Resolution {
        Resolution UNDETERMINED = new Undetermined();

        /** The forward's target component. */
        record Found(XmlTag target) implements Resolution {
        }

        /** No component of the name at {@code nameRange} (relative to the value) can exist. */
        record NotFound(TextRange nameRange) implements Resolution {
        }

        /** Only known at run time. */
        record Undetermined() implements Resolution {
        }
    }
}

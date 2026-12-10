package org.zkoss.zkidea.listener;

import java.util.Optional;
import java.util.function.BiConsumer;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlTag;

/**
 * The listeners that the composers named by a component's {@code apply} register, placed on
 * the components they listen on.
 * <p>
 * An entry that cannot be determined statically goes on the {@code apply} tag only; the tags
 * below it get nothing (plan decision D7).
 */
final class ComposerListeners {

    static final String APPLY_ATTRIBUTE = "apply";

    private static final String EL_START = "${";
    private static final String COMPOSER_DETAIL = "composer";
    private static final String APPLY_DETAIL = "apply ";
    private static final String CLASS_NOT_FOUND = " (class not found)";
    private static final String SUPERCLASS_NOT_FOUND = " (superclass not found)";
    private static final String CALL_SEPARATOR = ", ";

    private final IdSpaceIndex index;
    private final BiConsumer<XmlTag, ListenerEntry> output;

    ComposerListeners(IdSpaceIndex index, BiConsumer<XmlTag, ListenerEntry> output) {
        this.index = index;
        this.output = output;
    }

    /** Collects the listeners of each composer that {@code applyTag}'s {@code apply} names. */
    void collect(XmlTag applyTag) {
        XmlAttribute apply = applyTag.getAttribute(APPLY_ATTRIBUTE);
        String classNames = apply == null ? null : apply.getValue();
        if (classNames == null) {
            return;
        }
        for (TextRange item : ValueText.splitItems(classNames)) {
            String className = item.substring(classNames);
            if (!className.isEmpty()) {
                collectComposer(applyTag, apply, className);
            }
        }
    }

    private void collectComposer(XmlTag applyTag, XmlAttribute apply, String className) {
        if (className.contains(EL_START)) {
            output.accept(applyTag, dynamicEntry(apply, APPLY_DETAIL + className));
            return;
        }
        if (className.startsWith(ComposerAnalyzer.ZK_PACKAGE)) {
            return; // ZK's own composers, such as BindComposer, register no handler of the page
        }
        PsiClass composer = JavaPsiFacade.getInstance(applyTag.getProject())
                .findClass(className, GlobalSearchScope.allScope(applyTag.getProject()));
        if (composer == null) {
            output.accept(applyTag,
                    dynamicEntry(apply, APPLY_DETAIL + className + CLASS_NOT_FOUND));
            return;
        }
        collectFacts(applyTag, composer, ComposerAnalyzer.factsOf(composer));
    }

    private void collectFacts(XmlTag applyTag, PsiClass composer, ComposerFacts facts) {
        if (facts.kind() == ComposerKind.UNKNOWN) {
            output.accept(applyTag, dynamicEntry(composer,
                    APPLY_DETAIL + composer.getQualifiedName() + SUPERCLASS_NOT_FOUND));
            return;
        }
        facts.eventMethods().forEach(method -> output.accept(applyTag, ListenerEntry.determined(
                method.getName(), ListenerSource.COMPOSER_METHOD, method, COMPOSER_DETAIL)));
        facts.forwardMethods().forEach(method -> collectForwardMethod(applyTag, method));
        facts.programmaticMethods().forEach(method -> output.accept(applyTag,
                ListenerEntry.undetermined(null, ListenerSource.PROGRAMMATIC, method.method(),
                        String.join(CALL_SEPARATOR, method.calls()))));
    }

    /**
     * R6: each id is looked up from the previous component in its own space and then the
     * enclosing ones ({@code getAttributeOrFellow(id, true)}). ZK skips the method silently when
     * an id is not found, so it is listed only when run-time content may supply the id.
     */
    private void collectForwardMethod(XmlTag applyTag, ComposerFacts.ForwardMethod method) {
        XmlTag component = applyTag;
        for (String id : method.sourceIds()) {
            IdSpaceIndex.Space space = index.spaceOf(component);
            Optional<XmlTag> source = space.findInChain(id);
            if (source.isEmpty()) {
                if (index.mayGainFellowsInChain(space)) {
                    output.accept(applyTag, ListenerEntry.undetermined(method.event(),
                            ListenerSource.FORWARD_METHOD, method.method(), COMPOSER_DETAIL));
                }
                return;
            }
            component = source.get();
        }
        output.accept(component, ListenerEntry.determined(
                method.event(), ListenerSource.FORWARD_METHOD, method.method(), COMPOSER_DETAIL));
    }

    private static ListenerEntry dynamicEntry(PsiElement target, String detail) {
        return ListenerEntry.undetermined(null, ListenerSource.DYNAMIC, target, detail);
    }
}

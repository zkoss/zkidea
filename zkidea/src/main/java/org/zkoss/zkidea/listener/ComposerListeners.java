package org.zkoss.zkidea.listener;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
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

    /** Registers no handler of the page: MVVM commands are listed from the bindings instead. */
    private static final String BIND_COMPOSER = "org.zkoss.bind.BindComposer";
    private static final String EL_START = "${";
    private static final String COMPOSER_DETAIL = "composer";
    private static final String LISTEN_DETAIL = "@Listen";
    private static final String APPLY_DETAIL = "apply ";
    private static final String CLASS_NOT_FOUND = " (class not found)";
    private static final String SUPERCLASS_NOT_FOUND = " (superclass not found)";
    private static final String CALL_SEPARATOR = ", ";

    private final IdSpaceIndex index;
    private final SelectorMatcher matcher;
    private final BiConsumer<XmlTag, ListenerEntry> output;
    private final Consumer<UnmatchedSelector> unmatchedOutput;

    ComposerListeners(IdSpaceIndex index, BiConsumer<XmlTag, ListenerEntry> output,
                      Consumer<UnmatchedSelector> unmatchedOutput) {
        this.index = index;
        this.matcher = new SelectorMatcher(index);
        this.output = output;
        this.unmatchedOutput = unmatchedOutput;
    }

    /** Collects the listeners of each composer that {@code applyTag}'s {@code apply} names. */
    void collect(XmlTag applyTag) {
        XmlAttribute apply = applyTag.getAttribute(APPLY_ATTRIBUTE);
        XmlAttributeValue applyValue = apply == null ? null : apply.getValueElement();
        if (applyValue == null) {
            return;
        }
        String classNames = applyValue.getValue();
        int valueStart = ElementManipulators.getValueTextRange(applyValue).getStartOffset();
        for (TextRange item : ValueText.splitItems(classNames)) {
            if (!item.isEmpty()) {
                collectComposer(new AppliedComposer(applyTag, apply, applyValue,
                        item.shiftRight(valueStart)));
            }
        }
    }

    private void collectComposer(AppliedComposer applied) {
        String className = applied.className();
        if (className.contains(EL_START)) {
            output.accept(applied.tag(), dynamicEntry(applied.apply(), APPLY_DETAIL + className));
            return;
        }
        if (BIND_COMPOSER.equals(className)) {
            return;
        }
        PsiClass composer = JavaPsiFacade.getInstance(applied.tag().getProject())
                .findClass(className, GlobalSearchScope.allScope(applied.tag().getProject()));
        if (composer == null) {
            output.accept(applied.tag(),
                    dynamicEntry(applied.apply(), APPLY_DETAIL + className + CLASS_NOT_FOUND));
            return;
        }
        collectFacts(applied, composer, ComposerAnalyzer.factsOf(composer));
    }

    private void collectFacts(AppliedComposer applied, PsiClass composer, ComposerFacts facts) {
        XmlTag applyTag = applied.tag();
        if (facts.kind() == ComposerKind.UNKNOWN) {
            output.accept(applyTag, dynamicEntry(composer,
                    APPLY_DETAIL + composer.getQualifiedName() + SUPERCLASS_NOT_FOUND));
            return;
        }
        AnalysedComposer analysed = new AnalysedComposer(applied, facts);
        facts.listenMethods().forEach(method -> collectListenMethod(analysed, method));
        facts.eventMethods().forEach(method -> output.accept(applyTag, ListenerEntry.determined(
                method.getName(), ListenerSource.COMPOSER_METHOD, method, COMPOSER_DETAIL)));
        facts.forwardMethods().forEach(method -> collectForwardMethod(applyTag, method));
        facts.programmaticMethods().forEach(method -> output.accept(applyTag,
                ListenerEntry.undetermined(null, ListenerSource.PROGRAMMATIC, method.method(),
                        String.join(CALL_SEPARATOR, method.calls()))));
    }

    /** S5: a value that is no constant may select anything, so it is undetermined. */
    private void collectListenMethod(AnalysedComposer composer, ComposerFacts.ListenMethod listen) {
        Optional<List<ListenParser.ListenClause>> clauses = listen.clauses();
        if (clauses.isEmpty()) {
            output.accept(composer.applied().tag(), ListenerEntry.undetermined(
                    null, ListenerSource.LISTEN, listen.method(), LISTEN_DETAIL));
            return;
        }
        clauses.get().forEach(clause -> collectListenClause(composer, listen.method(), clause));
    }

    /**
     * R5: a complex selector, or a miss that run-time content may explain (R5(e)), is
     * undetermined; any other miss is an unmatched selector.
     */
    private void collectListenClause(AnalysedComposer composer, PsiMethod method,
                                     ListenParser.ListenClause clause) {
        AppliedComposer applied = composer.applied();
        XmlTag applyTag = applied.tag();
        String detail = LISTEN_DETAIL + " " + clause.selectorText();
        Optional<List<ListenParser.SelectorSpec.Simple>> simpleSelectors = simpleSelectors(clause);
        if (simpleSelectors.isEmpty()) {
            output.accept(applyTag, ListenerEntry.undetermined(
                    clause.event(), ListenerSource.LISTEN, method, detail));
            return;
        }
        List<XmlTag> selected = matcher.select(applyTag, simpleSelectors.get());
        selected.forEach(tag -> output.accept(tag, ListenerEntry.determined(
                clause.event(), ListenerSource.LISTEN, method, detail)));
        if (!selected.isEmpty()) {
            return;
        }
        if (composer.registersListenersInCode()
                || matcher.mayMatchRunTimeContent(applyTag, simpleSelectors.get())) {
            output.accept(applyTag, ListenerEntry.undetermined(
                    clause.event(), ListenerSource.LISTEN, method, detail));
        } else {
            unmatchedOutput.accept(new UnmatchedSelector(
                    applied.applyValue(), applied.classRange(), method, clause.selectorText()));
        }
    }

    /** The clause's selectors when every one of them is simple; empty otherwise. */
    private static Optional<List<ListenParser.SelectorSpec.Simple>> simpleSelectors(
            ListenParser.ListenClause clause) {
        List<ListenParser.SelectorSpec.Simple> simple = clause.selectors().stream()
                .filter(ListenParser.SelectorSpec.Simple.class::isInstance)
                .map(ListenParser.SelectorSpec.Simple.class::cast)
                .toList();
        return simple.size() == clause.selectors().size() ? Optional.of(simple) : Optional.empty();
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

    /** An applied composer whose class was found, with what it declares. */
    private record AnalysedComposer(AppliedComposer applied, ComposerFacts facts) {

        /**
         * A composer that registers listeners in code may also create the components a
         * selector names, so a miss is no proof of a typo.
         */
        boolean registersListenersInCode() {
            return !facts.programmaticMethods().isEmpty();
        }
    }

    private static ListenerEntry dynamicEntry(PsiElement target, String detail) {
        return ListenerEntry.undetermined(null, ListenerSource.DYNAMIC, target, detail);
    }

    /**
     * One class name of an {@code apply} value.
     *
     * @param classRange the class name, relative to {@code applyValue}
     */
    private record AppliedComposer(XmlTag tag, XmlAttribute apply, XmlAttributeValue applyValue,
                                   TextRange classRange) {

        String className() {
            return classRange.substring(applyValue.getText());
        }
    }
}

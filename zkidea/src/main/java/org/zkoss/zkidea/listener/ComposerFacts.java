package org.zkoss.zkidea.listener;

import java.util.List;
import java.util.Optional;

import com.intellij.psi.PsiMethod;

/**
 * What one composer class declares about event listeners, independent of the pages that apply
 * it, so that every page applying the composer can share it.
 *
 * @param kind                the convention the composer follows
 * @param listenMethods       S5: public non-static {@code @Listen} methods
 * @param eventMethods        R7: public {@code onX} methods, registered on the applied component
 * @param forwardMethods      S6: public {@code onX$id} methods
 * @param programmaticMethods S7: methods that register listeners in code
 */
record ComposerFacts(ComposerKind kind,
                     List<ListenMethod> listenMethods,
                     List<PsiMethod> eventMethods,
                     List<ForwardMethod> forwardMethods,
                     List<ProgrammaticMethod> programmaticMethods) {

    static ComposerFacts unknown() {
        return new ComposerFacts(ComposerKind.UNKNOWN, List.of(), List.of(), List.of(), List.of());
    }

    /**
     * A {@code @Listen} method.
     *
     * @param clauses the parsed value; empty when the value is no constant or ZK would reject it
     */
    record ListenMethod(PsiMethod method, Optional<List<ListenParser.ListenClause>> clauses) {
    }

    /**
     * An {@code onX$id} method: ZK forwards {@code event} of the component that
     * {@code sourceIds} names to the method.
     *
     * @param sourceIds the ids in lookup order, right to left: {@code onClick$btn$win1} looks
     *                  {@code win1} up from the applied component, then {@code btn} from
     *                  {@code win1}
     */
    record ForwardMethod(PsiMethod method, String event, List<String> sourceIds) {
    }

    /** A method that calls {@code calls}, such as {@code addEventListener}. */
    record ProgrammaticMethod(PsiMethod method, List<String> calls) {
    }
}

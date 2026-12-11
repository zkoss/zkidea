package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.MethodSignatureBackedByPsiMethod;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;

/**
 * Reads the event listener conventions of a composer class into {@link ComposerFacts}, cached
 * per class until any PSI changes.
 * <p>
 * Like ZK, which reflects over {@code Class.getMethods()}, only public methods count, and an
 * overriding method replaces the one it overrides. Methods of ZK's composer base classes, such
 * as {@code GenericEventListener.onEvent}, are not user handlers even though their names pass
 * ZK's event name check.
 */
final class ComposerAnalyzer {

    /**
     * ZK's composer base classes. Only these are excluded by name: application composers may
     * live under {@code org.zkoss} too (ZK's own test and demo apps do).
     */
    private static final Set<String> ZK_COMPOSER_BASES = Set.of(
            "org.zkoss.zk.ui.event.GenericEventListener",
            "org.zkoss.zk.ui.util.GenericComposer",
            "org.zkoss.zk.ui.util.GenericAutowireComposer",
            "org.zkoss.zk.ui.util.GenericForwardComposer",
            "org.zkoss.zk.ui.select.SelectorComposer");

    /** {@code ConventionWires.addForwards}: the separator, and its least index in a name. */
    private static final char FORWARD_SEPARATOR = '$';
    private static final int MIN_SEPARATOR_INDEX = 3;

    private static final Set<String> REGISTERING_CALLS = Set.of("addEventListener", "addForward");

    private static final String LISTEN_ANNOTATION = "org.zkoss.zk.ui.select.annotation.Listen";
    private static final String LISTEN_VALUE = "value";

    private ComposerAnalyzer() {
    }

    static ComposerFacts factsOf(PsiClass composer) {
        return CachedValuesManager.getCachedValue(composer, () -> CachedValueProvider.Result.create(
                analyze(composer), PsiModificationTracker.getInstance(composer.getProject())));
    }

    private static ComposerFacts analyze(PsiClass composer) {
        ComposerKind kind = kindOf(composer);
        if (kind == ComposerKind.UNKNOWN) {
            return ComposerFacts.unknown();
        }
        List<PsiMethod> handlers = publicUserMethods(composer);
        List<ComposerFacts.ListenMethod> listenMethods = kind == ComposerKind.SELECTOR
                ? handlers.stream().flatMap(method -> listenMethod(method).stream()).toList()
                : List.of();
        List<PsiMethod> eventMethods = kind.bindsEventMethods()
                ? handlers.stream().filter(ComposerAnalyzer::isPlainEventMethod).toList()
                : List.of();
        List<ComposerFacts.ForwardMethod> forwardMethods = kind == ComposerKind.FORWARD
                ? handlers.stream().flatMap(method -> forwardMethod(method).stream()).toList()
                : List.of();
        return new ComposerFacts(kind, listenMethods, eventMethods, forwardMethods,
                programmaticMethods(composer));
    }

    /** Risk 4: with a superclass that does not resolve, a ZK base class may be hidden. */
    private static ComposerKind kindOf(PsiClass composer) {
        for (ComposerKind kind : ComposerKind.values()) {
            String baseClass = kind.baseClass();
            if (baseClass != null && InheritanceUtil.isInheritor(composer, baseClass)) {
                return kind;
            }
        }
        return hasUnresolvedSuperclass(composer) ? ComposerKind.UNKNOWN : ComposerKind.OTHER;
    }

    private static boolean hasUnresolvedSuperclass(PsiClass composer) {
        Stream<PsiClass> hierarchy = Stream.concat(
                Stream.of(composer), InheritanceUtil.getSuperClasses(composer).stream());
        return hierarchy
                .filter(type -> !type.isInterface())
                .flatMap(type -> Arrays.stream(type.getExtendsListTypes()))
                .anyMatch(superType -> superType.resolve() == null);
    }

    /** The public methods {@code getMethods()} would return, minus those ZK declares. */
    private static List<PsiMethod> publicUserMethods(PsiClass composer) {
        Set<PsiMethod> visible = composer.getVisibleSignatures().stream()
                .map(MethodSignatureBackedByPsiMethod::getMethod)
                .collect(Collectors.toSet());
        return Arrays.stream(composer.getAllMethods())
                .filter(visible::contains)
                .filter(method -> method.hasModifierProperty(PsiModifier.PUBLIC))
                .filter(method -> !isDeclaredByZkComposerBase(method))
                .toList();
    }

    /**
     * R5(d): ZK reads the annotation of the visible method itself, so an override without
     * {@code @Listen} is not wired, and it rejects a static method.
     */
    private static Optional<ComposerFacts.ListenMethod> listenMethod(PsiMethod method) {
        PsiAnnotation listen = method.getModifierList().findAnnotation(LISTEN_ANNOTATION);
        if (listen == null || method.hasModifierProperty(PsiModifier.STATIC)) {
            return Optional.empty();
        }
        String listenValue = AnnotationUtil.getStringAttributeValue(listen, LISTEN_VALUE);
        Optional<List<ListenParser.ListenClause>> clauses =
                listenValue == null ? Optional.empty() : ListenParser.parse(listenValue);
        return Optional.of(new ComposerFacts.ListenMethod(method, clauses));
    }

    private static boolean isPlainEventMethod(PsiMethod method) {
        String name = method.getName();
        return ComponentTags.isEventName(name) && name.indexOf(FORWARD_SEPARATOR) < 0;
    }

    /** Splits {@code onClick$btn$win1} as {@code ConventionWires.addForwards} does. */
    private static Optional<ComposerFacts.ForwardMethod> forwardMethod(PsiMethod method) {
        String event = method.getName();
        if (!ComponentTags.isEventName(event)) {
            return Optional.empty();
        }
        List<String> sourceIds = new ArrayList<>();
        for (int separator = event.lastIndexOf(FORWARD_SEPARATOR);
             separator >= MIN_SEPARATOR_INDEX;
             separator = event.lastIndexOf(FORWARD_SEPARATOR)) {
            String id = event.substring(separator + 1);
            if (id.isEmpty()) {
                return Optional.empty(); // ZK rejects the method with an exception
            }
            sourceIds.add(id);
            event = event.substring(0, separator);
        }
        return sourceIds.isEmpty()
                ? Optional.empty()
                : Optional.of(new ComposerFacts.ForwardMethod(method, event, sourceIds));
    }

    /** S7: only source methods have a body to scan. */
    private static List<ComposerFacts.ProgrammaticMethod> programmaticMethods(PsiClass composer) {
        List<ComposerFacts.ProgrammaticMethod> found = new ArrayList<>();
        for (PsiMethod method : composer.getAllMethods()) {
            ProgressManager.checkCanceled();
            PsiCodeBlock body = method.getBody();
            if (body == null || isDeclaredByZkComposerBase(method)) {
                continue;
            }
            List<String> calls = PsiTreeUtil.findChildrenOfType(body, PsiMethodCallExpression.class)
                    .stream()
                    .map(call -> call.getMethodExpression().getReferenceName())
                    .filter(REGISTERING_CALLS::contains)
                    .distinct()
                    .toList();
            if (!calls.isEmpty()) {
                found.add(new ComposerFacts.ProgrammaticMethod(method, calls));
            }
        }
        return found;
    }

    private static boolean isDeclaredByZkComposerBase(PsiMethod method) {
        PsiClass owner = method.getContainingClass();
        return owner != null && ZK_COMPOSER_BASES.contains(owner.getQualifiedName());
    }
}

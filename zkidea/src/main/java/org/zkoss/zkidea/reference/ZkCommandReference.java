package org.zkoss.zkidea.reference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reference from a ZK command name string literal (e.g., {@code 'saveItem'} in
 * {@code @command('saveItem')}) to the ViewModel method that handles it: a {@code @Command}
 * method for a {@link CommandKind#COMMAND}, a {@code @GlobalCommand} method for a
 * {@link CommandKind#GLOBAL_COMMAND}.
 * <p>
 * Also provides completion variants listing the names of that kind. A global command name
 * this ViewModel does not handle is not an error, since another ViewModel may handle it.
 */
public class ZkCommandReference extends PsiReferenceBase<XmlAttributeValue> {
    private static final Logger LOG = Logger.getInstance(ZkCommandReference.class);

    private final PsiClass vmClass;
    private final String commandName;
    private final CommandKind kind;

    public ZkCommandReference(XmlAttributeValue element, TextRange rangeInElement,
                              PsiClass vmClass, String commandName, CommandKind kind) {
        super(element, rangeInElement, kind.canBeHandledElsewhere());
        this.vmClass = vmClass;
        this.commandName = commandName;
        this.kind = kind;
    }

    @Nullable
    @Override
    public PsiElement resolve() {
        if (vmClass == null) {
            LOG.debug("ZkCommandReference.resolve: vmClass null for commandName=" + commandName);
            return null;
        }
        for (PsiMethod method : vmClass.getAllMethods()) {
            if (getCommandNames(method, kind).contains(commandName)) {
                LOG.debug("ZkCommandReference.resolve: '" + commandName + "' → " + method.getName());
                return method;
            }
        }
        LOG.debug("ZkCommandReference.resolve: no " + kind.annotationLabel()
                + " method found for '" + commandName + "'");
        return null;
    }

    @Override
    public Object @NotNull [] getVariants() {
        if (vmClass == null) return EMPTY_ARRAY;
        List<LookupElementBuilder> variants = buildCommandLookupElements(vmClass, kind);
        LOG.debug("ZkCommandReference.getVariants: " + variants.size()
                + " command variants for " + vmClass.getName());
        return variants.toArray();
    }

    /**
     * Builds lookup elements for the commands of the given kind that the given class
     * handles. Each inserts the bare name, as a name typed inside quotes
     * needs ({@link ZkCommandReference#getVariants()});
     * {@link #buildQuotedCommandLookupElements(PsiClass, CommandKind)} adds the quotes
     * for a name typed without them.
     */
    public static List<LookupElementBuilder> buildCommandLookupElements(PsiClass psiClass,
                                                                        CommandKind kind) {
        List<LookupElementBuilder> variants = new ArrayList<>();
        for (PsiMethod method : psiClass.getAllMethods()) {
            String containingClassName = method.getContainingClass() != null
                    ? method.getContainingClass().getName() : "";
            for (String cmdName : getCommandNames(method, kind)) {
                variants.add(LookupElementBuilder.create(cmdName)
                        .withIcon(AllIcons.Nodes.Method)
                        .withTypeText(kind.annotationLabel())
                        .withTailText("  (" + containingClassName + ")", true));
            }
        }
        return variants;
    }

    /**
     * Command names typed without quotes, e.g. {@code @command(sa|)}; picking one wraps it
     * in quotes.
     */
    static List<LookupElement> buildQuotedCommandLookupElements(PsiClass psiClass,
                                                               CommandKind kind) {
        List<LookupElement> variants = new ArrayList<>();
        for (LookupElementBuilder command : buildCommandLookupElements(psiClass, kind)) {
            variants.add(command.withInsertHandler((ctx, item) ->
                    ctx.getDocument().replaceString(
                            ctx.getStartOffset(), ctx.getTailOffset(),
                            "'" + item.getLookupString() + "'")));
        }
        return variants;
    }

    /**
     * Returns the command names of the given kind that a method handles, or an empty list
     * when it lacks that kind's annotation. A method annotated with both {@code @Command}
     * and {@code @GlobalCommand} has names under each, read from each annotation's own value.
     * <p>
     * ZK declares the annotation {@code value} as {@code String[]}: each listed name is a
     * command name for the method, trimmed as ZK's {@code BinderImpl} does, and an annotation
     * that lists no names uses the method name. Blank names are skipped, so
     * {@code @Command("")} falls back to the method name; ZK itself registers such a method
     * under the empty name.
     */
    static List<String> getCommandNames(PsiMethod method, CommandKind kind) {
        PsiAnnotation annotation = findCommandAnnotation(method, kind);
        if (annotation == null) return Collections.emptyList();

        List<String> names = new ArrayList<>();
        PsiAnnotationMemberValue valueAttr = annotation.findDeclaredAttributeValue("value");
        for (PsiAnnotationMemberValue element : AnnotationUtil.arrayAttributeValues(valueAttr)) {
            String name = AnnotationUtil.getStringAttributeValue(element);
            if (name != null && !name.isBlank()) {
                names.add(name.trim());
            }
        }
        return names.isEmpty() ? List.of(method.getName()) : names;
    }

    @Nullable
    private static PsiAnnotation findCommandAnnotation(PsiMethod method, CommandKind kind) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            if (kind.annotationName().equals(annotation.getQualifiedName())) {
                return annotation;
            }
        }
        return null;
    }
}

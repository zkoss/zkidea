package org.zkoss.zkidea.reference;

import java.util.ArrayList;
import java.util.List;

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
            if (commandName.equals(getCommandName(method, kind))) {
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
            String cmdName = getCommandName(method, kind);
            if (cmdName != null) {
                String containingClassName = method.getContainingClass() != null
                        ? method.getContainingClass().getName() : "";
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
     * Returns the effective command name for a method if it is annotated for the given
     * kind of command; otherwise returns {@code null}. A method annotated with both
     * {@code @Command} and {@code @GlobalCommand} has a name under each.
     * <p>
     * Uses the annotation's explicit {@code value} attribute if present, otherwise
     * falls back to the method name.
     */
    @Nullable
    static String getCommandName(PsiMethod method, CommandKind kind) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            if (kind.annotationName().equals(annotation.getQualifiedName())) {
                PsiAnnotationMemberValue valueAttr = annotation.findDeclaredAttributeValue("value");
                if (valueAttr != null) {
                    String rawValue = valueAttr.getText();
                    // Strip surrounding quotes from string literal
                    if (rawValue.length() >= 2
                            && (rawValue.startsWith("\"") || rawValue.startsWith("'"))) {
                        rawValue = rawValue.substring(1, rawValue.length() - 1);
                    }
                    if (!rawValue.isEmpty() && !"null".equals(rawValue)) {
                        return rawValue;
                    }
                }
                // No explicit value — use method name
                return method.getName();
            }
        }
        return null;
    }
}

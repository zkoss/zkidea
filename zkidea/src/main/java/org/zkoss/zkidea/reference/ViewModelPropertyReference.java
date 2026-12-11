package org.zkoss.zkidea.reference;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.PsiType;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.zkoss.zkidea.dom.ZulDomUtil;

/**
 * Reference for a property segment in a ViewModel binding expression
 * (e.g., "filteredCrewList" in "vm.filteredCrewList").
 * Resolves to the corresponding getter method and provides completion variants.
 * <p>
 * When the reference sits inside {@code @command(...)} or {@code @global-command(...)},
 * it has a {@link CommandKind} and {@link #getVariants()} returns the command names of
 * that kind instead of getter properties.
 */
public class ViewModelPropertyReference extends PsiReferenceBase<XmlAttributeValue> {
    private static final Logger LOG = Logger.getInstance(ViewModelPropertyReference.class);

    private final PsiClass ownerClass;
    private final String propertyName;
    @Nullable
    private final CommandKind commandKind;

    public ViewModelPropertyReference(XmlAttributeValue element, TextRange rangeInElement,
                                      PsiClass ownerClass, String propertyName) {
        this(element, rangeInElement, ownerClass, propertyName, null);
    }

    /** @param commandKind the command the binding sends, or {@code null} outside one */
    public ViewModelPropertyReference(XmlAttributeValue element, TextRange rangeInElement,
                                      PsiClass ownerClass, String propertyName,
                                      @Nullable CommandKind commandKind) {
        super(element, rangeInElement);
        this.ownerClass = ownerClass;
        this.propertyName = propertyName;
        this.commandKind = commandKind;
    }

    @Nullable
    @Override
    public PsiElement resolve() {
        if (ownerClass == null) return null;
        PsiMethod method = ZulDomUtil.findGetterOrMethod(ownerClass, propertyName);
        LOG.debug("ViewModelPropertyReference.resolve: property='" + propertyName
                + "' → " + (method != null ? method.getName() : "null"));
        return method;
    }

    @Override
    public Object @NotNull [] getVariants() {
        if (ownerClass == null) return EMPTY_ARRAY;

        if (commandKind != null) {
            return getCommandVariants(commandKind);
        }
        return getPropertyVariants();
    }

    private Object[] getPropertyVariants() {
        List<LookupElement> variants = new ArrayList<>();
        Set<String> addedNames = new HashSet<>();

        // Pass 1: getter-backed properties (e.g., getName → "name")
        for (PsiMethod method : ownerClass.getAllMethods()) {
            if (!method.hasModifierProperty(PsiModifier.PUBLIC)) continue;
            if (method.getParameterList().getParametersCount() != 0) continue;
            String methodName = method.getName();
            String prop = getPropertyName(methodName);
            if (prop == null) continue;
            if (!addedNames.add(prop)) continue;
            PsiType returnType = method.getReturnType();
            String typeText = returnType != null ? returnType.getPresentableText() : "";
            String containingClassName = method.getContainingClass() != null
                    ? method.getContainingClass().getName() : "";
            variants.add(LookupElementBuilder.create(prop)
                    .withIcon(AllIcons.Nodes.Property)
                    .withTypeText(typeText)
                    .withTailText("  (" + containingClassName + ")", true));
        }

        // Pass 2: callable methods that are not getters (e.g., hasPermission, isEmpty)
        for (PsiMethod method : ownerClass.getAllMethods()) {
            if (!method.hasModifierProperty(PsiModifier.PUBLIC)) continue;
            if (method.isConstructor()) continue;
            String methodName = method.getName();
            // Skip methods already represented as properties
            if (getPropertyName(methodName) != null) continue;
            // Skip common Object methods to reduce noise
            if (isObjectMethod(methodName)) continue;
            if (!addedNames.add(methodName)) continue;

            PsiType returnType = method.getReturnType();
            String typeText = returnType != null ? returnType.getPresentableText() : "";
            String containingClassName = method.getContainingClass() != null
                    ? method.getContainingClass().getName() : "";
            int paramCount = method.getParameterList().getParametersCount();
            String paramHint = paramCount == 0 ? "()" : "(" + paramCount + " params)";

            LookupElementBuilder builder = LookupElementBuilder.create(methodName)
                    .withIcon(AllIcons.Nodes.Method)
                    .withTypeText(typeText)
                    .withTailText(paramHint + "  (" + containingClassName + ")", true)
                    .withInsertHandler((ctx, item) -> {
                        ctx.getDocument().insertString(ctx.getTailOffset(), "()");
                        if (paramCount > 0) {
                            ctx.getEditor().getCaretModel().moveToOffset(ctx.getTailOffset() - 1);
                        } else {
                            ctx.getEditor().getCaretModel().moveToOffset(ctx.getTailOffset());
                        }
                    });
            variants.add(builder);
        }

        LOG.debug("ViewModelPropertyReference.getPropertyVariants: " + variants.size()
                + " variants for " + ownerClass.getName());
        return variants.toArray();
    }

    private static boolean isObjectMethod(String name) {
        switch (name) {
            case "toString":
            case "hashCode":
            case "equals":
            case "getClass":
            case "notify":
            case "notifyAll":
            case "wait":
            case "clone":
            case "finalize":
                return true;
            default:
                return false;
        }
    }

    /**
     * Command names typed without quotes, e.g. {@code @command(sa|)}; picking one wraps it
     * in quotes.
     */
    private Object[] getCommandVariants(CommandKind kind) {
        List<LookupElement> variants = new ArrayList<>();
        for (LookupElementBuilder command
                : ZkCommandReference.buildCommandLookupElements(ownerClass, kind)) {
            variants.add(command.withInsertHandler((ctx, item) ->
                    ctx.getDocument().replaceString(
                            ctx.getStartOffset(), ctx.getTailOffset(),
                            "'" + item.getLookupString() + "'")));
        }
        LOG.debug("ViewModelPropertyReference.getCommandVariants: " + variants.size()
                + " command variants for " + ownerClass.getName());
        return variants.toArray();
    }

    /**
     * Converts the renamed method name back to a property name and updates
     * the text range in the ZUL attribute value.
     * E.g., renaming {@code getFoo()} to {@code getBar()} updates {@code foo} → {@code bar}.
     */
    @Override
    public PsiElement handleElementRename(@NotNull String newElementName)
            throws IncorrectOperationException {
        String newPropName;
        if (newElementName.startsWith("get") && newElementName.length() > 3
                && Character.isUpperCase(newElementName.charAt(3))) {
            newPropName = Character.toLowerCase(newElementName.charAt(3))
                    + newElementName.substring(4);
        } else if (newElementName.startsWith("is") && newElementName.length() > 2
                && Character.isUpperCase(newElementName.charAt(2))) {
            newPropName = Character.toLowerCase(newElementName.charAt(2))
                    + newElementName.substring(3);
        } else {
            newPropName = newElementName;
        }
        LOG.debug("ViewModelPropertyReference.handleElementRename: '"
                + newElementName + "' → property='" + newPropName + "'");
        return ElementManipulators.handleContentChange(getElement(), getRangeInElement(), newPropName);
    }

    /**
     * Extracts the property name from a getter method name.
     * "getFoo" → "foo", "isFoo" → "foo", "toString" → null.
     */
    @Nullable
    private static String getPropertyName(String methodName) {
        String rest;
        if (methodName.startsWith("get") && methodName.length() > 3) {
            rest = methodName.substring(3);
        } else if (methodName.startsWith("is") && methodName.length() > 2) {
            rest = methodName.substring(2);
        } else {
            return null;
        }
        if (!Character.isUpperCase(rest.charAt(0))) return null;
        return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
    }

    public PsiClass getOwnerClass() {
        return ownerClass;
    }
}

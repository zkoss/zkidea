package org.zkoss.zkidea.reference;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reference for a name typed without quotes inside {@code @command(...)} or
 * {@code @global-command(...)}, such as {@code refresh} in {@code @command(refresh)}.
 * <p>
 * ZK evaluates such a name as an EL variable whose value names the command only at run
 * time, so the reference resolves to no method and is never reported as unresolved. It
 * exists for completion, which offers the command names of its kind in quotes.
 */
public class UnquotedCommandNameReference extends PsiReferenceBase<XmlAttributeValue> {
    private final PsiClass vmClass;
    private final CommandKind kind;

    public UnquotedCommandNameReference(XmlAttributeValue element, TextRange rangeInElement,
                                        PsiClass vmClass, CommandKind kind) {
        super(element, rangeInElement, true);
        this.vmClass = vmClass;
        this.kind = kind;
    }

    @Nullable
    @Override
    public PsiElement resolve() {
        return null;
    }

    @Override
    public Object @NotNull [] getVariants() {
        return ZkCommandReference.buildQuotedCommandLookupElements(vmClass, kind).toArray();
    }
}

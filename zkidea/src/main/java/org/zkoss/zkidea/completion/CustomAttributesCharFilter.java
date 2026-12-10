package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.CharFilter;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Lets a '.' join the prefix while completing an attribute name or value in a ZUL
 * {@code <custom-attributes>} (issue #65), so dotted names and values such as
 * {@code org.zkoss.zul.listbox.rod} and {@code ignore.change} can be typed through the popup.
 * Otherwise the platform selects the highlighted item on '.': after
 * {@code org.zkoss.zul.grid.responsive} it inserts that name with {@code =""} instead of narrowing
 * to {@code org.zkoss.zul.grid.responsive.columns}, and it closes an auto-popup.
 */
public class CustomAttributesCharFilter extends CharFilter {

    @Override
    @Nullable
    public Result acceptChar(char typed, int prefixLength, @NotNull Lookup lookup) {
        return typed == '.' && isInNameOrValue(lookup) ? Result.ADD_TO_PREFIX : null;
    }

    private static boolean isInNameOrValue(@NotNull Lookup lookup) {
        PsiFile file = lookup.getPsiFile();
        return file != null && tagOfNameOrValue(lookup.getPsiElement())
                .filter(tag -> CustomAttributesCompletionContributor.isZulCustomAttributes(tag, file))
                .isPresent();
    }

    /**
     * The tag whose attribute name or value the lookup completes. The anchor is the leaf before the
     * lookup start, which stays valid while the PSI lags behind the text typed into the lookup: the
     * start tag's whitespace before a name, a part of the name, or the value's opening quote.
     * Whitespace in the tag body is under an {@code XmlText}, not the tag.
     */
    @NotNull
    private static Optional<XmlTag> tagOfNameOrValue(@Nullable PsiElement anchor) {
        PsiElement parent = anchor == null ? null : anchor.getParent();
        if (anchor instanceof PsiWhiteSpace && parent instanceof XmlTag tag) {
            return Optional.of(tag);
        }
        if (parent instanceof XmlAttribute attribute) {
            return Optional.of(attribute.getParent());
        }
        if (parent instanceof XmlAttributeValue && parent.getParent() instanceof XmlAttribute attribute) {
            return Optional.of(attribute.getParent());
        }
        return Optional.empty();
    }
}

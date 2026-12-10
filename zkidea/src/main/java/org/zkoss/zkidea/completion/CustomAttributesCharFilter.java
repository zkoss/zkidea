package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.lookup.CharFilter;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Lets a '.' join the prefix while completing in a ZUL {@code <custom-attributes>} (issue #65), so
 * dotted names and values such as {@code org.zkoss.zul.listbox.rod} and {@code ignore.change} can
 * be typed through the popup. Otherwise the platform selects the highlighted item on '.': after
 * {@code org.zkoss.zul.grid.responsive} it inserts that name with {@code =""} instead of narrowing
 * to {@code org.zkoss.zul.grid.responsive.columns}, and it closes an auto-popup.
 */
public class CustomAttributesCharFilter extends CharFilter {

    @Override
    @Nullable
    public Result acceptChar(char typed, int prefixLength, @NotNull Lookup lookup) {
        return typed == '.' && isInCustomAttributes(lookup) ? Result.ADD_TO_PREFIX : null;
    }

    private static boolean isInCustomAttributes(@NotNull Lookup lookup) {
        PsiFile file = lookup.getPsiFile();
        XmlTag tag = PsiTreeUtil.getParentOfType(lookup.getPsiElement(), XmlTag.class);
        return file != null && CustomAttributesCompletionContributor.isZulCustomAttributes(tag, file);
    }
}

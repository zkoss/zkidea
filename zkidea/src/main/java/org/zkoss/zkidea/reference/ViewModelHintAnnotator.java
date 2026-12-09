package org.zkoss.zkidea.reference;

import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.impl.source.resolve.reference.impl.providers.JavaClassReference;
import com.intellij.psi.xml.XmlComment;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZulDomUtil;

/**
 * Reports a misspelled class name in a ViewModel hint comment (#57). The XML highlighter
 * never checks references inside comments, so the class references that
 * {@link ViewModelHintReferenceContributor} adds would otherwise fail silently.
 */
public class ViewModelHintAnnotator implements Annotator {
    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!(element instanceof XmlComment) || !isHint((XmlComment) element)) return;
        for (PsiReference reference : element.getReferences()) {
            if (!(reference instanceof JavaClassReference)) continue;
            if (reference.isSoft() || reference.resolve() != null) continue;
            holder.newAnnotation(HighlightSeverity.ERROR,
                            "Cannot resolve ViewModel class '" + reference.getCanonicalText() + "'")
                    .range(reference.getAbsoluteRange())
                    .create();
        }
    }

    private static boolean isHint(XmlComment comment) {
        return ZulDomUtil.isZKFile(comment.getContainingFile())
                && ZulDomUtil.findHintClassNameRange(comment) != null;
    }
}

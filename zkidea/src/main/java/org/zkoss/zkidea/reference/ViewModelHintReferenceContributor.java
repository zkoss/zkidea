package org.zkoss.zkidea.reference;

import com.intellij.openapi.util.TextRange;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.impl.source.resolve.reference.impl.providers.JavaClassReferenceProvider;
import com.intellij.psi.xml.XmlComment;
import com.intellij.util.ProcessingContext;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.ZulDomUtil;

/**
 * Makes the class name in a ViewModel hint comment, such as
 * {@code <!-- @init('com.example.FooVM') -->}, a Java class reference (#57):
 * Ctrl+Click opens the class, and renaming the class rewrites the comment.
 */
public class ViewModelHintReferenceContributor extends PsiReferenceContributor {
    @Override
    public void registerReferenceProviders(@NotNull PsiReferenceRegistrar registrar) {
        registrar.registerReferenceProvider(
                PlatformPatterns.psiElement(XmlComment.class),
                new HintClassReferenceProvider());
    }

    private static final class HintClassReferenceProvider extends PsiReferenceProvider {
        private final JavaClassReferenceProvider classReferenceProvider =
                new JavaClassReferenceProvider();

        HintClassReferenceProvider() {
            // A missing hint class only disables the hint, like a missing @init class does,
            // so it is not reported as an error.
            classReferenceProvider.setSoft(true);
        }

        @Override
        public PsiReference @NotNull [] getReferencesByElement(@NotNull PsiElement element,
                                                               @NotNull ProcessingContext context) {
            if (!ZulDomUtil.isZKFile(element.getContainingFile())) return PsiReference.EMPTY_ARRAY;
            TextRange classNameRange = ZulDomUtil.findHintClassNameRange((XmlComment) element);
            if (classNameRange == null) return PsiReference.EMPTY_ARRAY;
            String className = classNameRange.substring(element.getText());
            return classReferenceProvider.getReferencesByString(
                    className, element, classNameRange.getStartOffset());
        }
    }
}

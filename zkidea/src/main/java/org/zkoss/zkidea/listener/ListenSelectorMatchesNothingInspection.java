package org.zkoss.zkidea.listener;

import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.XmlElementVisitor;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import org.jetbrains.annotations.NotNull;

/**
 * Warns on the composer's class name in {@code apply} when one of its {@code @Listen} selectors
 * selects no component of the page (issue #97, plan decision D3). Which misses count is decided
 * by {@link ZulListenerModel#unmatchedSelectors()}.
 */
public class ListenSelectorMatchesNothingInspection extends LocalInspectionTool {

    @Override
    @NotNull
    public PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        return new XmlElementVisitor() {
            @Override
            public void visitXmlAttributeValue(@NotNull XmlAttributeValue value) {
                if (!(value.getContainingFile() instanceof XmlFile file)) {
                    return;
                }
                for (UnmatchedSelector unmatched : ZulListenerModel.of(file).unmatchedSelectors()) {
                    if (unmatched.apply() == value) {
                        holder.registerProblem(value, unmatched.classRange(), message(unmatched));
                    }
                }
            }
        };
    }

    /** {@code Selector '#sav' of OrderComposer.submit() matches no component}. */
    private static String message(UnmatchedSelector unmatched) {
        PsiClass composer = unmatched.method().getContainingClass();
        String ownerName = composer == null ? "" : composer.getName() + ".";
        return "Selector '" + unmatched.selector() + "' of " + ownerName
                + unmatched.method().getName() + "() matches no component";
    }
}

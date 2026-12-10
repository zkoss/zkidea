package org.zkoss.zkidea.listener;

import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.XmlElementVisitor;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import org.jetbrains.annotations.NotNull;

/**
 * Warns on the name in a {@code forward} target that no component of the page can have
 * (issue #97, plan decision D3). Which names count is decided by
 * {@link ZulListenerModel#unresolvedForwards()} (design rule R9).
 */
public class ForwardTargetNotFoundInspection extends LocalInspectionTool {

    @Override
    @NotNull
    public PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        return new XmlElementVisitor() {
            @Override
            public void visitXmlAttributeValue(@NotNull XmlAttributeValue value) {
                if (!(value.getContainingFile() instanceof XmlFile file)) {
                    return;
                }
                ZulListenerModel model = ZulListenerModel.of(file);
                for (UnresolvedForward unresolved : model.unresolvedForwards()) {
                    if (unresolved.forward() == value) {
                        String name = unresolved.nameRange().substring(value.getText());
                        holder.registerProblem(value, unresolved.nameRange(),
                                "'" + name + "' not found in this ID space");
                    }
                }
            }
        };
    }
}

package org.zkoss.zkidea.inspection;

import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;
import java.util.regex.Matcher;

/** Replaces an old ZK CSS variable name with its ZK 11 name. */
final class ReplaceRenamedCssVariableFix implements LocalQuickFix {

	private final String oldName;
	private final String newName;

	ReplaceRenamedCssVariableFix(@NotNull String oldName, @NotNull String newName) {
		this.oldName = oldName;
		this.newName = newName;
	}

	@NotNull
	@Override
	public String getName() {
		return "Replace with '" + newName + "'";
	}

	@NotNull
	@Override
	public String getFamilyName() {
		return "Replace renamed ZK 11 CSS variable";
	}

	/**
	 * Replaces the occurrence of the old name nearest the reported one, not the reported range as is.
	 * "Fix all" applies the problems of one line and one element in no fixed order, so an earlier fix
	 * of a different length can have moved this one; each fix still replaces one occurrence of its own
	 * name, which is all that "fix all" needs.
	 */
	@Override
	public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
		PsiElement element = descriptor.getPsiElement();
		if (element == null) {
			return;
		}
		Document document = PsiDocumentManager.getInstance(project).getDocument(element.getContainingFile());
		if (document == null) {
			return;
		}
		int elementStart = element.getTextRange().getStartOffset();
		int reportedStart = descriptor.getTextRangeInElement().getStartOffset();
		findNearestOldName(element.getText(), reportedStart).ifPresent(found -> document.replaceString(
				elementStart + found.getStartOffset(), elementStart + found.getEndOffset(), newName));
	}

	@NotNull
	private Optional<TextRange> findNearestOldName(@NotNull String text, int reportedStart) {
		TextRange nearest = null;
		Matcher variable = ZkRenamedCssVariableInspection.ZK_VARIABLE.matcher(text);
		while (variable.find()) {
			boolean closer = nearest == null
					|| Math.abs(variable.start() - reportedStart) < Math.abs(nearest.getStartOffset() - reportedStart);
			if (oldName.equals(variable.group()) && closer) {
				nearest = new TextRange(variable.start(), variable.end());
			}
		}
		return Optional.ofNullable(nearest);
	}
}

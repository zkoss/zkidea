package org.zkoss.zkidea.completion;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.StubonlyDescendantsValue;
import org.zkoss.zkidea.dom.ZkDomElementDescriptorHolder;

import java.util.Set;

/**
 * Completes the component name being typed in a ZK 11 {@code stubonlyDescendants} value, with the
 * element names of the ZUL schema the file uses (issue #94). Only the name after the last comma or
 * whitespace is replaced, and names already listed are not offered again.
 */
public class StubonlyDescendantsCompletionContributor extends CompletionContributor {

	@Override
	public void fillCompletionVariants(@NotNull CompletionParameters parameters,
			@NotNull CompletionResultSet result) {
		PsiElement valueElement = parameters.getPosition().getParent();
		if (!StubonlyDescendantsValue.isValueOfAttribute(valueElement)) {
			return;
		}
		XmlAttributeValue attributeValue = (XmlAttributeValue) valueElement;
		String text = attributeValue.getValue();
		int caretOffset = parameters.getOffset() - attributeValue.getValueTextRange().getStartOffset();
		Set<String> listedNames = StubonlyDescendantsValue.namesOtherThanAt(text, caretOffset);
		CompletionResultSet nameResult =
				result.withPrefixMatcher(StubonlyDescendantsValue.prefixBefore(text, caretOffset));

		// The completion copy may not belong to the module, so ask with the original file.
		PsiFile originalFile = parameters.getOriginalFile();
		Set<String> knownNames = ZkDomElementDescriptorHolder.getInstance(originalFile.getProject())
				.getZulElementNames(originalFile);
		for (String name : knownNames) {
			if (!listedNames.contains(name)) {
				nameResult.addElement(LookupElementBuilder.create(name));
			}
		}
		if (listedNames.isEmpty()) {
			nameResult.addElement(
					LookupElementBuilder.create(StubonlyDescendantsValue.ALL_DESCENDANTS));
		}
	}
}

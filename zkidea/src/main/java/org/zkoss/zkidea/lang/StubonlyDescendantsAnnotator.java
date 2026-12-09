package org.zkoss.zkidea.lang;

import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.dom.StubonlyDescendantsValue;
import org.zkoss.zkidea.dom.StubonlyDescendantsValue.Token;
import org.zkoss.zkidea.dom.ZkDomElementDescriptorHolder;

import java.util.Set;

/**
 * Checks each component name in a ZK 11 {@code stubonlyDescendants} value against the ZUL schema
 * the file uses, and flags managed children, which must not become stubs (issue #94).
 */
public class StubonlyDescendantsAnnotator implements Annotator {

	@Override
	public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
		if (!StubonlyDescendantsValue.isValueOfAttribute(element)) {
			return;
		}
		XmlAttributeValue attributeValue = (XmlAttributeValue) element;
		Set<String> knownNames = ZkDomElementDescriptorHolder.getInstance(element.getProject())
				.getZulElementNames(element.getContainingFile());
		// No schema reachable yet (cold start): every name would look unknown.
		if (knownNames.isEmpty()) {
			return;
		}
		int valueStart = attributeValue.getValueTextRange().getStartOffset();
		for (Token token : StubonlyDescendantsValue.parse(attributeValue.getValue())) {
			annotateName(token.name(), token.range().shiftRight(valueStart), knownNames, holder);
		}
	}

	private static void annotateName(String name, TextRange range, Set<String> knownNames,
			AnnotationHolder holder) {
		if (StubonlyDescendantsValue.ALL_DESCENDANTS.equals(name)) {
			return;
		}
		if (!knownNames.contains(name)) {
			String message = "Unknown ZUL component name '" + name + "'";
			holder.newAnnotation(HighlightSeverity.WARNING, message)
					.range(range)
					.create();
		} else if (StubonlyDescendantsValue.MANAGED_CHILDREN.contains(name)) {
			String message = "'" + name + "' is a managed child; "
					+ StubonlyDescendantsValue.ATTRIBUTE_NAME + " should not include managed children";
			holder.newAnnotation(HighlightSeverity.WEAK_WARNING, message)
					.range(range)
					.create();
		}
	}
}

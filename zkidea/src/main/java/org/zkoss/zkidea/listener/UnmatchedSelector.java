package org.zkoss.zkidea.listener;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.xml.XmlAttributeValue;

/**
 * A {@code @Listen} selector that selects no component of the page, and no run-time content
 * could supply one.
 *
 * @param apply      the {@code apply} attribute value naming the composer
 * @param classRange the composer's class name, relative to {@code apply}
 * @param method     the {@code @Listen} method
 * @param selector   the clause's selectors as written, e.g. {@code #save} or {@code #a, #b}
 */
public record UnmatchedSelector(XmlAttributeValue apply, TextRange classRange, PsiMethod method,
                                String selector) {
}

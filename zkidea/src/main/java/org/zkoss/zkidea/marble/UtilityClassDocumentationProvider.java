package org.zkoss.zkidea.marble;

import com.intellij.lang.documentation.AbstractDocumentationProvider;
import com.intellij.lang.documentation.DocumentationMarkup;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.impl.FakePsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Quick Documentation for a Marble utility class (issue #89), on a completion item and on a class
 * written in a class attribute: its CSS and category, plus the media condition, the full selector
 * and the CSS variables it reads where the manifest gives them. The manifest has no prose.
 */
public class UtilityClassDocumentationProvider extends AbstractDocumentationProvider {

    @Override
    @Nullable
    public PsiElement getDocumentationElementForLookupItem(PsiManager psiManager, Object object,
                                                           @Nullable PsiElement element) {
        if (object instanceof UtilityClass utilityClass && element != null) {
            return new Target(utilityClass, element);
        }
        return null;
    }

    @Override
    @Nullable
    public PsiElement getCustomDocumentationElement(@NotNull Editor editor, @NotNull PsiFile file,
                                                    @Nullable PsiElement contextElement, int targetOffset) {
        XmlAttributeValue value = PsiTreeUtil.getParentOfType(contextElement, XmlAttributeValue.class, false);
        if (value == null || !UtilityClassAttributes.holdsClasses(value)) {
            return null;
        }
        return utilityClassAt(value, targetOffset - value.getValueTextRange().getStartOffset())
                .map(utilityClass -> new Target(utilityClass, value))
                .orElse(null);
    }

    @NotNull
    private static Optional<UtilityClass> utilityClassAt(@NotNull XmlAttributeValue value, int offsetInValue) {
        ClassListValue classes = ClassListValue.parse(value.getValue());
        if (classes.dynamic()) {
            return Optional.empty();
        }
        return classes.tokenAt(offsetInValue).flatMap(token -> UtilityClassCatalogs.forElement(value)
                .map(catalog -> catalog.byName().get(token.text())));
    }

    @Override
    @Nullable
    public String generateDoc(PsiElement element, @Nullable PsiElement originalElement) {
        return element instanceof Target target ? describe(target.utilityClass) : null;
    }

    @NotNull
    private static String describe(@NotNull UtilityClass utilityClass) {
        StringBuilder html = new StringBuilder()
                .append(DocumentationMarkup.DEFINITION_START).append(escape(utilityClass.name()))
                .append(DocumentationMarkup.DEFINITION_END)
                .append(DocumentationMarkup.CONTENT_START).append("<code>").append(escape(utilityClass.css()))
                .append("</code>").append(DocumentationMarkup.CONTENT_END)
                .append(DocumentationMarkup.SECTIONS_START);
        appendSection(html, "Category", utilityClass.category());
        utilityClass.media().ifPresent(media -> appendSection(html, "Media", media));
        utilityClass.selector().ifPresent(selector -> appendSection(html, "Selector", selector));
        if (!utilityClass.inputs().isEmpty()) {
            appendSection(html, "Inputs", String.join(", ", utilityClass.inputs()));
        }
        return html.append(DocumentationMarkup.SECTIONS_END).toString();
    }

    private static void appendSection(@NotNull StringBuilder html, @NotNull String header, @NotNull String text) {
        html.append(DocumentationMarkup.SECTION_HEADER_START).append(header).append(':')
                .append(DocumentationMarkup.SECTION_SEPARATOR).append("<code>").append(escape(text)).append("</code>")
                .append(DocumentationMarkup.SECTION_END);
    }

    @NotNull
    private static String escape(@NotNull String text) {
        return StringUtil.escapeXmlEntities(text);
    }

    /** The documentation element of one utility class; it exists only to carry the class. */
    static final class Target extends FakePsiElement {

        private final UtilityClass utilityClass;
        private final PsiElement context;

        Target(@NotNull UtilityClass utilityClass, @NotNull PsiElement context) {
            this.utilityClass = utilityClass;
            this.context = context;
        }

        @Override
        @NotNull
        public PsiElement getParent() {
            return context;
        }

        @Override
        @NotNull
        public String getName() {
            return utilityClass.name();
        }
    }
}

package org.zkoss.zkidea.marble;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.DumbAware;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Completes Marble utility classes ({@code z-*}) in the class attributes of a ZUL page (issue #89).
 * Only the word at the caret is replaced, and a class already in the value is not offered again.
 * Each item shows its category and CSS; Quick Documentation shows the rest
 * ({@link UtilityClassDocumentationProvider}).
 */
public class UtilityClassCompletionContributor extends CompletionContributor implements DumbAware {

    private static final String BUNDLED_MARK = " (bundled)";

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        PsiElement value = parameters.getPosition().getParent();
        if (!(value instanceof XmlAttributeValue attributeValue) || !UtilityClassAttributes.holdsClasses(value)) {
            return;
        }
        ClassListValue classes = ClassListValue.parse(attributeValue.getValue());
        if (classes.dynamic()) {
            return;
        }
        int caretInValue = parameters.getOffset() - attributeValue.getValueTextRange().getStartOffset();
        UtilityClassCatalogs.forElement(value).ifPresent(catalog -> {
            Set<String> otherClasses = classesOtherThanAt(classes, caretInValue);
            String typedPrefix = typedPrefix(attributeValue.getValue(), caretInValue);
            CompletionResultSet utilityClasses = result.withPrefixMatcher(typedPrefix);
            for (UtilityClass utilityClass : catalog.byName().values()) {
                if (!otherClasses.contains(utilityClass.name())) {
                    utilityClasses.addElement(lookupElement(utilityClass, catalog));
                }
            }
        });
    }

    /** The classes in the value except the one being typed, which holds the dummy identifier. */
    @NotNull
    private static Set<String> classesOtherThanAt(@NotNull ClassListValue classes, int caretInValue) {
        return classes.tokens().stream()
                .filter(token -> !token.range().containsOffset(caretInValue))
                .map(ClassListValue.Token::text)
                .collect(Collectors.toSet());
    }

    /** The part of the current word before the caret: the text after the last whitespace. */
    @NotNull
    private static String typedPrefix(@NotNull String value, int caretInValue) {
        String beforeCaret = value.substring(0, caretInValue);
        int wordStart = beforeCaret.length();
        while (wordStart > 0 && !Character.isWhitespace(beforeCaret.charAt(wordStart - 1))) {
            wordStart--;
        }
        return beforeCaret.substring(wordStart);
    }

    @NotNull
    private static LookupElement lookupElement(@NotNull UtilityClass utilityClass,
                                               @NotNull UtilityClassCatalog catalog) {
        String typeText = catalog.source() == UtilityClassCatalog.Source.BUNDLED
                ? utilityClass.category() + BUNDLED_MARK : utilityClass.category();
        return LookupElementBuilder.create(utilityClass, utilityClass.name())
                .withTypeText(typeText)
                .withTailText("  " + utilityClass.css(), true);
    }
}

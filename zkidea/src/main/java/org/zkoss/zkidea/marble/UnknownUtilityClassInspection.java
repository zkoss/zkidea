package org.zkoss.zkidea.marble;

import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.XmlElementVisitor;
import com.intellij.psi.xml.XmlAttributeValue;
import org.jetbrains.annotations.NotNull;

/**
 * Flags a {@code z-*} class that is very likely a misspelled Marble utility class (issue #89),
 * with a quick fix that replaces it by the suggested name. To keep other ZK classes (component
 * classes such as {@code z-button}, icon fonts such as {@code z-icon-home}) and user classes
 * unflagged, a class is reported only when all of these hold:
 * <ul>
 *   <li>it starts with {@code z-} but not with {@code z-icon-}, and is not in the manifest;</li>
 *   <li>a manifest name is one edit away ({@link UtilityClassCatalog#closestMatch}).</li>
 * </ul>
 * Runs only with the project's own manifest; the bundled list may not match the project's ZK.
 */
public class UnknownUtilityClassInspection extends LocalInspectionTool {

    private static final String UTILITY_CLASS_PREFIX = "z-";
    private static final String ICON_CLASS_PREFIX = "z-icon-";

    @Override
    @NotNull
    public PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        return new XmlElementVisitor() {
            @Override
            public void visitXmlAttributeValue(@NotNull XmlAttributeValue value) {
                if (!UtilityClassAttributes.holdsClasses(value)) {
                    return;
                }
                ClassListValue classes = ClassListValue.parse(value.getValue());
                if (classes.dynamic()) {
                    return;
                }
                UtilityClassCatalogs.forElement(value)
                        .filter(UtilityClassCatalog::checksSpelling)
                        .ifPresent(catalog -> reportMisspellings(holder, value, classes, catalog));
            }
        };
    }

    private static void reportMisspellings(@NotNull ProblemsHolder holder, @NotNull XmlAttributeValue value,
                                           @NotNull ClassListValue classes, @NotNull UtilityClassCatalog catalog) {
        for (ClassListValue.Token token : classes.tokens()) {
            if (!mayBeUtilityClass(token.text())) {
                continue;
            }
            catalog.closestMatch(token.text()).ifPresent(suggestion -> holder.registerProblem(value,
                    rangeInElement(value, token),
                    "Unknown utility class '" + token.text() + "'. Did you mean '" + suggestion.name() + "'?",
                    new ReplaceWithSuggestionFix(token.text(), suggestion.name())));
        }
    }

    @NotNull
    private static TextRange rangeInElement(@NotNull XmlAttributeValue value, @NotNull ClassListValue.Token token) {
        int valueStartInElement = value.getValueTextRange().getStartOffset() - value.getTextRange().getStartOffset();
        return token.range().shiftRight(valueStartInElement);
    }

    private static boolean mayBeUtilityClass(@NotNull String className) {
        return className.startsWith(UTILITY_CLASS_PREFIX) && !className.startsWith(ICON_CLASS_PREFIX);
    }

    private static final class ReplaceWithSuggestionFix implements LocalQuickFix {

        private final String misspelled;
        private final String suggestion;

        ReplaceWithSuggestionFix(@NotNull String misspelled, @NotNull String suggestion) {
            this.misspelled = misspelled;
            this.suggestion = suggestion;
        }

        @Override
        @NotNull
        public String getName() {
            return "Replace with '" + suggestion + "'";
        }

        @Override
        @NotNull
        public String getFamilyName() {
            return "Replace with the suggested utility class";
        }

        /**
         * Finds the class again instead of using the range of the problem: "Fix all" applies the
         * fixes of one value in turn, and each replacement shifts the classes after it.
         */
        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            if (!(descriptor.getPsiElement() instanceof XmlAttributeValue value)) {
                return;
            }
            ClassListValue.parse(value.getValue()).tokens().stream()
                    .filter(token -> token.text().equals(misspelled))
                    .findFirst()
                    .ifPresent(token -> ElementManipulators.handleContentChange(value,
                            rangeInElement(value, token), suggestion));
        }
    }
}

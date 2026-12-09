package org.zkoss.zkidea.completion;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.PlainPrefixMatcher;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.zkoss.zkidea.lang.CtrlKeysAnnotator;
import org.zkoss.zkidea.lang.CtrlKeysSyntax;

/**
 * Completes navigation key names ({@code home}, {@code f1}, ...) after {@code #} in a ZUL
 * {@code ctrlKeys} value (issue #95).
 */
public class CtrlKeysCompletionContributor extends CompletionContributor {

    /** A {@code #} followed by the part of the key name typed so far, ending at the caret. */
    private static final Pattern NAVIGATION_KEY_BEFORE_CARET = Pattern.compile("#([A-Za-z0-9]*)$");

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        PsiElement position = parameters.getPosition();
        if (!CtrlKeysAnnotator.isCtrlKeysValue(position.getParent())) {
            return;
        }
        int caretInPosition = parameters.getOffset() - position.getTextRange().getStartOffset();
        Matcher typedKey = NAVIGATION_KEY_BEFORE_CARET.matcher(
                position.getText().substring(0, caretInPosition));
        if (!typedKey.find()) {
            return;
        }
        // Start-only matching: the default matcher would also offer "left" for "#f".
        CompletionResultSet keys = result.withPrefixMatcher(
                new PlainPrefixMatcher(typedKey.group(1), true));
        for (String key : CtrlKeysSyntax.NAVIGATION_KEYS) {
            keys.addElement(LookupElementBuilder.create(key));
        }
    }
}

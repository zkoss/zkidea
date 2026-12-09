package org.zkoss.zkidea.marble;

import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A space-separated class list such as an {@code sclass} value, split into its classes. A value
 * holding a binding ({@code @load(...)}) or EL ({@code ${...}}) is only known at run time, so it is
 * marked dynamic and left alone.
 *
 * @param tokens  each class with its range within the value, in order
 * @param dynamic whether the value holds a binding or EL
 */
record ClassListValue(List<Token> tokens, boolean dynamic) {

    /** A binding annotation such as {@code @load(}, as {@code CtrlKeysSyntax} recognizes it. */
    private static final Pattern BINDING_START = Pattern.compile("@[A-Za-z-]+\\s*\\(");
    private static final String EL_START = "${";
    private static final Pattern CLASS_NAME = Pattern.compile("\\S+");

    /** @param range the class's range within the value */
    record Token(String text, TextRange range) {
    }

    @NotNull
    static ClassListValue parse(@NotNull String value) {
        boolean dynamic = value.contains(EL_START) || BINDING_START.matcher(value).find();
        List<Token> tokens = new ArrayList<>();
        Matcher className = CLASS_NAME.matcher(value);
        while (className.find()) {
            tokens.add(new Token(className.group(), new TextRange(className.start(), className.end())));
        }
        return new ClassListValue(List.copyOf(tokens), dynamic);
    }

    /** The class the offset is in or at either end of, as a caret at the end of a word is. */
    @NotNull
    Optional<Token> tokenAt(int offset) {
        return tokens.stream().filter(token -> token.range().containsOffset(offset)).findFirst();
    }
}

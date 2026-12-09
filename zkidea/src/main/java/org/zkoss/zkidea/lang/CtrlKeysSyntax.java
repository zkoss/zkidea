package org.zkoss.zkidea.lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * The syntax of a ZUL {@code ctrlKeys} value (issue #95), e.g. {@code ^k^h#f1$#down}.
 * <p>
 * Mirrors ZK's client parser {@code zul.Widget#setCtrlKeys}, which stops at the first error.
 * This check instead reports one problem per invalid token and keeps scanning, and it also
 * reports a modifier left at the end of the value, which the parser silently ignores.
 */
public final class CtrlKeysSyntax {

    private static final int FUNCTION_KEY_COUNT = 12;

    /** The names ZK accepts after {@code #}, matched case-insensitively. */
    public static final Set<String> NAVIGATION_KEYS = navigationKeys();

    private static final char NAVIGATION_KEY_MARK = '#';

    /** A binding annotation such as {@code @load(}; a plain {@code @k} is the Alt modifier. */
    private static final Pattern BINDING_START = Pattern.compile("@[A-Za-z-]+\\s*\\(");

    private static final String EL_START = "${";

    /** An invalid token: {@code start} and {@code end} are offsets in the checked value. */
    public record Problem(int start, int end, String message) {
    }

    private enum Modifier {
        CTRL('^'), ALT('@'), SHIFT('$'), META('%');

        private final char symbol;

        Modifier(char symbol) {
            this.symbol = symbol;
        }

        static Optional<Modifier> of(char symbol) {
            return Arrays.stream(values()).filter(m -> m.symbol == symbol).findFirst();
        }
    }

    /** Zero or more modifiers followed by one key: a letter, a digit or {@code #name}. */
    private record Token(String value, int start, int keyStart, int end,
                         Set<Modifier> modifiers, boolean repeatsModifier) {

        String text() {
            return value.substring(start, end);
        }

        String key() {
            return value.substring(keyStart, end);
        }
    }

    private CtrlKeysSyntax() {
    }

    private static Set<String> navigationKeys() {
        Set<String> keys = new LinkedHashSet<>(List.of(
                "home", "end", "ins", "del", "left", "right", "up", "down", "pgup", "pgdn",
                "bak", "tab", "space"));
        IntStream.rangeClosed(1, FUNCTION_KEY_COUNT).forEach(n -> keys.add("f" + n));
        return Collections.unmodifiableSet(keys);
    }

    /** Returns the invalid tokens of {@code value}; none for a binding or EL value. */
    public static List<Problem> check(String value) {
        if (isDynamic(value)) {
            return List.of();
        }
        List<Problem> problems = new ArrayList<>();
        int tokenStart = 0;
        while (tokenStart < value.length()) {
            Token token = readToken(value, tokenStart);
            problemOf(token).ifPresent(
                    message -> problems.add(new Problem(token.start(), token.end(), message)));
            tokenStart = token.end();
        }
        return problems;
    }

    private static boolean isDynamic(String value) {
        return BINDING_START.matcher(value.strip()).lookingAt() || value.contains(EL_START);
    }

    private static Token readToken(String value, int start) {
        Set<Modifier> modifiers = EnumSet.noneOf(Modifier.class);
        boolean repeatsModifier = false;
        int keyStart = start;
        for (; keyStart < value.length(); keyStart++) {
            Optional<Modifier> modifier = Modifier.of(value.charAt(keyStart));
            if (modifier.isEmpty()) {
                break;
            }
            repeatsModifier |= !modifiers.add(modifier.get());
        }
        return new Token(value, start, keyStart, keyEnd(value, keyStart),
                modifiers, repeatsModifier);
    }

    private static int keyEnd(String value, int keyStart) {
        if (keyStart == value.length()) {
            return keyStart;
        }
        if (value.charAt(keyStart) != NAVIGATION_KEY_MARK) {
            return keyStart + Character.charCount(value.codePointAt(keyStart));
        }
        int nameEnd = keyStart + 1;
        while (nameEnd < value.length() && isAsciiLetterOrDigit(value.charAt(nameEnd))) {
            nameEnd++;
        }
        return nameEnd;
    }

    private static Optional<String> problemOf(Token token) {
        String key = token.key();
        if (token.repeatsModifier()) {
            return Optional.of("Repeated modifier in \"" + token.text() + "\"");
        }
        if (key.isEmpty()) {
            return Optional.of("\"" + token.text() + "\" is missing a key");
        }
        if (key.charAt(0) == NAVIGATION_KEY_MARK) {
            return navigationKeyProblem(key);
        }
        if (!isAsciiLetterOrDigit(key.charAt(0))) {
            return Optional.of("Unexpected character \"" + key + "\"");
        }
        if (token.modifiers().isEmpty()) {
            return Optional.of("\"" + key + "\" needs a modifier (^, @, $, %) or #");
        }
        if (token.modifiers().equals(EnumSet.of(Modifier.SHIFT))) {
            return Optional.of("Invalid ctrlKeys \"" + token.text()
                    + "\": Shift ($) supports only navigation keys, e.g. $#f1");
        }
        return Optional.empty();
    }

    private static Optional<String> navigationKeyProblem(String key) {
        String name = key.substring(1);
        if (name.isEmpty()) {
            return Optional.of("\"#\" needs a navigation key name, e.g. #f1");
        }
        if (NAVIGATION_KEYS.contains(name.toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }
        return Optional.of("Unknown navigation key \"" + key + "\"");
    }

    private static boolean isAsciiLetterOrDigit(char character) {
        return (character >= 'a' && character <= 'z')
                || (character >= 'A' && character <= 'Z')
                || (character >= '0' && character <= '9');
    }
}

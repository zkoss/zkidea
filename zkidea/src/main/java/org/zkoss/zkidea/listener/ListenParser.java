package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a {@code @Listen} value the way ZK's {@code Selectors.splitListenAnnotationValues} and
 * {@code wireEventListeners0} do (design rule R5(c)), without evaluating anything:
 * <ol>
 *   <li>clauses are separated by {@code ;} outside quotes; unlike {@code =}, a {@code ;}
 *       inside {@code [...]} still separates;</li>
 *   <li>a clause without {@code event=} listens to {@code onClick}, and the priority in
 *       {@code onClick(10)} is not part of the event name;</li>
 *   <li>selectors of a clause are separated by {@code ,}; only {@code tag}, {@code #id} and
 *       {@code tag#id} are simple enough to match statically.</li>
 * </ol>
 */
final class ListenParser {

    private static final String DEFAULT_EVENT = "onClick";
    private static final char PRIORITY_START = '(';

    /** {@code tag}, {@code #id} or {@code tag#id}; anything else needs ZK's selector engine. */
    private static final Pattern SIMPLE_SELECTOR =
            Pattern.compile("(?<type>[A-Za-z_][\\w-]*)?(?:#(?<id>[\\w-]+))?");

    private ListenParser() {
    }

    /** The clauses of {@code value}; empty when ZK would reject the value. */
    static Optional<List<ListenClause>> parse(String value) {
        return new ClauseSplitter(value).split();
    }

    private static ListenClause clause(@Nullable String eventDeclaration, String selectorText) {
        return new ListenClause(eventName(eventDeclaration), selectorText, selectors(selectorText));
    }

    private static String eventName(@Nullable String eventDeclaration) {
        if (eventDeclaration == null) {
            return DEFAULT_EVENT;
        }
        int priorityStart = eventDeclaration.indexOf(PRIORITY_START);
        return priorityStart > 0 ? eventDeclaration.substring(0, priorityStart) : eventDeclaration;
    }

    private static List<SelectorSpec> selectors(String selectorText) {
        List<SelectorSpec> selectors = new ArrayList<>();
        for (TextRange item : ValueText.splitItems(selectorText)) {
            selectors.add(selector(item.substring(selectorText)));
        }
        return selectors;
    }

    private static SelectorSpec selector(String text) {
        Matcher matcher = SIMPLE_SELECTOR.matcher(text);
        if (text.isEmpty() || !matcher.matches()) {
            return new SelectorSpec.Complex(text);
        }
        return new SelectorSpec.Simple(matcher.group("type"), matcher.group("id"));
    }

    /** Splits a value into clauses, character by character, as ZK does. */
    private static final class ClauseSplitter {
        private static final char EVENT_SEPARATOR = '=';
        private static final char CLAUSE_SEPARATOR = ';';
        private static final char ESCAPE = '\\';

        private final String listenValue;
        private final List<ListenClause> clauses = new ArrayList<>();
        private @Nullable String eventDeclaration;
        private int partStart;
        private boolean inBracket;
        private boolean inQuote;

        private ClauseSplitter(String listenValue) {
            this.listenValue = listenValue;
        }

        Optional<List<ListenClause>> split() {
            boolean escaped = false;
            for (int offset = 0; offset < listenValue.length(); offset++) {
                char character = listenValue.charAt(offset);
                if (!escaped && !accept(character, offset)) {
                    return Optional.empty();
                }
                escaped = !escaped && character == ESCAPE;
            }
            String lastSelector = listenValue.substring(partStart).trim();
            if (!lastSelector.isEmpty()) {
                clauses.add(clause(eventDeclaration, lastSelector));
            }
            return Optional.of(clauses);
        }

        /** Returns false when ZK would reject the value at this character. */
        private boolean accept(char character, int offset) {
            switch (character) {
                case '[' -> inBracket = true;
                case ']' -> inBracket = false;
                case '"', '\'' -> inQuote = !inQuote;
                case EVENT_SEPARATOR -> {
                    return inBracket || inQuote || endEventDeclaration(offset);
                }
                case CLAUSE_SEPARATOR -> {
                    return inQuote || endClause(offset);
                }
                default -> {
                    // part of an event name or a selector
                }
            }
            return true;
        }

        private boolean endEventDeclaration(int offset) {
            if (eventDeclaration != null) {
                return false;
            }
            eventDeclaration = nextPart(offset);
            return ComponentTags.isEventName(eventDeclaration);
        }

        private boolean endClause(int offset) {
            String selectorText = nextPart(offset);
            if (selectorText.isEmpty()) {
                return false;
            }
            clauses.add(clause(eventDeclaration, selectorText));
            eventDeclaration = null;
            return true;
        }

        /** The trimmed text from the current part's start to {@code end}; starts the next part. */
        private String nextPart(int end) {
            String part = listenValue.substring(partStart, end).trim();
            partStart = end + 1;
            return part;
        }
    }

    /**
     * One clause: {@code event} of every component that one of {@code selectors} selects.
     *
     * @param selectorText the selectors as written, separated by commas
     */
    record ListenClause(String event, String selectorText, List<SelectorSpec> selectors) {
    }

    /** One selector of a clause. */
    sealed interface SelectorSpec {
        /** {@code tag}, {@code #id} or {@code tag#id}: at least one of the two is set. */
        record Simple(@Nullable String type, @Nullable String id) implements SelectorSpec {
        }

        /** Any other selector, left to ZK's selector engine at run time. */
        record Complex(String text) implements SelectorSpec {
        }
    }
}

package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a {@code forward} attribute value the way ZK's {@code ComponentsCtrl.applyForward}
 * does (design rule R8), without evaluating anything:
 * <ol>
 *   <li>items are separated by {@code ,} outside {@code '...'} and brackets;</li>
 *   <li>an item without {@code =} forwards {@code onClick}; an empty right side forwards the
 *       original event;</li>
 *   <li>event data, {@code (...)} outside {@code {...}}, is dropped;</li>
 *   <li>the last {@code .} splits the target path from the target event; without a path the
 *       event goes to the default target.</li>
 * </ol>
 * Ranges are offsets in the value text, not in the attribute.
 */
final class ForwardParser {

    private static final String DEFAULT_EVENT = "onClick";
    private static final char ITEM_SEPARATOR = ',';
    private static final char EVENT_SEPARATOR = '=';
    private static final char PATH_SEPARATOR = '.';
    private static final char QUOTE = '\'';
    private static final char ESCAPE = '\\';
    private static final char DATA_START = '(';
    private static final char DATA_END = ')';
    private static final char EL_START = '{';
    private static final char EL_END = '}';
    private static final String OPENING_BRACKETS = "([{";
    private static final String CLOSING_BRACKETS = ")]}";

    private ForwardParser() {
    }

    static List<ForwardSpec> parse(String value) {
        List<ForwardSpec> specs = new ArrayList<>();
        for (TextRange item : splitItems(value)) {
            parseItem(value, trim(value, item)).ifPresent(specs::add);
        }
        return specs;
    }

    private static List<TextRange> splitItems(String value) {
        List<TextRange> items = new ArrayList<>();
        int itemStart = 0;
        int depth = 0;
        int offset = 0;
        while (offset < value.length()) {
            char character = value.charAt(offset);
            if (character == ESCAPE) {
                offset++;
            } else if (character == QUOTE) {
                offset = closingQuote(value, offset);
            } else if (OPENING_BRACKETS.indexOf(character) >= 0) {
                depth++;
            } else if (CLOSING_BRACKETS.indexOf(character) >= 0) {
                depth = Math.max(0, depth - 1);
            } else if (character == ITEM_SEPARATOR && depth == 0) {
                items.add(new TextRange(itemStart, offset));
                itemStart = offset + 1;
            }
            offset++;
        }
        items.add(new TextRange(itemStart, value.length()));
        return items;
    }

    /** Returns the offset of the quote closing the one at {@code start}, or the last offset. */
    private static int closingQuote(String value, int start) {
        int offset = start + 1;
        while (offset < value.length() && value.charAt(offset) != QUOTE) {
            if (value.charAt(offset) == ESCAPE) {
                offset++;
            }
            offset++;
        }
        return Math.min(offset, value.length() - 1);
    }

    private static Optional<ForwardSpec> parseItem(String value, TextRange item) {
        if (item.isEmpty()) {
            return Optional.empty();
        }
        int separator = value.indexOf(EVENT_SEPARATOR, item.getStartOffset());
        if (separator < 0 || separator >= item.getEndOffset()) {
            return Optional.of(targetOf(DEFAULT_EVENT, value, item));
        }
        String orgEvent =
                trim(value, new TextRange(item.getStartOffset(), separator)).substring(value);
        TextRange condition = unquote(value,
                trim(value, new TextRange(separator + 1, item.getEndOffset())));
        if (condition.isEmpty()) {
            return Optional.of(new ForwardSpec(orgEvent, null, orgEvent));
        }
        return Optional.of(targetOf(orgEvent, value, condition));
    }

    private static ForwardSpec targetOf(String orgEvent, String value, TextRange condition) {
        TextRange target = withoutEventData(value, condition);
        int dot = value.lastIndexOf(PATH_SEPARATOR, target.getEndOffset() - 1);
        if (dot < target.getStartOffset()) {
            return new ForwardSpec(orgEvent, null, target.substring(value));
        }
        String targetEvent =
                trim(value, new TextRange(dot + 1, target.getEndOffset())).substring(value);
        TextRange pathRange = trim(value, new TextRange(target.getStartOffset(), dot));
        TargetPath path = pathRange.isEmpty()
                ? null : new TargetPath(pathRange.substring(value), pathRange);
        return new ForwardSpec(orgEvent, path, targetEvent);
    }

    /** Drops {@code (data)}: the first {@code (} outside {@code {...}} that a {@code )} follows. */
    private static TextRange withoutEventData(String value, TextRange condition) {
        int end = condition.getEndOffset();
        int lastDataEnd = value.lastIndexOf(DATA_END, end - 1);
        int offset = condition.getStartOffset();
        while (offset < end) {
            char character = value.charAt(offset);
            if (character == DATA_START && lastDataEnd > offset) {
                return trim(value, new TextRange(condition.getStartOffset(), offset));
            }
            if (character == ESCAPE) {
                offset++;
            } else if (character == EL_START) {
                offset = elEnd(value, offset, end);
            }
            offset++;
        }
        return condition;
    }

    /** Returns the offset of the {@code }} that closes the {@code {} at {@code start}. */
    private static int elEnd(String value, int start, int end) {
        int depth = 0;
        for (int offset = start + 1; offset < end; offset++) {
            char character = value.charAt(offset);
            if (character == EL_START) {
                depth++;
            } else if (character == EL_END && --depth < 0) {
                return offset;
            }
        }
        return end;
    }

    private static TextRange unquote(String value, TextRange range) {
        boolean quoted = range.getLength() > 1
                && value.charAt(range.getStartOffset()) == QUOTE
                && value.charAt(range.getEndOffset() - 1) == QUOTE;
        return quoted
                ? new TextRange(range.getStartOffset() + 1, range.getEndOffset() - 1) : range;
    }

    private static TextRange trim(String value, TextRange range) {
        int start = range.getStartOffset();
        int end = range.getEndOffset();
        while (start < end && Character.isWhitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return new TextRange(start, end);
    }

    /**
     * One forward: {@code orgEvent} of the component is sent as {@code targetEvent} to the
     * component that {@code path} names, or to the default target when {@code path} is null.
     */
    record ForwardSpec(String orgEvent, @Nullable TargetPath path, String targetEvent) {
    }

    /** The target path as written, and where it is in the value. */
    record TargetPath(String text, TextRange range) {
        private static final String EL_PREFIX = "${";

        boolean isEl() {
            return text.contains(EL_PREFIX);
        }
    }
}

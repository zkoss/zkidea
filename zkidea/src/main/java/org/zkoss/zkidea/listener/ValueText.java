package org.zkoss.zkidea.listener;

import java.util.ArrayList;
import java.util.List;

import com.intellij.openapi.util.TextRange;

/**
 * Splits attribute values into items the way ZK's {@code CollectionsX.parse} does for
 * {@code forward} and {@code apply}: items are separated by {@code ,} outside {@code '...'} and
 * brackets, so {@code lb.onDel('x,y')} and {@code ${a, b}} stay whole.
 */
final class ValueText {

    private static final char ITEM_SEPARATOR = ',';
    private static final char QUOTE = '\'';
    private static final char ESCAPE = '\\';
    private static final String OPENING_BRACKETS = "([{";
    private static final String CLOSING_BRACKETS = ")]}";

    private ValueText() {
    }

    /** The trimmed ranges of the comma-separated items of {@code value}, empty ones included. */
    static List<TextRange> splitItems(String value) {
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
                items.add(trim(value, new TextRange(itemStart, offset)));
                itemStart = offset + 1;
            }
            offset++;
        }
        items.add(trim(value, new TextRange(itemStart, value.length())));
        return items;
    }

    /** {@code range} without the white space at either end. */
    static TextRange trim(String value, TextRange range) {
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
}

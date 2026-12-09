package org.zkoss.zkidea.marble;

import org.jetbrains.annotations.NotNull;

/**
 * Edit distance for typo suggestions, where swapping two adjacent characters counts as one edit
 * (optimal string alignment) as a mistyped {@code z-d-felx} should.
 */
final class EditDistance {

    private EditDistance() {
    }

    /**
     * Whether {@code typed} becomes {@code known} by exactly one insertion, deletion, substitution or
     * swap of adjacent characters.
     */
    static boolean isOneEditApart(@NotNull String typed, @NotNull String known) {
        int lengthDifference = typed.length() - known.length();
        if (Math.abs(lengthDifference) > 1 || typed.equals(known)) {
            return false;
        }
        int mismatch = firstMismatch(typed, known);
        if (lengthDifference > 0) {
            return typed.startsWith(known.substring(mismatch), mismatch + 1);
        }
        if (lengthDifference < 0) {
            return known.startsWith(typed.substring(mismatch), mismatch + 1);
        }
        String typedRest = typed.substring(mismatch + 1);
        return typedRest.equals(known.substring(mismatch + 1)) || isAdjacentSwap(typed, known, mismatch);
    }

    private static int firstMismatch(@NotNull String first, @NotNull String second) {
        int index = 0;
        while (index < first.length() && index < second.length() && first.charAt(index) == second.charAt(index)) {
            index++;
        }
        return index;
    }

    /** Whether equal-length strings differ only by the characters at {@code index} and the next one swapped. */
    private static boolean isAdjacentSwap(@NotNull String first, @NotNull String second, int index) {
        int next = index + 1;
        return next < first.length()
                && first.charAt(index) == second.charAt(next)
                && first.charAt(next) == second.charAt(index)
                && first.substring(next + 1).equals(second.substring(next + 1));
    }
}

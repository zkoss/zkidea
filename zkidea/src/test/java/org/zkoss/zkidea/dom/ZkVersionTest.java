package org.zkoss.zkidea.dom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ZK version read from a {@code <version-uid>} (issue #65). */
class ZkVersionTest {

    @ParameterizedTest
    @CsvSource({
            "10.2.0, 10.2.0",
            "11.0.0.FL.20260812, 11.0.0",
            "9.6.0.1, 9.6.0",
            "11.0.0-Beta, 11.0.0",
            "10.0, 10.0.0",
            "10.3.1, 10.2.0",
    })
    void isAtLeast(String version, String since) {
        assertTrue(parse(version).isAtLeast(parse(since)));
    }

    @ParameterizedTest
    @CsvSource({
            "10.1.0, 10.2.0",
            "9.6.0, 9.6.0.1",
            "10.4.0.FL.20260713, 11.0.0",
    })
    void isBelow(String version, String since) {
        assertFalse(parse(version).isAtLeast(parse(since)));
    }

    @Test
    void parse_keepsTheLeadingNumbersOnly() {
        assertEquals(List.of(11, 0, 0), parse("11.0.0.FL.20260812").numbers());
        assertEquals(List.of(6, 0, 7), parse("6.0.7.sb").numbers());
        assertEquals(List.of(10, 1, 0), parse(" 10.1.0-SNAPSHOT").numbers());
        assertEquals(11, parse("11.0.0-Beta").major());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "FL.11"})
    void parse_withoutLeadingNumber_isEmpty(String text) {
        assertEquals(Optional.empty(), ZkVersion.parse(text));
    }

    private static ZkVersion parse(String text) {
        return ZkVersion.parse(text).orElseThrow();
    }
}

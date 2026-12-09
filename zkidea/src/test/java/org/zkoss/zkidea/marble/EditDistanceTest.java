package org.zkoss.zkidea.marble;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Issue #89 (D61): which typed classes count as one edit from a manifest name. */
class EditDistanceTest {

    @ParameterizedTest(name = "{0} vs {1} -> {2}")
    @CsvSource({
            "z-d-flx,    z-d-flex,   true",   // one character left out
            "z-d-fllex,  z-d-flex,   true",   // one character too many
            "z-d-flexx,  z-d-flex,   true",   // one character too many, at the end
            "z-d-fle,    z-d-flex,   true",   // one character left out, at the end
            "z-p-5,      z-p-4,      true",   // one character replaced
            "z-d-felx,   z-d-flex,   true",   // two adjacent characters swapped
            "z-d-flex,   z-d-flex,   false",  // the same name is no typo
            "z-d-flyy,   z-d-flex,   false",  // two replacements
            "z-d-fxel,   z-d-flex,   false",  // swapped characters that are not adjacent
            "z-d-flexxx, z-d-flex,   false",  // lengths two apart
            "z-d-fexl,   z-d-flex,   false",  // a swap plus a replacement
            "z-d-fl,     z-d-flex,   false",  // two characters left out
    })
    void isOneEditApart(String typed, String known, boolean expected) {
        assertEquals(expected, EditDistance.isOneEditApart(typed, known));
    }
}

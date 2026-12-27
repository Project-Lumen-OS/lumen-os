// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

final class WordsTest {
    @Test void aWordHasItsNumberAndTheNumberItsWord() {
        Words aspect = Words.of("auto", 2, "r4_3", 0, "original", 4);
        assertThat(aspect.all()).containsExactly("auto", "r4_3", "original").inOrder();
        for (String word : aspect.all()) assertThat(aspect.word(aspect.number(word))).isEqualTo(word);
        assertThat(aspect.number("original")).isEqualTo(4);
        assertThat(Words.counted("off", "low", "high").number("high")).isEqualTo(2);
    }

    @Test void whatIsNotInTheListHasNeither() {
        Words onOff = Words.counted("off", "on");
        assertThat(onOff.number("auto")).isNull();
        assertThat(onOff.number(null)).isNull();
        assertThat(onOff.word(2)).isNull();
        assertThat(onOff.word(null)).isNull();
    }
}

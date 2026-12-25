// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** What a problem report says of the calls to the vendor: every change, and no flood of the questions that are asked every second. */
final class HalLogTest {
    private final HalLog log = new HalLog();

    @Test
    void theSameAnswerIsOnceInAMinute() {
        assertThat(log.line("setLight", "5", "true", 1_000)).isEqualTo("hal setLight(5) -> true");
        assertThat(log.line("setLight", "5", "true", 2_000)).isNull();
        assertThat(log.line("setLight", "5", "true", 60_999)).isNull();
        assertThat(log.line("setLight", "5", "true", 61_000)).isEqualTo("hal setLight(5) -> true [2 skipped]");
        assertThat(log.line("setLight", "5", "true", 61_001)).isNull();
        assertThat(log.line("setLight", "6", "true", 61_002)).isEqualTo("hal setLight(6) -> true [1 skipped]");
        assertThat(log.line("setLight", "6", "error gone", 61_003)).isEqualTo("hal setLight(6) -> error gone");
    }

    /** An angle changes with every look. */
    @Test
    void anAnswerThatChangesIsOnceInFiveSeconds() {
        for (String question : new String[] {"getAngle", "isMoving"}) {
            assertThat(log.line(question, "", "1.0", 10_000)).isEqualTo("hal " + question + "() -> 1.0");
            assertThat(log.line(question, "", "1.1", 10_500)).isNull();
            assertThat(log.line(question, "", "1.2", 14_999)).isNull();
            assertThat(log.line(question, "", "1.3", 15_000)).isEqualTo("hal " + question + "() -> 1.3 [2 skipped]");
        }
    }

    @Test
    void theNumbersOfACallAreSaid() {
        assertThat(HalLog.args(new int[] {})).isEmpty();
        assertThat(HalLog.args(new int[] {7})).isEqualTo("7");
        assertThat(HalLog.args(new int[] {1, -2, 3})).isEqualTo("1, -2, 3");
        assertThat(HalLog.args(null)).isEqualTo("...");
    }
}

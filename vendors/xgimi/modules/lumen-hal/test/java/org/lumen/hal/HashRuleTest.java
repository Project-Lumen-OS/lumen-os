// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** A second hash of a model counts on its own firmware only: XGIMI changes an interface without changing its version. */
final class HashRuleTest {
    private static final String BASE = "715affd032170b4d256c28c9bbc3c6cbaf5de492", OLDER = "ecadd76e79d0cdf0ad9fd7237cba71c772d83729", NEWER = "dda0c216eced6e8f14cbda50c8d2156a5de168f5";
    private final HashRule rule = new HashRule(BASE, "v1.2.54", OLDER, "v1.3.38", NEWER);

    @Test
    void theFirstHashCountsOnEveryFirmware() {
        for (String firmware : new String[] {"v1.2.54", "v1.2.64", "v9.9.9", "", null}) assertThat(rule.accepted(BASE, firmware)).isTrue();
    }

    @Test
    void anotherOneCountsOnItsOwn() {
        assertThat(rule.accepted(OLDER, "v1.2.54")).isTrue();
        assertThat(rule.accepted(OLDER, " v1.2.54\n")).isTrue();
        assertThat(rule.accepted(NEWER, "v1.3.38")).isTrue();
        for (String firmware : new String[] {"v1.3.38", "v1.2.5", "v1.2.540", "1.2.54", "v1.2.64", "", null}) assertThat(rule.accepted(OLDER, firmware)).isFalse();
        assertThat(rule.accepted(NEWER, "v1.2.54")).isFalse();
    }

    @Test
    void anUnknownOneCountsNowhere() {
        for (String hash : new String[] {"908de964b7da427ad21df846e629b80ffdc183ab", OLDER.toUpperCase(), "", null}) assertThat(rule.accepted(hash, "v1.2.54")).isFalse();
        for (String hash : new String[] {BASE, OLDER, "", null}) assertThat(HashRule.NONE.accepted(hash, "v1.2.54")).isFalse();
    }

    /** The menu shows a row by it before anybody has asked the vendor. */
    @Test
    void theHashOfAFirmwareIsKnownBeforehand() {
        assertThat(rule.hashOn("v1.2.54")).isEqualTo(OLDER);
        assertThat(rule.hashOn(" v1.3.38 ")).isEqualTo(NEWER);
        assertThat(rule.hashOn("v1.2.64")).isEqualTo(BASE);
        assertThat(rule.hashOn("")).isEqualTo(BASE);
        assertThat(rule.hashOn(null)).isEqualTo(BASE);
        assertThat(HashRule.NONE.hashOn("v1.2.54")).isNull();
    }

    @Test
    void aRuleWithAMistakeIsNone() {
        for (String[] pairs : new String[][] {{"v1.2.54"}, {"v1.2.54", OLDER, "v1.3.38"}, {"1.2.54", OLDER}, {"v1", OLDER}, {null, OLDER}, {"v1.2.54", BASE}, {"v1.2.54", OLDER.toUpperCase()},
                {"v1.2.54", "x"}, {"v1.2.54", null}, {"v1.2.54", OLDER, "v1.3.38", "x"}}) {
            assertThrows(IllegalArgumentException.class, () -> new HashRule(BASE, pairs));
        }
        for (String base : new String[] {"x", "", null, BASE + "0"}) assertThrows(IllegalArgumentException.class, () -> new HashRule(base));
    }
}

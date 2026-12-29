// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** How long a device that Lumen has woken is turning on, by what the framework lists of it. */
public final class WakingTest {
    private static final int ON = PortRule.POWER_ON, STANDBY = PortRule.POWER_STANDBY, TO_ON = PortRule.POWER_TRANSIENT_TO_ON,
            TO_STANDBY = PortRule.POWER_TRANSIENT_TO_STANDBY, UNKNOWN = PortRule.POWER_UNKNOWN;
    private static final long NOW = 100_000;

    /** Woken while it was listed with {@code before}, and then the framework has it as {@code seen}. */
    private static boolean wakes(int before, int... seen) {
        Waking.begins(1, before, NOW);
        for (int power : seen) Waking.seen(1, power);
        return Waking.left(1, NOW + 1_000) > 0;
    }

    @Test void itHasFifteenSeconds() {
        assertThat(wakes(STANDBY)).isTrue();
        assertThat(Waking.left(1, NOW)).isEqualTo(15_000);
        assertThat(Waking.left(1, NOW + 14_999)).isEqualTo(1);
        assertThat(Waking.left(1, NOW + 15_000)).isEqualTo(0);
        assertThat(Waking.left(1, NOW + 60_000)).isEqualTo(0);
        assertWithMessage("another port").that(Waking.left(2, NOW)).isEqualTo(0);
    }

    @Test void itIsWokenUntilItSleepsAgain() {
        assertWithMessage("the list is late").that(wakes(STANDBY, STANDBY, TO_ON, UNKNOWN, ON, ON)).isTrue();
        for (int off : new int[] {STANDBY, TO_STANDBY}) assertThat(wakes(STANDBY, TO_ON, ON, off)).isFalse();
    }

    /** It fell asleep a moment ago, and the framework learns that when it asks before it wakes it. */
    @Test void theSleepBeforeIsNotTheOneAfter() {
        assertThat(wakes(ON, ON, STANDBY)).isTrue();
        assertThat(wakes(ON, ON, STANDBY, TO_ON, ON)).isTrue();
        assertThat(wakes(ON, ON, STANDBY, TO_ON, ON, STANDBY)).isFalse();
    }
}

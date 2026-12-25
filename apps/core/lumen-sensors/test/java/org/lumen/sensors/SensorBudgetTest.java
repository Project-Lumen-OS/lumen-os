// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;

import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Which vendor calls the card may make: every call of every app goes through one vendor thread. */
public final class SensorBudgetTest {
    private static SensorBudget of(SensorItem first, SensorItem... rest) { return new SensorBudget(EnumSet.of(first, rest)); }

    @Test
    void aHiddenCardReadsNothing() {
        assertThat(of(SensorItem.TEMP_SYSTEM).due(0, false, true)).isEmpty();
    }

    @Test
    void twoCallsASecondAndTheDistanceOnceAMinute() {
        SensorBudget b = of(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_LIGHT, SensorItem.TEMP_DMD, SensorItem.TOF, SensorItem.MOTION);
        int distance = 0, inThisSecond = 0;
        for (long t = 0; t < 120_000; t += 500) {
            if (t % 1_000 == 0) inThisSecond = 0;
            List<SensorItem> due = b.due(t, true, true);
            inThisSecond += due.size();
            assertThat(inThisSecond).isAtMost(SensorBudget.MAX_PER_SECOND);
            if (due.contains(SensorItem.TOF)) distance++;
        }
        assertThat(distance).isEqualTo(2);
    }

    @Test
    void theSmallCardReadsOnlyWhatItShows() {
        assertThat(of(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_DMD, SensorItem.TOF, SensorItem.MOTION).due(0, true, false)).containsExactly(SensorItem.TEMP_SYSTEM);
    }

    @Test
    void openingTheCardAgainDoesNotMeasureTheDistanceAgain() {
        SensorBudget b = of(SensorItem.TOF, SensorItem.TEMP_SYSTEM);
        assertThat(b.due(0, true, true)).contains(SensorItem.TOF);
        b.reset();
        assertThat(b.due(5_000, true, true)).containsExactly(SensorItem.TEMP_SYSTEM);
        assertThat(b.due(61_000, true, true)).contains(SensorItem.TOF);
    }
}

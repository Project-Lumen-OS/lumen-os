// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.signal.SignalBudget;

/** Which vendor calls the card may make: every call of every app goes through one vendor thread. */
public final class SensorBudgetTest {
    private static SignalBudget<SensorItem> of(SensorItem first, SensorItem... rest) { return new SignalBudget<>(EnumSet.of(first, rest)); }

    /** One tick of the card, as SensorPanel asks. */
    private static List<SensorItem> due(SignalBudget<SensorItem> b, long now, boolean detail) {
        List<SensorItem> out = b.due(now, i -> i.every(detail), i -> 1);
        for (SensorItem i : out) b.book(i, 1, now);
        return out;
    }

    @Test
    void twoCallsASecondAndTheDistanceOnceAMinute() {
        SignalBudget<SensorItem> b = of(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_LIGHT, SensorItem.TEMP_DMD, SensorItem.TOF, SensorItem.MOTION);
        int distance = 0, inThisSecond = 0;
        for (long t = 0; t < 120_000; t += 500) {
            if (t % 1_000 == 0) inThisSecond = 0;
            List<SensorItem> due = due(b, t, true);
            inThisSecond += due.size();
            assertThat(inThisSecond).isAtMost(SignalBudget.MAX_PER_SECOND);
            if (due.contains(SensorItem.TOF)) distance++;
        }
        assertThat(distance).isEqualTo(2);
    }

    @Test
    void theSmallCardReadsOnlyWhatItShows() {
        assertThat(due(of(SensorItem.TEMP_SYSTEM, SensorItem.TEMP_DMD, SensorItem.TOF, SensorItem.MOTION), 0, false)).containsExactly(SensorItem.TEMP_SYSTEM);
    }

    @Test
    void openingTheCardAgainDoesNotMeasureTheDistanceAgain() {
        Set<SensorItem> read = EnumSet.of(SensorItem.TOF, SensorItem.TEMP_SYSTEM);
        SignalBudget<SensorItem> b = new SignalBudget<>(read);
        assertThat(due(b, 0, true)).contains(SensorItem.TOF);
        SensorItems.again(read, b);
        assertThat(due(b, 5_000, true)).containsExactly(SensorItem.TEMP_SYSTEM);
        assertThat(due(b, 61_000, true)).contains(SensorItem.TOF);
    }
}

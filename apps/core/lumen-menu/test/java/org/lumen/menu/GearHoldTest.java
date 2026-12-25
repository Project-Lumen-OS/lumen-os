// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.menu.GearPress.Press.LONG;
import static org.lumen.menu.GearPress.Press.NONE;
import static org.lumen.menu.GearPress.Press.SHORT;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Presses of the gear key as the framework sends them (the first repeat after 400 ms, then every 50 ms), under both ways to tell a hold. */
final class GearHoldTest {
    private static final long HOLD = 800;
    private final GearPress atTheRepeat = new GearPress(), atTheEnd = new GearPress(HOLD);

    /** What a press that goes down at {@code down} and is let go after {@code held} was, and when that was told. */
    private static List<String> press(GearPress g, long down, long held, boolean canceled) {
        List<String> told = new ArrayList<>();
        add(told, g.down(0, down), 0);
        int repeat = 0;
        for (long at = 400; at <= held; at += 50) add(told, g.down(++repeat, down), at);
        add(told, g.up(down, down + held, canceled), held);
        return told;
    }

    private static void add(List<String> told, GearPress.Press p, long at) { if (p != NONE) told.add(p + " after " + at); }

    @Test void aShortPressIsToldWhenTheKeyGoesUp() {
        assertThat(press(atTheRepeat, 10_000, 120, false)).containsExactly("SHORT after 120");
        assertThat(press(atTheEnd, 10_000, 120, false)).containsExactly("SHORT after 120");
        assertThat(press(atTheEnd, 20_000, HOLD - 1, false)).containsExactly("SHORT after 799");
    }

    @Test void aHoldIsToldOnce() {
        assertThat(press(atTheRepeat, 10_000, 2_000, false)).containsExactly("LONG after 400");
        assertThat(press(atTheEnd, 10_000, 2_000, false)).containsExactly("LONG after 2000");
        assertThat(press(atTheRepeat, 20_000, 120, false)).containsExactly("SHORT after 120");
        assertThat(press(atTheEnd, 20_000, 120, false)).containsExactly("SHORT after 120");
    }

    /** The remote went away while the key was down. */
    @Test void aCanceledPressIsNone() {
        assertThat(press(atTheRepeat, 10_000, 120, true)).isEmpty();
        assertThat(press(atTheEnd, 10_000, 120, true)).isEmpty();
        assertThat(press(atTheEnd, 20_000, 900, true)).isEmpty();
        assertThat(atTheRepeat.up(10_000, 10_200, false)).isEqualTo(NONE);
    }

    @Test void aPressThatBeganElsewhereIsNone() {
        for (GearPress g : new GearPress[] {atTheRepeat, atTheEnd}) {
            assertThat(g.down(5, 400)).isEqualTo(NONE);
            assertThat(g.up(400, 1_500, false)).isEqualTo(NONE);
            g.down(0, 500);
            assertThat(g.down(1, 499)).isEqualTo(NONE);
            assertThat(g.up(499, 600, false)).isEqualTo(NONE);
            assertThat(g.up(500, 700, false)).isEqualTo(NONE);                  // that UP ended the press
        }
    }

    /** The eye protection covered the picture in the middle of a press. */
    @Test void aForgottenPressIsNoneAndTheNextOneCounts() {
        atTheRepeat.down(0, 900);
        atTheRepeat.reset();
        assertThat(atTheRepeat.down(1, 900)).isEqualTo(NONE);
        assertThat(atTheRepeat.up(900, 1_000, false)).isEqualTo(NONE);
        atTheRepeat.down(0, 1_100);
        assertThat(atTheRepeat.down(1, 1_100)).isEqualTo(LONG);
        atTheRepeat.reset();
        assertThat(press(atTheRepeat, 2_000, 100, false)).containsExactly("SHORT after 100");
    }

    @Test void theRemotesOwnReportOfAHoldComesWhereTheHoldComes() {
        assertThat(atTheRepeat.hold(true, false, 10_000)).isEqualTo(LONG);
        assertThat(atTheRepeat.hold(false, true, 10_050)).isEqualTo(NONE);
        assertThat(atTheEnd.hold(true, false, 10_000)).isEqualTo(NONE);
        assertThat(atTheEnd.hold(false, true, 10_050)).isEqualTo(LONG);
    }

    /** Some remotes report one hold as a held gear and as their own key: a menu that opens would close again. */
    @Test void aHoldThatIsReportedBothWaysCountsOnce() {
        assertThat(press(atTheEnd, 10_000, 1_000, false)).containsExactly("LONG after 1000");
        assertThat(atTheEnd.hold(false, true, 11_020)).isEqualTo(NONE);
        assertThat(atTheEnd.hold(false, true, 11_000 + GearPress.ONCE_MS)).isEqualTo(LONG);
        assertThat(press(atTheEnd, 12_250, 900, false)).isEmpty();
        assertThat(press(atTheEnd, 15_000, 900, false)).containsExactly("LONG after 900");
        assertThat(press(atTheEnd, 15_950, 100, false)).containsExactly("SHORT after 100");
    }
}

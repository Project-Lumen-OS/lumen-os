// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The 15 seconds of the power menu's Power off, and which items a menu has. */
final class PowerCountdownTest {
    private final PowerCountdown count = new PowerCountdown();

    @Test
    void itReads15To0AndPowersOffASecondLater() {
        assertThat(count.start(true, false)).isTrue();
        List<Integer> shown = new ArrayList<>(List.of(count.left()));
        while (!count.tick()) shown.add(count.left());
        assertThat(shown).containsExactly(15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0).inOrder();
        assertThat(count.running()).isFalse();
        assertThat(count.tick()).isFalse();
    }

    @Test
    void itDoesNotRunOnAnotherTileOrWithASleepTimer() {
        assertThat(count.start(false, false)).isFalse();
        assertThat(count.start(true, true)).isFalse();
        assertThat(count.tick()).isFalse();
    }

    @Test
    void theFocusThatLeavesPowerOffStopsItForThisShow() {
        count.start(true, false);
        for (int i = 0; i < 3; i++) count.tick();
        assertThat(count.focusChanged(true)).isFalse();
        assertThat(count.left()).isEqualTo(12);
        assertThat(count.focusChanged(false)).isTrue();
        assertThat(count.focusChanged(true)).isFalse();
        assertThat(count.running()).isFalse();
        assertThat(count.start(true, false)).isTrue();
        assertThat(count.left()).isEqualTo(15);
    }

    @Test
    void theMenuClosingStopsIt() {
        count.start(true, false);
        count.stop();
        for (int i = 0; i < 30; i++) assertThat(count.tick()).isFalse();
    }

    @Test
    void theMenuHasTheItemsOfTheModelInTheStockOrder() {
        assertThat(PowerItem.offered(f -> true)).containsExactly(PowerItem.SCREEN_OFF, PowerItem.SLEEP, PowerItem.POWER_OFF,
                PowerItem.RESTART, PowerItem.SLEEP_TIMER).inOrder();
        assertThat(PowerItem.offered(EnumSet.of(FeatureId.SETTINGS_SLEEP_TIMER)::contains)).containsExactly(PowerItem.SLEEP,
                PowerItem.POWER_OFF, PowerItem.RESTART, PowerItem.SLEEP_TIMER).inOrder();
        assertThat(PowerItem.offered(f -> false)).containsExactly(PowerItem.SLEEP, PowerItem.POWER_OFF, PowerItem.RESTART).inOrder();
    }
}

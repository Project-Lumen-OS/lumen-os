// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The calls of the row Game mode in the order of stock DisplayManager.setGameMode. */
public final class GameSwitchTest {
    private final GameVendor vendor = new GameVendor(new GameVendor.Lane());

    @Test
    void offIsManualAndNotRunning() throws Exception {
        assertThat(GameSwitch.set(vendor, GameState.OFF)).isTrue();
        assertThat(vendor.calls()).containsExactly("type=manual", "game=off").inOrder();
    }

    @Test
    void onSendsTheSpeedOfTheVendorAgainFirst() throws Exception {
        vendor.has.put("speed", GameState.BASIC_HFR);
        assertThat(GameSwitch.set(vendor, GameState.ON)).isTrue();
        assertThat(vendor.calls()).containsExactly("speed?", "speed=1", "type=manual", "game=on").inOrder();
    }

    @Test
    void aSpeedThatIsNoneIsNotSent() throws Exception {
        vendor.has.put("speed", 9);
        assertThat(GameSwitch.set(vendor, GameState.ON)).isTrue();
        assertThat(vendor.writes()).containsExactly("type=manual", "game=on").inOrder();
    }

    @Test
    void autoIsTheTypeAlone() throws Exception {
        assertThat(GameSwitch.set(vendor, GameState.AUTO)).isTrue();
        assertThat(vendor.calls()).containsExactly("type=auto");
    }

    @Test
    void aNoOfTheVendorIsToldAfterAllCalls() throws Exception {
        vendor.yes = false;
        assertThat(GameSwitch.set(vendor, GameState.OFF)).isFalse();
        assertThat(vendor.calls()).containsExactly("type=manual", "game=off").inOrder();
        assertThrows(IllegalArgumentException.class, () -> GameSwitch.set(vendor, GameState.UNKNOWN));
        assertThat(vendor.calls()).isEmpty();
    }

    @Test
    void aNoToOneOfTheCallsIsANo() throws Exception {
        for (String call : new String[] {"type", "game"}) {
            vendor.refuses.clear();
            vendor.refuses.add(call);
            for (int mode : new int[] {GameState.OFF, GameState.ON}) {
                assertThat(GameSwitch.set(vendor, mode)).isFalse();
                assertThat(vendor.writes()).containsAtLeast("type=manual", mode == GameState.ON ? "game=on" : "game=off").inOrder();
            }
        }
        vendor.refuses.add("type");
        assertThat(GameSwitch.set(vendor, GameState.AUTO)).isFalse();
    }
}

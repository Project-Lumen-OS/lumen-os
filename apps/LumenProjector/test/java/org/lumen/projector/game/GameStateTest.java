// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The vendor's getGameModeProp {state, type, option} in words. */
public final class GameStateTest {
    private static int mode(int state, int type) { return GameState.mode(GameState.of(new int[] {state, type, 1}, 1)); }

    @Test
    void theRowShowsOffOnAndAuto() {
        assertThat(mode(1, 0)).isEqualTo(GameState.OFF);
        assertThat(mode(0, 0)).isEqualTo(GameState.ON);
        assertWithMessage("Auto stays Auto while the game mode runs").that(mode(0, 1)).isEqualTo(GameState.AUTO);
        assertThat(mode(1, 1)).isEqualTo(GameState.AUTO);
    }

    @Test
    void runningIsTheStateWithEitherType() {
        assertThat(GameState.running(new int[] {0, 0, 3})).isTrue();
        assertThat(GameState.running(new int[] {0, 1, 0})).isTrue();
        assertThat(GameState.running(new int[] {1, 1, 0})).isFalse();
        GameState auto = GameState.of(new int[] {1, 1, 2});
        assertThat(auto.running).isFalse();
        assertThat(auto.auto).isTrue();
        assertThat(auto.option).isEqualTo(2);
    }

    @Test
    void anythingElseIsUnknownAndNeverOff() {
        for (int[] prop : new int[][] {null, {}, {0}, {0, 0}, {2, 0, 1}, {-1, 0, 1}, {0, 2, 1}}) {
            assertThat(GameState.of(prop)).isNull();
            assertThat(GameState.mode(GameState.of(prop))).isEqualTo(GameState.UNKNOWN);
            assertThat(GameState.running(prop)).isFalse();
        }
    }

    @Test
    void anAnswerOfAnotherInputDoesNotFitItsOption() {
        int[] prop = {0, 0, 2};
        assertThat(GameState.of(prop, 2)).isNotNull();
        assertThat(GameState.of(prop, 1)).isNull();
        assertWithMessage("the option could not be read").that(GameState.of(prop, -1)).isNull();
    }

    @Test
    void topSpeedKeepsTheHalfWithTheHighFrameRate() {
        assertThat(GameState.withTopSpeed(GameState.BASIC, true)).isEqualTo(GameState.TOP);
        assertThat(GameState.withTopSpeed(GameState.TOP, true)).isEqualTo(GameState.TOP);
        assertThat(GameState.withTopSpeed(GameState.BASIC_HFR, true)).isEqualTo(GameState.TOP_HFR);
        assertThat(GameState.withTopSpeed(GameState.TOP_HFR, false)).isEqualTo(GameState.BASIC_HFR);
        assertThat(GameState.withTopSpeed(GameState.BASIC_HFR, false)).isEqualTo(GameState.BASIC_HFR);
        assertThat(GameState.withTopSpeed(GameState.TOP, false)).isEqualTo(GameState.BASIC);
    }
}

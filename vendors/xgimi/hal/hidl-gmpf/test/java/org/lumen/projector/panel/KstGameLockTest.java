// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** The manual keystone is refused only while a game really runs at top speed over HDMI, not because that speed is stored. */
public final class KstGameLockTest {
    private static final int AI_PICTURE = 10, GAME_PICTURE = 4;

    @Test void topSpeedRefusesWhileTheGameRuns() {
        for (int speed : new int[] {2, 3}) {
            assertWithMessage("speed %s, a game", speed).that(KstGameLock.refuse(speed, true, true, null)).isTrue();
            assertWithMessage("speed %s, no game", speed).that(KstGameLock.refuse(speed, true, false, null)).isFalse();
            assertWithMessage("speed %s, no game, another picture", speed).that(KstGameLock.refuse(speed, true, false, AI_PICTURE)).isFalse();
            assertWithMessage("speed %s, the picture of the game", speed).that(KstGameLock.refuse(speed, true, false, GAME_PICTURE)).isTrue();
            assertWithMessage("speed %s, nobody knows", speed).that(KstGameLock.refuse(speed, true, null, null)).isTrue();
            assertWithMessage("speed %s, not on HDMI", speed).that(KstGameLock.refuse(speed, false, true, GAME_PICTURE)).isFalse();
        }
    }

    @Test void theOtherSpeedsNeverRefuse() {
        for (int speed : new int[] {0, 1, 7}) {
            assertWithMessage("speed %s, a game", speed).that(KstGameLock.refuse(speed, true, true, GAME_PICTURE)).isFalse();
            assertWithMessage("speed %s, nobody knows", speed).that(KstGameLock.refuse(speed, true, null, null)).isFalse();
        }
        assertWithMessage("2 is a top speed").that(KstGameLock.isTopSpeed(2)).isTrue();
        assertWithMessage("1 is none").that(KstGameLock.isTopSpeed(1)).isFalse();
    }
}

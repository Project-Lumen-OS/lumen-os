// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** When a tile of Lumen Home is not run: in the lamp-only standby, and Sleep right after the key that ended it. */
public final class TileActionTest {
    private static final long NEVER = Long.MAX_VALUE;

    /** The Z9X HB of the device test: OK woke it, and 357 ms later the same OK came as a press of the Sleep tile. */
    @Test
    public void thePressThatWokeTheProjectorDoesNotPutItToSleepAgain() {
        for (String tile : new String[] {TileAction.SLEEP, TileAction.SLEEP_TIMER}) {
            assertThat(TileAction.refused(tile, false, 357)).isNotNull();
            assertThat(TileAction.refused(tile, false, TileAction.WAKE_GUARD_MS)).isNull();
            assertThat(TileAction.refused(tile, false, NEVER)).isNull();
        }
    }

    @Test
    public void theOtherTilesAndThePagesOfTheMenuNeedNoGuard() {
        assertThat(TileAction.refused(TileAction.AUTOFOCUS, false, 0)).isNull();
        assertThat(TileAction.refused(TileAction.RECENTS, false, 0)).isNull();
        assertThat(TileAction.refused(null, false, 0)).isNull();
    }

    @Test
    public void nothingRunsInTheStandby() {
        for (String tile : new String[] {null, TileAction.AUTOFOCUS, TileAction.SLEEP, TileAction.SLEEP_TIMER, TileAction.RECENTS}) {
            assertThat(TileAction.refused(tile, true, NEVER)).isNotNull();
        }
    }
}

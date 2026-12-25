// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;

/**
 * The game mode just set: the vendor answers the old one until it has applied the picture again (about 4 s), so the row shows
 * what was chosen until it agrees, for {@value #WAIT_MS} ms at most. Any thread.
 */
final class GamePending {
    private static final long WAIT_MS = 10_000;

    private int mode = Snapshot.NONE;
    private long until;

    synchronized void mode(int chosen) {
        mode = chosen;
        until = SystemClock.uptimeMillis() + WAIT_MS;
    }

    /** Puts into a read what still waits; what the vendor agrees with waits no longer. */
    synchronized void show(Snapshot in) {
        if (!in.onHdmi() || in.gameMode == null) return;
        if (mode >= 0 && mode != in.gameMode && SystemClock.uptimeMillis() < until) in.pendingGame = mode;
        else mode = Snapshot.NONE;
    }
}

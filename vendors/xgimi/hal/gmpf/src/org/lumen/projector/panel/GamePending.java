// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;

/**
 * The game mode and the speed just set: the vendor answers the old ones until it has applied the picture again (about 4 s), so
 * the rows show what was chosen until it agrees, for {@value #WAIT_MS} ms at most. Any thread.
 */
final class GamePending {
    static final long WAIT_MS = 10_000;

    private int mode = Snapshot.NONE;
    private Integer speed;
    private long modeUntil, speedUntil;

    synchronized void mode(int chosen) {
        mode = chosen;
        modeUntil = SystemClock.uptimeMillis() + WAIT_MS;
    }

    synchronized void speed(int chosen) {
        speed = chosen;
        speedUntil = SystemClock.uptimeMillis() + WAIT_MS;
    }

    /** Puts into a read what still waits; what the vendor agrees with waits no longer. */
    synchronized void show(Snapshot in) {
        long now = SystemClock.uptimeMillis();
        if (in.onHdmi() && in.gameMode != null) {
            if (mode >= 0 && mode != in.gameMode && now < modeUntil) in.pendingGame = mode;
            else mode = Snapshot.NONE;
        }
        if (in.gameOption != null) {
            if (speed != null && !speed.equals(in.gameOption) && now < speedUntil) in.pendingSpeed = speed;
            else speed = null;
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.game.GameLane;
import org.lumen.projector.game.GameWrites;

/** The one {@link GameWrites} of an MT9681 projector's process, on the thread "lumen-hal". */
final class X50Game {
    private static final String TAG = "LumenGame";
    private static GameWrites sWrites;

    private X50Game() {}

    static synchronized GameWrites writes() {
        if (sWrites == null) sWrites = new GameWrites(new Lane(), X50GameSteps.steps());
        return sWrites;
    }

    private static final class Lane implements GameLane {
        @Override public void post(String what, long ms, Job job, Runnable lost) {
            HalThread.postDelayed(what, g -> {
                try {
                    job.run(g);
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms);
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }
    }
}

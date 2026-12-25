// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.Hal;

/** The one {@link GameWrites} of a gmpf projector's process, on the thread "lumen-hal" with the steps of its family. */
public final class GmpfGame {
    private static final String TAG = "LumenGame";
    private static GameWrites sWrites;

    private GmpfGame() {}

    public static synchronized GameWrites writes(Context c) {
        if (sWrites == null) sWrites = new GameWrites(new Lane(c.getApplicationContext()), Family.gameSteps());
        return sWrites;
    }

    private static final class Lane implements GameLane {
        private final Context app;

        Lane(Context app) { this.app = app; }

        @Override public void post(String what, long ms, Job job, Runnable lost) {
            boolean queued = Hal.runDelayed((g, g2) -> {
                try {
                    job.run(new GmpfGameHal(app, g, g2));
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms, lost);
            if (!queued) lost.run();
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }
    }
}

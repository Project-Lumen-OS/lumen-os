// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.utils;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GmpfClient;

/** Z9X HAL reads the menu sections check right before a write (HAL thread). */
public final class Z9xHalReads {
    private static final String TAG = "LumenFeatures";
    private static final long GAME_OPTION_WAIT_MS = 6_000, GAME_OPTION_POLL_MS = 100;

    private Z9xHalReads() {}

    public static boolean dolbyVision(GmpfClient g) {
        try { return g.getHdrType() == GmpfClient.HDR_DOLBY_VISION; } catch (Throwable t) { return false; }
    }

    public static boolean threeD(GmpfClient g) throws Exception {
        return g.getCurrent3DFormat() != 1 || g.is3DTo2DEnabled();
    }

    /** 647 until it reads {@code want} or the wait is over. */
    public static GameModeOption waitGameOption(GmpfClient g, GameModeOption want) {
        long end = SystemClock.uptimeMillis() + GAME_OPTION_WAIT_MS;
        GameModeOption now = null;
        while (true) {
            try { now = g.getGameModeOption(); } catch (Throwable t) { Log.w(TAG, "647: " + t); }
            if (now == want || SystemClock.uptimeMillis() >= end) return now;
            SystemClock.sleep(GAME_OPTION_POLL_MS);
        }
    }
}

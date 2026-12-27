// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.util.Log;

import org.lumen.hdmi.TvEvents;
import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfBase;

/** The TV events (lumen-hdmi TvEvents) of the projectors with the gmpf HAL: IGmpf 702, HB GmTvManager 1. */
public final class GmpfTvEvents {
    private static final String TAG = "LumenTvEvents";
    /** Without the callback no part hears of a signal, a picture mode or the eARC link until the next connection, so a refusal is not the end. */
    private static final int TRIES = 10;
    private static final long AGAIN_MS = 3_000;

    /** The last connection: a try for the one before it has nothing to do any more. */
    private static volatile Object sConnection;

    private GmpfTvEvents() {}

    /** App start, before the parts that need the events: the vendor gets the callback after every connect of the HAL. */
    public static void install() {
        Hal.addConnectedListener(() -> {
            Object now = new Object();
            sConnection = now;
            Hal.run((g, g2) -> register(g, now, TRIES));
        });
    }

    private static void register(GmpfBase<?> g, Object connection, int left) {
        if (connection != sConnection || !g.hasTvListener()) return;
        try {
            g.setTvListener(TvEvents::dispatch);
            Log.i(TAG, "GmTvManager event callback registered");
        } catch (Exception e) {
            Log.w(TAG, "GmTvManager event callback: " + e + ", tries left: " + left);
            if (left > 0) Hal.runDelayed((again, g2) -> register(again, connection, left - 1), AGAIN_MS);
        }
    }
}

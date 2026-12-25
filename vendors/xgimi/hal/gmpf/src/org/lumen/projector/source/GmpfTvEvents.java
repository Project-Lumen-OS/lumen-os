// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.util.Log;

import org.lumen.hdmi.TvEvents;
import org.lumen.projector.Hal;

/** The TV events (lumen-hdmi TvEvents) of the projectors with the gmpf HAL: IGmpf 702, HB GmTvManager 1. */
public final class GmpfTvEvents {
    private static final String TAG = "LumenTvEvents";

    private GmpfTvEvents() {}

    /** App start, before the parts that need the events: the vendor gets the callback after every connect of the HAL. */
    public static void install() {
        Hal.addConnectedListener(() -> Hal.run((g, g2) -> {
            if (!g.hasTvListener()) return;
            g.setTvListener(TvEvents::dispatch);
            Log.i(TAG, "GmTvManager event callback registered");
        }));
    }
}

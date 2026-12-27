// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.util.Log;

import org.lumen.hdmi.TvEvents;
import org.lumen.projector.VendorCallback;

/** The TV events (lumen-hdmi TvEvents) of the projectors with the gmpf HAL: IGmpf 702, HB GmTvManager 1. */
public final class GmpfTvEvents {
    private static final String TAG = "LumenTvEvents";

    private GmpfTvEvents() {}

    /** App start, before the parts that need the events. */
    public static void install() {
        VendorCallback.keep(TAG, "the callback for the TV events", (g, g2) -> {
            if (!g.hasTvListener()) return;
            g.setTvListener(TvEvents::dispatch);
            Log.i(TAG, "GmTvManager event callback registered");
        });
    }
}

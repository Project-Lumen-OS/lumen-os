// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;

import org.lumen.projector.VendorCallback;

/**
 * The heat events (power/HeatEvents) of the projectors with the gmpf HAL: IGmpf 432 and 440, HB TemperatureManager 1. The guard over the heat is the vendor's own on all of them. Lumen only
 * listens, and sends it no fan mode, no light and no limit.
 */
public final class GmpfHeat {
    private GmpfHeat() {}

    /** The start of the process, before the vendor is connected: also while the user has not unlocked the projector yet, and in the first setup. */
    public static void install(Context app) {
        HeatEvents.install(app);
        VendorCallback.insist(HeatLog.TAG, "the callback for the heat events", (g, g2) -> {
            if (!g.hasTemperatureListener()) {
                HeatEvents.missing("this firmware has no such callback");
                return;
            }
            try {
                g.setTemperatureListener(HeatEvents::heard);
                HeatEvents.registered();
            } catch (Exception e) {
                HeatEvents.missing(String.valueOf(e));
                throw e;                                             // the callback is given again
            }
        });
    }
}

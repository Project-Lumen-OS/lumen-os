// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;

import org.lumen.projector.Hal;

/** {@link VendorHalt} on the gmpf interface: goToSleep(mode, 0), then goToSleep(mode, 1). For a family whose stock shutdown somebody has read. */
public final class GmpfHalt {
    private GmpfHalt() {}

    public static void install(Context app) { VendorHalt.install(app, GmpfHalt::halt, true); }

    private static void halt(boolean restart, VendorHalt.Answer answer) {
        Runnable nobody = () -> answer.done("the vendor is not connected");
        if (!Hal.runDelayed((g, g2) -> {
            String fault = null;
            try {
                if (g.hasStrPrepareSleep()) g.haltSleep(restart);
                else fault = "this firmware has no such call";
            } catch (Exception e) {
                fault = e.toString();
            }
            answer.done(fault);
        }, 0, nobody)) nobody.run();
    }
}

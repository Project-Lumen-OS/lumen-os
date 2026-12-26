// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.home.FirstSetupRescue;
import org.lumen.projector.home.LauncherSwitcher;
import org.lumen.projector.mem.MemoryGuard;

/**
 * What every projector app does with Android itself once per boot, after the user unlocked: the recent apps start empty and
 * the long press of Home belongs to them ({@link MemoryGuard}), a first setup that was cut short goes on
 * ({@link FirstSetupRescue}), the chosen home screen is the one that Android has
 * ({@link LauncherSwitcher#ensure}), and Google's Cast receiver, which cannot work here, is off ({@link CastOff}). Nothing
 * of it asks the projector's hardware.
 */
public final class AndroidBoot {
    private static final String TAG = "LumenProjector";

    private AndroidBoot() {}

    public static void run(Context c, String why) {
        Context app = c.getApplicationContext();
        step("memory", () -> MemoryGuard.onBoot(app, why));
        step("first setup", () -> FirstSetupRescue.atBoot(app));
        step("home screen", () -> LauncherSwitcher.ensure(app));
        step("Cast receiver", () -> CastOff.install(app));
    }

    private static void step(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.e(TAG, "after the boot: " + what, t);
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Family;

import java.util.Objects;

/**
 * "Restart when I turn the projector off" of an update that waits for a restart: the next sleep of this boot becomes one
 * ({@link StandbyController}), and the boot after it stays dark. Kept over a restart of the app; whoever has restarted the
 * projector since has what it was for.
 */
final class UpdateRestart {
    private static final String PREFS = "lumen_power", ASKED = "ota_reboot_when_off", BOOT = "ota_reboot_when_off_boot";

    private UpdateRestart() {}

    static void ask(Context app, boolean when) {
        prefs(app).edit().putBoolean(ASKED, when).putString(BOOT, Family.bootId()).apply();
        Log.i("LumenPower", "update: restart when turned off = " + when);
    }

    /** The next sleep is a restart. */
    static boolean pending(Context app) {
        try {
            return asked(prefs(app));
        } catch (Throwable t) {
            return false;
        }
    }

    /** As {@link #pending}, and it is done with. */
    static boolean take(Context app) {
        try {
            SharedPreferences p = prefs(app);
            if (!p.getBoolean(ASKED, false)) return false;
            boolean now = asked(p);
            p.edit().putBoolean(ASKED, false).commit();
            return now;
        } catch (Throwable t) {
            Log.w("LumenPower", "restart when turned off: " + t);
            return false;
        }
    }

    /** Asked for, and in this boot. A request without a boot is from an older app. */
    private static boolean asked(SharedPreferences p) {
        return p.getBoolean(ASKED, false) && Objects.equals(Family.bootId(), p.getString(BOOT, ""));
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}

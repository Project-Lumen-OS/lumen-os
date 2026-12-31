// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.projector.panel.BootMark;

/**
 * The light level that the user chose last, over a restart of the projector: the vendor begins each boot with the light that its own system had,
 * and the stock sets the stored level at every start. What the guard or a screensaver made of it is never written here.
 */
public final class LightWish {
    private static final String PREFS = "jmgo_light_wish", BOOT = "boot", LEVEL = "level";

    private final SharedPreferences prefs;
    private final String boot;

    public LightWish(Context c) { this(c, BootMark.bootId()); }

    LightWish(Context c, String boot) {
        prefs = c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.boot = boot;
    }

    public void chosen(int level) { prefs.edit().putInt(LEVEL, level).putString(BOOT, boot).apply(); }

    /** The level that this boot has not had yet; 0 for none, and for a boot without a name, which could not be told from the next start of the app. */
    int due() { return boot.isEmpty() || boot.equals(prefs.getString(BOOT, "")) ? 0 : prefs.getInt(LEVEL, 0); }

    void done() { prefs.edit().putString(BOOT, boot).apply(); }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.projector.Marks;
import org.lumen.projector.panel.BootMark;

/** The light that the projector had when this app looked first in this boot, on disk with the boot, so that a restart of the app keeps it. */
public final class FirstLight implements DlpBrightness.Boot {
    private static final String PREFS = "jmgo_light", BOOT = "boot", CURRENTS = "currents";

    private final SharedPreferences prefs;
    private final String boot;

    public FirstLight(Context c) { this(c, BootMark.bootId()); }

    FirstLight(Context c, String boot) {
        prefs = c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.boot = boot;
    }

    /** Null too when this boot has no name: then every start of the app begins with the light of that moment. */
    @Override public String first() { return !boot.isEmpty() && boot.equals(prefs.getString(BOOT, "")) ? prefs.getString(CURRENTS, null) : null; }

    /** At once: the first write of a level may follow, and a process that dies between them must find it. */
    @Override public boolean keep(String currents) {
        return boot.isEmpty() || Marks.keep(prefs, e -> e.putString(BOOT, boot).putString(CURRENTS, currents), BOOT, CURRENTS);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Lumen OS.
 */
package org.lumen.tvinput;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The source the projector opens at power-on, as the stock signal settings of the Z9X and the HB offer it (newsettings
 * SignalRepository.getSupportBootSignalSourceList, SignalManager.setBootSourcePro, persist.sys.hdmi.bootsource):
 * 0 the home screen, 1 HDMI 1, 2 HDMI 2. Stock XRMService BootControlService applies it at power-on and on every
 * wake from sleep (HdmiWatcher). Kept in this app's own preferences (the lumen_hdmi file of Prefs). The old Lumen check box "open HDMI at
 * power-on" (Prefs.OPEN_ON_BOOT) is moved over once: on, it becomes the port of the last input used, else HDMI 1.
 * The retired Projector settings row is imported once from its read-only provider method. An existing HDMI port in
 * this store wins. A saved Home from before the migration is indistinguishable from the old watcher's automatic
 * default, so a valid projector port wins over that default. An explicit new choice always wins.
 */
final class BootSource {
    static final String KEY = "boot_source";
    static final int HOME = 0;
    private static final String PROJECTOR_IMPORTED = "projector_boot_source_imported";

    private BootSource() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
    }

    /** 0 home, or an HDMI port number. */
    static int get(Context c) {
        try {
            SharedPreferences p = sp(c);
            Integer old = null;
            if (!p.getBoolean(PROJECTOR_IMPORTED, false)) old = HdmiInputs.projectorLegacyBootSource(c);
            // Do not hold our lock across the projector IPC. Recheck under the lock against a concurrent menu write.
            synchronized (BootSource.class) {
                boolean saved = p.contains(KEY);
                int v = Math.max(HOME, p.getInt(KEY, HOME));
                if (!saved && Prefs.get(c, Prefs.OPEN_ON_BOOT)) {
                    int port = HdmiInputs.portOf(HdmiInputs.info(c, Prefs.getString(c, Prefs.LAST_INPUT)));
                    v = port > 0 ? port : 1;
                }
                if (old != null && !p.getBoolean(PROJECTOR_IMPORTED, false)) {
                    if (v == HOME && (old == 1 || old == 2)) v = old;
                    p.edit().putInt(KEY, v).putBoolean(PROJECTOR_IMPORTED, true).apply();
                } else if (!saved) {
                    p.edit().putInt(KEY, v).apply();
                }
                return v;
            }
        } catch (RuntimeException e) {
            return HOME;
        }
    }

    static synchronized boolean set(Context c, int value) {
        try {
            sp(c).edit().putInt(KEY, Math.max(HOME, value)).putBoolean(PROJECTOR_IMPORTED, true).apply();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}

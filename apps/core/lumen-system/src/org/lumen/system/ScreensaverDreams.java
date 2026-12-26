// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.Manifest;
import android.app.DreamManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

/**
 * The Android side of {@link ScreensaverShow}: which dreams are installed, their own names, the active one
 * (Settings.Secure screensaver_components) and the write (DreamManager.setActiveDream, else the setting itself). Writing needs WRITE_DREAM_STATE or WRITE_SECURE_SETTINGS (the projector apps run as
 * system or platform).
 */
public final class ScreensaverDreams {
    private static final String TAG = "LumenSystem";
    /** Settings.Secure.SCREENSAVER_COMPONENTS (@hide; the literal name of Settings.java, Lineage 21). */
    static final String COMPONENTS = "screensaver_components";

    private ScreensaverDreams() { }

    /** An enabled service the system may bind as a dream (DreamManagerService validates the same). */
    public static boolean installed(Context c, String flat) {
        ComponentName cn = flat == null ? null : ComponentName.unflattenFromString(flat);
        if (cn == null) return false;
        try {
            ServiceInfo si = c.getPackageManager().getServiceInfo(cn, 0);
            return si != null && Manifest.permission.BIND_DREAM_SERVICE.equals(si.permission);
        } catch (Exception e) {                               // NameNotFoundException: not installed, or disabled
            return false;
        }
    }

    /** A dream's name as TvSettings lists it (its own label, in the current language), null when it has none. */
    public static CharSequence label(Context c, String flat) {
        ComponentName cn = flat == null ? null : ComponentName.unflattenFromString(flat);
        if (cn == null) return null;
        try {
            CharSequence l = c.getPackageManager().getServiceInfo(cn, 0).loadLabel(c.getPackageManager());
            return l == null || l.length() == 0 ? null : l;
        } catch (Exception e) {                               // not installed / disabled
            return null;
        }
    }

    /** The Show choices this unit has: ScreensaverShow's, each while its dream is installed. */
    public static List<String> options(Context c) {
        return ScreensaverShow.options(c.getPackageName(), flat -> installed(c, flat));
    }

    /** Settings.Secure screensaver_components, null when it cannot be read. */
    public static String active(Context c) {
        try {
            return Settings.Secure.getString(c.getContentResolver(), COMPONENTS);
        } catch (Throwable t) {
            Log.w(TAG, "screensaver components: " + t);
            return null;
        }
    }

    /** The Show token of the active dream, null for another dream or none. */
    public static String get(Context c) {
        return ScreensaverShow.token(active(c));
    }

    /** Makes the dream of a Show token the active one, then the read; false for a token no installed dream has. */
    public static boolean set(Context c, String token) {
        String flat = ScreensaverShow.dream(token, c.getPackageName());
        if (flat == null || !installed(c, flat)) return false;
        return activate(c, flat) && token.equals(get(c));
    }

    /** Makes {@code flat} the active dream: DreamManager.setActiveDream (WRITE_DREAM_STATE), else the setting. */
    public static boolean activate(Context c, String flat) {
        ComponentName cn = flat == null ? null : ComponentName.unflattenFromString(flat);
        if (cn == null) return false;
        try {
            DreamManager dm = c.getSystemService(DreamManager.class);
            if (dm != null) {
                dm.setActiveDream(cn);
                Log.i(TAG, "active dream -> " + cn.flattenToShortString());
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "setActiveDream: " + t + " (falling back to Settings)");
        }
        try {
            boolean ok = Settings.Secure.putString(c.getContentResolver(), COMPONENTS, cn.flattenToString());
            Log.i(TAG, "screensaver_components -> " + cn.flattenToShortString() + ": " + ok);
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "screensaver_components: " + t);
            return false;
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import org.lumen.system.ScreensaverDreams;

/**
 * The defaults that earlier images of the gmpf families (Z9X, RS 20, HB) left behind, replaced once ({@link DreamDefaults}). The other
 * families never had one of the projector app's own: there Lumen Home's Gallery is the default of a new projector by itself.
 */
public final class DreamDefaultsOnce {
    private static final String TAG = "LumenDream";
    private static final String SCREENSAVER_COMPONENTS = "screensaver_components";

    private static final String K_DEFAULTS = "dream_defaults_v1";
    /** The living sky as the screensaver default, once (also on upgraded projectors). */
    private static final String K_DEFAULTS_V2 = "dream_defaults_v2";
    /** The Gallery as the screensaver default, once (the sky is an earlier default now). */
    private static final String K_DEFAULTS_V3 = "dream_defaults_v3";
    /** IdleOwner's saved choice (its private K_SAVED, same prefs file): what "screensaver on" brings back. */
    private static final String K_IDLE_SAVED = "dream_saved_components";

    private DreamDefaultsOnce() {}

    /**
     * SystemFixes.onBoot (BOOT_COMPLETED), once per data partition (the markers): Lumen Home's Gallery becomes the active screensaver
     * while none is chosen or only a default of an earlier image is ({@link DreamDefaults}). A choice of the user is kept, and the
     * marker keeps every later one. The switch stays as it was: off stays off, and what it brings back becomes the Gallery. An image
     * without the Gallery gets the clock while none is chosen. Every decision is logged ("defaults: ...").
     */
    public static void apply(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Screensaver.worker().post(() -> {
            try {
                SharedPreferences p = Screensaver.prefs(app);
                boolean v1 = p.getBoolean(K_DEFAULTS, false), v3 = p.getBoolean(K_DEFAULTS_V3, false);
                if (v1 && v3) return;
                boolean ok = v3 || applyDreamDefault(app, p);
                if (ok) p.edit().putBoolean(K_DEFAULTS, true).putBoolean(K_DEFAULTS_V2, true).putBoolean(K_DEFAULTS_V3, true).commit();
            } catch (Throwable t) {
                Log.w(TAG, "defaults: " + t + " (retried on the next boot)");
            }
        });
    }

    /** lumen-lamp. The first step of {@link #apply}; false = a write failed, tried again next boot. */
    private static boolean applyDreamDefault(Context app, SharedPreferences p) {
        ContentResolver cr = app.getContentResolver();
        String comps = Settings.Secure.getString(cr, SCREENSAVER_COMPONENTS);
        boolean gallery = ScreensaverDreams.installed(app, DreamDefaults.GALLERY);
        // IdleOwner.install (App.onCreate) ran its enforce on this thread before BOOT_COMPLETED
        boolean off = IdleOwner.isUserOff() || p.getBoolean(IdleOwner.K_USER_OFF, false) || DreamDefaults.isIdle(comps);
        if (off) {
            String saved = p.getString(K_IDLE_SAVED, "");
            if (DreamDefaults.savedToDefault(saved, gallery)) {
                boolean ok = p.edit().putString(K_IDLE_SAVED, DreamDefaults.GALLERY).commit();
                Log.i(TAG, "defaults: screensaver off, kept off; it returns as the gallery (saved " + saved + "): " + ok);
                return ok;
            }
            Log.i(TAG, "defaults: screensaver off, kept off; saved choice " + saved + " kept (gallery installed: " + gallery + ")");
            return true;
        }
        switch (DreamDefaults.active(comps, gallery)) {
            case DEFAULT: {
                boolean ok = ScreensaverDreams.activate(app, DreamDefaults.GALLERY);
                Log.i(TAG, "defaults: screensaver on, stays on; " + comps + " (unset or an earlier default) -> gallery: " + ok);
                return ok;
            }
            case CLOCK: {
                boolean ok = ScreensaverDreams.activate(app, DreamDefaults.CLOCK);
                Log.i(TAG, "defaults: screensaver unset and the gallery is not installed -> clock: " + ok);
                return ok;
            }
            case ALREADY:
                Log.i(TAG, "defaults: the gallery is already the screensaver (" + comps + ")");
                return true;
            default:
                Log.i(TAG, "defaults: screensaver " + comps + " kept (the user's choice"
                        + (gallery ? "" : ", or the gallery is not installed") + ")");
                return true;
        }
    }
}

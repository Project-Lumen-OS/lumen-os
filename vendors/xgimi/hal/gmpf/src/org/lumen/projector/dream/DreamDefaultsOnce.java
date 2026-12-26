// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.system.ScreensaverDreams;

/**
 * The defaults that earlier images of the gmpf families (Z9X, RS 20, HB) left behind, replaced once ({@link DreamDefaults}). The other
 * families never had one of the projector app's own: there Lumen Home's Gallery is the default of a new projector by itself.
 *
 * On the HB the stock default of the idle time is Never (def_screen_off_timeout 2147483647): an untouched Lumen default
 * (900000) becomes it once (marker hb_delay_stock_v1, {@link #applyStockDelayOnce}, Family.DREAM_DEFAULT_NEVER).
 */
public final class DreamDefaultsOnce {
    private static final String TAG = "LumenDream";
    private static final String SCREENSAVER_COMPONENTS = "screensaver_components";
    /** The Lumen default screen_off_timeout (15 min) an untouched unit still has. */
    private static final long LUMEN_DEFAULT_DELAY_MS = 900_000L;
    private static final String K_DELAY_STOCK = "hb_delay_stock_v1";

    private static final String K_DEFAULTS = "dream_defaults_v1";
    /** Lumen OS 1.0.1: the living sky as the screensaver default, once (also on upgraded projectors). */
    private static final String K_DEFAULTS_V2 = "dream_defaults_v2";
    /** The Gallery as the screensaver default, once (2026-12-07; the sky is an earlier default now). */
    private static final String K_DEFAULTS_V3 = "dream_defaults_v3";
    /** IdleOwner's saved choice (its private K_SAVED, same prefs file): what "screensaver on" brings back. */
    private static final String K_IDLE_SAVED = "dream_saved_components";

    private DreamDefaultsOnce() {}

    /**
     * SystemFixes.onBoot (BOOT_COMPLETED), once per data partition (the markers): Lumen Home's Gallery becomes the active screensaver
     * while none is chosen or only a default of an earlier image is ({@link DreamDefaults}). A choice of the user is kept, and the
     * marker keeps every later one. The switch stays as it was: off stays off, and what it brings back becomes the Gallery. An image
     * without the Gallery gets the clock while none is chosen. Then the idle time of the stock HB. Every decision is logged ("defaults: ...").
     */
    public static void apply(Context ctx) {
        final Context app = ctx.getApplicationContext();
        Screensaver.worker().post(() -> {
            try {
                SharedPreferences p = Screensaver.prefs(app);
                boolean v1 = p.getBoolean(K_DEFAULTS, false), v3 = p.getBoolean(K_DEFAULTS_V3, false);
                if (v1 && v3) {
                    if (Family.DREAM_DEFAULT_NEVER) applyStockDelayOnce(app.getContentResolver(), p);
                    return;
                }
                ContentResolver cr = app.getContentResolver();
                boolean ok = v3 || applyDreamDefault(app, p);
                if (ok) p.edit().putBoolean(K_DEFAULTS, true).putBoolean(K_DEFAULTS_V2, true).putBoolean(K_DEFAULTS_V3, true).commit();
                if (Family.DREAM_DEFAULT_NEVER) applyStockDelayOnce(cr, p);
            } catch (Throwable t) {
                Log.w(TAG, "defaults: " + t + " (retried on the next boot)");
            }
        });
    }

    /**
     * Family.DREAM_DEFAULT_NEVER (the HB, lumen-lamp), the last step of {@link #apply} (marker hb_delay_stock_v1): the stock HB default of
     * "Start after" is Never (def_screen_off_timeout 2147483647). Only the untouched Lumen default 900000 (or an
     * unset value) is changed; any other value is the user's and is kept. A failed write is tried again next boot.
     */
    private static void applyStockDelayOnce(ContentResolver cr, SharedPreferences p) {
        try {
            if (p.getBoolean(K_DELAY_STOCK, false)) return;
            long ms = Settings.System.getLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, LUMEN_DEFAULT_DELAY_MS);
            boolean ok = true;
            if (ms == LUMEN_DEFAULT_DELAY_MS) {
                ok = Settings.System.putLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, Integer.MAX_VALUE);
                Log.i(TAG, "defaults: screen_off_timeout 900000 -> stock HB Never: " + ok);
            } else {
                Log.i(TAG, "defaults: screen_off_timeout " + ms + " kept");
            }
            if (ok) p.edit().putBoolean(K_DELAY_STOCK, true).commit();
        } catch (Throwable t) {
            Log.w(TAG, "defaults: stock delay: " + t);
        }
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

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.provider.Settings;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.system.ScreensaverDreams;

import java.util.Collections;

/**
 * The settings of the screensaver module: what its rows of the menu ({@link ScreensaverRows}) read and write, and the
 * one-shot defaults ({@link #applyDefaultsOnce}, from SystemFixes.onBoot).
 *
 * Every Settings write runs on the "lumen-lamp" thread (DreamLamp.worker()); reads are cheap. Permissions already held by
 * the platform-signed app: WRITE_DREAM_STATE (setActiveDream), WRITE_SECURE_SETTINGS (screensaver_enabled, sleep_timeout),
 * WRITE_SETTINGS (screen_off_timeout).
 *
 * v6.5: on / off and "Standby after" are our own values ({@link IdleOwner}): Android's screensaver_enabled stays 1 and its
 * sleep_timeout -1, so the idle time never turns the display off; "off" makes the blank StandbyIdleDream the active dream
 * (standby at the idle time). The idle time itself is Android's screen_off_timeout (lumen-system ScreensaverDelay); the
 * times a model offers are its menu profile's, those of its stock.
 *
 * On the HB the stock default of the idle time is Never (def_screen_off_timeout 2147483647): an untouched Lumen default
 * (900000) becomes it once (marker hb_delay_stock_v1, applyDefaultsOnce step 3, Family.DREAM_DEFAULT_NEVER).
 */
public final class DreamSettings {
    private static final String TAG = "LumenDream";

    /** Our dream. */
    public static final ComponentName CLOCK =
            new ComponentName("org.lumen.projector", "org.lumen.projector.dream.ClockDream");
    /** Lumen Home's Gallery screensaver: the default (2026-12-07, DreamDefaults). */
    public static final ComponentName GALLERY =
            ComponentName.unflattenFromString(DreamDefaults.GALLERY);
    /** Lumen Home's Photos screensaver (1.1): the user's choice, never a default. */
    private static final ComponentName PHOTOS =
            ComponentName.unflattenFromString(DreamDefaults.PHOTOS);
    /** Its page where the user chooses the photos (a USB drive or the projector's own storage). */
    private static final ComponentName PHOTOS_SETUP =
            new ComponentName("org.lumen.home", "org.lumen.home.photos.PhotoSetupActivity");

    // Settings.Secure keys (@hide constants; literal names as in Settings.java, Lineage 21).
    private static final String SCREENSAVER_ENABLED = "screensaver_enabled";
    private static final String SCREENSAVER_COMPONENTS = "screensaver_components";
    private static final String SLEEP_TIMEOUT = "sleep_timeout";

    /** Screensaver light: lamp level while dreaming (IGmpf 176), or unchanged. */
    public static final int LAMP_UNCHANGED = 0, LAMP_LOWEST = 1, LAMP_LOW = 2;
    public static final int LAMP_DEFAULT = LAMP_LOW;

    /** The Lumen default screen_off_timeout (15 min) an untouched unit still has. */
    private static final long LUMEN_DEFAULT_DELAY_MS = 900_000L;
    private static final String K_DELAY_STOCK = "hb_delay_stock_v1";
    /** ATV default sleep_timeout (TvSettingsProviderOverlay def_sleep_timeout = 24 h). */
    private static final long ATV_DEFAULT_SLEEP_MS = 86_400_000L;
    /**
     * One-shot: lower an untouched 24 h sleep_timeout to 4 h so a forgotten screensaver ends in
     * sleep instead of running (lamp dimmed, but on) for a day. Never changes a value the user set;
     * video players hold wake locks, so it never stops playback. Set false to drop this default.
     */
    private static final boolean LIMIT_FORGOTTEN_DREAM = true;
    private static final long LIMIT_SLEEP_MS = 14_400_000L;

    private static final String K_LAMP = "dream_lamp";
    private static final String K_DEFAULTS = "dream_defaults_v1";
    /** Lumen OS 1.0.1: the living sky as the screensaver default, once (also on upgraded projectors). */
    private static final String K_DEFAULTS_V2 = "dream_defaults_v2";
    /** The Gallery as the screensaver default, once (2026-12-07; the sky is an earlier default now). */
    private static final String K_DEFAULTS_V3 = "dream_defaults_v3";
    /** IdleOwner's saved choice (its private K_SAVED, same prefs file): what "screensaver on" brings back. */
    private static final String K_IDLE_SAVED = "dream_saved_components";

    private static volatile int sLampLevel = LAMP_DEFAULT;

    private DreamSettings() {}

    // =================================================================== prefs (lumen-lamp)

    static void loadPrefs(Context c) {
        try {
            int v = DreamLamp.prefs(c).getInt(K_LAMP, LAMP_DEFAULT);
            sLampLevel = validLamp(v) ? v : LAMP_DEFAULT;
        } catch (Throwable t) {
            Log.w(TAG, "prefs: " + t);
        }
    }

    private static boolean validLamp(int v) { return v == LAMP_UNCHANGED || v == LAMP_LOWEST || v == LAMP_LOW; }

    // =================================================================== screensaver light

    /** Lamp level while dreaming: 1, 2 or LAMP_UNCHANGED. Any thread; never blocks. */
    public static int lampLevel() {
        return sLampLevel;
    }

    /** Applies from the next screensaver start. Any thread. */
    public static void setLampLevel(Context ctx, int v) {
        final int lvl = validLamp(v) ? v : LAMP_DEFAULT;
        sLampLevel = lvl;
        final Context app = ctx.getApplicationContext();
        DreamLamp.worker().post(() -> {
            try {
                DreamLamp.prefs(app).edit().putInt(K_LAMP, lvl).apply();
            } catch (Throwable t) {
                Log.w(TAG, "save lamp: " + t);
            }
        });
    }

    // =================================================================== on / off

    public static boolean isEnabled(Context c) {
        if (IdleOwner.isUserOff()) return false;                // v6.5: our switch
        int def = 1;
        try {
            int id = Resources.getSystem().getIdentifier("config_dreamsEnabledByDefault", "bool", "android");
            if (id != 0) def = Resources.getSystem().getBoolean(id) ? 1 : 0;
        } catch (Throwable ignored) {
        }
        try {
            return Settings.Secure.getInt(c.getContentResolver(), SCREENSAVER_ENABLED, def) != 0;
        } catch (Throwable t) {
            return def != 0;
        }
    }

    /** {@code done} (may be null) runs on the main thread after the write. */
    public static void setEnabled(Context ctx, boolean on, Runnable done) {
        final Context app = ctx.getApplicationContext();
        DreamLamp.worker().post(() -> {
            try {
                // v6.5: Android's screensaver_enabled stays 1 (IdleOwner); off = the blank standby dream
                IdleOwner.setUserOff(!on);
                Log.i(TAG, "screensaver -> " + on);
            } catch (Throwable t) {
                Log.w(TAG, "set enabled: " + t);
            }
            if (done != null) Ui.main().post(done);
        });
    }

    // =================================================================== standby after

    /** Our value ({@link IdleOwner#turnOffMs}); Secure sleep_timeout stays -1. */
    static void setSleepMs(Context ctx, long ms, Runnable done) {
        if (ms < 60_000L || ms > 7L * 86_400_000L) return;      // v6.5 review: no "never" (-1)
        final Context app = ctx.getApplicationContext();
        DreamLamp.worker().post(() -> {
            try {
                IdleOwner.setTurnOffMs(ms);
            } catch (Throwable t) {
                Log.w(TAG, "set sleep: " + t);
            }
            if (done != null) Ui.main().post(done);
        });
    }

    /** Lumen Home's Photos screensaver is installed as a dream (it can be chosen). */
    static boolean photosInstalled(Context c) {
        return isInstalledDream(c, PHOTOS);
    }

    /** Opens the Photos screensaver's page (Choose photos); {@code back} runs on BACK there. Main thread. */
    static boolean openPhotos(Context c, Runnable back) {
        return ScreenReturnActivity.open(c, Collections.singletonList(new Intent().setComponent(PHOTOS_SETUP)), back);
    }

    /** lumen-lamp. */
    private static boolean setActive(Context app, ComponentName dream) {
        return ScreensaverDreams.activate(app, dream.flattenToString());
    }

    // =================================================================== one-shot defaults

    /**
     * SystemFixes.onBoot (BOOT_COMPLETED). Once per data partition (pref markers), idempotent:
     *  1. (v2, Lumen OS 1.0.1, marker dream_defaults_v2; replaces v1's "clock while none was chosen")
     *     the living sky of Lumen Home becomes the active screensaver while screensaver_components is
     *     unset or names only defaults of earlier images (the v1 clock, Android's Colors / Backdrop /
     *     DeskClock; DreamDefaults). A user's own choice is never overridden, and the marker keeps any
     *     later choice (the menu's Show row, TvSettings) from being replaced. Screensaver on / off
     *     stays as it was: on (the default) stays on with the sky; off (IdleOwner: the blank standby
     *     dream is active) stays off, and the choice "screensaver on" brings back becomes the sky
     *     instead. Without the sky as an installed dream: an unset value gets the clock (the v1 rule).
     *  2. (v1 only, fresh data) sleep_timeout still the ATV default 24 h -> 4 h (LIMIT_FORGOTTEN_DREAM).
     *     v6.5: IdleOwner has already taken sleep_timeout over (with the same 24 h -> 4 h rule) and set
     *     it to -1, so this step only logs "kept".
     * screensaver_enabled, activate_on_sleep and screen_off_timeout are not touched here (v6.5: IdleOwner).
     * Every decision is logged (tag LumenDream, "defaults: ...").
     */
    public static void applyDefaultsOnce(Context ctx) {
        final Context app = ctx.getApplicationContext();
        DreamLamp.worker().post(() -> {
            try {
                SharedPreferences p = DreamLamp.prefs(app);
                boolean v1 = p.getBoolean(K_DEFAULTS, false), v3 = p.getBoolean(K_DEFAULTS_V3, false);
                if (v1 && v3) {
                    if (Family.DREAM_DEFAULT_NEVER) applyStockDelayOnce(app.getContentResolver(), p);   // step 3
                    return;
                }
                ContentResolver cr = app.getContentResolver();
                boolean ok = v3 || applyDreamDefault(app, p);
                if (!v1 && LIMIT_FORGOTTEN_DREAM) {
                    long st = Settings.Secure.getLong(cr, SLEEP_TIMEOUT, Long.MIN_VALUE);
                    if (st == ATV_DEFAULT_SLEEP_MS) {
                        boolean w = Settings.Secure.putLong(cr, SLEEP_TIMEOUT, LIMIT_SLEEP_MS);
                        Log.i(TAG, "defaults: sleep_timeout 24 h -> 4 h: " + w);
                    } else {
                        Log.i(TAG, "defaults: sleep_timeout " + st + " kept");
                    }
                }
                if (ok) p.edit().putBoolean(K_DEFAULTS, true).putBoolean(K_DEFAULTS_V2, true).putBoolean(K_DEFAULTS_V3, true).commit();
                if (Family.DREAM_DEFAULT_NEVER) applyStockDelayOnce(cr, p);
            } catch (Throwable t) {
                Log.w(TAG, "defaults: " + t + " (retried on the next boot)");
            }
        });
    }

    /**
     * Family.DREAM_DEFAULT_NEVER (the HB, lumen-lamp), step 3 of {@link #applyDefaultsOnce} (marker hb_delay_stock_v1): the stock HB default of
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

    /** lumen-lamp. Step 1 of {@link #applyDefaultsOnce}; false = a write failed, tried again next boot. */
    private static boolean applyDreamDefault(Context app, SharedPreferences p) {
        ContentResolver cr = app.getContentResolver();
        String comps = Settings.Secure.getString(cr, SCREENSAVER_COMPONENTS);
        boolean gallery = isInstalledDream(app, GALLERY);
        // IdleOwner.install (App.onCreate) ran its enforce on this thread before BOOT_COMPLETED
        boolean off = IdleOwner.isUserOff() || p.getBoolean(IdleOwner.K_USER_OFF, false) || DreamDefaults.isIdle(comps);
        if (off) {
            String saved = p.getString(K_IDLE_SAVED, "");
            if (DreamDefaults.savedToDefault(saved, gallery)) {
                boolean ok = p.edit().putString(K_IDLE_SAVED, GALLERY.flattenToString()).commit();
                Log.i(TAG, "defaults: screensaver off, kept off; it returns as the gallery (saved " + saved + "): " + ok);
                return ok;
            }
            Log.i(TAG, "defaults: screensaver off, kept off; saved choice " + saved + " kept (gallery installed: " + gallery + ")");
            return true;
        }
        switch (DreamDefaults.active(comps, gallery)) {
            case DEFAULT: {
                boolean ok = setActive(app, GALLERY);
                Log.i(TAG, "defaults: screensaver on, stays on; " + comps + " (unset or an earlier default) -> gallery: " + ok);
                return ok;
            }
            case CLOCK: {
                boolean ok = setActive(app, CLOCK);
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

    /** An enabled service the system may bind as a dream (DreamManagerService validates the same). */
    private static boolean isInstalledDream(Context app, ComponentName cn) {
        return cn != null && ScreensaverDreams.installed(app, cn.flattenToString());
    }
}

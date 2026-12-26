// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.provider.Settings;
import android.util.Log;

import org.lumen.projector.Ui;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.system.ScreensaverDreams;
import org.lumen.system.ScreensaverShow;

import java.util.Collections;

/**
 * The settings of the screensaver: what its rows of the menu ({@link ScreensaverRows}) read and write.
 *
 * Every write runs on the "lumen-lamp" thread ({@link Screensaver#worker}); reads are cheap. The app is signed with the key of the
 * platform and holds what it takes: WRITE_DREAM_STATE, WRITE_SECURE_SETTINGS.
 *
 * On / off and "Standby after" are our own values ({@link IdleOwner}). The idle time itself is Android's screen_off_timeout
 * (lumen-system ScreensaverDelay); the times that a model offers are its menu profile's, those of its stock.
 */
public final class DreamSettings {
    private static final String TAG = "LumenDream";

    /** The page of Lumen Home's Photos screensaver where the user chooses the photos (a USB drive or the projector's own storage). */
    private static final ComponentName PHOTOS_SETUP =
            new ComponentName("org.lumen.home", "org.lumen.home.photos.PhotoSetupActivity");

    // Settings.Secure keys (@hide constants; literal names as in Settings.java, Lineage 21).
    private static final String SCREENSAVER_ENABLED = "screensaver_enabled";

    /** Screensaver light: the light level while one runs, or unchanged. */
    public static final int LAMP_UNCHANGED = 0, LAMP_LOWEST = 1, LAMP_LOW = 2;
    public static final int LAMP_DEFAULT = LAMP_LOW;

    private static final String K_LAMP = "dream_lamp";

    private static volatile int sLampLevel = LAMP_DEFAULT;

    private DreamSettings() {}

    // =================================================================== prefs (lumen-lamp)

    static void loadPrefs(Context c) {
        try {
            int v = Screensaver.prefs(c).getInt(K_LAMP, LAMP_DEFAULT);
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
        Screensaver.worker().post(() -> {
            try {
                Screensaver.prefs(app).edit().putInt(K_LAMP, lvl).apply();
            } catch (Throwable t) {
                Log.w(TAG, "save lamp: " + t);
            }
        });
    }

    // =================================================================== on / off

    public static boolean isEnabled(Context c) {
        if (IdleOwner.isUserOff()) return false;                // our switch, Android's own stays on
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
        Screensaver.worker().post(() -> {
            try {
                // Android's screensaver_enabled stays 1 (IdleOwner); off = the black StandbyIdleDream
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
        if (ms < 60_000L || ms > 7L * 86_400_000L) return;      // there is no "never" (-1)
        final Context app = ctx.getApplicationContext();
        Screensaver.worker().post(() -> {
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
        return ScreensaverDreams.installed(c, ScreensaverShow.dream(ScreensaverShow.PHOTOS, c.getPackageName()));
    }

    /** Opens the Photos screensaver's page (Choose photos); {@code back} runs on BACK there. Main thread. */
    static boolean openPhotos(Context c, Runnable back) {
        return ScreenReturnActivity.open(c, Collections.singletonList(new Intent().setComponent(PHOTOS_SETUP)), back);
    }

    /** What shows when nobody ever chose: Lumen Home's Gallery, on an image without it the clock. */
    static String unchosen(Context c) {
        String gallery = ScreensaverShow.dream(ScreensaverShow.GALLERY, c.getPackageName());
        return ScreensaverDreams.installed(c, gallery) ? gallery : ScreensaverShow.dream(ScreensaverShow.CLOCK, c.getPackageName());
    }
}

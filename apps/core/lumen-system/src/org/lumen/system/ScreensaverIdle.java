// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

/**
 * Android's idle path for a projector app without an idle owner of its own (the MT9681 app: X50, TITAN, RS30, MIRA,
 * AURA; the Z9X HB apps have the core's IdleOwner, which does this and more). The image's framework leaves Secure
 * screensaver_activate_on_sleep at AOSP's config_dreamsActivatedOnSleepByDefault (false; no Android TV overlay of the
 * base changes it), so at the idle time (Settings.System screen_off_timeout, the screensaver's "start after" row, Android
 * TV default 15 min) PowerManagerService put the projector to sleep and the screensaver (the Gallery by default
 * 2026-12-07) never came by itself: only "Start now" showed it (RS30 Ultra Max tester 2026-12-09).
 * <p>Once per data partition (the caller keeps the marker): activate_on_sleep and screensaver_enabled 1, so the idle time
 * starts the screensaver, and Secure sleep_timeout (Android sleeps that long after the last key, the screensaver
 * included) at most {@link #LONGEST_MS}, the Z9X HB "Turn off after" cap: Android TV's 24 h and "never" become 4 h, a
 * shorter time stays. Later changes (TvSettings) are the user's. Writing needs WRITE_SECURE_SETTINGS (system apps).
 */
public final class ScreensaverIdle {
    private static final String TAG = "LumenSystem";
    static final String ACTIVATE_ON_SLEEP = "screensaver_activate_on_sleep";
    static final String ENABLED = "screensaver_enabled";
    static final String SLEEP_TIMEOUT = "sleep_timeout";
    /** The longest time from the last key to Android's sleep: 4 h (the core's IdleOwner LONGEST_TURN_OFF_MS). */
    public static final int LONGEST_MS = 4 * 3600_000;

    private ScreensaverIdle() { }

    /** The sleep_timeout to write, null to keep it: none or never (0, -1) and above {@link #LONGEST_MS} become it. */
    static Integer sleepTimeout(int current) {
        return current > 0 && current <= LONGEST_MS ? null : LONGEST_MS;
    }

    /** Writes what is not so yet; true when everything reads as it should (the caller marks it done). */
    public static boolean apply(Context c) {
        try {
            boolean ok = one(c, ACTIVATE_ON_SLEEP) & one(c, ENABLED);
            int cur = Settings.Secure.getInt(c.getContentResolver(), SLEEP_TIMEOUT, -1);
            Integer to = sleepTimeout(cur);
            if (to != null) {
                Settings.Secure.putInt(c.getContentResolver(), SLEEP_TIMEOUT, to);
                ok &= Settings.Secure.getInt(c.getContentResolver(), SLEEP_TIMEOUT, -1) == to;
            }
            Log.i(TAG, "screensaver at the idle time: " + ok + " (sleep_timeout " + cur + (to == null ? " kept)" : " -> " + to + ")"));
            return ok;
        } catch (Throwable t) {
            Log.w(TAG, "screensaver at the idle time: " + t + " (tried again on the next start)");
            return false;
        }
    }

    private static boolean one(Context c, String key) {
        if (Settings.Secure.getInt(c.getContentResolver(), key, 0) != 1) Settings.Secure.putInt(c.getContentResolver(), key, 1);
        return Settings.Secure.getInt(c.getContentResolver(), key, 0) == 1;
    }
}

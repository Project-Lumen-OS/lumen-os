// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.provider.Settings;

/** ScreensaverIdle against a map-backed Settings.Secure: the idle time starts the screensaver, the sleep_timeout cap. */
public final class ScreensaverIdleTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    private static Integer v(String k) { return Settings.Secure.VALUES.get(k); }

    public static void main(String[] a) {
        Context c = new Context();
        check(ScreensaverIdle.LONGEST_MS == 14_400_000, "the cap: 4 h (Z9X HB Turn off after)");
        check(ScreensaverIdle.sleepTimeout(86_400_000) == 14_400_000, "Android TV's 24 h -> 4 h");
        check(ScreensaverIdle.sleepTimeout(-1) == 14_400_000 && ScreensaverIdle.sleepTimeout(0) == 14_400_000, "never -> 4 h");
        check(ScreensaverIdle.sleepTimeout(14_400_001) == 14_400_000, "just above the cap -> 4 h");
        check(ScreensaverIdle.sleepTimeout(14_400_000) == null && ScreensaverIdle.sleepTimeout(3_600_000) == null,
                "4 h and shorter: kept");
        // a fresh Android TV data partition: activate_on_sleep 0 (AOSP config), enabled 1, sleep_timeout 24 h
        Settings.Secure.VALUES.put("screensaver_activate_on_sleep", 0);
        Settings.Secure.VALUES.put("screensaver_enabled", 1);
        Settings.Secure.VALUES.put("sleep_timeout", 86_400_000);
        check(ScreensaverIdle.apply(c), "fresh unit: applied");
        check(v("screensaver_activate_on_sleep") == 1, "the idle time starts the screensaver (activate_on_sleep 1)");
        check(v("screensaver_enabled") == 1, "screensaver on");
        check(v("sleep_timeout") == 14_400_000, "sleep 4 h after the last key, got " + v("sleep_timeout"));
        Settings.Secure.VALUES.clear();
        check(ScreensaverIdle.apply(c), "nothing stored: applied");
        check(v("screensaver_activate_on_sleep") == 1 && v("screensaver_enabled") == 1 && v("sleep_timeout") == 14_400_000,
                "nothing stored: the three written");
        Settings.Secure.VALUES.put("screensaver_enabled", 0);
        Settings.Secure.VALUES.put("sleep_timeout", 1_800_000);
        check(ScreensaverIdle.apply(c), "a short sleep time and the screensaver off: applied");
        check(v("sleep_timeout") == 1_800_000, "a shorter sleep time stays");
        check(v("screensaver_enabled") == 1, "off becomes on (the owner's default, once: the caller's marker)");
        Settings.Secure.FAIL = true;
        check(!ScreensaverIdle.apply(c), "a provider that refuses: false (tried again on the next start), no crash");
        Settings.Secure.FAIL = false;
        System.out.println((failed == 0 ? "ok " : "FAIL ") + "ScreensaverIdleTest: " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}

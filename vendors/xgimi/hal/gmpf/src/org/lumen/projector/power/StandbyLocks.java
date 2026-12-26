// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.os.PowerManager;
import android.util.Log;

/** The wakelocks of the standby. Any thread. */
final class StandbyLocks {
    private static final String TAG = StandbyController.TAG;
    /** Foreign sleep with STR allowed: the suspend waits at most this long for our lamp-off. */
    static final long SLEEP_PREP_MS = 10_000;

    /** "z9x:standby": the display stays on while the lamp is off. */
    private static PowerManager.WakeLock sScreen;
    /** "z9x:quickwake": the CPU stays awake, with the display on or off. */
    private static PowerManager.WakeLock sCpu;
    /** "z9x:sleepprep": a foreign sleep's lamp-off finishes before the suspend. */
    private static PowerManager.WakeLock sPrep;

    private StandbyLocks() {}

    static void install(PowerManager pm) {
        if (pm == null) return;
        sScreen = lock(pm, PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, "z9x:standby");
        sCpu = lock(pm, PowerManager.PARTIAL_WAKE_LOCK, "z9x:quickwake");
        sPrep = lock(pm, PowerManager.PARTIAL_WAKE_LOCK, "z9x:sleepprep");
    }

    private static PowerManager.WakeLock lock(PowerManager pm, int level, String tag) {
        PowerManager.WakeLock l = pm.newWakeLock(level, tag);
        l.setReferenceCounted(false);
        return l;
    }

    /** A lamp-only standby is possible: it needs the display on. */
    static boolean canHoldScreen() { return sScreen != null; }

    static void holdScreen() { hold(sScreen); }

    /** ON_AFTER_RELEASE: the idle timer restarts. */
    static void letScreen() { let(sScreen); }

    static void holdCpu() { hold(sCpu); }

    static void letCpu() { let(sCpu); }

    static boolean cpuHeld() { return sCpu != null && sCpu.isHeld(); }

    static void holdPrep() {
        try { if (sPrep != null) sPrep.acquire(SLEEP_PREP_MS); } catch (Throwable t) { Log.w(TAG, "sleepprep: " + t); }
    }

    static void letPrep() { let(sPrep); }

    private static void hold(PowerManager.WakeLock wl) {
        if (wl == null) return;
        try { if (!wl.isHeld()) wl.acquire(); } catch (Throwable t) { Log.w(TAG, "acquire: " + t); }
    }

    private static void let(PowerManager.WakeLock wl) {
        if (wl == null) return;
        try { if (wl.isHeld()) wl.release(); } catch (Throwable t) { Log.w(TAG, "release: " + t); }
    }
}

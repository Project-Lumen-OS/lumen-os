// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.Sequences;
import org.lumen.projector.model.Unit;

/**
 * The switch of the eye protection is the vendor's (62, Env HumanDetect_OnOff), shared by every system on the unit. This system's
 * copy, persist.sys.humandetect.enable, lies in its own /data and goes stale when somebody changes the switch in another system,
 * so it follows the switch once per process (Sequences.eyePropFollow), which also tells the installer (sys.lumen.eye: no install
 * while the switch reads off). Never sends 61 / 126.
 */
public final class EyeSwitch {
    /** How long it waits for the vendor service (xgimi_middle starts ~10 s into the boot). */
    private static final long MAX_MS = 120_000L, POLL_MS = 2_000L;
    private static boolean sFollowed;

    private EyeSwitch() {}

    /** On a thread of its own; at the start of the process, and after the boot again if that did not get through. */
    public static void follow(String why) { new Thread(() -> run(why), "lumen-eye-sync").start(); }

    private static synchronized void run(String why) {
        if (sFollowed) return;
        long t0 = SystemClock.elapsedRealtime();
        Exception last = null;
        while (SystemClock.elapsedRealtime() - t0 < MAX_MS) {
            String before = SystemProperties.get(Sequences.EYE_PROP, "");
            try {
                boolean on = Sequences.eyePropFollow(new Gmpf(), SystemProperties::set, before);
                sFollowed = true;
                String after = SystemProperties.get(Sequences.EYE_PROP, "");
                Log.i(Unit.TAG, "eye switch (" + why + "): 62 " + (on ? "on" : "off") + ", " + Sequences.EYE_PROP + " '"
                        + before + "'" + (after.equals(before) ? " kept" : " -> '" + after + "' (follows the vendor switch)"));
                return;
            } catch (Exception e) {
                last = e;
            }
            SystemClock.sleep(POLL_MS);
        }
        Log.w(Unit.TAG, "eye switch (" + why + "): 62 not readable for " + MAX_MS / 1000 + " s: " + last);
    }
}

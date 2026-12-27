// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.projector.hal.EyeGmpf;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.Notify;
import org.lumen.system.FirstSetup;

/**
 * The switch of the eye protection is the vendor's (62, Env HumanDetect_OnOff), shared by every system on the unit. This system's
 * copy, persist.sys.humandetect.enable, lies in its own /data and goes stale when somebody changes the switch in another system,
 * so it follows the switch once per process (EyeSequences.eyePropFollow), which also tells the installer (sys.lumen.eye: no install
 * while the switch reads off).
 *
 * At the first start of Lumen, while its first setup is not over, a switch that is off is switched on once, as the row of the menu does it, and a
 * card says so (the owner, 27 December 2026): what was chosen in another system is no answer to Lumen. From then on it is the user's, and
 * a Lumen that is only updated never touches it.
 */
public final class EyeSwitch {
    /** How long it waits for the vendor service (xgimi_middle starts ~10 s into the boot). */
    private static final long MAX_MS = 120_000L, POLL_MS = 2_000L;
    static final String PREFS = "lumen_eye", K_FIRST_DONE = "first_start_done";
    private static boolean sFollowed;
    /** Asked at the first look of this process: the setup may be over before the vendor answers. */
    private static Boolean sFirst;

    private EyeSwitch() {}

    /** On a thread of its own; at the start of the process, and after the boot again if that did not get through. */
    public static void follow(Context c, String why) { new Thread(() -> run(c, why), "lumen-eye-sync").start(); }

    private static synchronized void run(Context c, String why) {
        if (sFollowed) return;
        long t0 = SystemClock.elapsedRealtime();
        Exception last = null;
        while (SystemClock.elapsedRealtime() - t0 < MAX_MS) {
            String before = SystemProperties.get(EyeSequences.EYE_PROP, "");
            if (sFirst == null) {
                Boolean over = FirstSetup.read(c);
                if (over != null) sFirst = !over;
            }
            try {
                EyeGmpf vendor = new EyeGmpf();
                firstStart(c, vendor);
                boolean on = EyeSequences.eyePropFollow(vendor, SystemProperties::set, before);
                sFollowed = true;
                String after = SystemProperties.get(EyeSequences.EYE_PROP, "");
                Log.i(Unit.TAG, "eye switch (" + why + "): 62 " + (on ? "on" : "off") + ", " + EyeSequences.EYE_PROP + " '"
                        + before + "'" + (after.equals(before) ? " kept" : " -> '" + after + "' (follows the vendor switch)"));
                return;
            } catch (Exception e) {
                last = e;
            }
            SystemClock.sleep(POLL_MS);
        }
        Log.w(Unit.TAG, "eye switch (" + why + "): 62 not readable for " + MAX_MS / 1000 + " s: " + last);
    }

    /** Throws while the vendor does not take it, so it is tried again. */
    private static void firstStart(Context c, EyeHal vendor) throws Exception {
        SharedPreferences kept = c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (kept.getBoolean(K_FIRST_DONE, false) || sFirst == null) return;     // nobody knows: the switch stays, asked again at the next start
        if (sFirst && MenuController.profile(c).has(FeatureId.EYE) && !EyeSequences.eyeSwitch(vendor, SystemProperties::set)) {
            if (!EyeSequences.eyeSet(vendor, SystemProperties::set, true)) throw new IllegalStateException("61 on, and 62 still says off");
            Log.i(Unit.TAG, "eye switch: off at the first start of Lumen, switched on");
            Notify.show(c, R.string.eye_first_on);
        }
        kept.edit().putBoolean(K_FIRST_DONE, true).commit();
    }
}

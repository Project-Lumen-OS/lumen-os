// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;

/**
 * What a start of the app finds in {@link PowerMarks}. A new boot records how the boot before ended, also for a later process of this boot
 * (a restart before the boot-dark check still knows it). A process restart in the same boot restores this boot's standby (pending at once,
 * re-entered on the main thread), sleep, mute and motion triggers. A boot that must stay dark ({@link BootDark}) goes dark.
 */
final class StandbyStart {
    private static final String TAG = StandbyController.TAG;

    private StandbyStart() {}

    /** Once, synchronously, at install (App.onCreate, main thread): one small prefs read, like PowerPolicy.loadPrefs. */
    static void fromMarks(Context app) {
        final PowerMarks.Last last;
        final String now = Hal.bootId();
        final ScreenState screen = ScreenState.now(app);
        final boolean newBoot, checkOwed;
        try {
            SharedPreferences p = PowerMarks.read();
            last = new PowerMarks.Last(p);
            newBoot = now == null || !now.equals(last.boot);
            if (newBoot) BootDark.firstStart(last, p);
            checkOwed = !newBoot && BootDark.startedAgain(p, now);
        } catch (Throwable t) {
            Log.w(TAG, "marks read: " + t);
            return;
        }
        if (newBoot) {
            // this boot starts in use (or asleep): a reset later in this boot must not be judged by the previous boot's
            // state; that one is kept for this boot's boot-dark check
            PowerMarks.write(e -> {
                PowerMarks.state(e, screen.isOff() ? PowerMarks.SLEEP : PowerMarks.ACTIVE, now, -1, "boot");
                if (now != null) BootDark.keepFor(e, now);
            });
            Ui.main().post(() -> {
                if (!StandbyState.entered()) giveBack("new boot");      // boot-dark standby: exit / the next boot does it
            });
            return;
        }
        // the same boot: this process was restarted
        if (checkOwed) checkBootDark(app);
        if (screen.isOn() && PowerMarks.STANDBY.equals(last.state)) {
            StandbyState.to(StandbyState.Phase.RESTORING);  // isActive(): a wake key now ends it
            Log.w(TAG, "process (re)started during standby (" + last.why + "): standby pending until re-entered");
        }
        Ui.main().post(() -> sameBoot(app, last));
    }

    /** Main thread, after install: the standby / sleep of this boot after a process restart. */
    private static void sameBoot(Context app, PowerMarks.Last last) {
        boolean standby = PowerMarks.STANDBY.equals(last.state), pending = StandbyState.phase() == StandbyState.Phase.RESTORING;
        if (!ScreenState.now(app).isOn()) {
            if (pending) StandbyState.to(StandbyState.Phase.NONE);
            // the display is off (or cannot be read: dark until it is surely on): SCREEN_OFF is not sent again to a new process, so redo the
            // sleep path (lamp off, hold wakelock, deadline of this boot if there was one)
            Log.w(TAG, "process (re)started with the display off (marker '" + last.state + "', " + last.why + ")");
            PowerPolicy.resumeSleep(app, PowerMarks.SLEEP.equals(last.state) || standby ? last.deadline : -1);
            return;
        }
        if (standby && !pending) {
            Log.i(TAG, "standby of this boot already ended before the re-enter (" + last.why + ")");
        } else if (standby) {
            StandbyState.to(StandbyState.Phase.NONE);
            Log.w(TAG, "process restarted during standby (" + last.why + "): entering standby again");
            StandbyController.enter(app, "restart: " + last.why, last.deadline);
        }
        if (!StandbyState.entered()) giveBack("process restart, not in standby");
    }

    /** What a standby before had switched off. */
    private static void giveBack(String why) {
        QuietSession.unmute(why);
        MotionHold.giveBack(why);
    }

    /** Any thread. */
    static void checkBootDark(Context app) {
        BootDark.check(() -> Ui.main().post(() -> {
            if (StandbyState.entered() || ScreenState.now(app).isOff()) return;
            if (!StandbyController.enter(app, "dark boot after the update restart")) StandbyController.fallbackSleep("dark boot");
        }), why -> Ui.main().post(() -> {
            if (StandbyState.entered()) return;
            // lamp off at once; a wake (key) during the power-off makes this boot a used one
            boolean standby = StandbyController.enter(app, "boot-dark");
            PowerOff.bootDark(!standby);                    // retried without standby only until a key
            PowerOff.now(why);
        }));
    }
}

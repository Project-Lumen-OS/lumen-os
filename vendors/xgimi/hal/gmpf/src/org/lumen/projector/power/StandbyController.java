// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static org.lumen.projector.power.StandbyState.Phase.ENTERING;
import static org.lumen.projector.power.StandbyState.Phase.HELD;
import static org.lumen.projector.power.StandbyState.Phase.NONE;

import android.app.DreamManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.hdmi.SleepSource;
import org.lumen.projector.Ui;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

/**
 * The projector's own "off": the lamp off at once, then real STR.
 *
 * A short POWER press (BT / IR / keypad STB_POWER after the fade), the sleep timer, the power menu's Sleep, the idle timeout (blank idle
 * dream) and the screensaver's "turn off after" all call {@link #enter}: the lamp goes off at once (LampControl: motor stop, 196 ->
 * 195(false)) with every playing media session paused and the sound muted, and as soon as the lamp-off is confirmed Android goes to sleep
 * and suspends at once ({@link SleepEntry}). Wake: a remote key (PM51 wake sources keypad0 / ir0 / bt-gpio / mute-gpio, set at boot by
 * devices/g0082/image/lumen_power.rc) wakes the SoC, the vendor power HAL injects KEY_POWER, Android wakes and PowerPolicy's SCREEN_ON
 * path lights the lamp (no boot animation, the same app resumes). If the lamp-off is not confirmed within {@value #STR_LAMP_WAIT_MS} ms,
 * Android sleeps anyway (the vendor suspend powers the lamp down).
 *
 * <b>Lamp-only standby</b>: while something blocks the STR ({@link StrGate}: the kill switch persist.lumen.allow_str=0, an update, above all
 * a connected USB host) the display stays on and the lamp off, in the phases of {@link StandbyState}: NONE -> {@link #enter} -> ENTERING
 * (lamp-off running) -> HELD (lamp confirmed off) -> {@link #exit} -> NONE (lamp-on via 147/148 + 195(true), curtain reveal). Enter: user
 * activity first (so a running dream ends awake, never dozing), the locks ({@link StandbyLocks}); overlays closed; the wake curtain black
 * and the opaque {@link StandbyActivity} started BEFORE a running dream is ended ({@value #STOP_DREAM_DELAY_MS} ms later); the motion
 * triggers off, every player paused and the sound muted; then {@link LampControl#lampOff}. While HELD {@link StandbyWatch} looks after the
 * lamp, the heat and the black screen. The lamp-off not confirmed {@link LampControl#OFF_GIVE_UP_MS} + {@value #LAMP_GIVE_UP_EXTRA_MS} ms
 * after enter: power off (blocked) / STR (allowed). Exit by the user: STB_POWER, OK / ENTER, HOME, the mic key; never by an HDMI plug / HPD
 * / +5V; by HDMI-CEC only through org.lumen.projector.cec.CecPolicy and its guards (exit reason "cec_otp:..."). It sends the CEC
 * &lt;Standby&gt; itself (CecPolicy.onLampOnlyStandby): Android stays awake, so the framework does not. A wake request while our power-off or
 * the STR sleep is already in flight is only logged. Only with allow_str=0 it ends in the real power-off ({@link StandbyDeadline}); else it
 * waits for the user or the gate.
 *
 * <b>Foreign sleeps</b> (CEC standby, adb, a factory remote's POWER): PowerPolicy turns the lamp off on SCREEN_OFF and asks the gate. A
 * SCREEN_OFF during our standby hands over (the lamp is already off: nothing more is sent to the HAL before the suspend).
 *
 * <b>Around it</b>: {@link StandbyState} says to everybody that the standby is on, {@link QuietSession} keeps the projector silent,
 * {@link MotionHold} the vendor's motion triggers off, {@link PowerOff} is the real power-off, {@link StandbyStart} goes on after a restart
 * of the app and keeps a boot dark that nobody asked for.
 */
public final class StandbyController {
    static final String TAG = "LumenStandby";

    /** Give-up timer slack after LampControl.OFF_GIVE_UP_MS (its own result normally comes first). */
    private static final long LAMP_GIVE_UP_EXTRA_MS = 5_000;
    private static final long LAMP_GIVE_UP_MS = LampControl.OFF_GIVE_UP_MS + LAMP_GIVE_UP_EXTRA_MS;
    /** The curtain and StandbyActivity get this long to draw before a running dream is ended. */
    private static final long STOP_DREAM_DELAY_MS = 150;
    /** STR: Android sleeps this long after enter even if the lamp-off is not confirmed yet. */
    private static final long STR_LAMP_WAIT_MS = 6_000;

    private static Context sApp;
    private static PowerManager sPm;
    private static String sReason = "";
    /** The current standby's lamp-off was confirmed (196 false / 195(false) done). Main thread. */
    private static boolean sLampOffConfirmed;
    /** HOME wakes (PhoneWindowManager sends close-system-dialogs "homekey" before starting Home). */
    private static HeldReceiver sHomeKey;

    private static final Runnable sLampGiveUpRun = StandbyController::onStandbyLampGiveUp;
    private static final Runnable sSleepGiveUpRun = StandbyController::onSleepLampGiveUp;
    private static final Runnable sStopDreamRun = () -> {
        if (StandbyState.entered()) stopDream();
    };
    private static final Runnable sStrLampWaitRun = StandbyController::onStrLampWait;

    private StandbyController() {}

    // =================================================================== install / state

    /**
     * Main thread (PowerPolicy.install, App.onCreate). Reads the marker synchronously and restores a
     * standby / deadline of this boot after a process restart; registers the orderly-shutdown mark.
     */
    static synchronized void install(Context ctx) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        sPm = sApp.getSystemService(PowerManager.class);
        PowerMarks.install(sApp);
        StandbyLocks.install(sPm);
        PowerOff.install(sPm);
        SleepEntry.install(sApp, sPm);
        StandbyWatch.install(sApp, sPm);
        sHomeKey = new HeldReceiver(sApp, "home watch", i -> {
            if (StandbyState.entered() && "homekey".equals(i.getStringExtra("reason"))) exit("home key");
        });
        LampControl.install();
        BootDark.install(sApp);
        QuietSession.install(sApp);
        MotionHold.install(sApp);
        StandbyStart.fromMarks(sApp);
    }

    /** BOOT_COMPLETED: a boot that must stay dark ({@link BootDark}) goes dark now. Any thread. */
    public static void onBootCompleted(Context ctx) {
        install(ctx);
        StandbyStart.checkBootDark(sApp);
    }

    static ScreenState screen() { return ScreenState.now(sApp); }

    /** Who or what began the current standby. */
    static String reason() { return sReason; }

    // =================================================================== enter

    /**
     * Enters lamp-only standby. Returns false (nothing changed) when the display is already off or
     * the wakelock is not available; the caller then uses the normal Android sleep. Main thread
     * (re-posted otherwise, then reported as true).
     */
    public static boolean enter(Context ctx, String reason) {
        if (!Ui.main().isCurrentThread()) {
            Ui.main().post(() -> {
                if (!enter(ctx, reason)) fallbackSleep(reason);
            });
            return true;
        }
        return enter(ctx, reason, -1);
    }

    /** {@code deadline}: the deadline (elapsedRealtime) of the same standby before a restart of the app, -1 = none. Main thread. */
    static boolean enter(Context ctx, String reason, long deadline) {
        try {
            install(ctx);
            if (StandbyState.entered()) {
                Log.i(TAG, "enter (" + reason + "): already in standby (" + sReason + ")");
                return true;
            }
            if (!StandbyLocks.canHoldScreen() || !screen().isOn()) {
                Log.w(TAG, "enter (" + reason + "): " + (StandbyLocks.canHoldScreen() ? "display not on" : "no wakelock")
                        + ", normal sleep instead");
                return false;
            }
            // user activity FIRST: with the summary BRIGHT, any end of a running dream before our own
            // stopDream (the dream finishing itself, WindowManager ending it for StandbyActivity)
            // wakes instead of dozing; a SCREEN_BRIGHT wakelock does not count while DREAMING
            // (PowerManagerService.adjustWakeLockSummary), and a doze is a display power cycle
            userActivity();
            LampOffHal.get(ctx).onSleep();                  // the standby owns the light now (its exit lights it)
            StandbyState.to(ENTERING);
            sReason = reason;
            sLampOffConfirmed = false;
            PowerOff.begin();
            StandbyWatch.begin();
            SleepEntry.standbyBegins();
            Log.i(TAG, "standby: enter (" + reason + ")" + (StrGate.allowStr() ? "" : " [allow_str=0: v6.5 standby window]"));
            StandbyLocks.holdScreen();
            StandbyLocks.holdCpu();
            MotionHold.hold();
            try { OverlayHost.get(sApp).dismissAll(false); } catch (Throwable t) { Log.w(TAG, "dismiss: " + t); }
            try { Notify.hide(); } catch (Throwable t) { Log.w(TAG, "notify: " + t); }
            // curtain black and the black activity first; the dream window goes only after they
            // had time to draw (the dream's lamp dim is restored before 195(false))
            try { PowerUi.onStandbyEnter(); } catch (Throwable t) { Log.w(TAG, "PowerUi.onStandbyEnter: " + t); }
            SleepSource.standbyBegins();                    // the black screen covers an HDMI picture next
            StandbyActivity.show(sApp);
            Ui.main().removeCallbacks(sStopDreamRun);
            Ui.main().postDelayed(sStopDreamRun, STOP_DREAM_DELAY_MS);
            QuietSession.begin();
            sHomeKey.on(new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
            PowerMarks.state(PowerMarks.STANDBY, -1, reason);
            StandbyWatch.lampOff(LampControl.lampOff("standby", StandbyState::entered,
                    (ok, detail) -> Ui.main().post(() -> onLampOffResult(ok, detail))));
            // the deadline and the lamp give-up do not wait for any HAL result (a gmpf call blocking on lumen-hal
            // must never keep the projector up with the lamp maybe lit). The deadline exists only with allow_str=0
            if (!StrGate.allowStr()) {
                if (deadline > 0) StandbyDeadline.restore(deadline, "standby (restored)");
                else StandbyDeadline.arm(PowerPolicy.quickWakeMinutesNow(sApp), "standby", false);
            }
            Ui.main().removeCallbacks(sLampGiveUpRun);
            Ui.main().postDelayed(sLampGiveUpRun, LAMP_GIVE_UP_MS);
            Ui.main().removeCallbacks(sStrLampWaitRun);
            Ui.main().postDelayed(sStrLampWaitRun, STR_LAMP_WAIT_MS);
            tell();
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "enter failed", t);
            if (StandbyState.entered()) exit("enter failed");
            return false;
        }
    }

    /** The Android sleep, like the system POWER key, where a standby was not possible. */
    static void fallbackSleep(String reason) {
        try {
            if (!screen().isOff()) {
                Log.w(TAG, "standby not possible (" + reason + "): Android sleep");
                SleepSource.goToSleep(sApp, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
            }
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep", t);
        }
    }

    // =================================================================== the lamp-off

    private static void onLampOffResult(boolean ok, String detail) {
        if (!StandbyState.entered()) return;
        if (!ok) {
            PowerOff.now("lamp still on " + LampControl.OFF_GIVE_UP_MS / 1000 + " s after standby started (" + detail + ")");
            return;
        }
        sLampOffConfirmed = true;
        if (StandbyState.phase() == HELD) return;           // a HAL reconnect confirmed it again
        StandbyState.to(HELD);
        Ui.main().removeCallbacks(sLampGiveUpRun);
        Ui.main().removeCallbacks(sStrLampWaitRun);
        Log.i(TAG, "standby: lamp off (" + detail + ") after " + StandbyWatch.sinceBeginMs() + " ms");
        SleepEntry.fromStandby("lamp off");                 // STR now unless blocked
        if (SleepEntry.requested() || SleepEntry.rebooting() || StandbyState.phase() != HELD) return;
        staysAwake();
    }

    /** HELD and STR blocked: the lamp-only standby goes on. */
    static void staysAwake() {
        StandbyWatch.start();
        // Android stays awake: the framework sends no CEC <Standby>, the cec module does (tv_send_standby_on_sleep)
        CecPolicy.onLampOnlyStandby(sApp, sReason);
    }

    /**
     * Main thread, {@value #STR_LAMP_WAIT_MS} ms after enter: the lamp-off is still not confirmed (a slow
     * motor stop, a busy HAL). With STR allowed Android sleeps anyway: the vendor suspend (gmpf_suspend)
     * powers the lamp down with everything else. Blocked: the give-up below decides.
     */
    private static void onStrLampWait() {
        if (StandbyState.phase() != ENTERING || SleepEntry.requested() || SleepEntry.rebooting() || PowerOff.going()) return;
        if (StrGate.blocker(sApp) != null) return;
        Log.w(TAG, "standby: lamp-off not confirmed " + STR_LAMP_WAIT_MS / 1000 + " s after enter (pending="
                + LampControl.isOffPending() + "): STR anyway, the vendor suspend powers the lamp down");
        StandbyState.to(HELD);
        SleepEntry.sleep("lamp-off not confirmed");
    }

    /**
     * Main thread, {@link LampControl#OFF_GIVE_UP_MS} + {@value #LAMP_GIVE_UP_EXTRA_MS} ms after enter:
     * the lamp-off is still not confirmed (a HAL call blocked, the lumen-hal queue wedged, or no result
     * at all). The lamp may be lit behind a "sleeping" projector: power off. PowerOff runs on
     * lumen-standby, never on lumen-hal.
     */
    private static void onStandbyLampGiveUp() {
        if (StandbyState.phase() != ENTERING) return;
        long s = StandbyWatch.sinceBeginMs() / 1000;
        if (StrGate.blocker(sApp) == null && !SleepEntry.requested() && !PowerOff.going()) {
            StandbyState.to(HELD);
            SleepEntry.sleep("lamp-off not confirmed after " + s + " s");
            return;
        }
        PowerOff.now("lamp-off not confirmed " + s + " s after standby started (HAL blocked or not answering; pending="
                + LampControl.isOffPending() + ")");
    }

    /**
     * PowerPolicy.onScreenOff / resumeSleep (main thread): the same give-up for a foreign sleep, armed
     * when its lamp-off starts. Fires only while the display is still off and that lamp-off is still
     * pending (a SCREEN_ON starts a lamp-on, which ends the pending lamp-off).
     */
    static void armSleepGiveUp() {
        Ui.main().removeCallbacks(sSleepGiveUpRun);
        Ui.main().postDelayed(sSleepGiveUpRun, LAMP_GIVE_UP_MS);
    }

    private static void onSleepLampGiveUp() {
        if (screen().isOn() || !LampControl.isOffPending()) return;
        if (StrGate.blocker(sApp) == null) return;          // STR: the vendor suspend powers the lamp down
        PowerOff.now("lamp-off not confirmed " + LAMP_GIVE_UP_MS / 1000 + " s after the display went off (HAL blocked or not answering)");
    }

    /** A power-off is on its way: nobody waits for the lamp any more. */
    static void powerOffBegins() {
        StandbyWatch.pause();
        Ui.main().removeCallbacks(sLampGiveUpRun);
        Ui.main().removeCallbacks(sSleepGiveUpRun);
    }

    // =================================================================== exit

    /**
     * Leaves standby: lamp on, picture back. Also ends a standby that is only pending its re-enter
     * after a process restart (the lamp is still off from the old process). Main thread (re-posted
     * otherwise).
     */
    public static void exit(String why) {
        if (!Ui.main().isCurrentThread()) {
            Ui.main().post(() -> exit(why));
            return;
        }
        if (!StandbyState.isActive()) return;
        if ((SleepEntry.requested() && !screen().isOff()) || SleepEntry.rebooting()) {
            // goToSleep (or the update restart) is already under way: 195(true) now would only flash
            // the lamp before the display goes off; the next press wakes from STR
            Log.i(TAG, "standby: wake (" + why + ") ignored: " + (SleepEntry.rebooting() ? "update restart" : "STR sleep")
                    + " already in progress");
            return;
        }
        if (StandbyState.shutdownInFlight()) {
            // 195(true) now would light the lamp while ShutdownThread powers off anyway
            Log.i(TAG, "standby: wake (" + why + ") ignored: power-off in progress");
            return;
        }
        if (!StandbyState.entered()) {
            Log.i(TAG, "standby: exit (" + why + ") before the restart re-enter ran");
        } else {
            int events = StandbyWatch.vendorEvents();
            Log.i(TAG, "standby: exit (" + why + ") after " + sReason
                    + (events > 0 ? "; vendor AK/AF events during standby: " + events : ""));
        }
        StandbyState.to(NONE);
        try {
            SleepRule.woke();                               // this standby ended awake: the next sleep asks again
            SleepSource.standbyEnds();
            PowerOff.bootDark(false);                       // a wake is user activity
            PowerOff.woke();
            SleepEntry.woke();
            StandbyDeadline.cancel();
            letGo();
            StrGate.restoreUsb("standby exit");
            try { PowerUi.onStandbyExit(); } catch (Throwable t) { Log.w(TAG, "PowerUi.onStandbyExit: " + t); }
            LampControl.lampOn("standby exit", () -> true, 0, () -> !StandbyState.entered());
            StandbyActivity.finishIfShown();
            QuietSession.end("standby exit");
            MotionHold.giveBack("standby exit");
            PowerMarks.state(PowerMarks.ACTIVE, -1, why);
        } finally {                                         // whatever failed above: a lock that stays would keep the projector awake for good
            StandbyLocks.letCpu();
            userActivity();
            StandbyLocks.letScreen();
        }
        tell();
        CecPolicy.onStandbyExit(sApp, why);                 // soundbar back on (CEC)
        InputWindow.get().onStandbyEnd();                   // a switch to HDMI that waited during the standby
    }

    /** The standby is over: nothing waits, watches or listens for it any more. */
    private static void letGo() {
        Ui.main().removeCallbacks(sStrLampWaitRun);
        Ui.main().removeCallbacks(sStopDreamRun);
        Ui.main().removeCallbacks(sLampGiveUpRun);
        StandbyWatch.stop();
        sHomeKey.off();
        SleepEntry.clearBlocked();
    }

    // =================================================================== screen hooks (PowerPolicy)

    /**
     * SCREEN_OFF (main thread, before PowerPolicy's own lamp-off): our STR sleep or a foreign sleep during
     * standby. Hand over: activity, focus, the screen lock and the watchdog go; the mute stays until
     * SCREEN_ON; a deadline (allow_str=0) is kept. Returns true when this standby had already confirmed
     * the lamp off (PowerPolicy then sends nothing more to the HAL before the suspend).
     */
    static boolean onScreenOff() {
        boolean ours = SleepEntry.displayOff();
        if (!StandbyState.entered()) return false;
        boolean lampOff = sLampOffConfirmed;
        Log.i(TAG, "display off " + (ours ? "for STR" : "during standby") + " (" + sReason + ")"
                + (lampOff ? ", lamp already off" : ", lamp-off not confirmed yet: the sleep path takes over"));
        StandbyState.to(NONE);
        try {
            letGo();                                        // PowerPolicy asks the gate again for the sleep
            StandbyActivity.finishIfShown();
            QuietSession.letGo();
        } finally {
            StandbyLocks.letScreen();
        }
        tell();
        // the motion triggers stay off while the display is off (a bump must not run AK / AF on a dark
        // projector); they are restored at SCREEN_ON (onScreenOn)
        return lampOff;
    }

    /** SCREEN_ON (main thread): any deadline ends, the wakelocks go, a dropped USB gadget comes back. */
    static void onScreenOn() {
        try {
            SleepRule.woke();                               // the next sleep gets its own stock answer
            PowerOff.woke();
            SleepEntry.woke();
            StandbyDeadline.cancel();
            Ui.main().removeCallbacks(sSleepGiveUpRun);
            StandbyLocks.letPrep();
            StrGate.restoreUsb("screen on");
            if (!StandbyState.entered()) SleepEntry.clearBlocked();
        } finally {
            if (!StandbyState.entered()) StandbyLocks.letCpu();
        }
        if (!StandbyState.entered()) {
            PowerMarks.state(PowerMarks.ACTIVE, -1, "screen on");
            QuietSession.unmute("screen on");               // muted by the standby before the sleep
            MotionHold.giveBack("screen on");               // switched off by that standby
        }
    }

    /** PowerUi (main thread): any global key = user activity (stops a boot-dark shutdown retry). */
    static void noteUserActivity() {
        PowerOff.userActive();
        try { CecPolicy.onUserKey(); } catch (Throwable t) { Log.w(TAG, "cec user key: " + t); }
    }

    // =================================================================== helpers

    private static void stopDream() {
        try {
            DreamManager dm = sApp.getSystemService(DreamManager.class);
            if (dm != null && dm.isDreaming()) {
                Log.i(TAG, "screensaver running: stopDream (awaken; the display stays on)");
                dm.stopDream();
            }
        } catch (Throwable t) {
            Log.w(TAG, "stopDream: " + t);
        }
    }

    private static void tell() {
        try {
            EyeGuard.onStandbyChanged(StandbyState.isActive());
        } catch (Throwable t) {
            Log.w(TAG, "EyeGuard: " + t);
        }
        StandbyState.tell(sApp);
    }

    private static void userActivity() {
        try {
            sPm.userActivity(SystemClock.uptimeMillis(), PowerManager.USER_ACTIVITY_EVENT_OTHER, 0);
        } catch (Throwable t) {
            Log.w(TAG, "userActivity: " + t);
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static org.lumen.projector.power.StandbyState.Phase.ENTERING;
import static org.lumen.projector.power.StandbyState.Phase.HELD;
import static org.lumen.projector.power.StandbyState.Phase.NONE;
import static org.lumen.projector.power.StandbyState.Phase.RESTORING;

import android.app.DreamManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayDeque;

/**
 * MODULE "power": the projector's own "off" (Lumen OS 1.0: lamp off at once, then real STR).
 *
 * <b>Lumen OS 1.0</b> (supersedes the v6.5 lamp-only standby with its quick-wake window; VERIFIED on the
 * device 2026-10-06): real STR works. A short POWER press (BT / IR / keypad STB_POWER after the fade),
 * the sleep timer, the power menu's Sleep, the idle timeout (blank idle dream) and the screensaver's
 * "turn off after" all call {@link #enter}: the lamp goes off at once (LampControl: motor stop, 196 ->
 * 195(false)) with every playing media session paused and the sound muted, and as soon as the lamp-off
 * is confirmed Android goes to sleep (PowerManager.goToSleep) and suspends at once. There is no
 * quick-wake window and no power-off after a window any more. Wake: a remote key (PM51 wake sources
 * keypad0 / ir0 / bt-gpio / mute-gpio, set at boot by overlay/v1/lumen_power.rc) wakes the SoC, the vendor
 * power HAL injects KEY_POWER, Android wakes and PowerPolicy's SCREEN_ON path lights the lamp (no boot
 * animation, the same app resumes). If the lamp-off is not confirmed within {@value #STR_LAMP_WAIT_MS}
 * ms, Android sleeps anyway (the vendor suspend powers the lamp down).
 *
 * <b>STR blockers</b> ({@link StrGate}): kill switch persist.lumen.allow_str=0, an update being installed,
 * an updated slot not yet confirmed, and above all a connected USB host (with adb of a computer on the
 * cable the USB device controller keeps a clock on and PM51 resets the chip 20 s after the suspend,
 * boot_reason 0xF1: the root cause of every self-reboot on 2026-10-06). While a blocker holds, the
 * projector stays in the v6.5 lamp-only standby below (display on, lamp off, no reset); when it clears
 * (USB_STATE broadcast, the updater, or the {@value #GATE_RECHECK_MS} ms re-check) the STR follows.
 * Behind persist.lumen.str_usb_drop=1 (default 0) the USB gadget is dropped before the sleep instead
 * and restored at SCREEN_ON (for a later device test). Only with allow_str=0 the v6.5 standby window
 * ends in the real power-off (deadline); a blocked standby otherwise waits for the user or the gate.
 *
 * <b>Lamp-only standby</b> (v6.5, now only while STR is blocked; main thread), the phases of {@link StandbyState}: NONE -> {@link #enter} ->
 * ENTERING (lamp-off running) -> HELD (lamp confirmed off) -> {@link #exit} -> NONE (lamp-on via
 * 147/148 + 195(true), curtain reveal). Enter: user activity first (so a running dream ends awake, never
 * dozing), the screen wakelock (SCREEN_BRIGHT | ON_AFTER_RELEASE "z9x:standby") and partial
 * "z9x:quickwake"; overlays closed; the wake curtain black and the opaque {@link StandbyActivity} started
 * BEFORE a running dream is ended ({@value #STOP_DREAM_DELAY_MS} ms later); the motion triggers off, every
 * player paused and the sound muted; then {@link LampControl#lampOff}. While HELD: the lamp watchdog (196 every
 * 15 s; relit -> 195(false); more than 3 relights an hour -> power off), a thermal listener (SEVERE -> power off), the black screen
 * re-fronted when covered, an HDMI session never wakes, vendor AK / AF / eye events re-check 196.
 * The lamp-off not confirmed {@link LampControl#OFF_GIVE_UP_MS} + {@value #LAMP_GIVE_UP_EXTRA_MS} ms
 * after enter: power off (blocked) / STR (allowed). Exit by the user: STB_POWER, OK / ENTER, HOME,
 * the mic key; never by an HDMI plug / HPD / +5V; by HDMI-CEC only through org.lumen.projector.cec.CecPolicy
 * and its guards (exit reason "cec_otp:..."). The lamp-only standby sends the CEC &lt;Standby&gt; itself
 * (CecPolicy.onLampOnlyStandby): Android stays awake, so the framework does not. A wake request while our power-off or the STR sleep is already in flight is only logged.
 *
 * <b>Foreign sleeps</b> (CEC standby, adb, a factory remote's POWER): PowerPolicy turns the lamp off on
 * SCREEN_OFF; with STR allowed a short partial wakelock "z9x:sleepprep" (at most {@value
 * #SLEEP_PREP_MS} ms) lets that lamp-off finish before the suspend; with a blocker "z9x:quickwake" is
 * held until it clears ({@link #onSleepGate}). A SCREEN_OFF during our standby hands over (the lamp is
 * already off: nothing more is sent to the HAL before the suspend).
 *
 * <b>Sleep or power off</b> ({@link SleepRule}, the stock getShutdownMode of the family's framework): the STR request
 * of a standby, the vendor prepare of any sleep Lumen starts and the STR gate of a foreign sleep ask it once per sleep
 * ({@link #powerOffInsteadOfSleep}); where stock powers off (setup not complete, the 15th sleep of a boot) the
 * projector powers off instead of the STR, and no vendor prepare goes out.
 *
 * <b>Updates</b>: an update being installed or a slot on probation blocks STR (see above);
 * the updater's "restart when turned off" ({@link OtaStateReceiver}) reboots with reason lumen-ota
 * instead of the next STR, and that next boot goes dark again by itself ({@link BootDark}).
 *
 * <b>Boot-dark</b> ({@link #onBootCompleted}): a reset nobody asked for while the projector was dark and ours powers it
 * off again ({@link BootDark}: the exact rule).
 *
 * <b>Failed power-off</b>: retried {@value #SHUTDOWN_RETRY_MS} ms later, up to 3 times, then every
 * {@value #SHUTDOWN_LATE_RETRY_MS} ms while the projector stays dark.
 *
 * <b>Persistence</b>: {@link PowerMarks} keep the power state (active / standby / sleep / off) with its boot and the deadline
 * (allow_str=0 only), so a restarted process re-enters standby in the same boot and the next boot knows the previous state.
 * Read synchronously in {@link #install} (App.onCreate).
 *
 * <b>Around it</b>: {@link StandbyState} says to everybody that the standby is on, {@link QuietSession} keeps the projector
 * silent, {@link MotionHold} the vendor's motion triggers off.
 */
public final class StandbyController {
    private static final String TAG = "LumenStandby";

    private static final long WATCH_MS = 15_000;
    private static final int RELIGHT_MAX_PER_HOUR = 3;
    /** After StandbyActivity's onStop: a covering app gets this long before the black screen returns. */
    static final long COVER_SETTLE_MS = 1_000;
    static final int REFRONT_MAX_PER_MIN = 3;
    private static final long SHUTDOWN_RETRY_MS = 30_000;
    private static final int SHUTDOWN_FAST_TRIES = 3;
    /** After the fast retries: another power-off attempt this often while the projector stays dark. */
    static final long SHUTDOWN_LATE_RETRY_MS = 10 * 60_000L;
    /** A shutdown requested without an error that has not happened after this long counts as failed. */
    static final long SHUTDOWN_STUCK_MS = 120_000;
    /** Give-up timer slack after LampControl.OFF_GIVE_UP_MS (its own result normally comes first). */
    static final long LAMP_GIVE_UP_EXTRA_MS = 5_000;
    /** Temperatures are logged every this many watchdog ticks (15 s each). */
    private static final int TEMP_LOG_EVERY = 4;
    private static final String[] THERMAL_ZONES = {
            "/sys/class/thermal/thermal_zone0/temp", "/sys/class/thermal/thermal_zone1/temp"};
    /** The curtain and StandbyActivity get this long to draw before a running dream is ended. */
    static final long STOP_DREAM_DELAY_MS = 150;
    /** Extra 196 re-checks after a vendor AK / AF event during standby (ms after the event). */
    static final long[] AK_RECHECK_MS = {500, 1_000, 2_000, 4_000, 8_000};
    private static final Object AK_RECHECK_TOKEN = new Object();
    /** STR: Android sleeps this long after enter even if the lamp-off is not confirmed yet. */
    static final long STR_LAMP_WAIT_MS = 6_000;
    /** STR blocked: the gate is re-checked this often (besides the USB_STATE / updater events). */
    static final long GATE_RECHECK_MS = 15_000;
    /** Still interactive this long after our goToSleep: retried through the gate re-check. */
    private static final long SLEEP_CHECK_MS = 3_000;
    /** Foreign sleep with STR allowed: the suspend waits at most this long for our lamp-off. */
    static final long SLEEP_PREP_MS = 10_000;
    /** persist.lumen.str_usb_drop=1: the gadget gets this long to go down before the gate looks again. */
    private static final long USB_DROP_SETTLE_MS = 2_000;

    private static Context sApp;
    private static PowerManager sPm;
    private static PowerManager.WakeLock sScreenLock;
    private static PowerManager.WakeLock sHoldLock;
    /** "z9x:sleepprep": a foreign sleep's lamp-off finishes before the suspend (timeout SLEEP_PREP_MS). */
    private static PowerManager.WakeLock sPrepLock;

    private static String sReason = "";
    private static int sLampGen = -1;
    /** Deadline (uptime) or -1. Main thread. */
    private static long sDeadlineUptime = -1;
    private static String sDeadlineWhy = "";
    private static boolean sPoweringOff;
    private static int sShutdownTries;
    /**
     * The power-off in flight is the boot-dark one: retried although standby could not be entered,
     * until any user activity (a global key, a wake) is seen. Main thread.
     */
    private static boolean sBootDark;
    /** Uptime of the last enter (log). Main thread. */
    private static long sEnteredAt;
    /** Watchdog ticks of the current standby (temperature log). Main thread. */
    private static int sWatchTicks;
    private static PowerManager.OnThermalStatusChangedListener sThermal;
    /** Vendor AK / AF focus events seen during the current standby (diagnostic). Main thread. */
    private static int sVendorMotionEvents;
    /** Deadline (wall clock) of this boot's standby, restored after a process restart; -1 = none. */
    private static long sRestoreDeadlineWall = -1;
    /** The current standby's lamp-off was confirmed (196 false / 195(false) done). Main thread. */
    private static boolean sLampOffConfirmed;
    /** Our goToSleep for STR is in flight (until SCREEN_OFF or the sleep check). Main thread. */
    private static boolean sStrRequested;
    /** The STR blocker that keeps the current standby / sleep awake, null = none. Main thread. */
    private static String sBlockedWhy;
    /** persist.lumen.str_usb_drop=1: the gadget drop was tried for this standby / sleep. Main thread. */
    private static boolean sUsbDropTried;
    /** An update restart (reboot instead of STR) is in flight. */
    private static volatile boolean sUpdateReboot;
    private static BroadcastReceiver sGateWatch;
    private static BroadcastReceiver sHomeWatch;
    private static final ArrayDeque<Long> sRelights = new ArrayDeque<>();
    private static final ArrayDeque<Long> sRefronts = new ArrayDeque<>();

    private static final Runnable sDeadlineRun = StandbyController::onDeadline;
    private static final Runnable sWatchRun = StandbyController::watchLamp;
    private static final Runnable sLampGiveUpRun = StandbyController::onStandbyLampGiveUp;
    private static final Runnable sSleepGiveUpRun = StandbyController::onSleepLampGiveUp;
    private static final Runnable sBootDarkRetryRun = () -> {
        if (sBootDark && !StandbyState.entered()) powerOffNow("boot-dark power-off (late retry)");
    };
    private static final Runnable sStopDreamRun = () -> {
        if (StandbyState.entered()) stopDream();
    };
    private static final Runnable sStrLampWaitRun = StandbyController::onStrLampWait;
    private static final Runnable sGateRecheckRun = () -> onGateChanged(sApp, "re-check");
    private static final Runnable sSleepCheckRun = StandbyController::onSleepCheck;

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
        if (sPm != null) {
            sScreenLock = sPm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE,
                    "z9x:standby");
            sScreenLock.setReferenceCounted(false);
            sHoldLock = sPm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "z9x:quickwake");
            sHoldLock.setReferenceCounted(false);
            sPrepLock = sPm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "z9x:sleepprep");
            sPrepLock.setReferenceCounted(false);
        }
        LampControl.install();
        BootDark.install(sApp);
        QuietSession.install(sApp);
        MotionHold.install(sApp);
        restoreFromMarks();
    }

    /** Lumen OS 1.0: STR unless the kill switch persist.lumen.allow_str=0 is set. */
    static boolean allowStr() {
        return StrGate.allowStr();
    }

    private static boolean interactive() {
        try {
            return sPm == null || sPm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    // =================================================================== enter / exit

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
        try {
            install(ctx);
            if (StandbyState.entered()) {
                Log.i(TAG, "enter (" + reason + "): already in standby (" + sReason + ")");
                return true;
            }
            if (sScreenLock == null || !interactive()) {
                Log.w(TAG, "enter (" + reason + "): " + (sScreenLock == null ? "no wakelock" : "display already off")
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
            sPoweringOff = false;
            sShutdownTries = 0;
            sEnteredAt = SystemClock.uptimeMillis();
            sVendorMotionEvents = 0;
            sWatchTicks = 0;
            sRelights.clear();
            sRefronts.clear();
            sStrRequested = false;
            sUsbDropTried = false;
            sLampOffConfirmed = false;
            clearBlocked();
            Log.i(TAG, "standby: enter (" + reason + ")" + (allowStr() ? "" : " [allow_str=0: v6.5 standby window]"));
            acquire(sScreenLock);
            acquire(sHoldLock);
            MotionHold.hold();
            try { OverlayHost.get(sApp).dismissAll(false); } catch (Throwable t) { Log.w(TAG, "dismiss: " + t); }
            try { Notify.hide(); } catch (Throwable t) { Log.w(TAG, "notify: " + t); }
            // curtain black and the black activity first; the dream window goes only after they
            // had time to draw (the dream's lamp dim is restored before 195(false))
            try { PowerUi.onStandbyEnter(); } catch (Throwable t) { Log.w(TAG, "PowerUi.onStandbyEnter: " + t); }
            org.lumen.hdmi.SleepSource.standbyBegins();      // the black screen covers an HDMI picture next
            StandbyActivity.show(sApp);
            Ui.main().removeCallbacks(sStopDreamRun);
            Ui.main().postDelayed(sStopDreamRun, STOP_DREAM_DELAY_MS);
            QuietSession.begin();
            registerHomeWatch();
            PowerMarks.state(PowerMarks.STANDBY, -1, reason);
            sLampGen = LampControl.lampOff("standby", StandbyState::entered,
                    (ok, detail) -> Ui.main().post(() -> onLampOffResult(ok, detail)));
            // review 6.5: the deadline and the lamp give-up do not wait for any HAL result (a gmpf
            // call blocking on lumen-hal must never keep the projector up with the lamp maybe lit).
            // Lumen OS 1.0: the power-off deadline exists only with the kill switch allow_str=0.
            long restore = sRestoreDeadlineWall;
            sRestoreDeadlineWall = -1;
            if (!allowStr()) {
                if (restore > 0) {
                    setDeadline(SystemClock.uptimeMillis() + Math.max(0, restore - System.currentTimeMillis()), "standby (restored)");
                } else {
                    armDeadline(PowerPolicy.quickWakeMinutesNow(sApp), "standby", false);
                }
            }
            Ui.main().removeCallbacks(sLampGiveUpRun);
            Ui.main().postDelayed(sLampGiveUpRun, LampControl.OFF_GIVE_UP_MS + LAMP_GIVE_UP_EXTRA_MS);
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

    /** z9x thread hop of a failed enter: the Android sleep, like the system POWER key. */
    private static void fallbackSleep(String reason) {
        try {
            if (sPm != null && sPm.isInteractive()) {
                Log.w(TAG, "standby not possible (" + reason + "): Android sleep");
                org.lumen.hdmi.SleepSource.goToSleep(sApp, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
            }
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep", t);
        }
    }

    private static void onLampOffResult(boolean ok, String detail) {
        if (!StandbyState.entered()) return;
        if (!ok) {
            powerOffNow("lamp still on " + LampControl.OFF_GIVE_UP_MS / 1000 + " s after standby started (" + detail + ")");
            return;
        }
        sLampOffConfirmed = true;
        if (StandbyState.phase() == HELD) return;                      // a HAL reconnect confirmed it again
        StandbyState.to(HELD);
        Ui.main().removeCallbacks(sLampGiveUpRun);
        Ui.main().removeCallbacks(sStrLampWaitRun);
        Log.i(TAG, "standby: lamp off (" + detail + ") after " + (SystemClock.uptimeMillis() - sEnteredAt) + " ms");
        evaluateStr("lamp off");                            // Lumen OS 1.0: STR now unless blocked
        if (sStrRequested || sUpdateReboot || StandbyState.phase() != HELD) return;
        // STR blocked: the v6.5 lamp-only standby with its watchdog
        Ui.main().removeCallbacks(sWatchRun);
        Ui.main().postDelayed(sWatchRun, WATCH_MS);        // a deadline (allow_str=0) was armed at enter
        registerThermal();
        // Android stays awake: the framework sends no CEC <Standby>, the cec module does (tv_send_standby_on_sleep)
        org.lumen.projector.cec.CecPolicy.onLampOnlyStandby(sApp, sReason);
    }

    /**
     * Main thread, {@value #STR_LAMP_WAIT_MS} ms after enter: the lamp-off is still not confirmed (a slow
     * motor stop, a busy HAL). With STR allowed Android sleeps anyway: the vendor suspend (gmpf_suspend)
     * powers the lamp down with everything else. Blocked: the 65 s give-up below decides.
     */
    private static void onStrLampWait() {
        if (StandbyState.phase() != ENTERING || sStrRequested || sUpdateReboot || sPoweringOff) return;
        String b = StrGate.blocker(sApp);
        if (b != null) return;
        Log.w(TAG, "standby: lamp-off not confirmed " + STR_LAMP_WAIT_MS / 1000 + " s after enter (pending="
                + LampControl.isOffPending() + "): STR anyway, the vendor suspend powers the lamp down");
        StandbyState.to(HELD);
        goDark("lamp-off not confirmed");
    }

    // =================================================================== STR gate (Lumen OS 1.0)

    /** Main thread, HELD: STR now unless a blocker holds (then lamp-only standby until it clears). */
    private static void evaluateStr(String why) {
        if (StandbyState.phase() != HELD || sStrRequested || sUpdateReboot || sPoweringOff) return;
        String b = StrGate.blocker(sApp);
        if (StrGate.isUsb(b) && StrGate.usbDropEnabled() && !sUsbDropTried) {
            sUsbDropTried = true;
            StrGate.dropUsb("standby: " + b);
            Ui.main().removeCallbacks(sGateRecheckRun);
            Ui.main().postDelayed(sGateRecheckRun, USB_DROP_SETTLE_MS);
            return;
        }
        if (b == null) {
            goDark(why);
            return;
        }
        noteBlocked(b);
    }

    /** What {@link #onSleepGate} would decide now: no STR blocker, no update reboot (SleepSource.beforeSleep). */
    static boolean strWouldBeAllowed() {
        if (sApp == null || sUpdateReboot) return false;
        return StrGate.blocker(sApp) == null && !OtaStateReceiver.rebootWhenOffPending(sApp);
    }

    /**
     * The stock choice between this sleep and a power off ({@link SleepRule}, asked once per sleep: the STR request of
     * a standby, the vendor prepare of a sleep Lumen starts, the STR gate of a sleep it did not start). True when the
     * answer is a power off, which is then under way (the CPU held until ShutdownThread has it); false = the sleep.
     * Any thread.
     */
    static boolean powerOffInsteadOfSleep(String where) {
        if (sApp == null || sUpdateReboot || OtaStateReceiver.rebootWhenOffPending(sApp)) return false;   // the update restart first
        String off = SleepRule.decide(sApp);
        if (off == null) return false;
        acquire(sHoldLock);
        powerOffNow("sleep (" + where + "): " + off + ", stock powers off instead of STR");
        return true;
    }

    /** Our power-off has started (VendorSleep sends no STR prepare then, as stock only prepares a sleep). */
    static boolean poweringOff() {
        return sPoweringOff;
    }

    /**
     * Display off (PowerPolicy at SCREEN_OFF, a process restart while asleep, the gate re-check): keep
     * the CPU awake ("z9x:quickwake") while a blocker holds, else let it suspend, or power off where the
     * stock would ({@link #powerOffInsteadOfSleep}). Main thread.
     */
    static void onSleepGate(String why) {
        if (sApp == null || interactive()) return;
        String b = StrGate.blocker(sApp);
        if (StrGate.isUsb(b) && StrGate.usbDropEnabled() && !sUsbDropTried) {
            sUsbDropTried = true;
            acquire(sHoldLock);
            StrGate.dropUsb("sleep: " + b);
            Ui.main().removeCallbacks(sGateRecheckRun);
            Ui.main().postDelayed(sGateRecheckRun, USB_DROP_SETTLE_MS);
            return;
        }
        if (b != null) {
            acquire(sHoldLock);
            noteBlocked(b);
            return;
        }
        if (sUpdateReboot) return;
        if (OtaStateReceiver.consumeRebootWhenOff(sApp)) {
            rebootForUpdate();
            return;
        }
        if (powerOffInsteadOfSleep(why)) return;           // a sleep Lumen did not start: asked here, once
        boolean held = sHoldLock != null && sHoldLock.isHeld();
        clearBlocked();
        VendorSleep.maybeSend(sApp, why, true);   // the stock prepare's vendor step, before the CPU is let go
        release(sHoldLock);
        Log.i(TAG, "sleep: STR allowed (" + why + ")" + (held ? ", wakelock released" : ""));
    }

    /**
     * Something the gate depends on changed (USB_STATE, the updater, the periodic re-check). Main thread
     * (OtaStateReceiver posts here).
     */
    static void onGateChanged(Context ctx, String why) {
        if (sApp == null) {
            if (ctx == null) return;
            install(ctx);
        }
        Ui.main().removeCallbacks(sGateRecheckRun);
        if (StandbyState.phase() == HELD) {
            evaluateStr(why);
        } else if (!StandbyState.entered()) {
            if (interactive()) clearBlocked();
            else onSleepGate(why);
        }
    }

    private static void noteBlocked(String b) {
        if (!b.equals(sBlockedWhy)) {
            Log.i(TAG, "STR blocked (" + b + "): " + (StandbyState.entered() ? "lamp-only standby" : "display off, CPU kept awake")
                    + " until it clears");
        }
        sBlockedWhy = b;
        registerGateWatch();
        Ui.main().removeCallbacks(sGateRecheckRun);
        Ui.main().postDelayed(sGateRecheckRun, GATE_RECHECK_MS);
    }

    private static void clearBlocked() {
        if (sBlockedWhy != null) Log.i(TAG, "STR no longer blocked (was: " + sBlockedWhy + ")");
        sBlockedWhy = null;
        unregisterGateWatch();
        Ui.main().removeCallbacks(sGateRecheckRun);
    }

    /** The current STR blocker of this standby / sleep, null = none (diagnostics). */
    public static String strBlocker() {
        return sBlockedWhy;
    }

    /**
     * STR allowed (main thread, HELD): reboot for a pending update ("restart when turned off"), else
     * Android sleep now; the SoC suspends right after (no wakelock of ours is left once the display is off).
     */
    private static void goDark(String why) {
        clearBlocked();
        if (sUpdateReboot) return;
        if (OtaStateReceiver.consumeRebootWhenOff(sApp)) {
            rebootForUpdate();
            return;
        }
        if (!StandbyState.entered() || sStrRequested || sPoweringOff) return;   // a power-off (boot-dark) wins
        if (!interactive()) return;                         // already asleep: SCREEN_OFF does the rest
        if (powerOffInsteadOfSleep("standby")) return;      // the stock choice comes before the vendor's prepare
        sStrRequested = true;
        Log.i(TAG, "STR: lamp off, Android sleep now (" + sReason + "; " + why + ")");
        PowerMarks.state(PowerMarks.SLEEP, -1, "str: " + sReason);
        try {
            // stock order: <Active Source> 0.0.0.0 first when an HDMI picture was up, then the framework's standby
            org.lumen.hdmi.SleepSource.goToSleep(sApp, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep failed: lamp-only standby, retried", t);
            sStrRequested = false;
            PowerMarks.state(PowerMarks.STANDBY, -1, sReason);
            noteBlocked("goToSleep failed");
            return;
        }
        Ui.main().removeCallbacks(sSleepCheckRun);
        Ui.main().postDelayed(sSleepCheckRun, SLEEP_CHECK_MS);
    }

    /** Main thread, SLEEP_CHECK_MS after our goToSleep: still awake -> lamp-only standby, retried. */
    private static void onSleepCheck() {
        if (!sStrRequested || !StandbyState.entered() || !interactive()) return;
        sStrRequested = false;
        Log.w(TAG, "still awake " + SLEEP_CHECK_MS / 1000 + " s after goToSleep: lamp-only standby, STR retried");
        PowerMarks.state(PowerMarks.STANDBY, -1, sReason);
        noteBlocked("Android did not go to sleep");
        if (StandbyState.phase() == HELD) {
            Ui.main().removeCallbacks(sWatchRun);
            Ui.main().postDelayed(sWatchRun, WATCH_MS);
            registerThermal();
            org.lumen.projector.cec.CecPolicy.onLampOnlyStandby(sApp, sReason);
        }
    }

    /**
     * "Restart when I turn the projector off" (OtaStateReceiver): the reboot replaces this STR; the
     * next boot goes dark at once ({@link BootDark}). The reason "reboot,lumen-ota" is an
     * orderly init reason, so the boot-dark check never treats it as an unattended reset.
     */
    private static void rebootForUpdate() {
        if (sUpdateReboot) return;
        sUpdateReboot = true;
        clearBlocked();
        Log.w(TAG, "update ready: restarting instead of STR (the next boot stays dark)");
        PowerMarks.worker().post(() -> {
            try {
                BootDark.nextBootDark(true);
                BootDark.orderly("update restart");
                sPm.reboot("lumen-ota");                      // REBOOT (platform signature); blocks
            } catch (Throwable t) {
                Log.e(TAG, "update restart failed: STR instead", t);
                BootDark.nextBootDark(false);
                Ui.main().post(() -> {
                    sUpdateReboot = false;
                    onGateChanged(sApp, "update restart failed");
                });
            }
        });
    }

    /** USB_STATE while a blocker holds: the cable or the host may be gone. Main thread. */
    private static void registerGateWatch() {
        if (sGateWatch != null || sApp == null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    if (sGateWatch != this) return;
                    onGateChanged(sApp, "usb state");
                } catch (Throwable t) {
                    Log.w(TAG, "gate watch: " + t);
                }
            }
        };
        try {
            sApp.registerReceiver(r, StrGate.usbStateFilter(), Context.RECEIVER_EXPORTED);
            sGateWatch = r;
        } catch (Throwable t) {
            Log.w(TAG, "gate watch register: " + t);
        }
    }

    private static void unregisterGateWatch() {
        BroadcastReceiver r = sGateWatch;
        sGateWatch = null;
        if (r != null) {
            try { sApp.unregisterReceiver(r); } catch (Throwable t) { Log.w(TAG, "gate watch unregister: " + t); }
        }
    }

    /** Foreign sleep with STR allowed: the suspend waits for our lamp-off (at most SLEEP_PREP_MS). */
    static void acquireSleepPrep() {
        try { if (sPrepLock != null) sPrepLock.acquire(SLEEP_PREP_MS); } catch (Throwable t) { Log.w(TAG, "sleepprep: " + t); }
    }

    static void releaseSleepPrep() {
        release(sPrepLock);
    }

    /**
     * Main thread, {@link LampControl#OFF_GIVE_UP_MS} + {@value #LAMP_GIVE_UP_EXTRA_MS} ms after enter:
     * the lamp-off is still not confirmed (a HAL call blocked, the lumen-hal queue wedged, or no result
     * at all). The lamp may be lit behind a "sleeping" projector: power off. powerOffNow runs on
     * lumen-standby, never on lumen-hal.
     */
    private static void onStandbyLampGiveUp() {
        if (StandbyState.phase() != ENTERING) return;
        if (StrGate.blocker(sApp) == null && !sStrRequested && !sPoweringOff) {
            StandbyState.to(HELD);
            goDark("lamp-off not confirmed after " + (SystemClock.uptimeMillis() - sEnteredAt) / 1000 + " s");
            return;
        }
        powerOffNow("lamp-off not confirmed " + (SystemClock.uptimeMillis() - sEnteredAt) / 1000
                + " s after standby started (HAL blocked or not answering; pending=" + LampControl.isOffPending() + ")");
    }

    /**
     * PowerPolicy.onScreenOff / resumeSleep (main thread): the same give-up for a foreign sleep, armed
     * when its lamp-off starts. Fires only while the display is still off and that lamp-off is still
     * pending (a SCREEN_ON starts a lamp-on, which ends the pending lamp-off).
     */
    static void armSleepGiveUp() {
        Ui.main().removeCallbacks(sSleepGiveUpRun);
        Ui.main().postDelayed(sSleepGiveUpRun, LampControl.OFF_GIVE_UP_MS + LAMP_GIVE_UP_EXTRA_MS);
    }

    private static void onSleepLampGiveUp() {
        if (interactive() || !LampControl.isOffPending()) return;
        if (StrGate.blocker(sApp) == null) return;          // STR: the vendor suspend powers the lamp down
        powerOffNow("lamp-off not confirmed " + (LampControl.OFF_GIVE_UP_MS + LAMP_GIVE_UP_EXTRA_MS) / 1000
                + " s after the display went off (HAL blocked or not answering)");
    }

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
        if ((sStrRequested && interactive()) || sUpdateReboot) {
            // goToSleep (or the update restart) is already under way: 195(true) now would only flash
            // the lamp before the display goes off; the next press wakes from STR
            Log.i(TAG, "standby: wake (" + why + ") ignored: " + (sUpdateReboot ? "update restart" : "STR sleep")
                    + " already in progress");
            return;
        }
        if (StandbyState.shutdownInFlight()) {
            // review 6.5: 195(true) now would light the lamp while ShutdownThread powers off anyway
            Log.i(TAG, "standby: wake (" + why + ") ignored: power-off in progress");
            return;
        }
        if (!StandbyState.entered()) {
            Log.i(TAG, "standby: exit (" + why + ") before the restart re-enter ran");
        } else {
            Log.i(TAG, "standby: exit (" + why + ") after " + sReason
                    + (sVendorMotionEvents > 0 ? "; vendor AK/AF events during standby: " + sVendorMotionEvents : ""));
        }
        StandbyState.to(NONE);
        SleepRule.woke();                                   // this standby ended awake: the next sleep asks again
        org.lumen.hdmi.SleepSource.standbyEnds();
        sRestoreDeadlineWall = -1;
        sBootDark = false;                                  // a wake is user activity
        sShutdownTries = 0;
        sStrRequested = false;
        sUsbDropTried = false;
        cancelDeadline();
        removeStandbyCallbacks();
        clearBlocked();
        StrGate.restoreUsb("standby exit");
        unregisterHomeWatch();
        unregisterThermal();
        try { PowerUi.onStandbyExit(); } catch (Throwable t) { Log.w(TAG, "PowerUi.onStandbyExit: " + t); }
        LampControl.lampOn("standby exit", () -> true, 0, () -> !StandbyState.entered());
        StandbyActivity.finishIfShown();
        QuietSession.end("standby exit");
        MotionHold.giveBack("standby exit");
        PowerMarks.state(PowerMarks.ACTIVE, -1, why);
        release(sHoldLock);
        userActivity();
        release(sScreenLock);                               // ON_AFTER_RELEASE: idle timer restarts
        tell();
        org.lumen.projector.cec.CecPolicy.onStandbyExit(sApp, why);   // soundbar back on (CEC)
        org.lumen.hdmi.InputWindow.get().onStandbyEnd();    // a switch to HDMI that waited during the standby
        // Lumen OS 1.0.4: "Open at power-on" (the chosen HDMI input, if any)
    }

    // =================================================================== screen hooks (PowerPolicy)

    /**
     * SCREEN_OFF (main thread, before PowerPolicy's own lamp-off): our STR sleep or a foreign sleep during
     * standby. Hand over: activity, focus, the screen lock and the watchdog go; the mute stays until
     * SCREEN_ON; a deadline (allow_str=0) is kept. Returns true when this standby had already confirmed
     * the lamp off (PowerPolicy then sends nothing more to the HAL before the suspend).
     */
    static boolean onScreenOff() {
        Ui.main().removeCallbacks(sSleepCheckRun);
        boolean ours = sStrRequested;
        sStrRequested = false;
        if (!StandbyState.entered()) return false;
        boolean lampOff = sLampOffConfirmed;
        Log.i(TAG, "display off " + (ours ? "for STR" : "during standby") + " (" + sReason + ")"
                + (lampOff ? ", lamp already off" : ", lamp-off not confirmed yet: the sleep path takes over"));
        StandbyState.to(NONE);
        removeStandbyCallbacks();
        unregisterHomeWatch();
        unregisterThermal();
        clearBlocked();                                     // PowerPolicy re-evaluates for the sleep
        StandbyActivity.finishIfShown();
        QuietSession.letGo();
        release(sScreenLock);
        tell();
        // the motion triggers stay off while the display is off (a bump must not run AK / AF on a dark
        // projector); they are restored at SCREEN_ON (onScreenOn)
        return lampOff;
    }

    /** SCREEN_ON (main thread): any deadline ends, the wakelocks go, a dropped USB gadget comes back. */
    static void onScreenOn() {
        SleepRule.woke();                                   // the next sleep gets its own stock answer
        sShutdownTries = 0;
        sStrRequested = false;
        sUsbDropTried = false;
        cancelDeadline();
        Ui.main().removeCallbacks(sSleepGiveUpRun);
        Ui.main().removeCallbacks(sSleepCheckRun);
        release(sPrepLock);
        StrGate.restoreUsb("screen on");
        if (!StandbyState.entered()) {
            clearBlocked();
            release(sHoldLock);
            PowerMarks.state(PowerMarks.ACTIVE, -1, "screen on");
            QuietSession.unmute("screen on");               // muted by the standby before the sleep
            MotionHold.giveBack("screen on");               // switched off by that standby
        }
    }

    // =================================================================== deadline

    /**
     * Arms the power-off deadline (minutes: 0 = now, PowerPolicy.QUICK_WAKE_ALWAYS = never).
     * keepEarlier: an already armed deadline stays when it is earlier. Main thread.
     */
    static void armDeadline(int minutes, String why, boolean keepEarlier) {
        if (minutes == PowerPolicy.QUICK_WAKE_ALWAYS) {
            Log.i(TAG, "deadline: never (" + why + "); wakelock held until the projector is used again");
            if (!keepEarlier) cancelDeadline();
            PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : PowerMarks.SLEEP, keepEarlier && sDeadlineUptime >= 0
                    ? wallOf(sDeadlineUptime) : -1, why);
            return;
        }
        long at = SystemClock.uptimeMillis() + Math.max(0, minutes) * 60_000L;
        if (keepEarlier && sDeadlineUptime >= 0 && sDeadlineUptime <= at) {
            Log.i(TAG, "deadline kept (" + sDeadlineWhy + ", in " + (sDeadlineUptime - SystemClock.uptimeMillis()) / 1000
                    + " s); not re-armed for " + why);
            PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : PowerMarks.SLEEP, wallOf(sDeadlineUptime), why);
            return;
        }
        setDeadline(at, why);
    }

    private static void setDeadline(long uptimeAt, String why) {
        Ui.main().removeCallbacks(sDeadlineRun);
        sDeadlineUptime = uptimeAt;
        sDeadlineWhy = why;
        long in = Math.max(0, uptimeAt - SystemClock.uptimeMillis());
        Log.i(TAG, "deadline in " + in / 1000 + " s (" + why + "): power off (allow_str=0)");
        Ui.main().postAtTime(sDeadlineRun, uptimeAt);
        PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : PowerMarks.SLEEP, wallOf(uptimeAt), why);
    }

    static void cancelDeadline() {
        if (sDeadlineUptime >= 0) Log.i(TAG, "deadline canceled (" + sDeadlineWhy + ")");
        Ui.main().removeCallbacks(sDeadlineRun);
        sDeadlineUptime = -1;
    }

    private static long wallOf(long uptime) {
        return System.currentTimeMillis() + (uptime - SystemClock.uptimeMillis());
    }

    private static void onDeadline() {
        sDeadlineUptime = -1;
        if (allowStr()) {
            // the kill switch was lifted while a v6.5 window ran: STR instead of the power-off
            Log.i(TAG, "deadline (" + sDeadlineWhy + "): allow_str is on again, STR gate instead of a power-off");
            onGateChanged(sApp, "deadline");
            return;
        }
        if (!StandbyState.entered() && interactive()) {
            Log.i(TAG, "deadline (" + sDeadlineWhy + ") while in use: ignored");
            return;
        }
        if (LampControl.isOffPending() && (StandbyState.entered() || !interactive())) {
            // never power off before the lamp-off result; the give-up timer handles a stuck lamp-off
            setDeadline(SystemClock.uptimeMillis() + 5_000, sDeadlineWhy);
            return;
        }
        powerOffNow("standby window over (" + sDeadlineWhy + ", allow_str=0)");
    }

    // =================================================================== power off

    /** Real power-off (ShutdownThread, reason userrequested -> lumen_poweroff.sh stops the PM watchdog). Main thread. */
    static void powerOffNow(final String why) {
        if (!Ui.main().isCurrentThread()) {
            Ui.main().post(() -> powerOffNow(why));
            return;
        }
        if (sPoweringOff) return;
        sPoweringOff = true;
        Log.w(TAG, "POWER OFF: " + why);
        cancelDeadline();
        Ui.main().removeCallbacks(sWatchRun);
        Ui.main().removeCallbacks(sLampGiveUpRun);
        Ui.main().removeCallbacks(sSleepGiveUpRun);
        Ui.main().removeCallbacks(sBootDarkRetryRun);
        try { SleepTimer.stop(); } catch (Throwable t) { Log.w(TAG, "timer: " + t); }
        PowerMarks.worker().post(() -> {
            PowerMarks.offNow(why);                         // before the shutdown request
            final long at = StandbyState.shutdownAsked(SHUTDOWN_STUCK_MS);
            try {
                // REBOOT permission (signature|privileged, platform signature); wait=false: returns
                // once ShutdownThread has the request
                sPm.shutdown(false, PowerManager.SHUTDOWN_USER_REQUESTED, false);
                Log.i(TAG, "shutdown requested");
                Ui.main().postDelayed(() -> {
                    if (StandbyState.isLastShutdown(at)) {
                        onShutdownFailed(why, "no shutdown " + SHUTDOWN_STUCK_MS / 1000 + " s after the request");
                    }
                }, SHUTDOWN_STUCK_MS);
            } catch (Throwable t) {
                StandbyState.shutdownFailed();
                Log.e(TAG, "shutdown failed", t);
                Ui.main().postDelayed(() -> onShutdownFailed(why, String.valueOf(t)), SHUTDOWN_RETRY_MS);
            }
        });
    }

    /**
     * Main thread: a power-off did not happen. Retried while the projector is still dark and ours
     * (standby, a sleep) or the boot-dark power-off has seen no user activity yet: {@value
     * #SHUTDOWN_FAST_TRIES} times right away (the caller waited {@value #SHUTDOWN_RETRY_MS} ms), then
     * every {@value #SHUTDOWN_LATE_RETRY_MS} ms (review 6.5: never "give up" and leave the display
     * chain and the screen wakelock on until a key press).
     */
    private static void onShutdownFailed(String why, String detail) {
        sPoweringOff = false;
        StandbyState.shutdownFailed();
        boolean dark = StandbyState.entered() || !interactive() || sBootDark;
        Log.w(TAG, "power-off did not happen (" + detail + "): " + why);
        if (!dark) {
            Log.w(TAG, "shutdown not retried: the projector is in use again");
            sShutdownTries = 0;
            PowerMarks.state(interactive() ? PowerMarks.ACTIVE : PowerMarks.SLEEP, -1, "shutdown failed");
            return;
        }
        String base = why.replaceAll(" \\((retry|late retry) [0-9]+\\)$", "");
        if (++sShutdownTries <= SHUTDOWN_FAST_TRIES) {
            powerOffNow(base + " (retry " + sShutdownTries + ")");
            return;
        }
        Log.w(TAG, "shutdown failed " + sShutdownTries + " times: next try in " + SHUTDOWN_LATE_RETRY_MS / 60_000
                + " min while the projector stays dark");
        PowerMarks.state(StandbyState.entered() ? PowerMarks.STANDBY : interactive() ? PowerMarks.ACTIVE : PowerMarks.SLEEP, -1, "shutdown failed");
        if (StandbyState.entered() || !interactive()) {
            setDeadline(SystemClock.uptimeMillis() + SHUTDOWN_LATE_RETRY_MS, "power-off retry after " + sShutdownTries + " failures");
        } else {                                            // boot-dark without standby: until a key
            Ui.main().removeCallbacks(sBootDarkRetryRun);
            Ui.main().postDelayed(sBootDarkRetryRun, SHUTDOWN_LATE_RETRY_MS);
        }
    }

    // =================================================================== lamp watchdog

    /** Main thread, every 15 s while HELD: 196 true -> 195(false); too many relights -> power off. */
    private static void watchLamp() {
        if (StandbyState.phase() != HELD) return;
        recheckLamp("standby watchdog");
        refront("watchdog");                                // a covering app never keeps the front
        if (++sWatchTicks % TEMP_LOG_EVERY == 1) logTemperatures();
        Ui.main().postDelayed(sWatchRun, WATCH_MS);
    }

    /**
     * Read-only thermal log of the display-on, lamp-off standby (review 6.5: its thermal behaviour was
     * never measured): thermal zones 0/1 (sysfs, on lumen-standby) and IGmpf 438 getSystemTemperature
     * (lumen-hal), once a minute, plus PowerManager's thermal status.
     */
    private static void logTemperatures() {
        final long mins = (SystemClock.uptimeMillis() - sEnteredAt) / 60_000;
        PowerMarks.worker().post(() -> {
            StringBuilder sb = new StringBuilder("standby temperatures after " + mins + " min:");
            for (String z : THERMAL_ZONES) {
                try (BufferedReader r = new BufferedReader(new FileReader(z))) {
                    String s = r.readLine();
                    sb.append(' ').append(z.substring(z.indexOf("zone") + 4, z.lastIndexOf('/'))).append('=')
                            .append(s == null ? "?" : s.trim());
                } catch (Throwable t) {
                    sb.append(" zone?=err");
                }
            }
            try { sb.append(" thermalStatus=").append(sPm.getCurrentThermalStatus()); } catch (Throwable t) { sb.append(" thermalStatus=?"); }
            final String zones = sb.toString();
            boolean queued = Hal.run((g, g2) -> {
                String sys;
                try { sys = String.valueOf(g.getSystemTemperature()); } catch (Throwable t) { sys = "err"; }
                Log.i(TAG, zones + " system(438)=" + sys);
            });
            if (!queued) Log.i(TAG, zones + " system(438)=HAL not available");
        });
    }

    /** HELD (main thread): THERMAL_STATUS_SEVERE or worse -> power off (review 6.5). */
    private static void registerThermal() {
        if (sThermal != null || sPm == null) return;
        PowerManager.OnThermalStatusChangedListener l = status -> {
            if (sThermal == null || !StandbyState.entered()) return;
            Log.i(TAG, "standby: thermal status " + status);
            if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                powerOffNow("thermal status " + status + " during standby");
            }
        };
        try {
            sThermal = l;
            sPm.addThermalStatusListener(r -> Ui.main().post(r), l);
        } catch (Throwable t) {
            sThermal = null;
            Log.w(TAG, "thermal listener: " + t);
        }
    }

    private static void unregisterThermal() {
        PowerManager.OnThermalStatusChangedListener l = sThermal;
        sThermal = null;
        if (l == null || sPm == null) return;
        try { sPm.removeThermalStatusListener(l); } catch (Throwable t) { Log.w(TAG, "thermal listener remove: " + t); }
    }

    private static void recheckLamp(String why) {
        boolean queued = LampControl.recheckOff(sLampGen, why, relit -> {
            if (relit) Ui.main().post(StandbyController::onRelit);
        });
        if (!queued) Log.w(TAG, "lamp watchdog (" + why + "): HAL not available");
    }

    /**
     * PowerUi (main thread): the vendor started auto keystone / autofocus (focus events 105-118, 120,
     * 333-335, 1003/1004) during standby although the motion triggers are off (another vendor path).
     * Counted and logged, and the lamp is re-checked at once and again {@link #AK_RECHECK_MS} ms later
     * (a vendor AK may light the lamp for its pattern only after its first event; the 15 s watchdog
     * alone would let it shine up to 15 s). Each new event restarts that series.
     */
    public static void onVendorMotionEvent(int type) {
        if (!StandbyState.entered()) return;
        sVendorMotionEvents++;
        Log.w(TAG, "vendor AK/AF focus event " + type + " during standby (#" + sVendorMotionEvents + ")");
        recheckSeries("vendor AK/AF " + type);
    }

    /**
     * PowerUi (main thread): an eye-protection focus event (500 / 501 / 601 / 608) during standby. The
     * vendor's own restore path (setHumanDetectScreenOnOff(1), the ToF HumDet thread keeps running in
     * standby) may relight the lamp: re-check at once and {@link #AK_RECHECK_MS} ms later.
     */
    public static void onVendorLampEvent(int type) {
        if (!StandbyState.entered()) return;
        sVendorMotionEvents++;
        Log.w(TAG, "vendor eye-protection event " + type + " during standby (#" + sVendorMotionEvents + ")");
        recheckSeries("vendor eye " + type);
    }

    /**
     * Main thread: 196 re-checked now and {@link #AK_RECHECK_MS} ms later (each new trigger restarts the
     * series), so a vendor path that lights the lamp is caught within 0.5 s instead of the 15 s
     * watchdog. ENTERING: nothing (LampControl's own lamp-off still runs).
     */
    private static void recheckSeries(final String why) {
        if (StandbyState.phase() != HELD) return;
        recheckLamp(why);
        Ui.main().removeCallbacksAndMessages(AK_RECHECK_TOKEN);
        long now = SystemClock.uptimeMillis();
        for (final long d : AK_RECHECK_MS) {
            Ui.main().postAtTime(() -> {
                if (StandbyState.phase() == HELD) recheckLamp(why + " +" + d + " ms");
            }, AK_RECHECK_TOKEN, now + d);
        }
    }

    private static void onRelit() {
        if (!StandbyState.entered()) return;
        long now = SystemClock.uptimeMillis();
        sRelights.addLast(now);
        while (!sRelights.isEmpty() && now - sRelights.peekFirst() > 3_600_000L) sRelights.removeFirst();
        Log.w(TAG, "lamp watchdog: lamp was on again in standby (" + sRelights.size() + " in the last hour)");
        if (sRelights.size() > RELIGHT_MAX_PER_HOUR) powerOffNow("lamp relit " + sRelights.size() + " times within an hour");
    }

    // =================================================================== StandbyActivity hooks

    /** StandbyActivity left the front without a wake (another activity covered it). Main thread. */
    static void onActivityCovered() {
        if (!StandbyState.entered()) return;
        // not at once: the covering app's sound is already handled by the focus loss + mute; the lamp
        // is re-checked at once (a covering vendor / HDMI window may come with a lamp-on)
        recheckSeries("standby screen covered");
        Ui.main().postDelayed(() -> refront("covered"), COVER_SETTLE_MS);
    }

    /** Brings StandbyActivity back on top, at most REFRONT_MAX_PER_MIN times a minute. Main thread. */
    private static void refront(String why) {
        if (!StandbyState.entered() || StandbyActivity.isShownOnTop()) return;
        long now = SystemClock.uptimeMillis();
        while (!sRefronts.isEmpty() && now - sRefronts.peekFirst() > 60_000L) sRefronts.removeFirst();
        if (sRefronts.size() >= REFRONT_MAX_PER_MIN) {
            Log.w(TAG, "standby screen covered (" + why + "): re-front budget used up this minute, next try "
                    + "from the watchdog (lamp off, sound paused + muted)");
            return;
        }
        sRefronts.addLast(now);
        Log.i(TAG, "standby screen covered (" + why + "): bringing it back to the front");
        QuietSession.pause("covered");
        StandbyActivity.show(sApp);
        recheckSeries("re-front (" + why + ")");
    }

    // =================================================================== HDMI events (HdmiEventReceiver; never a wake)

    /**
     * tvinput's HDMI_EVENT (main thread). NEVER a wake (review 6.5 blocker, class javadoc "Exit"):
     * tvinput opens its viewer on its own for a cable plug, an HPD / +5V re-assert or any CEC
     * &lt;Active Source&gt;, with no user action. "session" active=true during standby: logged, media
     * paused (its sound is also held by the mute and our audio focus) and the black standby screen
     * brought back over the viewer; the lamp stays off.
     */
    public static void onHdmiEvent(int port, boolean active, String reason) {
        if (!StandbyState.isActive() || !active || !"session".equals(reason)) return;
        long since = SystemClock.uptimeMillis() - sEnteredAt;
        Log.w(TAG, "HDMI " + port + " session started during standby (" + since + " ms after enter): "
                + "not a wake (no user action), lamp stays off");
        if (!StandbyState.entered()) return;                         // restore pending: the re-enter covers it
        QuietSession.pause("HDMI session");
        recheckSeries("HDMI " + port + " session");
        refront("HDMI " + port + " session");
    }

    /** PowerUi (main thread): any global key = user activity (stops a boot-dark shutdown retry). */
    public static void noteUserActivity() {
        if (sBootDark) Log.i(TAG, "user activity: boot-dark power-off retry dropped");
        sBootDark = false;
        try { org.lumen.projector.cec.CecPolicy.onUserKey(); } catch (Throwable t) { Log.w(TAG, "cec user key: " + t); }
    }

    // =================================================================== helpers

    private static void removeStandbyCallbacks() {
        Ui.main().removeCallbacks(sStrLampWaitRun);
        Ui.main().removeCallbacks(sSleepCheckRun);
        Ui.main().removeCallbacksAndMessages(AK_RECHECK_TOKEN);
        Ui.main().removeCallbacks(sWatchRun);
        Ui.main().removeCallbacks(sStopDreamRun);
        Ui.main().removeCallbacks(sLampGiveUpRun);
    }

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

    /** HOME wakes (PhoneWindowManager sends close-system-dialogs "homekey" before starting Home). */
    private static void registerHomeWatch() {
        if (sHomeWatch != null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    if (sHomeWatch != this || !StandbyState.entered()) return;
                    if ("homekey".equals(i.getStringExtra("reason"))) exit("home key");
                } catch (Throwable t) {
                    Log.w(TAG, "home watch: " + t);
                }
            }
        };
        try {
            sApp.registerReceiver(r, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS), Context.RECEIVER_EXPORTED);
            sHomeWatch = r;
        } catch (Throwable t) {
            Log.w(TAG, "home watch register: " + t);
        }
    }

    private static void unregisterHomeWatch() {
        BroadcastReceiver r = sHomeWatch;
        sHomeWatch = null;
        if (r != null) {
            try { sApp.unregisterReceiver(r); } catch (Throwable t) { Log.w(TAG, "home watch unregister: " + t); }
        }
    }

    private static void tell() {
        try {
            org.lumen.projector.eye.EyeGuard.onStandbyChanged(StandbyState.isActive());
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

    private static void acquire(PowerManager.WakeLock wl) {
        if (wl == null) return;
        try { if (!wl.isHeld()) wl.acquire(); } catch (Throwable t) { Log.w(TAG, "acquire: " + t); }
    }

    private static void release(PowerManager.WakeLock wl) {
        if (wl == null) return;
        try { if (wl.isHeld()) wl.release(); } catch (Throwable t) { Log.w(TAG, "release: " + t); }
    }

    // =================================================================== start of the app

    /**
     * Once, synchronously, at install (App.onCreate, main thread): one small prefs read, like PowerPolicy.loadPrefs. A new
     * boot records how the boot before ended, also for a later process of this boot (a restart before the boot-dark check
     * still knows it). A process restart in the same boot restores this boot's standby (pending at once, re-entered on the
     * main thread), sleep, mute and motion triggers.
     */
    private static void restoreFromMarks() {
        final PowerMarks.Last last;
        final String now = Hal.bootId();
        final boolean display = interactive(), newBoot, checkOwed;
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
                PowerMarks.state(e, display ? PowerMarks.ACTIVE : PowerMarks.SLEEP, now, -1, "boot");
                if (now != null) BootDark.keepFor(e, now);
            });
            Ui.main().post(() -> {
                if (StandbyState.entered()) return;         // boot-dark standby: exit / the next boot does it
                QuietSession.unmute("new boot");
                MotionHold.giveBack("new boot");
            });
            return;
        }
        // the same boot: this process was restarted
        if (checkOwed) checkBootDark();
        if (display && PowerMarks.STANDBY.equals(last.state)) {
            StandbyState.to(RESTORING);                     // isActive(): a wake key now ends it
            Log.w(TAG, "process (re)started during standby (" + last.why + "): standby pending until re-entered");
        }
        Ui.main().post(() -> restoreSameBoot(last));
    }

    /** Main thread, after install: the standby / sleep of this boot after a process restart. */
    private static void restoreSameBoot(PowerMarks.Last last) {
        boolean standby = PowerMarks.STANDBY.equals(last.state);
        if (!interactive()) {
            if (StandbyState.phase() == RESTORING) StandbyState.to(NONE);
            // the display is off: SCREEN_OFF is not sent again to a new process, so redo the
            // sleep path (lamp off, hold wakelock, deadline of this boot if there was one)
            Log.w(TAG, "process (re)started with the display off (marker '" + last.state + "', " + last.why + ")");
            PowerPolicy.resumeSleep(sApp, PowerMarks.SLEEP.equals(last.state) || standby ? last.deadlineWall : -1);
            return;
        }
        if (standby) {
            if (StandbyState.phase() != RESTORING) {
                Log.i(TAG, "standby of this boot already ended before the re-enter (" + last.why + ")");
            } else {
                StandbyState.to(NONE);
                Log.w(TAG, "process restarted during standby (" + last.why + "): entering standby again");
                sRestoreDeadlineWall = last.deadlineWall;
                if (!enter(sApp, "restart: " + last.why)) sRestoreDeadlineWall = -1;
            }
        }
        if (!StandbyState.entered()) {
            QuietSession.unmute("process restart, not in standby");
            MotionHold.giveBack("process restart, not in standby");
        }
    }

    /** PowerPolicy.resumeSleep: a deadline (wall clock) of this boot to keep. Main thread. */
    static void restoreSleepDeadline(long wall) {
        if (wall <= 0) return;
        setDeadline(SystemClock.uptimeMillis() + Math.max(0, wall - System.currentTimeMillis()), "sleep (restored)");
    }

    /** SCREEN_OFF: remember the sleep at once (the deadline follows once the lamp is off). Main thread. */
    static void markSleep(String why) {
        if (sDeadlineUptime < 0) PowerMarks.state(PowerMarks.SLEEP, -1, why);
    }

    /** BOOT_COMPLETED: a boot that must stay dark ({@link BootDark}) goes dark now. Any thread. */
    public static void onBootCompleted(Context ctx) {
        install(ctx);
        checkBootDark();
    }

    private static void checkBootDark() {
        BootDark.check(() -> Ui.main().post(() -> {
            if (StandbyState.entered() || !interactive()) return;
            if (!enter(sApp, "dark boot after the update restart")) fallbackSleep("dark boot");
        }), why -> Ui.main().post(() -> {
            if (StandbyState.entered()) return;
            // lamp off at once; a wake (key) during the power-off makes this boot a used one
            boolean standby = enter(sApp, "boot-dark");
            sBootDark = !standby;                           // retried without standby only until a key
            powerOffNow(why);
        }));
    }
}

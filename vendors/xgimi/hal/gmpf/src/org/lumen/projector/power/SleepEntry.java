// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.hdmi.SleepSource;
import org.lumen.projector.Ui;
import org.lumen.system.Reboot;

/**
 * The way of a dark projector into its sleep: Android's goToSleep of a standby, and the hold on the CPU in every sleep. A blocker of
 * {@link StrGate} keeps the projector in the lamp-only standby, or after a foreign sleep (CEC standby, adb, a factory remote's POWER) the
 * CPU awake. When it clears (USB_STATE broadcast, the updater, or the {@value #GATE_RECHECK_MS} ms re-check) the sleep follows. Behind
 * persist.lumen.str_usb_drop=1 (default 0) the USB gadget is dropped before the sleep instead and restored at SCREEN_ON.
 *
 * <b>Sleep or power off</b> ({@link SleepRule}, the stock getShutdownMode of the family's framework): the STR request of a standby, the
 * vendor prepare of any sleep Lumen starts and the STR gate of a foreign sleep ask it once per sleep ({@link #powerOffInsteadOfSleep});
 * where stock powers off (setup not complete, the 15th sleep of a boot) the projector powers off instead of the STR, and no vendor prepare
 * goes out.
 *
 * <b>Updates</b>: the updater's "restart when turned off" ({@link UpdateRestart}) reboots with reason lumen-ota instead of the next STR, and
 * that next boot goes dark again by itself ({@link BootDark}).
 *
 * Main thread, but for what says otherwise.
 */
final class SleepEntry {
    private static final String TAG = StandbyController.TAG;

    /** STR blocked: the gate is re-checked this often (besides the USB_STATE / updater events). */
    private static final long GATE_RECHECK_MS = 15_000;
    /** Still interactive this long after our goToSleep: retried through the gate re-check. */
    private static final long SLEEP_CHECK_MS = 3_000;
    /** persist.lumen.str_usb_drop=1: the gadget gets this long to go down before the gate looks again. */
    private static final long USB_DROP_SETTLE_MS = 2_000;

    private static Context sApp;
    private static PowerManager sPm;
    /** Our goToSleep for STR is in flight (until SCREEN_OFF or the sleep check). */
    private static boolean sRequested;
    /** The STR blocker that keeps the current standby / sleep awake, null = none. */
    private static String sBlockedWhy;
    /** The gadget drop was tried for this standby / sleep. */
    private static boolean sUsbDropTried;
    /** An update restart (reboot instead of STR) is in flight. */
    private static volatile boolean sRebooting;
    /** USB_STATE while a blocker holds: the cable or the host may be gone. */
    private static HeldReceiver sUsbState;

    private static final Runnable sGateRecheck = () -> onGateChanged(sApp, "re-check");
    private static final Runnable sSleepCheck = SleepEntry::onSleepCheck;

    private SleepEntry() {}

    static void install(Context app, PowerManager pm) {
        sApp = app;
        sPm = pm;
        sUsbState = new HeldReceiver(app, "gate watch", i -> onGateChanged(app, "usb state"));
    }

    // =================================================================== what the standby and the display tell

    static void standbyBegins() {
        sRequested = false;
        sUsbDropTried = false;
        clearBlocked();
    }

    /** goToSleep was called and the display is not off yet. */
    static boolean requested() { return sRequested; }

    static boolean rebooting() { return sRebooting; }

    /** The display is on, or the standby ended. */
    static void woke() {
        sRequested = false;
        sUsbDropTried = false;
        Ui.main().removeCallbacks(sSleepCheck);
    }

    /** SCREEN_OFF; true when it is the sleep that was asked for here. */
    static boolean displayOff() {
        Ui.main().removeCallbacks(sSleepCheck);
        boolean ours = sRequested;
        sRequested = false;
        return ours;
    }

    // =================================================================== the gate

    /** What {@link #onSleepGate} would decide now: no STR blocker, no update reboot (SleepSource.beforeSleep). Any thread. */
    static boolean strWouldBeAllowed() {
        if (sApp == null || sRebooting) return false;
        return StrGate.blocker(sApp) == null && !UpdateRestart.pending(sApp);
    }

    /**
     * The stock choice between this sleep and a power off. True when the answer is a power off, which is then under way (the CPU held until
     * ShutdownThread has it); false = the sleep. Any thread.
     */
    static boolean powerOffInsteadOfSleep(String where) {
        if (sApp == null || sRebooting || UpdateRestart.pending(sApp)) return false;   // the update restart first
        String off = SleepRule.decide(sApp);
        if (off == null) return false;
        StandbyLocks.holdCpu();
        PowerOff.now("sleep (" + where + "): " + off + ", stock powers off instead of STR");
        return true;
    }

    /** The standby holds (HELD): STR now unless a blocker holds (then lamp-only standby until it clears). */
    static void fromStandby(String why) {
        if (StandbyState.phase() != StandbyState.Phase.HELD || sRequested || sRebooting || PowerOff.going()) return;
        String b = StrGate.blocker(sApp);
        if (dropsUsb(b, "standby: ")) return;
        if (b == null) sleep(why);
        else noteBlocked(b);
    }

    /**
     * Display off (PowerPolicy at SCREEN_OFF, a process restart while asleep, the gate re-check): keep
     * the CPU awake while a blocker holds, else let it suspend, or power off where the
     * stock would ({@link #powerOffInsteadOfSleep}).
     */
    static void onSleepGate(String why) {
        if (sApp == null) return;
        ScreenState screen = ScreenState.now(sApp);
        if (screen.isOn()) return;
        if (!screen.isOff()) {                              // not known: nothing is let go or powered off on a guess
            StandbyLocks.holdCpu();
            recheckIn(GATE_RECHECK_MS);
            return;
        }
        String b = StrGate.blocker(sApp);
        if (b != null) StandbyLocks.holdCpu();
        if (dropsUsb(b, "sleep: ")) return;
        if (b != null) {
            noteBlocked(b);
            return;
        }
        if (sRebooting) return;
        if (UpdateRestart.take(sApp)) {
            rebootForUpdate();
            return;
        }
        if (powerOffInsteadOfSleep(why)) return;           // a sleep Lumen did not start: asked here, once
        boolean held = StandbyLocks.cpuHeld();
        try {
            clearBlocked();
            VendorSleep.maybeSend(sApp, why, true);         // the stock prepare's vendor step, before the CPU is let go
        } finally {
            StandbyLocks.letCpu();
        }
        Log.i(TAG, "sleep: STR allowed (" + why + ")" + (held ? ", wakelock released" : ""));
    }

    /** Something the gate depends on changed (USB_STATE, the updater, the periodic re-check). */
    static void onGateChanged(Context ctx, String why) {
        if (sApp == null) {
            if (ctx == null) return;
            StandbyController.install(ctx);
        }
        Ui.main().removeCallbacks(sGateRecheck);
        if (StandbyState.phase() == StandbyState.Phase.HELD) {
            fromStandby(why);
        } else if (!StandbyState.entered()) {
            if (ScreenState.now(sApp).isOn()) {
                clearBlocked();
                StandbyLocks.letCpu();
            } else {
                onSleepGate(why);
            }
        }
    }

    /** Once per standby / sleep: a USB host is the blocker {@code b}, and the gadget may be dropped for it. */
    private static boolean dropsUsb(String b, String when) {
        if (!StrGate.isUsb(b) || !StrGate.usbDropEnabled() || sUsbDropTried) return false;
        sUsbDropTried = true;
        StrGate.dropUsb(when + b);
        recheckIn(USB_DROP_SETTLE_MS);
        return true;
    }

    private static void recheckIn(long ms) {
        Ui.main().removeCallbacks(sGateRecheck);
        Ui.main().postDelayed(sGateRecheck, ms);
    }

    private static void noteBlocked(String b) {
        if (!b.equals(sBlockedWhy)) {
            Log.i(TAG, "STR blocked (" + b + "): " + (StandbyState.entered() ? "lamp-only standby" : "display off, CPU kept awake")
                    + " until it clears");
        }
        sBlockedWhy = b;
        sUsbState.on(StrGate.usbStateFilter());
        recheckIn(GATE_RECHECK_MS);
    }

    static void clearBlocked() {
        if (sBlockedWhy != null) Log.i(TAG, "STR no longer blocked (was: " + sBlockedWhy + ")");
        sBlockedWhy = null;
        sUsbState.off();
        Ui.main().removeCallbacks(sGateRecheck);
    }

    // =================================================================== the sleep

    /**
     * STR allowed (HELD): reboot for a pending update ("restart when turned off"), else
     * Android sleep now; the SoC suspends right after (no wakelock of ours is left once the display is off).
     */
    static void sleep(String why) {
        clearBlocked();
        if (sRebooting) return;
        if (UpdateRestart.take(sApp)) {
            rebootForUpdate();
            return;
        }
        if (!StandbyState.entered() || sRequested || PowerOff.going()) return;   // a power-off (boot-dark) wins
        if (ScreenState.now(sApp).isOff()) return;          // already asleep: SCREEN_OFF does the rest
        if (powerOffInsteadOfSleep("standby")) return;      // the stock choice comes before the vendor's prepare
        sRequested = true;
        String reason = StandbyController.reason();
        Log.i(TAG, "STR: lamp off, Android sleep now (" + reason + "; " + why + ")");
        PowerMarks.state(PowerMarks.SLEEP, -1, "str: " + reason);
        try {
            // stock order: <Active Source> 0.0.0.0 first when an HDMI picture was up, then the framework's standby
            SleepSource.goToSleep(sApp, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep failed: lamp-only standby, retried", t);
            notAsleep("goToSleep failed");
            return;
        }
        Ui.main().removeCallbacks(sSleepCheck);
        Ui.main().postDelayed(sSleepCheck, SLEEP_CHECK_MS);
    }

    /** Still awake a while after our goToSleep: lamp-only standby, retried. */
    private static void onSleepCheck() {
        if (!sRequested || !StandbyState.entered() || ScreenState.now(sApp).isOff()) return;
        Log.w(TAG, "still awake " + SLEEP_CHECK_MS / 1000 + " s after goToSleep: lamp-only standby, STR retried");
        notAsleep("Android did not go to sleep");
        if (StandbyState.phase() == StandbyState.Phase.HELD) StandbyController.staysAwake();
    }

    private static void notAsleep(String why) {
        sRequested = false;
        PowerMarks.state(PowerMarks.STANDBY, -1, StandbyController.reason());
        noteBlocked(why);
    }

    /**
     * "Restart when I turn the projector off" (UpdateRestart): the reboot replaces this STR; the
     * next boot goes dark at once ({@link BootDark}). The reason "reboot,lumen-ota" is an
     * orderly init reason, so the boot-dark check never treats it as an unattended reset.
     */
    private static void rebootForUpdate() {
        if (sRebooting) return;
        sRebooting = true;
        clearBlocked();
        Log.w(TAG, "update ready: restarting instead of STR (the next boot stays dark)");
        PowerMarks.worker().post(() -> {
            try {
                // without the mark the light would come on in the middle of the night, and stay on: the update waits for another restart
                if (!BootDark.nextBootDark(true)) throw new IllegalStateException("the mark of the dark boot is not on the disk");
                BootDark.orderly("update restart");
                sPm.reboot(Reboot.reason("lumen-ota"));       // REBOOT (platform signature); blocks
            } catch (Throwable t) {
                Log.e(TAG, "update restart failed: STR instead", t);
                BootDark.nextBootDark(false);
                Ui.main().post(() -> {
                    sRebooting = false;
                    onGateChanged(sApp, "update restart failed");
                });
            }
        });
    }
}

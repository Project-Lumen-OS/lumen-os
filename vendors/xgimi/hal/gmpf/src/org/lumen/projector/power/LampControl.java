// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.hal.GmpfClient;

import java.util.function.BooleanSupplier;

/**
 * The one place that switches the projector lamp off and on (IGmpf 196 / 195,
 * 147 / 148), shared by {@link PowerPolicy} (Android screen off / on, the "foreign" sleeps) and
 * {@link StandbyController} (our lamp-only standby, the display stays on).
 *
 * <b>Requests.</b> Every {@link #lampOff} / {@link #lampOn} call is a new {@link Request}; queued
 * work of an older one is dropped. Work also stops when its {@link Guard} says the request is no
 * longer wanted (PowerPolicy: the screen is on again; StandbyController: standby ended).
 *
 * <b>Lamp off</b> (lumen-hal): confirmed focus-motor stop (retried once; the vendor ignores
 * manualFocus(2) once the display is off) -> give back a lamp level dimmed by the sleep timer
 * (TimerLamp) or the screensaver (DreamLamp) while the lamp is still on -> 196, and 195(false) when it
 * reads true (stock xgimiPrepareSleep step 7). A skipped (HAL not connected) or failed attempt is
 * retried 1 s apart three times, then every 5 s; {@link Result#done} gets {@code true} on success, or
 * {@code false} once {@link #OFF_GIVE_UP_MS} passed without success (the caller then powers off: the
 * lamp must never stay lit behind a "sleeping" projector). The request stays pending until it
 * succeeded, so a HAL (re)connect runs it again. That result only comes when an attempt fails or is
 * skipped: an attempt that BLOCKS in a gmpf binder call (gmpf_main hung, not dead) or a wedged lumen-hal
 * queue gives no result at all, so the callers do not rely on it: StandbyController
 * arms the deadline and a main-thread give-up timer ({@link #isOffPending} still true after
 * {@link #OFF_GIVE_UP_MS} + 5 s -> power off) when the lamp-off starts.
 *
 * <b>Lamp on</b>: noStr -> 196, then 147 -> 148(true) when eye protection had blanked the light
 * (only with the NUI fifo reader up), then 195(true); after an STR resume -> poll 196 1 s x7 like
 * stock XgimiWindowManager.checkWakeUpStatus, then force 195(true). Skips / errors re-arm 1 s apart
 * up to 10 times, then a HAL reconnect runs the STR-path sequence again. Every confirmed lamp-on
 * calls {@link #lit} (wake curtain reveal, lamp level / eye restore hooks).
 *
 * <b>Re-check</b> ({@link #recheckOff}): while the lamp should stay off, 196 true -> 195(false); used
 * by the lamp watchdog of StandbyWatch and on every HAL reconnect (a gmpf_main restart may light it).
 *
 * Never: IGmpf 422 / 229 / 233 / 543, PowerManager.forceSuspend; 148 only with true; 241 only as VendorSleep's
 * stock goToSleep(0, 0).
 * HAL calls only through {@link Hal#runDelayed} (lumen-hal); scheduling on "lumen-lampctl".
 */
final class LampControl {
    private static final String TAG = "LumenLamp";

    /** Is the request still wanted (besides being the newest one)? Any thread. */
    interface Guard { boolean ok(); }

    /** Lamp-off outcome. ok=false only after {@link #OFF_GIVE_UP_MS}. Any thread. */
    interface Result { void done(boolean ok, String detail); }

    /** Re-check outcome: relit = 196 read true and 195(false) was sent. lumen-hal thread. */
    interface Recheck { void checked(boolean relit); }

    static final long OFF_GIVE_UP_MS = 60_000;
    private static final long MOTOR_STOP_WAIT_MS = 1_500;
    private static final long RETRY_MS = 1_000;
    private static final long SLOW_RETRY_MS = 5_000;
    private static final int FAST_OFF_TRIES = 3;
    private static final long STR_POLL_MS = 1_000;          // stock checkWakeUpStatus: 1 s
    /**
     * STR is the normal "off", so the resume path decides how long the picture stays black
     * after a wake. Stock checkWakeUpStatus polled 196 up to 7 times; we poll
     * persist.lumen.str_lamp_polls times (default 3, 1..7), then force 195(true).
     */
    private static final int STR_POLL_DEFAULT = 3, STR_POLL_MAX = 7;
    private static final int LAMP_ON_TRIES = 10;

    /** What the light should do, and whether it has. Only the newest one counts. */
    static final class Request {
        private final boolean on;
        private final String owner;
        private final Guard guard;
        /** Who hears of a lamp-off. */
        private final Result result;
        private final long since = SystemClock.uptimeMillis();
        /** Confirmed: 196 reads what was asked for, or 195 was sent. */
        private volatile boolean done;

        private Request(boolean on, String owner, Guard guard, Result result) {
            this.on = on;
            this.owner = owner;
            this.guard = guard;
            this.result = result;
        }

        private void tell(boolean ok, String detail) {
            if (result == null) return;
            try { result.done(ok, detail); } catch (Throwable t) { Log.w(TAG, "off result: " + t); }
        }
    }

    private static SafeHandler sWorker;
    /** Null before the first one. */
    private static volatile Request sNow;
    /** True after our own 195(false) (lumen-hal only). For logging. */
    private static boolean sLampOffByUs;

    private LampControl() {}

    static synchronized void install() {
        if (sWorker != null) return;
        sWorker = SafeHandler.newThread("lumen-lampctl");
        Hal.addConnectedListener(LampControl::onHalConnected);
    }

    private static SafeHandler worker() {
        if (sWorker == null) install();
        return sWorker;
    }

    // ================================================================== API

    /** Any thread. */
    static synchronized Request lampOff(String owner, Guard guard, Result result) {
        final Request r = new Request(false, owner, guard, result);
        sNow = r;
        Log.i(TAG, "lamp off requested by " + owner);
        worker().post(() -> offStep(r, 1));
        return r;
    }

    /**
     * Starts a lamp-on request. {@code noStr} is evaluated on the lamp thread (it may read sysfs):
     * true = 147/148/195(true) path after {@code delayMs}, false = the STR poll path. Any thread.
     */
    static synchronized void lampOn(String owner, BooleanSupplier noStr, long delayMs, Guard guard) {
        final Request r = new Request(true, owner, guard, null);
        sNow = r;
        Log.i(TAG, "lamp on requested by " + owner);
        worker().post(() -> {
            if (!stillWanted(r)) return;
            boolean ns = true;
            try { ns = noStr.getAsBoolean(); } catch (Throwable t) { Log.w(TAG, "noStr: " + t); }
            onStep(r, ns, 1, 1, ns ? delayMs : STR_POLL_MS);
        });
    }

    static boolean isOffPending() {
        Request r = sNow;
        return r != null && !r.on && !r.done;
    }

    /**
     * While the lamp should be off ({@code off} is still the newest request): 196 true -> 195(false). {@code cb} (may be
     * null) gets the result on lumen-hal. Returns false when the check could not be queued.
     */
    static boolean recheckOff(final Request off, final String why, final Recheck cb) {
        return Hal.runDelayed((g, g2) -> {
            if (!stillWanted(off)) return;
            boolean relit = false;
            try {
                if (g.getScreenOn()) {                              // 196
                    g.setScreenOn(false);                           // 195(false)
                    sLampOffByUs = true;
                    relit = true;
                    Log.w(TAG, "lamp was on again (" + why + "): 195(false)");
                }
            } catch (Throwable t) {
                Log.w(TAG, "re-check (" + why + "): " + t);
            }
            if (cb != null) {
                try { cb.checked(relit); } catch (Throwable t) { Log.w(TAG, "re-check callback: " + t); }
            }
        }, 0, null);
    }

    private static boolean stillWanted(Request r) {
        if (r == null || r != sNow) return false;
        try {
            return r.guard == null || r.guard.ok();
        } catch (Throwable t) {
            Log.w(TAG, "guard: " + t);
            return !r.on;                          // not known: the lamp may go off, never on
        }
    }

    // ================================================================== lamp off

    /** lumen-lampctl (or a retry): queue one lamp-off attempt on the HAL thread. */
    private static void offStep(final Request r, final int attempt) {
        if (!stillWanted(r)) return;
        boolean queued = Hal.runDelayed((g, g2) -> {
            if (!stillWanted(r)) return;
            try {
                boolean stopped = Hal.stopMotorAndWait(MOTOR_STOP_WAIT_MS);
                if (!stopped) {
                    Log.w(TAG, "lamp off: motor stop not confirmed, retrying once");
                    stopped = Hal.stopMotorAndWait(MOTOR_STOP_WAIT_MS);
                }
                Log.i(TAG, "lamp off: motor stop confirmed=" + stopped);
                if (!stillWanted(r)) return;
                // give back a lamp level dimmed by the sleep timer / the screensaver while the lamp is
                // still on, so the next wake has the user's brightness (176 is never sent after 195(false))
                TimerLamp.restoreOnHalThread(g);
                try {
                    org.lumen.projector.dream.DreamLamp.restoreOnHalThread(g);
                } catch (Throwable t) {
                    Log.w(TAG, "DreamLamp restore: " + t);
                }
                String detail;
                if (g.getScreenOn()) {                              // 196
                    g.setScreenOn(false);                           // 195(false)
                    sLampOffByUs = true;
                    detail = "195(false)";
                    Log.i(TAG, "lamp off: 195(false) (" + r.owner + ")");
                } else {
                    detail = "already off (196=false)";
                    Log.i(TAG, "lamp already off (196=false), nothing sent (" + r.owner + ")");
                }
                offDone(r, detail);
            } catch (Throwable e) {
                offFailed(r, attempt, "196/195(false) failed: " + e);
            }
        }, 0, () -> offFailed(r, attempt, "HAL not connected"));
        if (!queued) offFailed(r, attempt, "HAL not available");
    }

    private static void offFailed(Request r, int attempt, String why) {
        if (!stillWanted(r)) return;
        long spent = SystemClock.uptimeMillis() - r.since;
        if (spent >= OFF_GIVE_UP_MS) {
            Log.w(TAG, "lamp off: " + why + "; still not off after " + spent / 1000 + " s ("
                    + attempt + " tries); request stays pending for a HAL reconnect");
            r.tell(false, why);
            return;
        }
        long next = attempt < FAST_OFF_TRIES ? RETRY_MS : SLOW_RETRY_MS;
        Log.w(TAG, "lamp off attempt " + attempt + ": " + why + "; retry in " + next + " ms");
        worker().postDelayed(() -> offStep(r, attempt + 1), next);
    }

    private static void offDone(Request r, String detail) {
        if (r != sNow) return;
        r.done = true;
        r.tell(true, detail);
    }

    // ================================================================== lamp on

    private static void onStep(final Request r, final boolean noStr, final int poll, final int tries, long delayMs) {
        if (!stillWanted(r)) return;
        boolean queued = Hal.runDelayed((g, g2) -> {
            if (!stillWanted(r)) return;
            try {
                if (noStr) {
                    lightOnNoStr(g, r);
                } else if (!pollAfterStr(g, r, poll)) {
                    onStep(r, false, poll + 1, tries, STR_POLL_MS);   // next 196 poll
                }
            } catch (Throwable e) {
                onFailed(r, noStr, poll, tries, "error: " + e);
            }
        }, delayMs, () -> onFailed(r, noStr, poll, tries, "HAL not connected"));
        if (!queued) onFailed(r, noStr, poll, tries, "HAL not available");
    }

    private static void onFailed(Request r, boolean noStr, int poll, int tries, String why) {
        if (!stillWanted(r)) return;
        if (tries >= LAMP_ON_TRIES) {
            Log.w(TAG, "lamp on gave up after " + tries + " tries (" + why + "); a HAL reconnect will retry");
            return;
        }
        Log.w(TAG, "lamp on try " + tries + ": " + why + "; retry in " + RETRY_MS + " ms");
        worker().postDelayed(() -> onStep(r, noStr, poll, tries + 1, 0), RETRY_MS);
    }

    /** No STR happened: give the light back promptly (147 -> 148(true) if needed, then 195(true)). */
    private static void lightOnNoStr(GmpfClient g, Request r) throws Exception {
        if (!stillWanted(r)) return;
        if (g.getScreenOn()) {                                   // 196
            Log.i(TAG, "lamp on: already on (" + r.owner + ")");
            onConfirmed(r);
            return;
        }
        Log.i(TAG, "lamp on: lamp off (ours=" + sLampOffByUs + "), restoring (" + r.owner + ")");
        boolean eyeOn;
        try {
            eyeOn = g.getEyeProtectionScreenOn();                // 147
        } catch (Exception e) {
            Log.w(TAG, "147 failed: " + e);
            eyeOn = true;                                        // unknown: do not send 148
        }
        if (!eyeOn && !GmpfClient.nuiReaderReady()) {
            // 148's on-path calls the vendor nuiCommand, which blocks this thread and a HAL binder
            // thread until reboot when no fifo reader (lumen_nui_fifo) exists.
            Log.w(TAG, "eye protection had blanked the light, but no NUI fifo reader ("
                    + GmpfClient.NUI_READY_PROP + " != ready): 148 not sent");
        } else if (!eyeOn) {
            try {
                boolean yes = g.restoreEyeProtectionScreen();    // 148(true) only
                Log.i(TAG, "eye protection had blanked the light: 148(true) -> " + yes);
            } catch (Exception e) {
                Log.w(TAG, "148(true) failed: " + e);
            }
        }
        if (!stillWanted(r)) return;
        g.setScreenOn(true);                                     // 195(true)
        Log.i(TAG, "lamp on: 195(true) (" + r.owner + ")");
        onConfirmed(r);
    }

    /** After a real STR resume: poll 196 1 s x7 like stock, then force 195(true). true = done. */
    private static boolean pollAfterStr(GmpfClient g, Request r, int attempt) throws Exception {
        if (!stillWanted(r)) return true;
        boolean on;
        try {
            on = g.getScreenOn();                                // 196
        } catch (Exception e) {
            Log.w(TAG, "196 poll " + attempt + " failed: " + e);
            on = false;
        }
        if (on) {
            Log.i(TAG, "STR resume: lamp on after " + attempt + " poll(s), vendor restored it");
            onConfirmed(r);
            return true;
        }
        int tries = strPollTries();
        if (attempt < tries) return false;
        g.setScreenOn(true);                                     // 195(true); throws -> retried
        Log.i(TAG, "STR resume: lamp still off after " + tries + " poll(s), forced 195(true)");
        onConfirmed(r);
        return true;
    }

    private static int strPollTries() {
        int n = android.os.SystemProperties.getInt("persist.lumen.str_lamp_polls", STR_POLL_DEFAULT);
        return Math.max(1, Math.min(STR_POLL_MAX, n));
    }

    private static void onConfirmed(Request r) {
        sLampOffByUs = false;
        r.done = true;
        lit();
    }

    /** The lamp is confirmed on: the curtain opens, what dimmed or blanked the light is given back. */
    private static void lit() {
        try { WakeCurtain.onLampOn(); } catch (Throwable t) { Log.w(TAG, "WakeCurtain.onLampOn: " + t); }
        try { LampOffHal.onLampOn(); } catch (Throwable t) { Log.w(TAG, "LampOffHal.onLampOn: " + t); }
        try { TimerLamp.onLampOn(); } catch (Throwable t) { Log.w(TAG, "TimerLamp.onLampOn: " + t); }
        try { org.lumen.projector.dream.DreamLamp.onLampOn(); } catch (Throwable t) { Log.w(TAG, "DreamLamp.onLampOn: " + t); }
        // masked at the screen-off: one gated 148(true) (EyeGuard decides; posts, never blocks)
        try { org.lumen.projector.eye.EyeGuard.onLampOn(); } catch (Throwable t) { Log.w(TAG, "EyeGuard.onLampOn: " + t); }
    }

    // ================================================================== HAL (re)connect

    /**
     * lumen-hal (Hal.addConnectedListener): the HAL (re)connected.
     *  - lamp-off still pending: run the lamp-off task again (the same request);
     *  - lamp off already confirmed and still wanted: re-check (a restarted gmpf_main may light it);
     *  - lamp-on still pending: the STR-path sequence (poll 196 up to 7 times, then 195(true)).
     */
    private static void onHalConnected() {
        final Request r = sNow;
        if (!stillWanted(r)) return;
        if (r.on) {
            if (r.done) return;
            Log.i(TAG, "HAL connected with a lamp-on pending (" + r.owner + "): checking 196");
            worker().post(() -> onStep(r, false, 1, 1, 0));
        } else if (r.done) {
            Log.i(TAG, "HAL connected while the lamp should be off (" + r.owner + "): re-checking 196");
            recheckOff(r, "HAL reconnect", null);
        } else {
            Log.i(TAG, "HAL connected with a lamp-off pending (" + r.owner + "): running it again");
            worker().post(() -> offStep(r, 1));
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.hal.AutoKstMode;
import org.lumen.projector.setup.SetupEvents;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Autofocus, auto keystone and the fit to the screen: what a key, the menu or Setup may start now, what the vendor tells about it, and
 * whether one of them is running. One keystone at a time, never while the motor moves. The connection is {@link HalController}'s.
 */
final class GmpfFocus {
    private static final String TAG = "LumenHal";

    /** Event 120: at most one offer per 10 s, none within 30 s after our own keystone, 5 per process. */
    private static final long CURTAIN_OFFER_GAP_MS = 10_000;
    private static final long CURTAIN_QUIET_AFTER_KST_MS = 30_000;
    private static final int MAX_CURTAIN_OFFERS = 5;
    private static final long AF_DEBOUNCE_MS = 1_000;
    private static final long AF_BUSY_MS = 15_000;
    private static final int MAX_EVENTS = 20;

    private final HalController hc;
    /** "lumen-kst": the calls that take seconds inside the vendor. */
    private final SafeHandler kst = SafeHandler.newThread("lumen-kst");
    private final AtomicBoolean kstInFlight = new AtomicBoolean();
    private final ArrayDeque<String> events = new ArrayDeque<>();
    // hal thread
    private int curtainOffers;
    private long lastCurtainEventAt = -100_000L;

    private volatile long afBusyUntil;
    /** elapsedRealtime when our last autoKst/newAutoKst returned (kst thread writes). */
    private volatile long lastKstEndAt = -100_000L;
    private long lastAfRequestAt = -100_000L;   // main thread

    GmpfFocus(HalController hc) { this.hc = hc; }

    boolean isKeystoneInFlight() { return kstInFlight.get(); }

    /** 1.0.8: the user stopped the AF on the AF card (AfCardOverlay): the busy flag ends now. Any thread. */
    void noteAfEnded() { afBusyUntil = 0; }

    // ================================================================== focus events
    /** AK overlay event range forwarded to AkOverlay first (stock spec 1.1 / 2.6, 120 = curtain). */
    static boolean isAkEvent(int type) {
        return (type >= 105 && type <= 118) || type == 120;
    }

    /** MAIN thread, in arrival order. */
    void event(int type, String value) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + type
                + (value == null || value.isEmpty() ? "" : " \"" + value + "\"");
        Log.i(TAG, "focusEvent type=" + type + " value=" + value);
        synchronized (events) {
            events.addLast(line);
            while (events.size() > MAX_EVENTS) events.removeFirst();
        }
        boolean handled = false;
        // Lumen 1.0.8: the AF card (stock AutoMaticFA) opens on 4/8/10/333/334/335 and sends sendFocusStatus(4) after its
        // first frame (without it the vendor waits 3 s and ends the AF with an error); it closes on 5/7/2
        try {
            AfCardOverlay.onFocusEvent(type);
        } catch (Throwable t) {
            Log.w(TAG, "AfCardOverlay.onFocusEvent(" + type + "): " + t);
        }
        if (isAkEvent(type)) {
            try {
                handled = AkOverlay.onFocusEvent(type, value);
            } catch (Throwable t) {
                Log.w(TAG, "AkOverlay.onFocusEvent(" + type + "): " + t);
            }
        }
        // the stock fit-to-screen hint window: "Fit to screen now" (newAutoKst(11)) with fit on makes the vendor reset
        // the keystone, send 105 "AK_Curtain_Fit_Guide" and wait for newAutoKst(12), forever without the window
        if (CurtainAlignOverlay.onFocusEvent(type, value)) handled = true;
        for (Hal.FocusEventListener l : Hal.LISTENERS) {
            try { l.onFocusEvent(type, value); } catch (Throwable t) { Log.w(TAG, "focus listener: " + t); }
        }
        if (!handled) hc.halHandler().post(() -> onFocusEvent(type, value));
    }

    /** "lumen-hal" thread: the v6 handling of events nobody else consumed. */
    private void onFocusEvent(int type, String value) {
        long now = SystemClock.elapsedRealtime();
        switch (type) {
            case 4: case 8: case 10: case 333: case 334: case 335:
                afBusyUntil = now + AF_BUSY_MS;
                // no toast over the AF card (the vendor's camera measures the card); a toast only when the card
                // could not be shown (the auto keystone overlay is up, or the window was refused)
                Ui.main().post(() -> { if (!AfCardOverlay.isShown()) Ui.toast(hc.appContext(), R.string.toast_af_running); });
                break;
            case 5:
                afBusyUntil = 0;
                break;
            case 2:
                afBusyUntil = 0;
                Ui.toast(hc.appContext(), R.string.toast_af_failed);
                break;
            case 7:
                // the AF could not start (stock says so in both families). The card closes on 7 without a stop, so the
                // 15 s busy window must end here, or the focus key is ignored ("AF running") with nothing on screen
                afBusyUntil = 0;
                Ui.toast(hc.appContext(), R.string.af_init_failed);
                break;
            case 18:
                // stock of both families: AF done and fine-tuning offered
                if (value != null && value.contains("AF_Success_Into_Adjust")) Ui.toast(hc.appContext(), R.string.af_done_fine_tune);
                break;
            case 0: case 1:
                hc.motor().stop();                                  // motor limit reached
                break;
            case 120:
                onCurtainEvent(now);
                break;
            default:
                break;
        }
    }

    /**
     * Event 120 (curtain adapt). Stock only OFFERS the re-fit here (CurtainGuideDialog; newAutoKst(11)
     * runs only on the user's click), so this never calls a keystone itself: if "Fit to the screen"
     * is on the family shows its offer (Family.offerCurtainFit). Ignored while a
     * keystone runs and for 30 s after ours returned; at most one offer per 10 s and 5 per process.
     * hal thread.
     */
    private void onCurtainEvent(long now) {
        if (kstInFlight.get() || now - lastKstEndAt < CURTAIN_QUIET_AFTER_KST_MS) {
            Log.i(TAG, "curtain event ignored: keystone running or just finished");
            return;
        }
        if (now - lastCurtainEventAt < CURTAIN_OFFER_GAP_MS || curtainOffers >= MAX_CURTAIN_OFFERS) return;
        lastCurtainEventAt = now;
        try {
            if (hc.client().getCurtainFit()) {
                curtainOffers++;
                Log.i(TAG, "curtain event: offering fit-to-screen (" + curtainOffers + "/" + MAX_CURTAIN_OFFERS + ")");
                Family.offerCurtainFit(hc.appContext());
            }
        } catch (Throwable t) {
            Log.w(TAG, "curtain event: " + t);
        }
    }

    List<String> recentEvents() {
        synchronized (events) {
            return new ArrayList<>(events);
        }
    }

    // ================================================================== user actions
    /** An autofocus is running (vendor focus events) right now. Any thread. */
    boolean isAfBusy() {
        return SystemClock.elapsedRealtime() < afBusyUntil;
    }

    /** Remote focus key (UP) or settings: sendFocusStatus(44). Main thread (or the bridge's binder thread). */
    int requestAutofocus() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastAfRequestAt < AF_DEBOUNCE_MS) return HalController.REQ_BUSY;
        lastAfRequestAt = now;
        if (now < afBusyUntil) { Log.i(TAG, "autofocus key ignored: AF running"); return HalController.REQ_BUSY; }
        if (AkOverlay.isActive()) { Log.i(TAG, "autofocus key ignored: auto keystone overlay active"); return HalController.REQ_BUSY; }
        if (!hc.isConnected()) { Ui.toast(hc.appContext(), R.string.toast_not_ready); return HalController.REQ_NOT_READY; }
        if (kstInFlight.get() || hc.motor().isMoving()) { Log.i(TAG, "autofocus ignored: keystone or motor busy"); return HalController.REQ_BUSY; }
        // 1.0.8 (parity focus item 10): the focus key closes the manual focus window first, as stock FocusAdjust
        // does; its exit then sends no manualFocus(2), which would interrupt the AF just started
        ManualFocusWindow.closeForAutofocus();
        Ui.toast(hc.appContext(), R.string.toast_af);
        hc.halHandler().post(() -> {
            if (kstInFlight.get() || hc.motor().isMoving() || AkOverlay.isActive()) {
                Log.i(TAG, "autofocus skipped: keystone (ours or the vendor's) or motor busy");
                return;
            }
            try {
                hc.client().sendRemoteAutofocus();
                Log.i(TAG, "sendFocusStatus(44)");
            } catch (Throwable t) {
                Log.w(TAG, "sendFocusStatus(44): " + t);
                Ui.toast(hc.appContext(), R.string.toast_failed);
            }
        });
        return HalController.REQ_OK;
    }

    /**
     * "Auto keystone now" (autoKst) or "Fit to screen now" (newAutoKst(11)). User action only; the remote, voice and Setup
     * paths reach here without a row of a menu, so a keystone that the family lacks is refused here.
     * The busy flag is claimed HERE, on the calling thread, so a second request while one is
     * queued or running shows "Please wait: auto keystone is running" instead of running again, and a
     * manual move started after this point is refused by MotorController.
     */
    int requestKeystone(boolean fit) {
        if (!Family.setupHas(fit ? "kst_fit" : "kst_auto")) {
            Log.i(TAG, (fit ? "fit" : "keystone") + " request refused: this family has none");
            return HalController.REQ_UNSUPPORTED;
        }
        if (!hc.isConnected()) { Ui.toast(hc.appContext(), R.string.toast_not_ready); return HalController.REQ_NOT_READY; }
        if (AkOverlay.isActive() || SystemClock.elapsedRealtime() < afBusyUntil) {
            Ui.toast(hc.appContext(), R.string.toast_kst_busy);
            return HalController.REQ_BUSY;
        }
        if (!kstInFlight.compareAndSet(false, true)) {
            Ui.toast(hc.appContext(), R.string.toast_kst_busy);
            return HalController.REQ_BUSY;
        }
        if (!kst.post(() -> runKeystone(fit))) {
            kstInFlight.set(false);
            return HalController.REQ_NOT_READY;
        }
        return HalController.REQ_OK;
    }

    /**
     * "Continue" (OK) on the stock fit-to-screen hint window (core CurtainAlignOverlay): newAutoKst(12), as stock
     * AuxiliaryCurtainAlignDialog.onKeyUp. Stock sends it at once; Lumen keeps its keystone interlock (one keystone at a
     * time, confirmed motor stop). Any thread.
     */
    void requestCurtainAlign() {
        if (!Family.setupHas("kst_fit")) {
            Log.i(TAG, "curtain align refused: this family has none");
            return;
        }
        if (!hc.isConnected()) { Ui.toast(hc.appContext(), R.string.toast_not_ready); return; }
        if (!kstInFlight.compareAndSet(false, true)) {
            Log.w(TAG, "curtain align: a keystone is still running");
            Ui.toast(hc.appContext(), R.string.toast_kst_busy);
            return;
        }
        if (!kst.post(this::runCurtainAlign)) kstInFlight.set(false);
    }

    /** kst thread: newAutoKst(12) after a confirmed motor stop. The caller claimed kstInFlight. */
    private void runCurtainAlign() {
        try {
            if (!hc.motor().stopAndWait(2_000) || !hc.motor().isIdleConfirmed()) {
                Log.w(TAG, "curtain align refused: motor stop not confirmed (" + hc.motor().describe() + ")");
                Ui.toast(hc.appContext(), R.string.toast_failed);
                return;
            }
            try {
                byte r = hc.client().newAutoKst(AutoKstMode.CURTAIN_ALIGN);
                Log.i(TAG, "newAutoKst(12) -> " + r);
            } finally {
                lastKstEndAt = SystemClock.elapsedRealtime();
            }
        } catch (Throwable t) {
            Log.w(TAG, "curtain align: " + t);
            Ui.toast(hc.appContext(), R.string.toast_failed);
        } finally {
            kstInFlight.set(false);
            try { SetupEvents.kst(hc.appContext()); } catch (Throwable ignored) { }
        }
    }

    /**
     * kst thread. The caller has claimed kstInFlight; it is released here in finally.
     * Blocking HAL calls; gated on systemUIState 1 and bootAnimState 2 right now, and on a confirmed motor stop.
     */
    private void runKeystone(boolean fit) {
        try {
            if (!hc.isConnected()) return;
            int ui = hc.client().getSystemUiState();
            int anim = hc.client().getBootAnimState();
            if (ui != 1 || anim != 2) {
                Log.w(TAG, "keystone refused: systemUIState=" + ui + " bootAnimState=" + anim);
                Ui.toast(hc.appContext(), R.string.toast_wait_boot);
                return;
            }
            if (fit && !hc.client().getCurtainFit()) {
                Ui.toast(hc.appContext(), R.string.toast_need_curtain);
                return;
            }
            if (!fit && Family.keystoneRefused(hc.appContext(), hc.client(), hc.client2())) return;
            // Always go through the motor thread: this queues behind a startNow that is already
            // posted (it then sees the stop), sends manualFocus(2) only if something may be moving,
            // and every later startNow sees kstInFlight and refuses. Then require a confirmed idle
            // motor: not moving and no stop owed (a failed stop keeps both).
            if (!hc.motor().stopAndWait(2_000) || !hc.motor().isIdleConfirmed()) {
                Log.w(TAG, "keystone refused: motor stop not confirmed (" + hc.motor().describe() + ")");
                Ui.toast(hc.appContext(), R.string.toast_failed);
                return;
            }
            Ui.toast(hc.appContext(), fit ? R.string.toast_fit : R.string.toast_kst);
            try {
                byte r = fit ? hc.client().newAutoKst(AutoKstMode.CURTAIN_REFIT) : hc.client().autoKst();
                Log.i(TAG, (fit ? "newAutoKst(11)" : "autoKst()") + " -> " + r);
            } finally {
                lastKstEndAt = SystemClock.elapsedRealtime();
            }
        } catch (Throwable t) {
            Log.w(TAG, "keystone: " + t);
            Ui.toast(hc.appContext(), R.string.toast_failed);
        } finally {
            kstInFlight.set(false);
            try { SetupEvents.kst(hc.appContext()); } catch (Throwable ignored) { }
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.panel.Play6PanelIo;
import org.lumen.projector.ui.Notify;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Autofocus and auto keystone of the Play 6: what a key or the menu may start now, what the vendor tells about it, and whether one of
 * them is running. Its clients are in {@link Hal}, the focus motor in {@link MotorController}.
 */
final class Play6Focus {
    private static final String HAL_TAG = "LumenHal", TAG = "LumenFocus";
    private static final long AF_DEBOUNCE_MS = 1_000;
    private static final long AF_BUSY_MS = 15_000;

    static final CopyOnWriteArrayList<Hal.FocusEventListener> LISTENERS = new CopyOnWriteArrayList<>();
    /** An auto keystone (326) is queued or running: claimed by keystone(), released when it ends. */
    private static final AtomicBoolean KEYSTONE = new AtomicBoolean();
    /** An autofocus runs until then at most (main thread writes). */
    private static volatile long sBusyUntil;
    private static long sLastRequestAt = -100_000L;

    private Play6Focus() {}

    /** An autofocus is running (vendor focus events). Any thread. */
    static boolean isBusy() { return SystemClock.elapsedRealtime() < sBusyUntil; }

    static boolean keystoneRuns() { return KEYSTONE.get(); }

    // ------------------------------------------------------------------ user actions
    /**
     * Remote-style autofocus (307 sendFocusStatus(44)): the Focus key, the Home tile, the panel. Main
     * thread. Debounced (1 s); refused while an AF runs (focus events), while the AK overlay is up and
     * while a long call (keystone) runs. Returns Hal.REQ_*.
     */
    static int autofocus(Context ctx) {
        if (!Hal.admit("autofocus")) return Hal.REQ_NOT_READY;
        final Context app = ctx.getApplicationContext();
        long now = SystemClock.elapsedRealtime();
        if (now - sLastRequestAt < AF_DEBOUNCE_MS) return Hal.REQ_BUSY;
        sLastRequestAt = now;
        if (now < sBusyUntil) { Log.i(HAL_TAG, "autofocus key ignored: AF running"); return Hal.REQ_BUSY; }
        if (AkOverlay.isActive()) { Log.i(HAL_TAG, "autofocus key ignored: auto keystone overlay active"); return Hal.REQ_BUSY; }
        if (!Hal.isConnected()) { Ui.toast(app, R.string.toast_not_ready); return Hal.REQ_NOT_READY; }
        if (Hal.isLongRunning() || Play6Motor.isMoving()) {
            Log.i(HAL_TAG, "autofocus ignored: a long call (keystone) runs or the focus motor moves");
            return Hal.REQ_BUSY;
        }
        // as on the Z9X: the focus key closes the manual focus window first,
        // as stock FocusAdjust does; its exit then sends no manualFocus(2), which would interrupt the AF
        ManualFocusWindow.closeForAutofocus();
        Ui.toast(app, R.string.toast_af);
        Hal.worker().post(() -> {
            if (!Hal.isConnected() || Hal.isLongRunning() || Play6Motor.isMoving() || AkOverlay.isActive()) {
                Log.i(HAL_TAG, "autofocus skipped: not connected, keystone, motor or AK busy");
                return;
            }
            try {
                Hal.client().sendRemoteAutofocus();
                Log.i(HAL_TAG, "307(44) sent");
            } catch (Throwable t) {
                Log.w(HAL_TAG, "307(44): " + t);
                Ui.toast(app, R.string.toast_failed);
            }
        });
        return Hal.REQ_OK;
    }

    /**
     * "Auto keystone now" (326 autoKst) on the p6-long thread. User action only, main thread.
     * The busy flag is claimed here, so a second request while one is queued or running shows "Please
     * wait" instead of running again, and a manual focus move started after this point is refused by
     * MotorController. On p6-long: 390 == 1 and 394 == 2 right now (the vendor UI is up), then a confirmed
     * motor stop, then 326. Returns Hal.REQ_*.
     */
    static int keystone(Context ctx) {
        if (!Hal.admit("keystone")) return Hal.REQ_NOT_READY;
        final Context app = ctx.getApplicationContext();
        if (!Hal.isConnected()) { Ui.toast(app, R.string.toast_not_ready); return Hal.REQ_NOT_READY; }
        if (AkOverlay.isActive() || isBusy()) { Ui.toast(app, R.string.toast_kst_busy); return Hal.REQ_BUSY; }
        if (!KEYSTONE.compareAndSet(false, true)) { Ui.toast(app, R.string.toast_kst_busy); return Hal.REQ_BUSY; }
        if (!Hal.runLong((g, g2) -> runKeystone(app, g, g2), () -> KEYSTONE.set(false))) {
            KEYSTONE.set(false);
            Ui.toast(app, R.string.toast_kst_busy);                // another long call (404) still runs
            return Hal.REQ_BUSY;
        }
        return Hal.REQ_OK;
    }

    /** p6-long; KEYSTONE is released by keystone()'s after-hook. */
    private static void runKeystone(Context app, Play6Gmpf g, Play6Gmpf2 g2) {
        try {
            int ui = g.getSystemUiState();                         // 390
            int anim = g.getBootAnimState();                       // 394
            if (ui != 1 || anim != 2) {
                Log.w(HAL_TAG, "keystone refused: systemUIState=" + ui + " bootAnimState=" + anim);
                Ui.toast(app, R.string.toast_wait_boot);
                return;
            }
            int no = Play6PanelIo.gameRefusal(g, g2);
            if (no != 0) {
                Log.i(HAL_TAG, "keystone refused: a game at top speed");
                Notify.show(app, app.getString(R.string.lumen_auto_keystone_now), app.getString(no));
                return;
            }
            // Through the motor thread: queues behind a start that is already posted (it then sees the
            // stop), sends manualFocus(2) only if something may be moving; then a confirmed idle motor.
            MotorController m = Play6Motor.peek();
            if (m != null && (!m.stopAndWait(2_000) || !m.isIdleConfirmed())) {
                Log.w(HAL_TAG, "keystone refused: motor stop not confirmed (" + m.describe() + ")");
                Ui.toast(app, R.string.toast_failed);
                return;
            }
            Ui.toast(app, R.string.toast_kst);
            byte r = g.autoKst();                                  // 326, seconds inside the HAL
            Log.i(HAL_TAG, "326 autoKst() -> " + r);
        } catch (Throwable t) {
            Log.w(HAL_TAG, "keystone: " + t);
            Ui.toast(app, R.string.toast_failed);
        }
    }

    /**
     * Smart autofocus: one switch, the stock order of FocusRepository.setSmartAutoFocus: IGmpf2
     * 64 setPowerOnAFUseDistance, then IGmpf 587 setAngTriggerAF. 587 is sent only when 64 was delivered
     * (the IGmpf2 guard is open). p6-hal only (inside a Task); the quick panel and Projector settings.
     */
    static void setSmartAutofocus(Play6Gmpf g, Play6Gmpf2 g2, boolean on) throws Exception {
        boolean r64;
        try {
            r64 = g2.setSmartAutofocus(on);                        // IGmpf2 64
        } catch (ReplyException e) {
            r64 = false;                                           // delivered: go on as stock does
            Log.w(HAL_TAG, "IGmpf2 64(" + on + ") reply: " + e.getMessage());
        }
        boolean r587 = g.setMoveAf(on);                            // IGmpf 587
        Log.i(HAL_TAG, "smart autofocus " + on + ": IGmpf2 64 -> " + r64 + ", 587 -> " + r587);
    }

    // ------------------------------------------------------------------ events of the vendor
    /** AK overlay event range (stock spec 1.1 / 2.6 of the Z9X; 120 = curtain). */
    static boolean isAkEvent(int type) {
        return (type >= 105 && type <= 118) || type == 120;
    }

    /** MAIN thread, in arrival order. */
    static void event(int type, String value) {
        boolean handled = false;
        if (isAkEvent(type)) {
            try {
                handled = AkOverlay.onFocusEvent(type, value);
            } catch (Throwable t) {
                Log.w(TAG, "AkOverlay.onFocusEvent(" + type + "): " + t);
            }
        } else {
            Log.i(TAG, "focusEvent type=" + type + (value == null || value.isEmpty() ? "" : " value=" + value));
        }
        for (Hal.FocusEventListener l : LISTENERS) {
            try { l.onFocusEvent(type, value); } catch (Throwable t) { Log.w(TAG, "focus listener: " + t); }
        }
        if (!handled) onFocusEvent(type, value);
    }

    /**
     * MAIN thread: the AF busy window and its notices. The Z9X camera-AF set (4 / 8 / 333-335) is kept; the
     * Play 6 hall AF sends 330 start / end and 5, 18 instead (P6AfRules).
     */
    private static void onFocusEvent(int type, String value) {
        Context app = Hal.app();
        long now = SystemClock.elapsedRealtime();
        switch (type) {
            case 330: {
                // vendor AF report: no toast and no window close here (stock shows no AF window on the hall path)
                int r = P6AfRules.report330(value);
                if (r == P6AfRules.REPORT_AF_START) {
                    sBusyUntil = now + AF_BUSY_MS;
                    Log.i(TAG, "AF busy: 330 start");
                } else if (r == P6AfRules.REPORT_AF_END) {
                    sBusyUntil = 0;
                    Log.i(TAG, "AF busy cleared: 330 end");
                }
                break;
            }
            case 18:
                sBusyUntil = 0;
                if (app != null && P6AfRules.fineTuneHint(type, value)) {
                    // stock FocusUIV2: the notice only without the starry sky lens (IGmpf2 84)
                    Hal.query((g, g2) -> g2.isConvexLensIn(), lensIn -> {
                        if (Boolean.TRUE.equals(lensIn)) {
                            Log.i(TAG, "AF done, fine-tune notice skipped: lens in");
                        } else {
                            Log.i(TAG, "AF done, fine-tune notice shown");
                            Ui.toast(app, R.string.p6_af_fine_tune);
                        }
                    });
                }
                break;
            case 4: case 8: case 333: case 334: case 335:
                ManualFocusWindow.closeForAutofocus();           // stock: an AF start closes the manual focus window
                sBusyUntil = now + AF_BUSY_MS;
                if (app != null) Ui.toast(app, R.string.toast_af_running);
                break;
            case 5:
                sBusyUntil = 0;
                break;
            case 2:
                sBusyUntil = 0;
                if (app != null) Ui.toast(app, R.string.toast_af_failed);
                break;
            case 0: case 1:
                Play6Motor.stop();                       // motor limit reached
                break;
            default:
                break;
        }
    }
}

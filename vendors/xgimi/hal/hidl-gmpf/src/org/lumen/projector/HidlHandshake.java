// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.hal.BootStage;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.ReplyException;

/**
 * The boot handshake of the Z9X and the RS 20 line (stock analysis, corrected order), once per process:
 *   wait sys.boot_completed=1 and (vendor.xgimi.ledOn=true or 30 s after boot_completed was seen);
 *   a process that starts again within a boot that already passed this wait (crash or update of the persistent process)
 *   skips the lamp, so a flagged move is stopped at once
 *   -> the library of the vendor against the one that the numbers of the calls are from (StockLibrary): with that of another table it ends here
 *   -> getService + linkToDeath (retry with backoff)
 *   -> if a dead process owes the stop of the focus motor: manualFocus(2)
 *   -> 298 connectProjectorFocusManager(pid, cb) -> 306 setProjectorFocusListener(pid, same cb)
 *   -> 391 setSystemUIState(1) -> 237 goToBootCompleted(0) once per boot_id
 *   -> wait init.svc.bootanim != running (100 ms poll, max 180 s)
 *   -> 395 setBootAnimState(2) -> 237 goToBootCompleted(1) once per boot_id
 *   -> 307 sendFocusStatus(17) LAST, once per boot_id.
 * The boot_id guards are fail-open: the boot_id is persisted only after the call reached the HAL, and an unreadable boot_id
 * disables the cross-process guard. Within one process every one-shot call is sent at most twice (one retry if not
 * delivered).
 */
final class HidlHandshake implements Handshake {
    private static final String TAG = "LumenHal";

    private static final long LED_WAIT_MAX_MS = 30_000;
    private static final long BOOT_POLL_MS = 500;
    private static final long BOOTANIM_POLL_MS = 100;
    private static final long BOOTANIM_MAX_WAIT_MS = 180_000;
    private static final long RETRY_MS = 1_000;

    private static final String K_HS_STARTED = "boot_id_hs_started";
    private static final String K_BOOT237_0 = "boot_id_237_0";
    private static final String K_BOOT237_1 = "boot_id_237_1";
    private static final String K_BOOT17 = "boot_id_307_17";

    private enum Stage {
        IDLE("not started"), WAIT_BOOT("waiting for boot and lamp"), CONNECT("connecting to the HAL"), EARLY("handshake (early part)"),
        WAIT_ANIM("waiting for the boot animation to end"), LATE("handshake (late part)"), DONE("done");

        final String text;

        Stage(String text) { this.text = text; }
    }

    private final HalController hc;
    private volatile Stage stage = Stage.IDLE;

    private long bootSeenAt = -1, animWaitStart = -1;
    private boolean bootPolled, lateStart;
    private boolean registered298, registered306;
    private int registerRetries;
    private boolean done237_0, done237_1, done17;
    private int tries237_0, tries237_1, tries17, tries391, tries395;

    HidlHandshake(HalController hc) {
        this.hc = hc;
    }

    @Override public boolean done() { return stage == Stage.DONE; }

    @Override public void describe(StringBuilder out) {
        String gm = HalController.prop("init.svc.gmpf_main");
        HalController.line(out, "gmpf_main", "running".equals(gm) ? "running" : ("NOT running (" + gm + ")"));
        HalController.line(out, "gmpfHw", HalController.prop("init.svc.gmpfHw"));
        HalController.line(out, "HAL", hc.isConnected() ? "connected" : hc.client().refused() ? "refused (a table of calls that this Lumen OS does not know)" : "not connected");
        HalController.line(out, "Table of calls", GmpfClient.library());
        HalController.line(out, "IGmpf2", hc.client2().isConnected() ? "connected" : "not connected (lazy)");
        HalController.line(out, "Handshake", stage.text);
    }

    @Override public void start() {
        stage = Stage.WAIT_BOOT;
        Log.i(TAG, "start: waiting for sys.boot_completed and the lamp");
    }

    @Override public void tick() {
        long now = SystemClock.elapsedRealtime();
        switch (stage) {
            case WAIT_BOOT: {
                boolean bc = "1".equals(HalController.prop("sys.boot_completed"));
                if (!bootPolled) {
                    bootPolled = true;
                    // Restarted within a boot that already passed the lamp wait (the persistent
                    // process crashed): connect at once so that a flagged (stale) move gets its stop
                    // without a 30 s delay. Decided by a per-boot marker, not by uptime: a slow first
                    // boot must still wait for the lamp.
                    lateStart = bc && hc.sentInThisBoot(K_HS_STARTED);
                }
                if (!bc) {
                    hc.again(BOOT_POLL_MS);
                    return;
                }
                if (bootSeenAt < 0) bootSeenAt = now;
                boolean led = "true".equals(HalController.prop("vendor.xgimi.ledOn"));
                if (!led && !lateStart && now - bootSeenAt < LED_WAIT_MAX_MS) {
                    hc.again(BOOT_POLL_MS);
                    return;
                }
                Log.i(TAG, "boot completed, ledOn=" + led + " lateStart=" + lateStart
                        + " (waited " + (now - bootSeenAt) + " ms)");
                hc.markSentInThisBoot(K_HS_STARTED);
                next(Stage.CONNECT);
                return;
            }
            case CONNECT: {
                if (!hc.firstConnect()) {
                    if (hc.client().refused()) {              // the library stays what it is until the next firmware
                        Log.e(TAG, "the vendor has another table of calls than this Lumen OS: nothing is sent. " + GmpfClient.library());
                        hc.vendorRefused();
                    } else hc.again(hc.nextBackoff());
                    return;
                }
                Log.i(TAG, "table of calls: " + GmpfClient.library());
                next(Stage.EARLY);
                return;
            }
            case EARLY: {
                if (!hc.isConnected()) return;                // the reconnect resumes the tick
                if (!hc.bootStates.uiReady && !step391()) return;
                if (!done237_0 && !step237(BootStage.EARLY)) return;
                animWaitStart = now;
                next(Stage.WAIT_ANIM);
                return;
            }
            case WAIT_ANIM: {
                boolean running = "running".equals(HalController.prop("init.svc.bootanim"));
                if (running && now - animWaitStart < BOOTANIM_MAX_WAIT_MS) {
                    hc.again(BOOTANIM_POLL_MS);
                    return;
                }
                if (running) Log.w(TAG, "bootanim still running after " + BOOTANIM_MAX_WAIT_MS + " ms, continuing");
                next(Stage.LATE);
                return;
            }
            case LATE: {
                if (!hc.isConnected()) return;
                if (!hc.bootStates.animationOver && !step395()) return;
                if (!done237_1 && !step237(BootStage.AFTER_BOOTANIM)) return;
                if (!done17 && !step17()) return;
                stage = Stage.DONE;
                Log.i(TAG, "boot handshake complete");
                return;
            }
            default:
                // IDLE, DONE: nothing to do
        }
    }

    private void next(Stage s) {
        stage = s;
        hc.again(0);
    }

    /** 298, then 306 with the same callback object. */
    @Override public void register() {
        registered298 = registered306 = false;
        registerRetries = 0;
        registerListener();
    }

    private void registerListener() {
        if (!hc.isConnected()) return;
        try {
            if (!registered298) {
                hc.client().connectFocusManager();             // 298
                registered298 = true;
            }
            if (!registered306) {
                hc.client().setFocusListener();                // 306, same callback object
                registered306 = true;
            }
            Log.i(TAG, "focus listener registered (298 + 306)");
        } catch (ReplyException e) {
            // reached the HAL: do not send it again
            if (!registered298) registered298 = true; else registered306 = true;
            Log.w(TAG, "listener registration reply: " + e);
            if (!registered306) hc.halHandler().postDelayed(this::registerListener, RETRY_MS);
        } catch (Throwable t) {
            Log.w(TAG, "listener registration failed: " + t);
            if (hc.isConnected() && ++registerRetries <= 3) hc.halHandler().postDelayed(this::registerListener, RETRY_MS);
        }
    }

    /** 391(1). Returns true when the handshake may continue (sent, or given up after retries). */
    private boolean step391() {
        try {
            hc.client().setSystemUiReady();
            hc.bootStates.uiReady = true;
            Log.i(TAG, "setSystemUIState(1)");
            return true;
        } catch (Throwable t) {
            return retryOrSkip("391", ++tries391, 5, t, () -> hc.bootStates.uiReady = true);
        }
    }

    /** 395(2). */
    private boolean step395() {
        try {
            hc.client().setBootAnimFinished();
            hc.bootStates.animationOver = true;
            Log.i(TAG, "setBootAnimState(2)");
            return true;
        } catch (Throwable t) {
            return retryOrSkip("395", ++tries395, 5, t, () -> hc.bootStates.animationOver = true);
        }
    }

    /** 237(stage) once per boot_id (fail-open), at most two attempts per process. */
    private boolean step237(BootStage s) {
        boolean early = s == BootStage.EARLY;
        String key = early ? K_BOOT237_0 : K_BOOT237_1;
        if (hc.sentInThisBoot(key)) {
            Log.i(TAG, "goToBootCompleted(" + (early ? 0 : 1) + ") already sent for this boot");
            markDone237(early);
            return true;
        }
        try {
            boolean ok = hc.client().goToBootCompleted(s);
            Log.i(TAG, "goToBootCompleted(" + (early ? 0 : 1) + ") -> " + ok);
        } catch (ReplyException e) {
            Log.w(TAG, "goToBootCompleted reply error (delivered, not repeated): " + e);
        } catch (Throwable t) {
            int n = early ? ++tries237_0 : ++tries237_1;
            return retryOrSkip("237", n, 2, t, () -> markDone237(early));
        }
        hc.markSentInThisBoot(key);
        markDone237(early);
        return true;
    }

    private void markDone237(boolean early) {
        if (early) done237_0 = true; else done237_1 = true;
    }

    /** 307(17) LAST, once per boot_id (fail-open), at most two attempts per process. */
    private boolean step17() {
        if (hc.sentInThisBoot(K_BOOT17)) {
            Log.i(TAG, "sendFocusStatus(17) already sent for this boot");
            done17 = true;
            return true;
        }
        try {
            hc.client().sendPowerOnUiReady();
            Log.i(TAG, "sendFocusStatus(17)");
        } catch (ReplyException e) {
            Log.w(TAG, "sendFocusStatus(17) reply error (delivered): " + e);
        } catch (Throwable t) {
            return retryOrSkip("307(17)", ++tries17, 2, t, () -> done17 = true);
        }
        hc.markSentInThisBoot(K_BOOT17);
        done17 = true;
        return true;
    }

    /**
     * Failure of a handshake step that did not reach the HAL. If the HAL is gone, wait for the
     * reconnect (which re-posts the tick). Otherwise retry after 1 s up to max attempts, then skip.
     */
    private boolean retryOrSkip(String what, int attempt, int max, Throwable t, Runnable skip) {
        Log.w(TAG, what + " failed (attempt " + attempt + "/" + max + "): " + t);
        if (attempt >= max) {
            Log.e(TAG, what + ": giving up for this process");
            skip.run();
            return true;
        }
        if (hc.isConnected()) hc.again(RETRY_MS);
        return false;
    }
}

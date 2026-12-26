// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemClock;
import android.os.UserManager;
import android.util.Log;

import org.lumen.projector.hal.BootStage;
import org.lumen.projector.hal.ReplyException;

/**
 * The boot handshake of the Z9X HB (stock analysis, proven on its firmware), once per process, from the start of the
 * persistent direct boot aware process (before unlock):
 *   connect SYSTEM, POWER, FOCUS (checkService every 500 ms, after 120 s less often), version guard of each. A vendor
 *      that the guard refuses is asked no more, and the user reads why (UnknownFirmware)
 *   -> if a dead process owes the stop of the focus motor: manualFocus(2)
 *   R  FOCUS 1 setFocusCallback(cb)                     [Z9X 298 + 306]
 *   A  SYSTEM 32 setBootAnimState(1)  only while init.svc.bootanim is "running" and SYSTEM 33 is not 2
 *   B  SYSTEM 36 setSystemUIState(1)                    [Z9X 391]
 *   C  POWER 2 goToBootCompleted(0)                     [Z9X 237(0)]
 *   -> wait init.svc.bootanim != running (200 ms poll, max 180 s)
 *   D  SYSTEM 32 setBootAnimState(2)                    [Z9X 395]
 *   -> wait until the user is unlocked (500 ms poll, max 300 s)
 *   E  POWER 2 goToBootCompleted(1)                     [Z9X 237(1)]
 *   F  FOCUS 8 sendFocusStatus(17) LAST                 [Z9X 307(17); stock HB SystemUI FocusUIV2.start]
 *   -> SYSTEM 33 for the log.
 * Once per boot per phase (early = A to C, late = D and E, F alone): stored with the kernel boot_id after delivery; an
 * unreadable boot_id sends anyway (fail open). Not delivered (RemoteException): up to 5 tries 500 ms apart, reconnecting
 * in between; delivered with a bad reply (ReplyException, the guard included): never repeated. The Z9X lamp wait
 * (sys.boot_completed, vendor.xgimi.ledOn) is not used on the HB.
 */
final class AidlHandshake implements Handshake {
    private static final String TAG = "LumenHal";

    private static final long CONNECT_MAX_MS = 120_000, CONNECT_POLL_MS = 500;
    private static final long UNLOCK_MAX_MS = 300_000, UNLOCK_POLL_MS = 500;
    private static final long BOOTANIM_POLL_MS = 200;
    private static final long BOOTANIM_MAX_WAIT_MS = 180_000;
    private static final int MAX_TRIES = 5;
    private static final long RETRY_MS = 500, REGISTER_RETRY_MS = 1_000;

    /** The phase was delivered in the boot with this boot_id. */
    private static final String K_EARLY = "boot_id_early", K_LATE = "boot_id_late", K_17 = "boot_id_17";

    private enum Stage {
        IDLE("not started"), CONNECT("connecting to the HAL"), EARLY("handshake (early part)"),
        WAIT_ANIM("waiting for the boot animation to end"), LATE("handshake (late part)"), WAIT_UNLOCK("waiting for the user to unlock"),
        AFTER_UNLOCK("handshake (after unlock)"), DONE("done");

        final String text;

        Stage(String text) { this.text = text; }
    }

    private final HalController hc;
    private volatile Stage stage = Stage.IDLE;

    private long connectStart = -1, animWaitStart = -1, unlockWaitStart = -1;
    private boolean registered;
    private int registerRetries;
    private boolean doneA, doneB, doneC, doneD, doneE, done17;
    private boolean deliveredB, deliveredC, deliveredD, deliveredE;
    private int triesA, triesB, triesC, triesD, triesE, tries17;

    AidlHandshake(HalController hc) {
        this.hc = hc;
    }

    @Override public boolean done() { return stage == Stage.DONE; }

    @Override public void describe(StringBuilder out) {
        HalController.line(out, "HAL", hc.isConnected() ? "connected (System, Power, Focus)"
                : hc.client().refused() ? "refused (an interface that this Lumen OS does not know)" : "not connected");
        HalController.line(out, "Handshake", stage.text);
    }

    @Override public void start() {
        stage = Stage.CONNECT;
        connectStart = SystemClock.elapsedRealtime();
        Log.i(TAG, "start: connecting (bootanim=" + HalController.prop("init.svc.bootanim") + ")");
    }

    @Override public void tick() {
        long now = SystemClock.elapsedRealtime();
        switch (stage) {
            case CONNECT: {
                if (!hc.firstConnect()) {
                    if (hc.client().refused()) {              // the vendor's death asks again, no wait does
                        Log.e(TAG, "the vendor's interface is not one that this Lumen OS knows: nothing is sent");
                        hc.vendorRefused();
                    } else if (now - connectStart > CONNECT_MAX_MS) {
                        Log.e(TAG, "gmpf services not available after " + CONNECT_MAX_MS / 1000 + " s; still trying, slower");
                        hc.again(hc.nextBackoff());
                    } else {
                        hc.again(CONNECT_POLL_MS);
                    }
                    return;
                }
                Log.i(TAG, "connected after " + (now - connectStart) + " ms");
                next(Stage.EARLY);
                return;
            }
            case EARLY: {
                if (!hc.isConnected()) return;                // the reconnect resumes the tick
                if (hc.sentInThisBoot(K_EARLY)) {
                    Log.i(TAG, "early phase already sent for this boot");
                    doneA = doneB = doneC = true;
                    hc.bootStates.uiReady = true;
                }
                if (!doneA && !stepA()) return;
                if (!doneB && !stepB()) return;
                if (!doneC && !stepC()) return;
                if (deliveredB && deliveredC) hc.markSentInThisBoot(K_EARLY);
                animWaitStart = now;
                next(Stage.WAIT_ANIM);
                return;
            }
            case WAIT_ANIM: {
                boolean running = isBootanimRunning();
                if (running && now - animWaitStart < BOOTANIM_MAX_WAIT_MS) {
                    hc.again(BOOTANIM_POLL_MS);
                    return;
                }
                if (running) Log.w(TAG, "bootanim still running after " + BOOTANIM_MAX_WAIT_MS + " ms, continuing");
                Log.i(TAG, "boot animation: " + HalController.prop("init.svc.bootanim") + " after " + (now - animWaitStart) + " ms");
                next(Stage.LATE);
                return;
            }
            case LATE: {
                if (!hc.isConnected()) return;
                if (hc.sentInThisBoot(K_LATE)) {
                    Log.i(TAG, "late phase already sent for this boot");
                    doneD = doneE = true;
                    hc.bootStates.animationOver = true;
                }
                if (!doneD && !stepD()) return;
                unlockWaitStart = now;
                next(Stage.WAIT_UNLOCK);
                return;
            }
            case WAIT_UNLOCK: {
                UserManager um = hc.appContext().getSystemService(UserManager.class);
                boolean unlocked = um == null || um.isUserUnlocked();
                if (!unlocked && now - unlockWaitStart < UNLOCK_MAX_MS) {
                    hc.again(UNLOCK_POLL_MS);
                    return;
                }
                Log.i(TAG, "user unlocked: " + (um == null ? "?" : String.valueOf(um.isUserUnlocked())));
                next(Stage.AFTER_UNLOCK);
                return;
            }
            case AFTER_UNLOCK: {
                if (!hc.isConnected()) return;
                if (!doneE && !stepE()) return;
                if (deliveredD && deliveredE) hc.markSentInThisBoot(K_LATE);
                if (!done17 && !step17()) return;
                try {
                    Log.i(TAG, "33 getBootAnimState() -> " + hc.client().getBootAnimState());
                } catch (Throwable t) {
                    Log.w(TAG, "33 getBootAnimState(): " + t);
                }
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

    private static boolean isBootanimRunning() {
        return "running".equals(HalController.prop("init.svc.bootanim"));
    }

    /** R. */
    @Override public void register() {
        registered = false;
        registerRetries = 0;
        registerListener();
    }

    private void registerListener() {
        if (!hc.isConnected() || registered) return;
        try {
            hc.client().connectFocusManager();                 // R: FOCUS 1 setFocusCallback
            hc.client().setFocusListener();                    // folded on the HB: sends nothing
            registered = true;
            Log.i(TAG, "focus callback registered (FOCUS 1 setFocusCallback)");
        } catch (ReplyException e) {
            registered = true;                                 // reached the vendor: do not send it again
            Log.w(TAG, "focus callback registration reply: " + e);
        } catch (Throwable t) {
            Log.w(TAG, "focus callback registration failed: " + t);
            if (hc.isConnected() && ++registerRetries <= 3) hc.halHandler().postDelayed(this::registerListener, REGISTER_RETRY_MS);
        }
    }

    /** One handshake row: its call, the answer for the log. */
    private interface Row { String run() throws Exception; }

    /**
     * One handshake row. true = go on (delivered, or given up after MAX_TRIES); false = wait (a retry or the
     * reconnect re-posts the tick). Delivered with a bad reply (ReplyException, the guard included): never repeated.
     */
    private boolean row(String what, int attempt, Row r, Runnable delivered, Runnable done) {
        try {
            Log.i(TAG, what + " -> " + r.run());
            delivered.run();
            done.run();
            return true;
        } catch (ReplyException e) {
            Log.w(TAG, what + " delivered or refused, not repeated: " + e.getMessage());
            delivered.run();
            done.run();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, what + " failed (" + attempt + "/" + MAX_TRIES + "): " + t);
            if (attempt >= MAX_TRIES) {
                Log.e(TAG, what + ": giving up for this process");
                done.run();
                return true;
            }
            if (hc.isConnected()) hc.again(RETRY_MS);
            return false;
        }
    }

    /** A: SYSTEM 32 setBootAnimState(1), only while the boot animation runs and 33 is not 2 yet. */
    private boolean stepA() {
        if (!isBootanimRunning()) {
            Log.i(TAG, "A skipped: boot animation not running");
            doneA = true;
            return true;
        }
        int st;
        try {
            st = hc.client().getBootAnimState();
            Log.i(TAG, "33 getBootAnimState() -> " + st);
        } catch (Throwable t) {
            Log.w(TAG, "33 getBootAnimState() before A: " + t + "; A skipped");
            doneA = true;
            return true;
        }
        if (st == 2) {
            doneA = true;
            return true;
        }
        return row("32 setBootAnimState(1)", ++triesA, () -> { hc.client().setBootAnimRunning(); return "ok"; },
                () -> { }, () -> doneA = true);
    }

    /** B: SYSTEM 36 setSystemUIState(1). */
    private boolean stepB() {
        return row("36 setSystemUIState(1)", ++triesB, () -> { hc.client().setSystemUiReady(); return "ok"; },
                () -> { deliveredB = true; hc.bootStates.uiReady = true; }, () -> doneB = true);
    }

    /** C: POWER 2 goToBootCompleted(0). */
    private boolean stepC() {
        return row("2 goToBootCompleted(0)", ++triesC,
                () -> String.valueOf(hc.client().goToBootCompleted(BootStage.EARLY)),
                () -> deliveredC = true, () -> doneC = true);
    }

    /** D: SYSTEM 32 setBootAnimState(2). */
    private boolean stepD() {
        return row("32 setBootAnimState(2)", ++triesD, () -> { hc.client().setBootAnimFinished(); return "ok"; },
                () -> { deliveredD = true; hc.bootStates.animationOver = true; }, () -> doneD = true);
    }

    /** E: POWER 2 goToBootCompleted(1). */
    private boolean stepE() {
        return row("2 goToBootCompleted(1)", ++triesE,
                () -> String.valueOf(hc.client().goToBootCompleted(BootStage.AFTER_BOOTANIM)),
                () -> deliveredE = true, () -> doneE = true);
    }

    /** F: FOCUS 8 sendFocusStatus(17) LAST, once per boot_id (fail-open). */
    private boolean step17() {
        if (hc.sentInThisBoot(K_17)) {
            Log.i(TAG, "sendFocusStatus(17) already sent for this boot");
            done17 = true;
            return true;
        }
        return row("8 sendFocusStatus(17)", ++tries17, () -> { hc.client().sendPowerOnUiReady(); return "ok"; },
                () -> hc.markSentInThisBoot(K_17), () -> done17 = true);
    }
}

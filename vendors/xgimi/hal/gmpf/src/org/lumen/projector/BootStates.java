// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.util.Log;

import org.lumen.projector.hal.BootStage;
import org.lumen.projector.hal.GmpfClient;

/**
 * The two boot states that the vendor keeps for the system, the system UI is there (1) and the boot animation is over (2),
 * and that a new vendor process has lost. "lumen-hal" thread.
 */
final class BootStates {
    private static final String TAG = "LumenHal";
    private static final int UI_READY = 1, ANIMATION_OVER = 2, MAX_RESENDS = 3;

    /** The handshake is past setSystemUIState(1), past setBootAnimState(2). */
    boolean uiReady, animationOver;
    private int resends;

    /**
     * After a reconnect: what the vendor lost is sent again, at most three times per process, and never sendFocusStatus(17),
     * which starts the vendor's power-on autofocus.
     */
    void restore(GmpfClient client) {
        int anim, ui;
        try {
            anim = client.getBootAnimState();
            ui = client.getSystemUiState();
        } catch (Throwable t) {
            Log.w(TAG, "boot states after reconnect: " + t);
            return;
        }
        Log.i(TAG, "after reconnect: bootAnimState=" + anim + " systemUIState=" + ui);
        if (animationOver && anim != ANIMATION_OVER) {
            if (resends >= MAX_RESENDS) {
                Log.e(TAG, "vendor state lost again; resend limit reached");
                return;
            }
            resends++;
            Log.w(TAG, "the vendor lost its boot state: sending all of the handshake but sendFocusStatus(17) again");
            send("setSystemUIState(1)", client::setSystemUiReady);
            send("setBootAnimState(2)", client::setBootAnimFinished);
            send("goToBootCompleted(0)", () -> client.goToBootCompleted(BootStage.EARLY));
            send("goToBootCompleted(1)", () -> client.goToBootCompleted(BootStage.AFTER_BOOTANIM));
        } else if (uiReady && ui != UI_READY) {
            send("setSystemUIState(1)", client::setSystemUiReady);
        }
    }

    private interface Call { void run() throws Exception; }

    private static void send(String what, Call c) {
        try {
            c.run();
            Log.i(TAG, what + " sent again");
        } catch (Throwable t) {
            Log.w(TAG, what + ": " + t);
        }
    }
}

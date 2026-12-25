// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import android.util.Log;

import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.Sequences;

/**
 * The stock SystemUI part of IMAX Enhanced on the MT9681 families (X50 Ultra, Ultra Max, RS30, TITAN: one libxgimi).
 * Picking IMAX Enhanced (setPictureMode 2) on HDR10 content only arms the vendor: libxgimi ImaxScene's thread then
 * sends TV event 18 IMAX_LOGO_OFF and turns the IMAX picture on (3D LUT, picture mode 2) only when the system UI
 * answers with GmTvManager 124 switchDisplayImax(true) (stock IMaxHelper.handleEvent; IMAX_LOGO_ON for IMAX content
 * gets the same answer). Without the answer the mode stayed, the menu reported the write as failed and the vendor kept
 * its IMAX state, so the next picture mode changes went through its IMAX close first. Which events get the answer:
 * {@link Sequences#imaxEventAnswered}. The call runs on the HAL thread (HalThread), never on the vendor's callback
 * thread.
 */
public final class ImaxAnswer {
    private static final String TAG = "LumenImax";

    private ImaxAnswer() {}

    /** Every GmTvManager event (the adapter's TV event sink). */
    public static void onTvEvent(int type, String msg) {
        if (type != Sequences.TV_EVENT_IMAX) return;
        if (!Sequences.imaxEventAnswered(type, msg)) {
            Log.i(TAG, "IMAX event " + msg + ": no answer (stock: the opt-in prompt, not shown here)");
            return;
        }
        HalThread.post("imax display", g -> Log.i(TAG, "IMAX event " + msg + ": switchDisplayImax(true) -> " + g.imaxDisplayOn()));
    }
}

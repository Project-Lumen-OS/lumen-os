// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import android.util.Log;

import org.lumen.projector.hal.HalThread;

/**
 * The stock SystemUI part of IMAX Enhanced on the MT9681 families (X50 Ultra, Ultra Max, RS30, TITAN: one libxgimi).
 * Picking IMAX Enhanced (setPictureMode 2) on HDR10 content only arms the vendor: libxgimi ImaxScene's thread then
 * sends TV event 18 IMAX_LOGO_OFF and turns the IMAX picture on (3D LUT, picture mode 2) only when the system UI
 * answers with GmTvManager 124 switchDisplayImax(true) (stock IMaxHelper.handleEvent; IMAX_LOGO_ON for IMAX content
 * gets the same answer). Without the answer the mode stayed, the menu reported the write as failed and the vendor kept
 * its IMAX state, so the next picture mode changes went through its IMAX close first. Which events get the answer:
 * {@link ImaxAnswer#imaxEventAnswered}. The call runs on the HAL thread (HalThread), never on the vendor's callback
 * thread.
 */
public final class ImaxAnswer {
    private static final String TAG = "LumenImax";

    private ImaxAnswer() {}

    /** The vendor's IMAX Enhanced TV event (libxgimi ImaxScene::imaxPolicyEvent, stock VideoHorizonUI / IMaxHelper type 18). */
    private static final int TV_EVENT_IMAX = 18;

    /**
     * True for the TV events stock SystemUI answers with GmTvManager 124 switchDisplayImax(true)
     * (IMaxHelper.handleEvent): type 18 with IMAX_LOGO_ON (IMAX content, stock also shows its logo) or IMAX_LOGO_OFF
     * (IMAX Enhanced picked on HDR10 content). IMAX_SWITCH_WINDOW is stock's opt-in prompt (at most 3 times, switch only
     * on OK): no prompt here, so no answer, as when the prompt is declined.
     */
    private static boolean imaxEventAnswered(int type, String msg) {
        return type == TV_EVENT_IMAX && ("IMAX_LOGO_ON".equals(msg) || "IMAX_LOGO_OFF".equals(msg));
    }

    /** Every GmTvManager event (the adapter's TV event sink). */
    public static void onTvEvent(int type, String msg) {
        if (type != ImaxAnswer.TV_EVENT_IMAX) return;
        if (!ImaxAnswer.imaxEventAnswered(type, msg)) {
            Log.i(TAG, "IMAX event " + msg + ": no answer (stock: the opt-in prompt, not shown here)");
            return;
        }
        HalThread.post("imax display", g -> Log.i(TAG, "IMAX event " + msg + ": switchDisplayImax(true) -> " + g.picture.imaxDisplayOn()));
    }
}

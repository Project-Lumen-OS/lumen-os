// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.util.Log;

import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.HalThread;

/**
 * The MT9681 app's side of the one auto keystone screen (core AkScreen, AkHost): the ack on the lumen-hal thread
 * (GeometrySequences.akShown = DisplayManager 68 uiAkDisplay), no lamp-only standby on this app, and the measured boards as the
 * pattern (the stock SystemUI of these firmwares draws ak4_bg, or the LCK steps on the short-throw models, and has the
 * 108 step). The screen's window and cards are the core's (OverlayHost, Notify), as in the other apps.
 */
public final class Mt9681AkHost implements AkHost {
    /** The screen's own log tag, so one filter shows the steps and their acks. */
    private static final String TAG = "LumenAk";

    @Override public boolean ack(int type) {
        HalThread.post("ak ack " + type, g -> {
            GeometrySequences.akShown(g.geometry, type);
            Log.i(TAG, "68 uiAkDisplay(" + type + ") sent");
        });
        return true;
    }

    @Override public boolean standby() { return false; }

    @Override public boolean boards() { return true; }
}

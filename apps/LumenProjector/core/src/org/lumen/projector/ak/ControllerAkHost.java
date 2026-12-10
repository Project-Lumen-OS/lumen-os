// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.power.StandbyController;

/**
 * The HalController apps' side of the auto keystone screen (Z9X, HB, RS 20): the ack on HalController's own AK thread
 * (Hal.runAk, the vendor call 146), the lamp-only standby of StandbyController, and the config.yaml lattice as the
 * pattern.
 * Installed by the family's Family.akInstall.
 */
public final class ControllerAkHost implements AkHost {
    private static final String TAG = "LumenAk";

    @Override public boolean ack(int type) {
        long t0 = SystemClock.elapsedRealtime();
        return Hal.runAk((g, g2) -> {
            g.uiAkDisplay(type);
            Log.i(TAG, "146 uiAkDisplay(" + type + ") sent (+" + (SystemClock.elapsedRealtime() - t0) + " ms queue)");
        });
    }

    @Override public boolean standby() { return StandbyController.isActive(); }

    @Override public boolean boards() { return false; }
}

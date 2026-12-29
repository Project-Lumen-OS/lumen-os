// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.Hal;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.geometry.LensMemoryHal;

/**
 * The calls of the stored lens positions, IGmpf2 97 to 101 and 104 of the T10 v1.6.3. Its NimbleOpt_Process (libxgimi.so) is the one of the X50: six places, the
 * same texts, and with a position it stores the zoom, the shift, the iris, the light and the four corners. On the caller's thread, never the main one.
 */
final class GmpfLensMemory implements LensMemoryHal {
    /** The focus motor stops this long at most before the vendor moves the lens, as before an auto keystone. */
    private static final long STOP_MS = 2_000;

    private final Context app;

    GmpfLensMemory(Context app) { this.app = app; }

    @Override public String lensList() throws Exception { return Hal.readNow((g, g2) -> g2.lensPositions()); }

    @Override public String lensStatus() throws Exception { return Hal.readNow((g, g2) -> g2.lensPosition()); }

    @Override public boolean lensCreate(int id, String json) throws Exception { return Hal.readNow((g, g2) -> g2.lensPositionCreate(id, json)); }

    @Override public boolean lensUpdate(int id, String json) throws Exception { return Hal.readNow((g, g2) -> g2.lensPositionUpdate(id, json)); }

    @Override public boolean lensDelete(int id) throws Exception { return Hal.readNow((g, g2) -> g2.lensPositionDelete(id)); }

    @Override public void stopOurs() {
        if (!Hal.stopMotorAndWait(STOP_MS)) throw new IllegalStateException("the focus motor has not stopped");
    }

    @Override public boolean lensApply(int id) throws Exception {
        try {
            return Hal.readNow((g, g2) -> g2.lensPositionGo(id));
        } finally {
            GamePrefs.keystoneChanged(app, "a stored lens position");        // its corners came with it
        }
    }
}

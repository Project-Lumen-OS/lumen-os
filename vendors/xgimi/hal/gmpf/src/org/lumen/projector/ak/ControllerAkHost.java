// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.menu.StockFeature;
import org.lumen.projector.Hal;
import org.lumen.projector.power.StandbyState;

/**
 * The HalController apps' side of the auto keystone screen (Z9X, HB, RS 20): the ack on HalController's own AK thread
 * (Hal.runAk, the vendor call 146), the lamp-only standby (StandbyState), and the pattern the unit's stock draws:
 * the config.yaml lattice, or the four-marker board where the unit's feature list says so ({@link #forFeatures}, the
 * RS 20). Installed by the family's Family.akInstall.
 */
public final class ControllerAkHost implements AkHost {
    private static final String TAG = "LumenAk";

    private final boolean boards;

    /** {@code boards}: the unit's stock draws the board ({@link AkBoards}) and has the 108 step; false: the lattice. */
    public ControllerAkHost(boolean boards) {
        this.boards = boards;
    }

    /**
     * The host of a unit whose stock feature list is {@code featureXml} (its feature.xml text; null = not readable: the
     * lattice, as before), with the stock pattern rule ({@link StockPattern#board}).
     */
    public static ControllerAkHost forFeatures(String featureXml) {
        String adaptive = StockFeature.value(featureXml, StockPattern.KEY_ADAPTIVE, null);
        String type = StockFeature.value(featureXml, StockPattern.KEY_IMAGE, null);
        boolean b = StockPattern.board(adaptive, type);
        Log.i(TAG, "pattern: " + (b ? "the four-marker board" : "the config.yaml lattice") + " (feature list "
                + (featureXml == null ? "not readable" : StockPattern.KEY_ADAPTIVE + "=" + adaptive + ", "
                + StockPattern.KEY_IMAGE + "=" + type) + ")");
        return new ControllerAkHost(b);
    }

    @Override public boolean ack(int type) {
        long t0 = SystemClock.elapsedRealtime();
        return Hal.runAk((g, g2) -> {
            g.uiAkDisplay(type);
            Log.i(TAG, "146 uiAkDisplay(" + type + ") sent (+" + (SystemClock.elapsedRealtime() - t0) + " ms queue)");
        });
    }

    @Override public boolean standby() { return StandbyState.isActive(); }

    @Override public boolean boards() { return boards; }

    @Override public String lattice() { return StockPattern.LATTICE; }
}

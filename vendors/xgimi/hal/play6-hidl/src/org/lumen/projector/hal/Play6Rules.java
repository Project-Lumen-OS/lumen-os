// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

import org.lumen.hal.gmpf.GmpfGate;
import org.lumen.hal.gmpf.GmpfOp;
import org.lumen.hal.gmpf.GmpfRules;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureModes;

/** The Play 6 rules of the shared gmpf calls: no feature table (Play6Codes decides), its two EDID values and four picture styles, no optical zoom. */
final class Play6Rules implements GmpfRules {
    static final Play6Rules RULES = new Play6Rules();
    private static final int[] EDID = {Play6Gmpf.EDID_V14, Play6Gmpf.EDID_V20};
    private static final int[] STYLES = {Play6Gmpf.STYLE_STANDARD, Play6Gmpf.STYLE_MOVIE_D65, Play6Gmpf.STYLE_OFFICE, Play6Gmpf.STYLE_CUSTOM};

    private Play6Rules() {}

    @Override public void require(GmpfGate gate, String what) {}

    @Override public RemoteException absent(GmpfOp op) {
        return new RemoteException(op.method() + ": not on the Play 6, nothing sent");
    }

    @Override public int[] edidVersions() { return EDID; }

    @Override public int[] pictureModes() { return PictureModes.model().wires(FeatureId.PICTURE_MODE); }

    @Override public int[] lumensModes() { return STYLES; }

    @Override public boolean stepNeedsLimitRead() { return false; }
}

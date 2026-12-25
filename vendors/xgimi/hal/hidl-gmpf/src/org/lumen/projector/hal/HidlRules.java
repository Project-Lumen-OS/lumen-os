// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

import org.lumen.hal.gmpf.GmpfGate;
import org.lumen.hal.gmpf.GmpfOp;
import org.lumen.hal.gmpf.GmpfRules;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureModes;

/** The rules of the HIDL interface for the shared gmpf calls (Z9X, RS 20, T10): no feature table, the three stock EDID values, the limit zone rule of 1.0.8. */
final class HidlRules implements GmpfRules {
    static final HidlRules RULES = new HidlRules();
    private static final int[] EDID = {GmpfBase.EDID_14, GmpfBase.EDID_20, GmpfBase.EDID_21};

    private HidlRules() {}

    @Override public void require(GmpfGate gate, String what) {}

    @Override public RemoteException absent(GmpfOp op) {
        return new RemoteException(op.method() + ": not on the Z9X, nothing sent");
    }

    @Override public int[] edidVersions() { return EDID; }

    @Override public int[] pictureModes() { return PictureModes.model().wires(FeatureId.PICTURE_MODE); }

    @Override public int[] lumensModes() { return PictureModes.model().wires(FeatureId.PICTURE_COLOR_TEMP); }

    @Override public boolean stepNeedsLimitRead() { return false; }
}

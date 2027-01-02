// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

import org.lumen.hal.gmpf.GmpfGate;
import org.lumen.hal.gmpf.GmpfOp;
import org.lumen.hal.gmpf.GmpfRules;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureModes;

import java.util.EnumSet;
import java.util.Set;

/**
 * The HB rules of the shared gmpf calls: every gate is a row of the feature table (AidlFeatures, off wins), a call the
 * HB does not have throws NotOnHbException, the two stock dapengse EDID values, and an optical
 * zoom step only after a limit position read of 0.
 */
final class HbRules implements GmpfRules {
    static final HbRules RULES = new HbRules();
    private static final int[] EDID = {GmpfBase.EDID_14, GmpfBase.EDID_20};

    private HbRules() {}

    @Override public void require(GmpfGate gate, String what) throws RemoteException {
        AidlFeatures.require(feature(gate), what);
    }

    @Override public RemoteException absent(GmpfOp op) { return new NotOnHbException(op.method()); }

    @Override public int[] edidVersions() { return EDID; }

    @Override public int[] pictureModes() { return PictureModes.model().wires(FeatureId.PICTURE_MODE); }

    @Override public int[] lumensModes() { return PictureModes.model().wires(FeatureId.PICTURE_COLOR_TEMP); }

    /** 21:9 and 32:9 too, for its game bar. */
    @Override public Set<AspectRatio> aspectRatios() { return EnumSet.allOf(AspectRatio.class); }

    @Override public Set<PictureReset> pictureResets() { return EnumSet.allOf(PictureReset.class); }

    @Override public boolean stepNeedsLimitRead() { return true; }

    private static AidlFeatures.F feature(GmpfGate gate) {
        switch (gate) {
            case AUTO_KEYSTONE: return AidlFeatures.F.AUTO_KEYSTONE;
            case CURTAIN_FIT: return AidlFeatures.F.CURTAIN_FIT;
            case OBSTACLE_AVOID: return AidlFeatures.F.OBSTACLE_AVOID;
            case MOTION: return AidlFeatures.F.MOTION;
            case ZOOM_SHIFT: return AidlFeatures.F.ZOOM_SHIFT;
            case DIGITAL_ZOOM: return AidlFeatures.F.DIGITAL_ZOOM;
            case OPTICAL_ZOOM: return AidlFeatures.F.OPTICAL_ZOOM;
            case ZOOM: return AidlFeatures.on(AidlFeatures.F.OPTICAL_ZOOM) ? AidlFeatures.F.OPTICAL_ZOOM : AidlFeatures.F.DIGITAL_ZOOM;
            case GAME_HFR: return AidlFeatures.F.GAME_HFR;
            case OFFICE_MODE: return AidlFeatures.F.OFFICE_MODE;
            case COLOR_TEMP: return AidlFeatures.F.COLOR_TEMP;
            case BOOST: return AidlFeatures.F.BOOST;
            case ROTATION: return AidlFeatures.F.ROTATION;
            case DYNAMIC_BLACK: return AidlFeatures.F.DYNAMIC_BLACK;
            case LIGHT_LEVEL: return AidlFeatures.F.LIGHT_LEVEL;
            case COLOR_SPACE: return AidlFeatures.F.COLOR_SPACE;
            default: throw new IllegalArgumentException("no HB feature for " + gate);
        }
    }
}

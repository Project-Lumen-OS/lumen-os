// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.GET_DYNAMIC_BLACK_LEVEL;
import static org.lumen.hal.gmpf.GmpfOp.GET_SCREEN_META_DATA;
import static org.lumen.hal.gmpf.GmpfOp.GET_VIBRANT_HDRX_COEFF;
import static org.lumen.hal.gmpf.GmpfOp.SET_DYNAMIC_BLACK_LEVEL;
import static org.lumen.hal.gmpf.GmpfOp.SET_SCREEN_META_DATA;
import static org.lumen.hal.gmpf.GmpfOp.SET_VIBRANT_HDRX_COEFF;

import java.util.Map;

import org.lumen.hal.gmpf.GmpfOp;
import org.robolectric.util.ReflectionHelpers;

/**
 * The calls that only the table of the T10 has (vendors/xgimi/hal-tables/gmpf-hidl-352/hal/codes.from, the lines own), put into the table of the Z9X, with
 * which these tests run for every model. The numbers of the level are those of the Z9X, whose library has the call too; the app sends no call 15 or 16 there.
 * The screen of HDR has numbers of these tests: its own, 279 and 280, are other calls on the Z9X.
 */
public final class OwnCalls {
    private OwnCalls() {}

    public static void ofTheT10(boolean there) {
        Map<GmpfOp, HidlCode> calls = ReflectionHelpers.getField(OpCodes.GMPF2, "keys");
        HidlCode[] own = {new HidlCode(28, "getDynamicBlackLevel", "-"), new HidlCode(30, "setDynamicBlackLevel", "1..3"),
                new HidlCode(16, "getVibrantHDRXCoeff", "-"), new HidlCode(15, "setVibrantHDRXCoeff", "d:-0.02..0.02"),
                new HidlCode(1280, "GetScreenMetaData", "-"), new HidlCode(1279, "SetScreenMetaData", null)};
        GmpfOp[] ops = {GET_DYNAMIC_BLACK_LEVEL, SET_DYNAMIC_BLACK_LEVEL, GET_VIBRANT_HDRX_COEFF, SET_VIBRANT_HDRX_COEFF,
                GET_SCREEN_META_DATA, SET_SCREEN_META_DATA};
        for (int i = 0; i < ops.length; i++) {
            if (there) calls.put(ops[i], own[i]);
            else calls.remove(ops[i]);
        }
    }
}

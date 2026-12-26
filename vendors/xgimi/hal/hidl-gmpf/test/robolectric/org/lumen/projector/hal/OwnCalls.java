// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.CREATE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.DELETE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.EXECUTE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ALL_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_GROUP_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ID;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_SERIES_HOST;
import static org.lumen.hal.gmpf.GmpfOp.GET_CUR_NIMBLE_OPTICAL_STATUS;
import static org.lumen.hal.gmpf.GmpfOp.GET_DYNAMIC_BLACK_LEVEL;
import static org.lumen.hal.gmpf.GmpfOp.GET_NIMBLE_OPTICAL_POS_LIST;
import static org.lumen.hal.gmpf.GmpfOp.GET_SCREEN_META_DATA;
import static org.lumen.hal.gmpf.GmpfOp.GET_VIBRANT_HDRX_COEFF;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ALL_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_CMD;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_GROUP_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ID;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_SERIES_HOST;
import static org.lumen.hal.gmpf.GmpfOp.SET_DYNAMIC_BLACK_LEVEL;
import static org.lumen.hal.gmpf.GmpfOp.SET_SCREEN_META_DATA;
import static org.lumen.hal.gmpf.GmpfOp.SET_SYSTEM_LISTENER;
import static org.lumen.hal.gmpf.GmpfOp.SET_VIBRANT_HDRX_COEFF;
import static org.lumen.hal.gmpf.GmpfOp.UPDATE_NIMBLE_OPTICAL_POS;

import java.util.Map;

import org.lumen.hal.gmpf.GmpfOp;
import org.robolectric.util.ReflectionHelpers;

/**
 * The calls that only the table of the T10 has (vendors/xgimi/hal-tables/gmpf-hidl-352/hal/codes.from, the lines own), put into the table of the Z9X, with
 * which these tests run for every model. The numbers of the level are those of the Z9X, whose library has the call too; the app sends no call 15 or 16 there.
 * The screen of HDR and the positions of the lens have numbers of these tests: their own, 279 and 280 and 97 to 104, are other calls on the Z9X.
 */
public final class OwnCalls {
    private OwnCalls() {}

    public static void ofTheT10(boolean there) {
        Map<GmpfOp, HidlCode> calls = ReflectionHelpers.getField(OpCodes.GMPF2, "keys");
        HidlCode[] own = {new HidlCode(28, "getDynamicBlackLevel", "-"), new HidlCode(30, "setDynamicBlackLevel", "1..3"),
                new HidlCode(16, "getVibrantHDRXCoeff", "-"), new HidlCode(15, "setVibrantHDRXCoeff", "d:-0.02..0.02"),
                new HidlCode(1280, "GetScreenMetaData", "-"), new HidlCode(1279, "SetScreenMetaData", null),
                new HidlCode(122, "getConsoleEnable", "-"), new HidlCode(123, "setConsoleEnable", "0|1"), new HidlCode(124, "getConsoleSeriesHost", "-"),
                new HidlCode(125, "setConsoleSeriesHost", "0|1"), new HidlCode(130, "getConsoleAllAckEnable", "-"), new HidlCode(131, "setConsoleAllAckEnable", "0|1"),
                new HidlCode(132, "getConsoleGroupAckEnable", "-"), new HidlCode(133, "setConsoleGroupAckEnable", "0|1"), new HidlCode(134, "getConsoleID", "-"),
                new HidlCode(135, "setConsoleID", null), new HidlCode(113, "setConsoleCmd", "3|4|5|14,0..255"),
                new HidlCode(1297, "executeNimbleOpticalPos", "1..999"), new HidlCode(1298, "updateNimbleOpticalPos", null), new HidlCode(1299, "createNimbleOpticalPos", null),
                new HidlCode(1300, "deleteNimbleOpticalPos", "1..999"), new HidlCode(1301, "getNimbleOpticalPosList", "-"), new HidlCode(1304, "getCurNimbleOpticalStatus", "-")};
        GmpfOp[] ops = {GET_DYNAMIC_BLACK_LEVEL, SET_DYNAMIC_BLACK_LEVEL, GET_VIBRANT_HDRX_COEFF, SET_VIBRANT_HDRX_COEFF,
                GET_SCREEN_META_DATA, SET_SCREEN_META_DATA,
                GET_CONSOLE_ENABLE, SET_CONSOLE_ENABLE, GET_CONSOLE_SERIES_HOST, SET_CONSOLE_SERIES_HOST, GET_CONSOLE_ALL_ACK_ENABLE, SET_CONSOLE_ALL_ACK_ENABLE,
                GET_CONSOLE_GROUP_ACK_ENABLE, SET_CONSOLE_GROUP_ACK_ENABLE, GET_CONSOLE_ID, SET_CONSOLE_ID, SET_CONSOLE_CMD,
                EXECUTE_NIMBLE_OPTICAL_POS, UPDATE_NIMBLE_OPTICAL_POS, CREATE_NIMBLE_OPTICAL_POS, DELETE_NIMBLE_OPTICAL_POS, GET_NIMBLE_OPTICAL_POS_LIST,
                GET_CUR_NIMBLE_OPTICAL_STATUS};
        Map<GmpfOp, HidlCode> first = ReflectionHelpers.getField(OpCodes.GMPF, "keys");
        if (there) first.put(SET_SYSTEM_LISTENER, new HidlCode(428, "setSystemListener", null));
        else first.remove(SET_SYSTEM_LISTENER);
        for (int i = 0; i < ops.length; i++) {
            if (there) calls.put(ops[i], own[i]);
            else calls.remove(ops[i]);
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.DO_KEYSTONE_RATIO;
import static org.lumen.hal.gmpf.GmpfOp.GET_CURRENT_ZOOM_LIMIT_STEP;
import static org.lumen.hal.gmpf.GmpfOp.SET_KST_PREPARE;

import android.os.RemoteException;

/**
 * Gmpf2Client of the Z9X: the shared IGmpf2 client (Gmpf2Base) over the HIDL interface
 *   xgimi.hardware.gmpf@1.0::IGmpf2/default
 * a SEPARATE interface from IGmpf with its own codes (they overlap IGmpf numbers with another meaning: never mix
 * the two clients), and the Z9X calls of its own: the keystone ratio reset, the optical zoom limit position and
 * setKstPrepare of the manual keystone screen. Registered by the same vendor service as IGmpf. Connection:
 * on first use (no death recipient); a failed transaction drops the binder so the next call reconnects. NOT here on
 * purpose: 76 cleanAllCalibrationData, 236 / 237 radar, 303 enableAiPq, 203..206 pan-tilt, 279 getExtDecInfo.
 */
public final class Gmpf2Client extends Gmpf2Base<HidlCode> {
    public static final String IGMPF2 = "xgimi.hardware.gmpf@1.0::IGmpf2";

    /** The only 3D LUT files offered (FS 3.6 built-ins; vendor files, read by the HAL in place). */
    public static final String[] LUT_FILES = {
            "/mnt/vendor/xgimiconfig/G0082/HDR/3dlut0.cube",   // "Off"
            "/mnt/vendor/xgimiconfig/G0082/HDR/3dlut1.cube",
            "/mnt/vendor/xgimiconfig/G0082/HDR/3dlut2.cube",
            "/mnt/vendor/xgimiconfig/G0082/HDR/3dlut3.cube",
            "/mnt/vendor/xgimiconfig/G0082/HDR/3dlut4.cube",
    };

    /** setKstPrepare type of the manual keystone screen (stock KeyStoneWind). */
    private static final int KST_PREPARE_KEYSTONE = 0;
    /** doKeystoneRatio argument of the stock keystone reset: the ratio back to default. */
    private static final int KEYSTONE_RATIO_RESET = 3;

    public Gmpf2Client() {
        super(new HidlWire(IGMPF2, true), OpCodes.GMPF2, Z9xRules.RULES);
    }

    // ------------------------------------------------------------------ keystone
    /** 46 doKeystoneRatio(3) only: the last step of the stock keystone reset (stock shows a toast on false). */
    public boolean resetKeystoneRatio() throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(DO_KEYSTONE_RATIO), KEYSTONE_RATIO_RESET);
    }

    /**
     * 18 setKstPrepare(enter, 0): stock MiddleWareApi.notifyKeystone(isEnter, 0) around the manual keystone screen
     * ((true, 0) before the first corner move, (false, 0) when it closes). Caller: panel.ManualKeystonePanel only.
     */
    public boolean setKstPrepare(boolean enter) throws RemoteException {
        wire.ready();
        return wire.boolI32RetBool(key(SET_KST_PREPARE), enter, KST_PREPARE_KEYSTONE);
    }

    // ------------------------------------------------------------------ optical zoom limit position
    /**
     * The HAL has the limit position (its read 13; the write 14 stays behind ZoomGuard and key(), refused when absent).
     * A firmware without it (RS 20) zooms over the optical steps only.
     */
    public boolean hasZoomLimit() { return has(GET_CURRENT_ZOOM_LIMIT_STEP); }

    /** 13 GetCurrentZoomLimitStep() -> {ret, limit, digital}: 0 out of the limit zone, -1..-count inside it. */
    public int[] getZoomLimitStep() throws RemoteException { return readZoomLimitStep(); }

    /** 14 SetOpticalZoomLimitStep(step), as stock ZoomUtils; ZoomGuard.checkLimitStep refuses (nothing sent) otherwise. */
    public int setOpticalZoomLimitStep(int step) throws RemoteException { return writeZoomLimitStep(step); }
}

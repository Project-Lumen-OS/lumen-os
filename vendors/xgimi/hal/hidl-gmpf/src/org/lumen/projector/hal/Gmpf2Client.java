// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.CREATE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.DELETE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.DO_KEYSTONE_RATIO;
import static org.lumen.hal.gmpf.GmpfOp.EXECUTE_NIMBLE_OPTICAL_POS;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ALL_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_GROUP_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_ID;
import static org.lumen.hal.gmpf.GmpfOp.GET_CONSOLE_SERIES_HOST;
import static org.lumen.hal.gmpf.GmpfOp.GET_CURRENT_ZOOM_LIMIT_STEP;
import static org.lumen.hal.gmpf.GmpfOp.GET_CUR_NIMBLE_OPTICAL_STATUS;
import static org.lumen.hal.gmpf.GmpfOp.GET_HIGH_ALTITUDE_MODE;
import static org.lumen.hal.gmpf.GmpfOp.GET_MOTION_ATTITUDE;
import static org.lumen.hal.gmpf.GmpfOp.GET_NIMBLE_OPTICAL_POS_LIST;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ALL_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_CMD;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_GROUP_ACK_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_ID;
import static org.lumen.hal.gmpf.GmpfOp.SET_CONSOLE_SERIES_HOST;
import static org.lumen.hal.gmpf.GmpfOp.SET_HIGH_ALTITUDE_MODE;
import static org.lumen.hal.gmpf.GmpfOp.SET_KST_PREPARE;
import static org.lumen.hal.gmpf.GmpfOp.SET_MOTION_A_CAL_ENABLE;
import static org.lumen.hal.gmpf.GmpfOp.UPDATE_NIMBLE_OPTICAL_POS;

import android.os.RemoteException;

import org.lumen.hal.gmpf.GmpfOp;
import org.lumen.xgimi.serial.SerialFlag;
import org.lumen.xgimi.serial.SerialHal;
import org.lumen.xgimi.serial.SerialId;

/**
 * Gmpf2Client of the Z9X: the shared IGmpf2 client (Gmpf2Base) over the HIDL interface
 *   xgimi.hardware.gmpf@1.0::IGmpf2/default
 * a SEPARATE interface from IGmpf with its own codes (they overlap IGmpf numbers with another meaning: never mix
 * the two clients), and the calls of its own: the keystone ratio reset, the optical zoom limit position, setKstPrepare of
 * the manual keystone screen, the level angles, and of the T10 the high altitude mode, the stored positions of the lens and the serial port.
 * Registered by the same vendor service as IGmpf. Connection: on first use (no death recipient); a failed transaction drops the binder so the next call reconnects. NOT here on
 * purpose: 76 cleanAllCalibrationData, 236 / 237 radar, 303 enableAiPq, 203..206 pan-tilt.
 */
public final class Gmpf2Client extends Gmpf2Base<HidlCode> implements SerialHal {
    public static final String IGMPF2 = "xgimi.hardware.gmpf@1.0::IGmpf2";

    /** setKstPrepare type of the manual keystone screen (stock KeyStoneWind). */
    private static final int KST_PREPARE_KEYSTONE = 0;
    /** doKeystoneRatio argument of the stock keystone reset: the ratio back to default. */
    private static final int KEYSTONE_RATIO_RESET = 3;
    /** stAttitudeInfo: roll and pitch. */
    private static final int ATTITUDE_FIELDS = 2;
    private static final float FULL_TURN = 360f;

    public Gmpf2Client() {
        super(new HidlWire(IGMPF2, true, GmpfClient.LIBRARY), OpCodes.GMPF2, HidlRules.RULES);
    }

    // ------------------------------------------------------------------ keystone
    /** 46 doKeystoneRatio(3) only: the last step of the stock keystone reset (stock shows a toast on false). */
    public boolean resetKeystoneRatio() throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(DO_KEYSTONE_RATIO), KEYSTONE_RATIO_RESET);
    }

    /**
     * 18 setKstPrepare(enter, 0): stock MiddleWareApi.notifyKeystone(isEnter, 0) around the manual keystone screen
     * ((true, 0) before the first corner move, (false, 0) when it closes). Caller: panel.GmpfCorners only.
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

    // ------------------------------------------------------------------ level angles
    /** getMotionAttitude() -> {roll, pitch} in degrees as the vendor has them, 0 to 360; it fails when the vendor has no reading. */
    public float[] getMotionAttitude() throws RemoteException {
        wire.ready();
        return wire.boolFloats(key(GET_MOTION_ATTITUDE), ATTITUDE_FIELDS, v -> {
            for (float f : v) if (!(Math.abs(f) <= FULL_TURN)) throw new IllegalStateException("angle " + f);
        });
    }

    /** setMotionACalEnable(on): the angles are being read, said again every few seconds, and false at the end (stock AngleMonitorDialog). */
    public boolean setMotionCalibration(boolean on) throws RemoteException {
        wire.ready();
        return wire.boolRetBool(key(SET_MOTION_A_CAL_ENABLE), on);
    }

    // ------------------------------------------------------------------ cooling
    /** getHighAltitudeMode(): the vendor keeps it itself, over a restart too. */
    public boolean getHighAltitude() throws RemoteException {
        wire.ready();
        return wire.retBool(key(GET_HIGH_ALTITUDE_MODE));
    }

    /** setHighAltitudeMode(on), faster fans in thin air: the user's switch only, never at a start (stock MoreRepository.setHighAltitudeMode). */
    public boolean setHighAltitude(boolean on) throws RemoteException {
        wire.ready();
        return wire.boolRetBool(key(SET_HIGH_ALTITUDE_MODE), on);
    }

    // ------------------------------------------------------------------ the stored positions of the lens
    /** What the vendor gives a stored position as its number, and the longest text of one that is sent. */
    private static final int LENS_ID_MIN = 1, LENS_ID_MAX = 999, LENS_TEXT_MAX = 512;

    /** The list as the vendor writes it, a JSON text. */
    public String lensPositions() throws RemoteException {
        wire.ready();
        return wire.retString(key(GET_NIMBLE_OPTICAL_POS_LIST));
    }

    /** On which of them the lens stands, a JSON text too. */
    public String lensPosition() throws RemoteException {
        wire.ready();
        return wire.retString(key(GET_CUR_NIMBLE_OPTICAL_STATUS));
    }

    /** The lens as it stands, under a number that is free. False: no, as for a seventh one. */
    public boolean lensPositionCreate(int id, String json) throws RemoteException { return lensPositionWrite(CREATE_NIMBLE_OPTICAL_POS, id, json); }

    /** Another name, or the lens as it stands under the old one: the text says which. */
    public boolean lensPositionUpdate(int id, String json) throws RemoteException { return lensPositionWrite(UPDATE_NIMBLE_OPTICAL_POS, id, json); }

    private boolean lensPositionWrite(GmpfOp op, int id, String json) throws RemoteException {
        if (id < LENS_ID_MIN || id > LENS_ID_MAX || json == null || json.length() > LENS_TEXT_MAX) throw new IllegalArgumentException(op.method() + " " + id);
        wire.ready();
        return wire.i32StrRetBool(key(op), id, json);
    }

    public boolean lensPositionDelete(int id) throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(DELETE_NIMBLE_OPTICAL_POS), id);
    }

    /**
     * The vendor moves the zoom and the shift of the lens to a position, gives back the corners, the light and the iris that it stored with it, and
     * focuses. It answers seconds later, so never on the thread of the other calls. Caller: panel.HidlLensMemory.
     */
    public boolean lensPositionGo(int id) throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(EXECUTE_NIMBLE_OPTICAL_POS), id);
    }

    // ------------------------------------------------------------------ serial port
    private boolean flag(GmpfOp op) throws RemoteException {
        wire.ready();
        return wire.retBool(key(op));
    }

    private boolean flagSet(GmpfOp op, boolean on) throws RemoteException {
        wire.ready();
        return wire.boolRetBool(key(op), on);
    }

    @Override public boolean serialOn() throws RemoteException { return flag(GET_CONSOLE_ENABLE); }

    @Override public boolean serialOnSet(boolean on) throws RemoteException { return flagSet(SET_CONSOLE_ENABLE, on); }

    @Override public String serialId() throws RemoteException {
        wire.ready();
        return wire.retString(key(GET_CONSOLE_ID));
    }

    @Override public boolean serialIdSet(String group, int number) throws RemoteException {
        if (!SerialId.valid(group, number)) throw new IllegalArgumentException("console id " + group + "," + number);
        wire.ready();
        return wire.strI32RetBool(key(SET_CONSOLE_ID), group, number);
    }

    @Override public boolean serialFlag(SerialFlag f) throws RemoteException {
        return flag(f == SerialFlag.ACK_GROUP ? GET_CONSOLE_GROUP_ACK_ENABLE : f == SerialFlag.ACK_ALL ? GET_CONSOLE_ALL_ACK_ENABLE : GET_CONSOLE_SERIES_HOST);
    }

    @Override public boolean serialFlagSet(SerialFlag f, boolean on) throws RemoteException {
        return flagSet(f == SerialFlag.ACK_GROUP ? SET_CONSOLE_GROUP_ACK_ENABLE : f == SerialFlag.ACK_ALL ? SET_CONSOLE_ALL_ACK_ENABLE : SET_CONSOLE_SERIES_HOST, on);
    }

    @Override public boolean serialSync(int cmd, int value) throws RemoteException {
        wire.ready();
        return wire.i32I32RetBool(key(SET_CONSOLE_CMD), cmd, value);
    }
}

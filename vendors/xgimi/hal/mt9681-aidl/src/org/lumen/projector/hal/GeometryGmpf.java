// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.geometry.Placement;

/** The focus, the keystone, the placement and the switches of these pages. The parts zoom, pan-tilt, rotation and colour uniformity extend it. */
public class GeometryGmpf extends Gmpf implements GeometryHal {
    @Override public void manualFocus(int dir) throws RemoteException {
        if (dir != GeometryHal.FOCUS_NEAR && dir != GeometryHal.FOCUS_FAR && dir != GeometryHal.FOCUS_STOP && dir != GeometryHal.FOCUS_ENTER) {
            throw new IllegalArgumentException("manualFocus " + dir + " is not a stock value (0, 1, 2, 17)");
        }
        call(GmpfCall.MANUAL_FOCUS, p -> p.writeByte((byte) dir), p -> null);
    }

    @Override public void autoFocusKey() throws RemoteException {
        call(GmpfCall.SEND_FOCUS_STATUS, p -> p.writeByte((byte) GeometryHal.FOCUS_STATUS_REMOTE_AF), p -> null);
    }

    @Override public void focusCardStatus(int status) throws RemoteException {
        if (status != GeometryHal.FOCUS_STATUS_CARD_OPEN && status != GeometryHal.FOCUS_STATUS_CARD_CLOSED
                && status != GeometryHal.FOCUS_STATUS_CARD_DONE) {
            throw new IllegalArgumentException("sendFocusStatus " + status + " is not a card value (4, 5, 3)");
        }
        call(GmpfCall.SEND_FOCUS_STATUS, p -> p.writeByte((byte) status), p -> null);
    }

    @Override public void uiAkDisplay(int type) throws RemoteException {
        call(GmpfCall.UI_AK_DISPLAY, p -> p.writeInt(type), p -> null);
    }

    @Override public int autoKeystone() throws RemoteException {
        return call(GmpfCall.AUTO_KST, null, Parcel::readByte);
    }

    @Override public int screenFit(int step) throws RemoteException {
        return call(GmpfCall.NEW_AUTO_KST, p -> p.writeInt(step), Parcel::readByte);
    }

    @Override public boolean moveAkTriggerReset() throws RemoteException {
        return call(GmpfCall.TEMPORARY_SWITCH_TRIGGER, p -> { p.writeInt(ANY_TRIGGER); p.writeBoolean(false); }, Parcel::readBoolean);
    }

    @Override public void keystoneReset() throws RemoteException {
        call(GmpfCall.CORRECT_KEYSTONE_RESET, p -> p.writeByte((byte) 0), p -> null);
    }

    @Override public int keystoneMode() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_KEYSTONE_MODE, null, Parcel::readInt);
    }

    @Override public boolean keystoneModeNormal() throws RemoteException {
        return call(GmpfCall.SWITCH_KEYSTONE_MODE, p -> { p.writeInt(0); p.writeInt(0); }, Parcel::readBoolean);
    }

    @Override public int keystoneLowDefault() throws RemoteException {
        return call(GmpfCall.CORRECT_KEYSTONE, p -> p.writeByte((byte) GeometryHal.KEYSTONE_LOW_DEFAULT), Parcel::readInt);
    }

    @Override public int zoomHome() throws RemoteException {
        return call(GmpfCall.ZOOM_CONTROL, p -> { p.writeInt(GeometryHal.ZOOM_HOME); p.writeInt(GeometryHal.ZOOM_HOME_STEPS); }, Parcel::readInt);
    }

    @Override public boolean lensShiftHome() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(GeometryHal.SHIFT_HOME); p.writeFloat(0f); }, Parcel::readBoolean);
    }

    @Override public boolean kstPrepare(boolean enter, int type) throws RemoteException {
        if (type != GeometryHal.PREPARE_ZOOM && type != GeometryHal.PREPARE_SHIFT && type != GeometryHal.PREPARE_KEYSTONE) {
            throw new IllegalArgumentException("setKstPrepare type " + type);
        }
        return call(GmpfCall.SET_KST_PREPARE, p -> { p.writeBoolean(enter); p.writeInt(type); }, Parcel::readBoolean);
    }

    @Override public boolean pushPullScreenState(int state) throws RemoteException {
        if (state != 0 && state != 1) throw new IllegalArgumentException("setPushPullScreenState " + state);
        return call(GmpfCall.SET_PUSH_PULL_SCREEN_STATE, p -> p.writeInt(state), Parcel::readBoolean);
    }

    @Override public int putMode() throws RemoteException {
        return call(GmpfCall.GET_PROJECTOR_PUT_MODE, null, Parcel::readByte);
    }

    @Override public void putModeSet(int mode) throws RemoteException {
        if (!Placement.isDesk(mode) && !Placement.isCeiling(mode)) {
            throw new IllegalArgumentException("setProjectorPutMode " + mode + " is not a stock value (0..3)");
        }
        call(GmpfCall.SET_PROJECTOR_PUT_MODE, p -> p.writeByte((byte) mode), p -> null);
    }

    @Override public boolean autoReverseOff() throws RemoteException {
        return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    /** The projection Auto choice only (GeometrySequences.autoTurn): the one place that writes true. */
    @Override public boolean autoReverseOn() throws RemoteException {
        return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    @Override public boolean autoReverse() throws RemoteException {
        return call(GmpfCall.GET_AUTO_REVERSE, null, Parcel::readBoolean);
    }

    @Override public boolean pushPullScreenOff() throws RemoteException {
        return call(GmpfCall.SET_PUSH_PULL_SCREEN_ON_OFF, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    @Override public Keystone.Grid keystoneGet() throws RemoteException {
        return call(GmpfCall.GET_CORRECT_KEYSTONE_FULL_PIONT, p -> p.writeByte((byte) Keystone.MODE_FOUR_POINT), GeometryGmpf::readGrid);
    }

    @Override public boolean keystoneCheck(Keystone.Grid g) throws RemoteException {
        Keystone.requireFourPoint(g);
        return call(GmpfCall.CHECK_TRAPEZOID_COORDINATE, p -> writeGrid(p, g), Parcel::readBoolean);
    }

    @Override public boolean keystoneApply(Keystone.Grid g) throws RemoteException {
        Keystone.requireFourPoint(g);
        return call(GmpfCall.SET_CORRECT_KEYSTONE_FULL_PIONT, p -> { p.writeByte((byte) g.mode); writeGrid(p, g); },
                Parcel::readBoolean);
    }

    @Override public float[] attitude() throws RemoteException {
        return call(GmpfCall.GET_MOTION_ATTITUDE, null, GeometryGmpf::readAttitude);
    }

    static float[] readAttitude(Parcel p) {
        boolean ok = p.readBoolean();
        if (p.readInt() == 0) return null;
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("stAttitudeInfo too small");
        float roll = 0f, pitch = 0f;
        if (p.dataPosition() - start < size) roll = p.readFloat();
        if (p.dataPosition() - start < size) pitch = p.readFloat();
        p.setDataPosition(start + size);
        return ok ? new float[] {roll, pitch} : null;
    }

    @Override public boolean motionCalSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_MOTION_A_CAL_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean moveAkTriggerSet(boolean on) throws RemoteException {
        return call(GmpfCall.TEMPORARY_SWITCH_TRIGGER, p -> { p.writeInt(GeometryHal.MOVE_AK_TRIGGER); p.writeBoolean(on); },
                Parcel::readBoolean);
    }

    @Override public boolean moveAk() throws RemoteException {
        return get(HalToggle.MOVE_AK);
    }

    private static void writeGrid(Parcel p, Keystone.Grid g) {
        p.writeInt(1);
        int start = p.dataPosition();
        p.writeInt(0);
        p.writeByte((byte) g.mode);
        p.writeInt(Keystone.POINTS);
        for (int i = 0; i < Keystone.POINTS; i++) {
            p.writeInt(1);
            int s = p.dataPosition();
            p.writeInt(0);
            p.writeInt(g.x[i]);
            p.writeInt(g.y[i]);
            patch(p, s);
        }
        patch(p, start);
    }

    private static void patch(Parcel p, int start) {
        int end = p.dataPosition();
        p.setDataPosition(start);
        p.writeInt(end - start);
        p.setDataPosition(end);
    }

    private static Keystone.Grid readGrid(Parcel p) {
        if (p.readInt() == 0) throw new IllegalStateException("getCorrectKeystoneFullPiont returned null");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("KstPoint too small");
        int mode = p.readByte();
        int n = p.readInt();
        if (n != Keystone.POINTS) throw new IllegalStateException("KstPoint with " + n + " points, 81 expected");
        Keystone.Grid g = new Keystone.Grid(mode);
        for (int i = 0; i < n; i++) {
            if (p.readInt() == 0) throw new IllegalStateException("KstPoint point " + i + " null");
            int s = p.dataPosition();
            int sz = p.readInt();
            g.x[i] = p.readInt();
            g.y[i] = p.readInt();
            p.setDataPosition(s + sz);
        }
        p.setDataPosition(start + size);
        return g;
    }

    /** GmFactoryManager setPowerOnMode / getPowerOnMode: start on mains (1) or stay in standby (0). */
    private static final byte POWER_ON_MODE_ON = 1, POWER_ON_MODE_OFF = 0;

    @Override public boolean get(HalToggle t) throws RemoteException {
        switch (t) {
            case SMART_AF: return call(GmpfCall.GET_POWER_ON_AF_USE_DISTANCE, null, Parcel::readBoolean);
            case POWER_ON_AF:
                extraGuard(FeatureId.FOCUS_ON_POWER, "isPowerOnAFEnabled");
                return call(GmpfCall.IS_POWER_ON_AF_ENABLED, null, Parcel::readBoolean);
            case MOVE_AF: return call(GmpfCall.GET_ANG_TRIGGER_AF, null, Parcel::readBoolean);
            case MOVE_AK: return call(GmpfCall.GET_ACC_TRIGGER_AK, null, Parcel::readBoolean);
            case POWER_ON_AK: return call(GmpfCall.GET_POWER_ON_AK_FLAG, null, Parcel::readBoolean);
            case OBSTACLE: return call(GmpfCall.GET_PROJ_SCREEN_ADP, null, Parcel::readBoolean);
            case SCREEN_ALIGN: return call(GmpfCall.GET_PROJ_CURTAIN_ADP, null, Parcel::readBoolean);
            case POWER_ON_AC: return call(GmpfCall.GET_POWER_ON_MODE, null, Parcel::readByte) == POWER_ON_MODE_ON;
            default: throw new IllegalArgumentException(String.valueOf(t));
        }
    }

    @Override public void set(HalToggle t, boolean on) throws RemoteException {
        switch (t) {
            case SMART_AF: call(GmpfCall.SET_POWER_ON_AF_USE_DISTANCE, p -> p.writeBoolean(on), Parcel::readBoolean); return;
            case POWER_ON_AF:
                extraGuard(FeatureId.FOCUS_ON_POWER, "powerOnAFEnable");
                call(GmpfCall.POWER_ON_AF_ENABLE, p -> p.writeBoolean(on), p -> null);
                return;
            case MOVE_AF: call(GmpfCall.SET_ANG_TRIGGER_AF, p -> p.writeBoolean(on), Parcel::readBoolean); return;
            case MOVE_AK: call(GmpfCall.SET_ACC_TRIGGER_AK, p -> p.writeBoolean(on), Parcel::readBoolean); return;
            case POWER_ON_AK: call(GmpfCall.SAVE_POWER_ON_AK_FLAG, p -> p.writeBoolean(on), p -> null); return;
            case OBSTACLE: call(GmpfCall.SET_PROJ_SCREEN_ADP, p -> p.writeBoolean(on), p -> null); return;
            case SCREEN_ALIGN: call(GmpfCall.SET_PROJ_CURTAIN_ADP, p -> p.writeBoolean(on), p -> null); return;
            case POWER_ON_AC:
                call(GmpfCall.SET_POWER_ON_MODE, p -> p.writeByte(on ? POWER_ON_MODE_ON : POWER_ON_MODE_OFF), p -> null);
                return;
            default: throw new IllegalArgumentException(String.valueOf(t));
        }
    }

    /** The call log shows a keystone grid as "corners" (81 points); the rest as the shared transport does. */
    @Override protected String show(Object v) {
        if (v instanceof Keystone.Grid) return "corners";
        return super.show(v);
    }
}

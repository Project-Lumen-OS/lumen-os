// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hal.GmpfFirmware;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.GmpfCall;
import org.lumen.projector.hal.GmpfIface;

/**
 * The zoom and the lens shift.
 */
public class ZoomGmpf extends GeometryGmpf implements ZoomHal {
    @Override public int zoomStart() throws RemoteException {
        return call(GmpfCall.ZOOM_START, p -> p.writeInt(ZoomHal.ZOOM_CODE), Parcel::readInt);
    }

    @Override public int zoomFinish() throws RemoteException {
        return call(GmpfCall.ZOOM_FINISH, p -> p.writeInt(ZoomHal.ZOOM_CODE), Parcel::readInt);
    }

    /**
     * 97 getZoomStepRange(out st_ZoomStepRange): reply = int, then the out parcelable (int non-null, int size,
     * zoomInOpticalMinNum, zoomOutOpticalMaxNum, zoomInDigtalMinNum, zoomOutDigtalMaxNum), as the stock gmpf Java proxy.
     */
    @Override public int[] zoomRange() throws RemoteException {
        return call(GmpfCall.GET_ZOOM_STEP_RANGE, null, p -> readInts(p, "st_ZoomStepRange", 4));
    }

    /** 98 getCurrentZoomStep2(out st_ZoomStep): int, then (zoomOpticalstep, zoomDigtalstep). */
    @Override public int[] zoomStep() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_ZOOM_STEP2, null, p -> readInts(p, "st_ZoomStep", 2));
    }

    /** 190 GetCurrentZoomLimitStep(out st_ZoomStep): int, then (zoomOpticalstep = the limit position, zoomDigtalstep). */
    @Override public int[] zoomLimitStep() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_ZOOM_LIMIT_STEP, null, p -> readInts(p, "st_ZoomStep", 2));
    }

    @Override public int zoomOptical(int step) throws RemoteException {
        return call(GmpfCall.SET_OPTICAL_ZOOM_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomDigital(int step) throws RemoteException {
        return call(GmpfCall.SET_DIGITAL_ZOOM_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomLimit(int step) throws RemoteException {
        return call(GmpfCall.SET_OPTICAL_ZOOM_LIMIT_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomQuery(int q) throws RemoteException {
        if (q != ZoomHal.ZOOM_Q_END && q != ZoomHal.ZOOM_Q_LIMIT_STEPS && q != ZoomHal.ZOOM_Q_LIMIT_END && q != ZoomHal.ZOOM_Q_START) {
            throw new IllegalArgumentException("zoomControl read " + q + " is not a stock read (11, 12, 13, 18)");
        }
        final int steps = q == ZoomHal.ZOOM_Q_START ? 1 : 10;
        return call(GmpfCall.ZOOM_CONTROL, p -> { p.writeInt(q); p.writeInt(steps); }, Parcel::readInt);
    }

    @Override public void zoomAutoFocus() throws RemoteException {
        call(GmpfCall.AUTO_FOCUS, p -> p.writeByte((byte) ZoomHal.AF_AFTER_ZOOM), p -> null);
    }

    @Override public int shiftProMode() throws RemoteException {
        return call(GmpfCall.GET_SHIFT_PROFESSIONAL_MODE, null, Parcel::readInt);
    }

    @Override public boolean shiftMove(int type) throws RemoteException {
        if (type < ZoomHal.SHIFT_UP || type > ZoomHal.SHIFT_STOP) throw new IllegalArgumentException("setTiltShiftMove type " + type);
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(0f); }, Parcel::readBoolean);
    }

    @Override public boolean shiftSteps(int type, int steps) throws RemoteException {
        if (type < ZoomHal.SHIFT_STEPS_UP || type > ZoomHal.SHIFT_STEPS_RIGHT || steps != ZoomHal.SHIFT_FINE_STEPS) {
            throw new IllegalArgumentException("setTiltShiftMove steps " + type + ", " + steps);
        }
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(steps); }, Parcel::readBoolean);
    }

    @Override public boolean shiftAim(int type, int hall) throws RemoteException {
        if ((type != ZoomHal.SHIFT_AIM_H && type != ZoomHal.SHIFT_AIM_V) || hall < ZoomHal.HALL_MIN || hall > ZoomHal.HALL_MAX) {
            throw new IllegalArgumentException("setTiltShiftMove aim " + type + ", " + hall);
        }
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(hall); }, Parcel::readBoolean);
    }

    @Override public String shiftHalls() throws RemoteException {
        return call(GmpfCall.GET_TILT_SHIFT_CUR_POSITION_INFO, null, Parcel::readString);
    }

    @Override public boolean shiftCompensation() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_COMPENSATION, null, Parcel::readBoolean);
    }

    @Override public boolean shiftKstAlgInfo() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_KST_ALG_INFO, null, Parcel::readBoolean);
    }

    /** The flag sits at ProjectorFocusManager 112, or 107 on the firmware whose table has no lens memory before it. A stock that never sends it hears nothing. */
    @Override public boolean shiftPage(boolean on) throws RemoteException {
        String hash = guardedHash(GmpfIface.FOCUS);
        GmpfCall flag = GmpfFirmware.SHIFT_PAGE_107.on(hash) ? GmpfCall.GET_UITILT_SHIFT_SWITH_STATUS_V125
                : GmpfFirmware.SHIFT_PAGE.on(hash) ? GmpfCall.GET_UITILT_SHIFT_SWITH_STATUS : null;
        if (flag == null) return false;
        call(flag, p -> p.writeBoolean(on), p -> null);
        return true;
    }

    @Override public String shiftPosition(int orientation) throws RemoteException {
        if (orientation != 0 && orientation != 1) throw new IllegalArgumentException("getTiltShiftMovePositionPercentage " + orientation);
        return call(GmpfCall.GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE, p -> p.writeInt(orientation), Parcel::readString);
    }

    @Override public boolean shiftMoving(int orientation) throws RemoteException {
        if (orientation != 0 && orientation != 1) throw new IllegalArgumentException("getTiltShiftMoveStatus " + orientation);
        return call(GmpfCall.GET_TILT_SHIFT_MOVE_STATUS, p -> p.writeInt(orientation), Parcel::readBoolean);
    }
}

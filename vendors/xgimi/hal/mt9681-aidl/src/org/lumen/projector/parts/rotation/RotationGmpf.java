// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.rotation;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.GmpfCall;

/**
 * The picture rotation.
 */
public final class RotationGmpf extends GeometryGmpf implements RotationHal {
    /**
     * 142 getScreenRotationInfo(out ScreenRotationInfo_st): reply = boolean, then the out parcelable (int non-null, int
     * size, float minAng, maxAng, curAng, startAng; a longer one is skipped by its size). Null when the vendor says false.
     */
    @Override public float[] rotationInfo() throws RemoteException {
        return call(GmpfCall.GET_SCREEN_ROTATION_INFO, null, p -> {
            boolean ok = p.readBoolean();
            if (p.readInt() == 0) return null;
            int start = p.dataPosition();
            int size = p.readInt();
            if (size < 20) throw new IllegalStateException("ScreenRotationInfo_st of " + size + " bytes");
            float[] v = {p.readFloat(), p.readFloat(), p.readFloat(), p.readFloat()};
            p.setDataPosition(start + size);
            return ok ? v : null;
        });
    }

    /** 134 setScreenRotation(5 clockwise | 6 counter-clockwise, a multiple of 0.5 degree up to ROTATE_MAX). */
    @Override public boolean rotate(int direction, float angle) throws RemoteException {
        if (direction != GeometryHal.ROTATE_CLOCKWISE && direction != GeometryHal.ROTATE_COUNTER) {
            throw new IllegalArgumentException("setScreenRotation direction " + direction);
        }
        float steps = angle / GeometryHal.ROTATE_STEP;
        if (!(angle >= GeometryHal.ROTATE_STEP && angle <= GeometryHal.ROTATE_MAX) || steps != Math.round(steps)) {
            throw new IllegalArgumentException("setScreenRotation angle " + angle);
        }
        return call(GmpfCall.SET_SCREEN_ROTATION, p -> { p.writeInt(direction); p.writeFloat(angle); }, Parcel::readBoolean);
    }
}

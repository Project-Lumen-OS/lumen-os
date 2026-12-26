// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.GmpfCall;

/**
 * The screen displacement and the pan-tilt head, only where the stock menu of the model names them.
 */
public final class PanTiltGmpf extends GeometryGmpf implements PanTiltHal {
    @Override public int translate(int direction, boolean onlyCheck) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "translate");
        if (direction < PanTiltHal.UP || direction > PanTiltHal.RIGHT) throw new IllegalArgumentException("direction " + direction);
        return call(GmpfCall.TRANSLATION_KST, p -> { p.writeInt(direction); p.writeBoolean(onlyCheck); }, Parcel::readInt);
    }

    @Override public boolean headMove(int cmd) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "headMove");
        if (cmd < PanTiltHal.HEAD_LEFT || cmd > PanTiltHal.HEAD_STOP_TILT) throw new IllegalArgumentException("head " + cmd);
        return call(GmpfCall.PANTILT_ELECTRIC_MOVE, p -> { p.writeInt(cmd); p.writeFloat(0f); }, Parcel::readBoolean);
    }
}

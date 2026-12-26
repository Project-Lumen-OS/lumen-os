// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.GmpfCall;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;

/**
 * The screen displacement where the stock menu of the model names it, and the pan-tilt head where the model has one.
 */
public final class PanTiltGmpf extends GeometryGmpf implements PanTiltHal {
    @Override public int translate(int direction, boolean onlyCheck) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "translate");
        if (direction < PanTiltHal.UP || direction > PanTiltHal.RIGHT) throw new IllegalArgumentException("direction " + direction);
        return call(GmpfCall.TRANSLATION_KST, p -> { p.writeInt(direction); p.writeBoolean(onlyCheck); }, Parcel::readInt);
    }

    @Override public boolean headMove(int cmd) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "headMove");
        if (!ModelMenu.of(Unit.model()).panTilt()) throw new IllegalStateException("headMove refused on model " + Unit.model() + " (no head)");
        if (cmd < PanTiltHal.HEAD_LEFT || cmd > PanTiltHal.HEAD_STOP_TILT) throw new IllegalArgumentException("head " + cmd);
        return call(GmpfCall.PANTILT_ELECTRIC_MOVE, p -> { p.writeInt(cmd); p.writeFloat(0f); }, Parcel::readBoolean);
    }
}

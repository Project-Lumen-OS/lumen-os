// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.altitude;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.GmpfCall;

/**
 * The high altitude mode, only where the stock menu of the model has it.
 */
public final class AltitudeGmpf extends Gmpf {
    /** SystemManager 227 getHighAltitudeMode: the stock General page high altitude switch (faster fans). */
    public boolean highAltitude() throws RemoteException {
        extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, "highAltitude");
        return call(GmpfCall.GET_HIGH_ALTITUDE_MODE, null, Parcel::readBoolean);
    }

    /** SystemManager 226 setHighAltitudeMode (stock MoreRepository.setHighAltitudeMode, nothing else sent). */
    public boolean highAltitudeSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, "highAltitudeSet");
        return call(GmpfCall.SET_HIGH_ALTITUDE_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }
}

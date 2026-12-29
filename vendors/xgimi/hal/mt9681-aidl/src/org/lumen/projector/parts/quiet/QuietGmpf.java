// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.quiet;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.GmpfCall;

/** The quiet mode, only where the stock menu of the model has it. */
public final class QuietGmpf extends Gmpf {
    /** SystemManager 229 getSilentMode: the stock General page switch silent_mode. */
    public boolean quiet() throws RemoteException {
        extraGuard(FeatureId.SETTINGS_QUIET, "quiet");
        return call(GmpfCall.GET_SILENT_MODE, null, Parcel::readBoolean);
    }

    /** SystemManager 228 setSilentMode (stock MoreRepository.setSilentMode, nothing else sent). */
    public boolean quietSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.SETTINGS_QUIET, "quietSet");
        return call(GmpfCall.SET_SILENT_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.geometry.LensMemoryHal;
import org.lumen.projector.hal.GmpfCall;
import org.lumen.projector.parts.zoom.ZoomGmpf;

/**
 * The vendor's list of stored lens positions, ProjectorFocusManager 107 to 111 and 121, only on a gmpf hash whose firmware has the calls
 * (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row
 * shows is the menu layer's. 107 to 110 are banned for every other app and allowed here with these arguments
 * (the column ban of vendors/xgimi/hal/mt9681-aidl/calls.tsv).
 */
public final class LensMemoryGmpf extends ZoomGmpf implements LensMemoryHal {
    private static void lensId(String what, int id) {
        if (id < LensMemoryHal.ID_MIN || id > LensMemoryHal.ID_MAX) throw new IllegalArgumentException(what + " id " + id);
    }

    private static void lensJson(String what, String json) {
        if (json == null || json.length() > LensMemoryHal.JSON_MAX) throw new IllegalArgumentException(what + " text");
    }

    @Override public String lensList() throws RemoteException {
        return call(GmpfCall.GET_NIMBLE_OPTICAL_POS_LIST, null, Parcel::readString);
    }

    @Override public String lensStatus() throws RemoteException {
        return call(GmpfCall.GET_CUR_NIMBLE_OPTICAL_STATUS, null, Parcel::readString);
    }

    @Override public boolean lensCreate(int id, String json) throws RemoteException {
        lensId("lensCreate", id);
        lensJson("lensCreate", json);
        return call(GmpfCall.CREATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensUpdate(int id, String json) throws RemoteException {
        lensId("lensUpdate", id);
        lensJson("lensUpdate", json);
        return call(GmpfCall.UPDATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensDelete(int id) throws RemoteException {
        lensId("lensDelete", id);
        return call(GmpfCall.DELETE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }

    @Override public boolean lensApply(int id) throws RemoteException {
        lensId("lensApply", id);
        return call(GmpfCall.EXECUTE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }
}

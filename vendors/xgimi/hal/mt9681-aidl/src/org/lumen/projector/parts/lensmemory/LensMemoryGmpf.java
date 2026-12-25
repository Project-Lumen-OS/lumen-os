// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.hal.GmpfCall;
import org.lumen.projector.parts.zoom.ZoomGmpf;

/**
 * The stock lens memory, only on a gmpf hash whose firmware has the calls (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship
 * tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row shows is the menu layer's.
 */
public final class LensMemoryGmpf extends ZoomGmpf implements LensMemoryHal {
    // only on a gmpf hash whose firmware has the calls (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship
    // tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row shows is the menu layer's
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

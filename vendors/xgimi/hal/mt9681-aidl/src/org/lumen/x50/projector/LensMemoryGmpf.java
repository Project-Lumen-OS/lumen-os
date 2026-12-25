// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hal.GmpfFirmware;

/**
 * The stock lens memory, only on a gmpf hash whose firmware has the calls (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship
 * tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row shows is the menu layer's.
 */
final class LensMemoryGmpf extends ZoomGmpf implements LensMemoryHal {
    // only on a gmpf hash whose firmware has the calls (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship
    // tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row shows is the menu layer's
    private static void lensId(String what, int id) {
        if (id < LensMemoryHal.ID_MIN || id > LensMemoryHal.ID_MAX) throw new IllegalArgumentException(what + " id " + id);
    }

    private static void lensJson(String what, String json) {
        if (json == null || json.length() > LensMemoryHal.JSON_MAX) throw new IllegalArgumentException(what + " text");
    }

    @Override public String lensList() throws RemoteException {
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensList");
        return call(GmpfCall.GET_NIMBLE_OPTICAL_POS_LIST, null, Parcel::readString);
    }

    @Override public String lensStatus() throws RemoteException {
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensStatus");
        return call(GmpfCall.GET_CUR_NIMBLE_OPTICAL_STATUS, null, Parcel::readString);
    }

    @Override public boolean lensCreate(int id, String json) throws RemoteException {
        lensId("lensCreate", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensCreate");
        lensJson("lensCreate", json);
        return call(GmpfCall.CREATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensUpdate(int id, String json) throws RemoteException {
        lensId("lensUpdate", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensUpdate");
        lensJson("lensUpdate", json);
        return call(GmpfCall.UPDATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensDelete(int id) throws RemoteException {
        lensId("lensDelete", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensDelete");
        return call(GmpfCall.DELETE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }

    @Override public boolean lensApply(int id) throws RemoteException {
        lensId("lensApply", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensApply");
        return call(GmpfCall.EXECUTE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }
}

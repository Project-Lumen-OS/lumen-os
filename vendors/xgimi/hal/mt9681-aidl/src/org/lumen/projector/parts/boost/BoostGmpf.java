// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.boost;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.GmpfCall;
import org.lumen.projector.picture.PicturePageHal;

/**
 * The Boost switch and its IMAX rule, only where the stock of the model has the Boost.
 */
public final class BoostGmpf extends Gmpf implements BoostHal {
    /** The stock Boost switch (151): 1 on, 0 off, where the model's stock has the Boost (StockLight). */
    @Override public boolean lensDispModeSet(int mode) throws RemoteException {
        boostGuard("lensDispModeSet");
        if (mode != PicturePageHal.LENS_DISP_BOOST && mode != PicturePageHal.LENS_DISP_NORMAL) throw new IllegalArgumentException("lens disp " + mode);
        return call(GmpfCall.SET_LENS_DISP_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    /** The IMAX rule of the stock Boost (127), read only where the model has the Boost. */
    @Override public boolean imaxVideoPlaying() throws RemoteException {
        boostGuard("imaxVideoPlaying");
        return call(GmpfCall.IS_IMAX_VIDEO_PLAYING, null, Parcel::readBoolean);
    }
}

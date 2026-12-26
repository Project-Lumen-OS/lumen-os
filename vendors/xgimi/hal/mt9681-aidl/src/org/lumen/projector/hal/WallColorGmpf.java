// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

/** The adaptation to the colour of the wall. */
public final class WallColorGmpf extends Gmpf {
    /** DisplayManager 150 setAEOnOff(false): stock, right before startAutoColor; only false is ever sent. */
    public int autoExposureOff() throws RemoteException {
        return call(GmpfCall.SET_AE_ON_OFF, p -> p.writeBoolean(false), Parcel::readInt);
    }

    /** DisplayManager 108 startAutoColor(): the vendor measures the wall and reports through event 11001. */
    public boolean autoColorStart() throws RemoteException {
        return call(GmpfCall.START_AUTO_COLOR, null, Parcel::readBoolean);
    }

    /** DisplayManager 115 setAutoColorCalibration(): use the matched colour (not the factory calibration). */
    public boolean autoColorMatched() throws RemoteException {
        return call(GmpfCall.SET_AUTO_COLOR_CALIBRATION, null, Parcel::readBoolean);
    }

    /** DisplayManager 114 setAutoColorDefault(): use the original colour, the card's reset. */
    public boolean autoColorOriginal() throws RemoteException {
        return call(GmpfCall.SET_AUTO_COLOR_DEFAULT, null, Parcel::readBoolean);
    }
}

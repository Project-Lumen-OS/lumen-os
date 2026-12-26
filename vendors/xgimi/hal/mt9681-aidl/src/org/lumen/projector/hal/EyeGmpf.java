// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.eye.EyeHal;

/** The switch and the modes of the eye protection, sent only for the row of the user and as the stock does. */
public final class EyeGmpf extends Gmpf implements EyeHal {
    @Override public boolean eyeSwitch() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_ON_OFF, null, Parcel::readBoolean);
    }

    @Override public int eyeMode() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_MODE, null, Parcel::readInt);
    }

    @Override public boolean eyeSwitchSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_HUMAN_DETECT_ON_OFF, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean eyeModeSet(int mode) throws RemoteException {
        if (mode != EyeHal.EYE_MODE_FOLLOW && mode != EyeHal.EYE_MODE_FULL) {
            throw new IllegalArgumentException("setHumanDetectMode " + mode + " is not a stock value (0, 1)");
        }
        return call(GmpfCall.SET_HUMAN_DETECT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.display.ThreeDHal;
import org.lumen.projector.source.HdmiInfo;

/** The stock's 3D. */
public final class StereoGmpf extends Gmpf implements ThreeDHal {
    @Override public boolean enable3d(int format) throws RemoteException {
        if (format < FORMAT_OFF || format > FORMAT_FRAME_PACKING) {
            throw new IllegalArgumentException("enable3D " + format + " is not a stock format (1..4)");
        }
        return call(GmpfCall.ENABLE_3D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    @Override public boolean enable3dTo2d(int format) throws RemoteException {
        if (format != FORMAT_SBS && format != FORMAT_TB) {
            throw new IllegalArgumentException("enable3DTo2D " + format + " is not a stock format (2, 3)");
        }
        return call(GmpfCall.ENABLE_3D_TO_2D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    @Override public boolean to2d() throws RemoteException {
        return call(GmpfCall.IS_3D_TO_2D_ENABLED, null, Parcel::readBoolean);
    }

    /** 48 is3DFormatSupported((byte) 0): stock GmDisplayManager.isSupport3DIn4K on gmui API 300 and later. */
    @Override public boolean format3dSupported() throws RemoteException {
        return call(GmpfCall.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 0), Parcel::readBoolean);
    }

    /** 38 getHdmiInfo(): the stHdmiInfo return (int non-null, int size, width, height, interlace, hdmi mode, frame rate). */
    @Override public int hdmiFrameRate() throws RemoteException {
        return HdmiInfo.rate(hdmiInfo());
    }
}

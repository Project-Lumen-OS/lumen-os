// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.source.HdmiInfo;

/** The stock's 3D. */
public final class StereoGmpf extends Gmpf {
    /** DisplayManager 22 / 23 argument and 24 answer: stock tree node "other" values. */
    public static final int FORMAT_OFF = 1, FORMAT_SBS = 2, FORMAT_TB = 3, FORMAT_FRAME_PACKING = 4;
    /** getOutputTimingInfo user_timing_idx of the projector's high frame rate output (stock isHighFrameRateOn). */
    public static final int TIMING_HIGH_FPS = 4;
    /** getHdmiInfo u32FrameRate (1/100 Hz) above which stock says the HDMI signal is 120 Hz (isHDMI120Hz). */
    public static final int HDMI_120_CENTI = 9500;
    /** getHdrType of an SDR signal. */
    public static final int HDR_SDR = 0;

    /** DisplayManager 22 enable3D(format): 1 off, 2 side by side, 3 top and bottom, 4 frame packing. */
    public boolean enable3d(int format) throws RemoteException {
        if (format < FORMAT_OFF || format > FORMAT_FRAME_PACKING) {
            throw new IllegalArgumentException("enable3D " + format + " is not a stock format (1..4)");
        }
        return call(GmpfCall.ENABLE_3D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    /** DisplayManager 23 enable3DTo2D(format): 2 side by side or 3 top and bottom, one eye's picture. */
    public boolean enable3dTo2d(int format) throws RemoteException {
        if (format != FORMAT_SBS && format != FORMAT_TB) {
            throw new IllegalArgumentException("enable3DTo2D " + format + " is not a stock format (2, 3)");
        }
        return call(GmpfCall.ENABLE_3D_TO_2D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    /** DisplayManager 25 is3DTo2DEnabled. */
    public boolean to2d() throws RemoteException {
        return call(GmpfCall.IS_3D_TO_2D_ENABLED, null, Parcel::readBoolean);
    }

    /** 48 is3DFormatSupported((byte) 0): stock GmDisplayManager.isSupport3DIn4K on gmui API 300 and later. */
    public boolean format3dSupported() throws RemoteException {
        return call(GmpfCall.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 0), Parcel::readBoolean);
    }

    /** 38 getHdmiInfo(): the stHdmiInfo return (int non-null, int size, width, height, interlace, hdmi mode, frame rate). */
    public int hdmiFrameRate() throws RemoteException {
        return HdmiInfo.rate(hdmiInfo());
    }
}

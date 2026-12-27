// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.hardware.HardwareBuffer;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import org.lumen.aipq.VssWire;

/** MediaTek's frame capture, a service with a guard of its own (GmpfIface.MTK_VSS). */
public final class CaptureGmpf extends Gmpf {
    /** vssInit: VssWire.OK when the service takes a session. */
    public int vssInit() throws RemoteException {
        return call(GmpfCall.VSS_INIT, null, Parcel::readInt);
    }

    /** prepare: {vssRet, vssHandle}, null without a result. */
    public int[] vssPrepare() throws RemoteException {
        return call(GmpfCall.VSS_PREPARE, null, p -> VssWire.prepared(vssIn(p)));
    }

    /** captureOneSync of one frame into our buffer (one dma-buf descriptor of size bytes): {vssRet, width, height, format}. */
    public int[] vssCapture(int handle, int point, int width, int height, ParcelFileDescriptor buffer, int size)
            throws RemoteException {
        if (buffer == null || width <= 0 || height <= 0 || size < width * height * 4) {
            throw new IllegalArgumentException("capture " + width + "x" + height + " into " + size + " bytes");
        }
        return call(GmpfCall.VSS_CAPTURE_ONE_SYNC, p -> VssWire.capture(vssOut(p, buffer), handle, point, width, height, size),
                p -> VssWire.captured(vssIn(p)));
    }

    /** clear: the session's end. */
    public int vssClear(int handle) throws RemoteException {
        return call(GmpfCall.VSS_CLEAR, p -> p.writeInt(handle), Parcel::readInt);
    }

    /** HardwareBuffer.writeToParcel = the flattened GraphicBuffer (VssWire.graphicBuffer), then its descriptors. */
    public ParcelFileDescriptor[] dmabufs(HardwareBuffer b) {
        Parcel p = Parcel.obtain();
        try {
            b.writeToParcel(p, 0);
            p.setDataPosition(0);
            int[] gb = VssWire.graphicBuffer(vssIn(p));
            if (gb == null) return null;
            ParcelFileDescriptor[] fds = new ParcelFileDescriptor[gb[0]];
            for (int i = 0; i < fds.length; i++) fds[i] = p.readFileDescriptor();
            return fds;
        } finally {
            p.recycle();
        }
    }

    /** VssWire's request on a parcel; the one descriptor element is our buffer (writeTypedArray: 1, the descriptor). */
    private static VssWire.Out vssOut(Parcel p, ParcelFileDescriptor buffer) {
        return new VssWire.Out() {
            @Override public void i32(int v) { p.writeInt(v); }

            @Override public void i64(long v) { p.writeLong(v); }

            @Override public void fd() {
                p.writeInt(1);
                buffer.writeToParcel(p, 0);
            }

            @Override public int pos() { return p.dataPosition(); }

            @Override public void seek(int pos) { p.setDataPosition(pos); }
        };
    }

    private static VssWire.In vssIn(Parcel p) {
        return new VssWire.In() {
            @Override public int i32() { return p.readInt(); }

            @Override public int pos() { return p.dataPosition(); }

            @Override public void seek(int pos) { p.setDataPosition(pos); }
        };
    }
}

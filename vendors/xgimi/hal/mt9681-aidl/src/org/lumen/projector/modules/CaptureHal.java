// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.hardware.HardwareBuffer;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

/**
 * MediaTek's stock frame capture service (VSS V1) as the family's one HAL client sends it ({@code Gmpf}, interface
 * GmpfIface.MTK_VSS on its own guard), for the frame source of Full frame to black (beta) ({@link VssFrames}). The wire
 * of each call is org.lumen.aipq.VssWire. Off the main thread only, as every call of the transport.
 */
public interface CaptureHal {
    /** vssInit: VssWire.OK when the service takes a session. */
    int vssInit() throws RemoteException;

    /** prepare: {vssRet, vssHandle}, null without a result. */
    int[] vssPrepare() throws RemoteException;

    /** captureOneSync of one frame into our buffer (one dma-buf descriptor of size bytes): {vssRet, width, height, format}. */
    int[] vssCapture(int handle, int point, int width, int height, ParcelFileDescriptor buffer, int size) throws RemoteException;

    /** clear: the session's end. */
    int vssClear(int handle) throws RemoteException;

    /** The dma-buf descriptors of our capture buffer (its parcel form), null when it is no GraphicBuffer; ours to close. */
    ParcelFileDescriptor[] dmabufs(HardwareBuffer b);
}

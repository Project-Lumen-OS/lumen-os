// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

/**
 * The one transact path from Lumen to JMGO's vendor HAL vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default
 * (HIDL over hwbinder, the service stock's hippo reaches through libjmgohw_service_client). Two-way calls only, on a
 * worker thread (the main thread is refused), codes from {@link SharkWire}, calls from {@link SharkCall}, module 0
 * and an empty key as stock. Every call gets one INFO line under {@link #TAG}.
 */
public final class SharkHidl implements Shark {
    public static final String TAG = "LumenJmgoShark";
    static final String DESCRIPTOR = "vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager";
    static final String INSTANCE = "default";
    private static final int TWO_WAY = 0;

    private IHwBinder binder;

    @Override
    public int put(SharkCall call, int value) throws SharkException {
        Shark.require(call, SharkWire.PUT_INT);
        HwParcel q = request(call);
        q.writeInt32(value);
        int ret = send(SharkWire.PUT_INT, q);
        Log.i(TAG, call.client + "." + call.method + "(" + value + ") id " + call.id + " -> " + ret);
        return ret;
    }

    @Override
    public int get(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_INT);
        int ret = send(SharkWire.GET_INT, request(call));
        Log.i(TAG, call.client + "." + call.method + " id " + call.id + " -> " + ret);
        return ret;
    }

    private static HwParcel request(SharkCall call) {
        HwParcel q = new HwParcel();
        q.writeInterfaceToken(DESCRIPTOR);
        q.writeInt32(SharkCall.MODULE);
        q.writeInt32(call.id);
        q.writeString("");
        return q;
    }

    private int send(SharkWire wire, HwParcel q) throws SharkException {
        if (Looper.getMainLooper().isCurrentThread()) {
            throw new SharkException(wire.method + " refused: called on the main thread");
        }
        IHwBinder b = connect();
        HwParcel r = new HwParcel();
        try {
            b.transact(wire.code, q, r, TWO_WAY);
            r.verifySuccess();
            q.releaseTemporaryStorage();
            return r.readInt32();
        } catch (RemoteException | RuntimeException e) {
            drop();
            throw new SharkException(wire.method + " failed: " + e, e);
        } finally {
            r.release();
        }
    }

    private synchronized IHwBinder connect() throws SharkException {
        if (binder != null) return binder;
        try {
            IHwBinder b = HwBinder.getService(DESCRIPTOR, INSTANCE, false);
            if (b == null) throw new SharkException(DESCRIPTOR + "/" + INSTANCE + " not running");
            binder = b;
            return b;
        } catch (RemoteException | RuntimeException e) {
            throw new SharkException(DESCRIPTOR + "/" + INSTANCE + " not available: " + e, e);
        }
    }

    private synchronized void drop() {
        binder = null;
    }
}

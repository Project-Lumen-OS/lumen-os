// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The one transact path from Lumen to JMGO's vendor HAL vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default
 * (HIDL over hwbinder, the service stock's hippo reaches through libjmgohw_service_client). Two-way calls only, on a
 * worker thread (the main thread is refused), codes from {@link SharkWire}, calls from {@link SharkCall}, module 0
 * and the key of the stock, which is empty for most. Every call gets one INFO line under {@link #TAG}.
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
        return wrote(call, String.valueOf(value), send(SharkWire.PUT_INT, q, HwParcel::readInt32));
    }

    @Override
    public int putText(SharkCall call, String value) throws SharkException {
        Shark.require(call, SharkWire.PUT_STRING);
        HwParcel q = request(call);
        q.writeString(value);
        return wrote(call, value, send(SharkWire.PUT_STRING, q, HwParcel::readInt32));
    }

    private static int wrote(SharkCall call, String value, int ret) {
        Log.i(TAG, call.client + "." + call.method + "(" + value + ") id " + call.id + " -> " + ret);
        return ret;
    }

    @Override
    public int get(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_INT);
        return read(call, send(SharkWire.GET_INT, request(call), HwParcel::readInt32));
    }

    @Override
    public String getText(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_STRING);
        return read(call, send(SharkWire.GET_STRING, request(call), HwParcel::readString));
    }

    @Override
    public int[] getArray(SharkCall call, String key, int what) throws SharkException {
        Shark.require(call, SharkWire.GET_INT_ARRAY);
        HwParcel q = request(call, key);
        q.writeInt32Vector(new ArrayList<>(List.of(what)));
        ArrayList<Integer> got = send(SharkWire.GET_INT_ARRAY, q, HwParcel::readInt32Vector);
        Log.i(TAG, call.client + "." + call.method + "(" + key + " " + what + ") id " + call.id + " -> " + got);
        return got.stream().mapToInt(Integer::intValue).toArray();
    }

    private static <T> T read(SharkCall call, T value) {
        Log.i(TAG, call.client + "." + call.method + " id " + call.id + " -> " + value);
        return value;
    }

    private static HwParcel request(SharkCall call) { return request(call, ""); }

    private static HwParcel request(SharkCall call, String key) {
        HwParcel q = new HwParcel();
        q.writeInterfaceToken(DESCRIPTOR);
        q.writeInt32(SharkCall.MODULE);
        q.writeInt32(call.id);
        q.writeString(key);
        return q;
    }

    private <T> T send(SharkWire wire, HwParcel q, Function<HwParcel, T> answer) throws SharkException {
        if (Looper.getMainLooper().isCurrentThread()) {
            throw new SharkException(wire.method + " refused: called on the main thread");
        }
        IHwBinder b = connect();
        HwParcel r = new HwParcel();
        try {
            b.transact(wire.code, q, r, TWO_WAY);
            r.verifySuccess();
            q.releaseTemporaryStorage();
            return answer.apply(r);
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

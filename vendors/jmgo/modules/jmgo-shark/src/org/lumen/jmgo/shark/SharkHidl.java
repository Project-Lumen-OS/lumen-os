// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

import android.os.DeadObjectException;
import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The one transact path from Lumen to JMGO's vendor HAL vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager/default
 * (HIDL over hwbinder, the service stock's hippo reaches through libjmgohw_service_client). Two-way calls only, on a
 * worker thread (the main thread is refused), codes from {@link SharkWire}, calls from {@link SharkCall}, module 0
 * and the key of the stock, which is empty for most. Every write gets one INFO line under {@link #TAG}, a read one when it says something else than
 * before. A service that has started again gets the call that its dead binder refused: without that the light of a wake, or a press, was lost until
 * the next one.
 */
public final class SharkHidl implements Shark {
    public static final String TAG = "LumenJmgoShark";
    static final String DESCRIPTOR = "vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager";
    static final String INSTANCE = "default";
    private static final int TWO_WAY = 0;

    /** What a call says after its head. */
    private interface Words { void write(HwParcel q); }

    private IHwBinder binder;
    /** What each read said last. One that is repeated every second for hours would push everything else out of the log. */
    private final Map<SharkCall, String> said = new ConcurrentHashMap<>();

    @Override
    public int put(SharkCall call, int value) throws SharkException {
        Shark.require(call, SharkWire.PUT_INT);
        return wrote(call, String.valueOf(value), send(call, "", q -> q.writeInt32(value), HwParcel::readInt32));
    }

    @Override
    public int putText(SharkCall call, String value) throws SharkException {
        Shark.require(call, SharkWire.PUT_STRING);
        return wrote(call, value, send(call, "", q -> q.writeString(value), HwParcel::readInt32));
    }

    private static int wrote(SharkCall call, String value, int ret) {
        Log.i(TAG, call.client + "." + call.method + "(" + value + ") id " + call.id + " -> " + ret);
        return ret;
    }

    @Override
    public int get(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_INT);
        return read(call, send(call, "", q -> { }, HwParcel::readInt32));
    }

    @Override
    public String getText(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_STRING);
        return read(call, send(call, "", q -> { }, HwParcel::readString));
    }

    @Override
    public int[] getArray(SharkCall call, String key, int what) throws SharkException {
        Shark.require(call, SharkWire.GET_INT_ARRAY);
        ArrayList<Integer> got = send(call, key, q -> q.writeInt32Vector(new ArrayList<>(List.of(what))), HwParcel::readInt32Vector);
        Log.i(TAG, call.client + "." + call.method + "(" + key + " " + what + ") id " + call.id + " -> " + got);
        return got.stream().mapToInt(Integer::intValue).toArray();
    }

    private <T> T read(SharkCall call, T value) {
        String now = String.valueOf(value);
        if (!now.equals(said.put(call, now))) Log.i(TAG, call.client + "." + call.method + " id " + call.id + " -> " + now);
        return value;
    }

    /** On the row's own wire, which {@link Shark#require} has asked before. */
    private <T> T send(SharkCall call, String key, Words words, Function<HwParcel, T> answer) throws SharkException {
        if (Looper.getMainLooper().isCurrentThread()) throw new SharkException(call.wire.method + " refused: called on the main thread");
        IHwBinder kept = kept();
        if (kept != null) {
            try {
                return send(kept, call, key, words, answer);
            } catch (SharkException e) {                                 // of a service that has started again since the last call: the new one gets it
                if (!(e.getCause() instanceof DeadObjectException)) throw e;
            }
        }
        return send(connect(), call, key, words, answer);
    }

    private <T> T send(IHwBinder to, SharkCall call, String key, Words words, Function<HwParcel, T> answer) throws SharkException {
        HwParcel q = new HwParcel(), r = new HwParcel();
        try {
            q.writeInterfaceToken(DESCRIPTOR);
            q.writeInt32(SharkCall.MODULE);
            q.writeInt32(call.id);
            q.writeString(key);
            words.write(q);
            to.transact(call.wire.code, q, r, TWO_WAY);
            r.verifySuccess();
            q.releaseTemporaryStorage();
            return answer.apply(r);
        } catch (RemoteException | RuntimeException e) {
            drop();
            throw new SharkException(call.wire.method + " failed: " + e, e);
        } finally {
            r.release();
        }
    }

    private synchronized IHwBinder kept() { return binder; }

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

    /** The next call looks for the service again. */
    private synchronized void drop() { binder = null; }
}

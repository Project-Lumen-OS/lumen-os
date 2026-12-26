// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

/**
 * The one path from Lumen to the TV service of the chip, vendor.mediatek.api.mtktvapi IMtkTvApi/default (stable AIDL), and there to its part
 * IMtkTvApiConfig. Every call as the stock's own client library sends it: the settings of the input on screen ({@link #ON_SCREEN}), a write that is
 * applied and stored ({@link #STORE}). Never on the main thread. Another version of the interface than the one that was read gets no call but the
 * question for it. Every write has one line under {@link #TAG}, and a read only when it failed.
 */
public final class TvBinder implements TvConfig {
    public static final String TAG = "LumenJmgoTv";
    static final String INSTANCE = "/default";
    static final int VERSION = 1, ON_SCREEN = -1, STORE = 3;
    /** What the vendor answers to a call that it took. */
    private static final int TAKEN = 0;
    /** The head of a stable parcelable and its one number. */
    private static final int WHOLE_VALUE = 8;

    private interface Words { void write(Parcel p); }

    private interface Answer<T> { T read(Parcel p); }

    private IBinder config;

    @Override public int get(TvKey key) throws TvException {
        Integer value = call(TvWire.GET, p -> name(p, key), r -> {
            if (r.readInt() != TAKEN || r.readInt() == 0 || r.readInt() < WHOLE_VALUE) return null;
            return r.readInt();
        });
        if (value == null) throw new TvException(key + ": the service has no value");
        return value;
    }

    @Override public void set(TvKey key, int value) throws TvException {
        TvConfig.require(key, value);
        int said = call(TvWire.SET, p -> {
            name(p, key);
            p.writeInt(value);
            p.writeInt(STORE);
        }, Parcel::readInt);
        Log.i(TAG, key + " = " + value + " -> " + said);
        if (said != TAKEN) throw new TvException(key + " " + value + " refused: " + said);
    }

    private static void name(Parcel p, TvKey key) {
        p.writeInt(ON_SCREEN);
        p.writeString(key.key);
    }

    private <T> T call(TvWire wire, Words words, Answer<T> answer) throws TvException {
        if (Looper.getMainLooper().isCurrentThread()) throw new TvException(wire + " refused: called on the main thread");
        IBinder kept = kept();
        if (kept != null) {
            try {
                return send(kept, wire, words, answer);
            } catch (TvException e) {                                   // of a service that has started again since the last call: the new one gets it
                if (!(e.getCause() instanceof DeadObjectException)) throw e;
            }
        }
        return send(config(), wire, words, answer);
    }

    private synchronized IBinder kept() { return config; }

    private synchronized IBinder config() throws TvException {
        if (config != null) return config;
        String root = TvWire.PART.descriptor() + INSTANCE;
        IBinder service = ServiceManager.checkService(root);
        if (service == null) throw new TvException(root + " is not running");
        IBinder part = send(service, TvWire.PART, p -> p.writeString(TvWire.GET.descriptor() + INSTANCE), Parcel::readStrongBinder);
        if (part == null) throw new TvException(TvWire.GET.descriptor() + " is not there");
        int version = send(part, TvWire.VERSION, p -> { }, Parcel::readInt);
        if (version != VERSION) throw new TvException(TvWire.GET.descriptor() + " is version " + version);
        config = part;
        return part;
    }

    private <T> T send(IBinder to, TvWire wire, Words words, Answer<T> answer) throws TvException {
        Parcel q = Parcel.obtain(), r = Parcel.obtain();
        try {
            q.writeInterfaceToken(wire.descriptor());
            words.write(q);
            if (!to.transact(wire.code, q, r, 0)) throw new RemoteException("unknown transaction");
            r.readException();
            return answer.read(r);
        } catch (RemoteException | RuntimeException e) {
            forget();
            throw new TvException(wire + " failed: " + e, e);
        } finally {
            r.recycle();
            q.recycle();
        }
    }

    /** The next call looks for the service again: it may have been started anew. */
    private synchronized void forget() { config = null; }
}

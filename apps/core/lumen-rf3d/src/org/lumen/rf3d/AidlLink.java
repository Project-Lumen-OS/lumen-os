// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** {@link Link} for android.hardware.bluetooth.IBluetoothHci, version 1 (AIDL). */
final class AidlLink extends Link {
    private static final String NAME = "android.hardware.bluetooth.IBluetoothHci/default", CHIP = "android.hardware.bluetooth.IBluetoothHci",
            ANDROID = "android.hardware.bluetooth.IBluetoothHciCallbacks";
    // the order of the methods in the frozen interface
    private static final int CLOSE = 1, INITIALIZE = 2, COMMAND = 4, SCO = 6;
    private static final int GOT_ACL = 1, GOT_EVENT = 2, READY = 3, GOT_SCO = 5;
    private static final int VERSION = 0x00ffffff, HASH = 0x00fffffe;
    private static final String FROZEN = "f0eb2eb6d3b970cef8fb1b6e22c4ec39a4da5119";

    /** The commands of Android go this way too, so it must not wait behind anything else. */
    private static final class Out implements Pipe.Out {
        private final ScheduledThreadPoolExecutor thread = new ScheduledThreadPoolExecutor(1, job -> new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            job.run();
        }, "rf3d-out"), new ThreadPoolExecutor.DiscardPolicy());

        Out() { thread.setExecuteExistingDelayedTasksAfterShutdownPolicy(false); }

        @Override public long now() { return System.nanoTime(); }

        @Override public void run(Runnable job) { thread.execute(job); }

        @Override public void later(long ms, Runnable job) { thread.schedule(job, ms, TimeUnit.MILLISECONDS); }
    }

    private final Out out;
    private final IBinder vendor;
    private final IBinder.DeathRecipient gone = this::died;
    private volatile boolean dead;
    private volatile int caller;
    /** Android's Bluetooth, while it is with us. */
    private volatile Visitor android;

    private AidlLink(Out out, IBinder vendor) {
        super(out);
        this.out = out;
        this.vendor = vendor;
    }

    static Link find() throws RemoteException {
        IBinder v = ServiceManager.checkService(NAME);
        // a service of our own process comes as itself and not as the far end of one
        return v == null || v instanceof Binder || !v.isBinderAlive() || !CHIP.equals(v.getInterfaceDescriptor()) || version(v) != 1 ? null : new AidlLink(new Out(), v);
    }

    private static int version(IBinder v) throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(CHIP);
            if (!v.transact(VERSION, d, r, 0)) return 0;
            r.readException();
            return r.readInt();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    // ------------------------------------------------------------------ the place

    @Override void stand() throws RemoteException {
        vendor.linkToDeath(gone, 0);
        service.attachInterface(null, CHIP);
        service.markVintfStability();
        back.attachInterface(null, ANDROID);
        back.markVintfStability();
        ServiceManager.addService(NAME, service);
    }

    @Override boolean holds() { return ServiceManager.checkService(NAME) == service; }

    @Override boolean give() {
        if (!alive()) return false;
        ServiceManager.addService(NAME, vendor);
        return true;
    }

    @Override boolean alive() { return !dead && vendor.isBinderAlive(); }

    private void died() {
        dead = true;
        changed();
    }

    @Override boolean open() { return android != null; }

    @Override int caller() { return caller; }

    @Override void end() {
        try {
            vendor.unlinkToDeath(gone, 0);
        } catch (RuntimeException never) {
            // it was not linked yet
        }
        out.thread.shutdown();
    }

    // ------------------------------------------------------------------ what goes through

    @Override void toChip(byte[] c) { if (android != null) bytes(vendor, CHIP, COMMAND, c); }

    @Override void toAndroid(byte[] e) { toAndroid(GOT_EVENT, e); }

    private void toAndroid(int code, byte[] b) {
        Visitor a = android;
        if (a != null) bytes(a.callback, ANDROID, code, b);
    }

    private static void bytes(IBinder to, String token, int code, byte[] b) { tell(to, token, code, d -> d.writeByteArray(b)); }

    private interface Words { void into(Parcel d); }

    private static void tell(IBinder to, String token, int code, Words words) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(token);
            words.into(d);
            to.transact(code, d, r, 0);
            r.readException();
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, token + " " + code + ": " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** One life of Android's Bluetooth. */
    private final class Visitor implements IBinder.DeathRecipient {
        final IBinder callback;

        Visitor(IBinder callback) { this.callback = callback; }

        @Override public void binderDied() { close(this); }
    }

    private void close(Visitor who) {
        synchronized (this) {
            if (who == null || android != who) return;
            android = null;
        }
        try {
            who.callback.unlinkToDeath(who, 0);
        } catch (RuntimeException already) {
            // that is why we are here
        }
        pipe.clear();
        tell(vendor, CHIP, CLOSE, d -> {});
        changed();
    }

    private void initialize(IBinder callback) throws RemoteException {
        close(android);                                          // one that has died, and we have not heard it yet
        Visitor v = new Visitor(callback);
        callback.linkToDeath(v, 0);
        android = v;
        tell(vendor, CHIP, INITIALIZE, d -> d.writeStrongBinder(back));
        changed();
    }

    /** What Android's Bluetooth sees. */
    private final Binder service = new Binder() {
        @Override protected boolean onTransact(int code, Parcel d, Parcel r, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) { r.writeString(CHIP); return true; }
            if (told(code, r)) return true;
            if (code < CLOSE || code > SCO) return super.onTransact(code, d, r, flags);
            d.enforceInterface(CHIP);
            if (Binder.getCallingUid() != Process.BLUETOOTH_UID) throw new SecurityException("only for Android's Bluetooth");
            switch (code) {
                case CLOSE -> close(android);
                case INITIALIZE -> initialize(d.readStrongBinder());
                case COMMAND -> pipe.fromAndroid(d.createByteArray());
                default -> bytes(vendor, CHIP, code, d.createByteArray());
            }
            r.writeNoException();
            return true;
        }
    };

    /** What the vendor's service sees. */
    private final Binder back = new Binder() {
        @Override protected boolean onTransact(int code, Parcel d, Parcel r, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) { r.writeString(ANDROID); return true; }
            if (told(code, r)) return true;
            if (code < GOT_ACL || code > GOT_SCO) return super.onTransact(code, d, r, flags);
            d.enforceInterface(ANDROID);
            if (caller == 0) caller = Binder.getCallingPid();
            switch (code) {
                case GOT_EVENT -> pipe.fromChip(d.createByteArray());
                case READY -> ready(d.readInt());
                default -> toAndroid(code, d.createByteArray());
            }
            r.writeNoException();
            return true;
        }
    };

    private void ready(int status) {
        Visitor a = android;
        if (a != null) tell(a.callback, ANDROID, READY, d -> d.writeInt(status));
    }

    private static boolean told(int code, Parcel r) {
        if (code != VERSION && code != HASH) return false;
        r.writeNoException();
        if (code == VERSION) r.writeInt(1);
        else r.writeString(FROZEN);
        return true;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

/** {@link Link} for android.hardware.bluetooth.IBluetoothHci, version 1 (AIDL). */
final class AidlLink extends Link {
    private static final String NAME = "android.hardware.bluetooth.IBluetoothHci/default", CHIP = "android.hardware.bluetooth.IBluetoothHci",
            ANDROID = "android.hardware.bluetooth.IBluetoothHciCallbacks";
    // the order of the methods in the frozen interface
    private static final int CLOSE = 1, INITIALIZE = 2, ACL = 3, COMMAND = 4, ISO = 5, SCO = 6;
    private static final int GOT_ACL = 1, GOT_EVENT = 2, READY = 3, GOT_ISO = 4, GOT_SCO = 5;
    private static final int VERSION = 0x00ffffff, HASH = 0x00fffffe;
    private static final String FROZEN = "f0eb2eb6d3b970cef8fb1b6e22c4ec39a4da5119";

    private final IBinder vendor;
    private volatile IBinder android;

    private AidlLink(IBinder vendor) { this.vendor = vendor; }

    static Link find() throws RemoteException {
        IBinder v = ServiceManager.checkService(NAME);
        return v == null || !CHIP.equals(v.getInterfaceDescriptor()) ? null : new AidlLink(v);
    }

    @Override void stand() {
        service.attachInterface(null, CHIP);
        service.markVintfStability();
        back.attachInterface(null, ANDROID);
        back.markVintfStability();
        ServiceManager.addService(NAME, service);
    }

    @Override void give() { ServiceManager.addService(NAME, vendor); }

    @Override boolean open() { return android != null; }

    @Override void toChip(byte[] c) { bytes(vendor, CHIP, COMMAND, c); }

    @Override void toAndroid(byte[] e) { bytes(android, ANDROID, GOT_EVENT, e); }

    private static void bytes(IBinder to, String token, int code, byte[] b) {
        if (to == null) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(token);
            d.writeByteArray(b);
            to.transact(code, d, r, 0);
            r.readException();
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, token + " " + code + ": " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private void close() {
        android = null;
        pipe.clear();
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(CHIP);
            vendor.transact(CLOSE, d, r, 0);
            r.readException();
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "close: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private void initialize(IBinder callback) throws RemoteException {
        android = callback;
        callback.linkToDeath(this::close, 0);
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(CHIP);
            d.writeStrongBinder(back);
            vendor.transact(INITIALIZE, d, r, 0);
            r.readException();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** What Android's Bluetooth sees. */
    private final Binder service = new Binder() {
        @Override protected boolean onTransact(int code, Parcel d, Parcel r, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) { r.writeString(CHIP); return true; }
            if (told(code, r)) return true;
            if (code < CLOSE || code > SCO) return super.onTransact(code, d, r, flags);
            d.enforceInterface(CHIP);
            switch (code) {
                case CLOSE -> close();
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
            if (code == GOT_EVENT) pipe.fromChip(d.createByteArray());
            else if (code == READY) ready(d.readInt());
            else bytes(android, ANDROID, code, d.createByteArray());
            r.writeNoException();
            return true;
        }
    };

    private void ready(int status) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(ANDROID);
            d.writeInt(status);
            IBinder a = android;
            if (a != null) a.transact(READY, d, r, 0);
            r.readException();
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "ready: " + e);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static boolean told(int code, Parcel r) {
        if (code != VERSION && code != HASH) return false;
        r.writeNoException();
        if (code == VERSION) r.writeInt(1);
        else r.writeString(FROZEN);
        return true;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.Process;
import android.os.RemoteException;

import org.lumen.hal.gmpf.GmpfWire;
import org.lumen.hal.gmpf.AudioEventSink;
import org.lumen.hal.gmpf.SystemEventSink;
import org.lumen.hal.gmpf.TvEventSink;

/**
 * The gmpf transport of the Z9X: one HIDL interface (IGmpf or IGmpf2) over HidlCaller, keyed by its HalCodes. Each
 * typed call lays its arguments out as the vendor proxy does (u8 / i8 / bool one byte, a struct one buffer of its
 * size) and turns a bad reply into ReplyException. lazy: connect on first use and drop the binder after a failed
 * transaction (IGmpf2, no death recipient).
 */
final class HidlWire extends HidlCaller implements GmpfWire<HidlCode> {
    private static final int I32 = 4, I16 = 2;
    private static final int MOTION_SIZE = 14, MOTION_AXES = 6, MOTION_TYPE_AT = 12;

    private final String descriptor;
    private final String shortName;
    private final boolean lazy;
    private final StockLibrary library;

    /** For a vendor that is asked in another way which table it has, as that of the Play 6. */
    HidlWire(String descriptor, boolean lazy) { this(descriptor, lazy, null); }

    /** {@code library}: what the numbers of the app are from. */
    HidlWire(String descriptor, boolean lazy, StockLibrary library) {
        super(descriptor);
        this.library = library;
        this.descriptor = descriptor;
        this.shortName = descriptor.substring(descriptor.indexOf("::") + 2);
        this.lazy = lazy;
    }

    boolean connect(IHwBinder.DeathRecipient death, long cookie) { return connectInternal(death, cookie); }

    @Override boolean onTransactFailed() { return lazy; }

    @Override boolean refused() { return library != null && library.found() == StockLibrary.Found.OTHER; }

    @Override public int code(HidlCode k) { return k.code; }

    @Override public String name(HidlCode k) { return shortName + " " + k.code; }

    @Override public void ready() throws RemoteException {
        if (lazy && !ensureConnected()) throw new RemoteException(descriptor + " not available");
    }

    @Override public boolean connected() { return isConnected(); }

    @Override public void drop() { dropConnection(); }

    /** The one transaction path of this transport: HidlCaller.call, with its bad reply as our ReplyException. */
    <T> T send(HidlCode code, HidlRequest q, Ret<T> ret) throws RemoteException {
        try {
            return call(code, q, ret);
        } catch (HidlCaller.ReplyException e) {
            throw new org.lumen.projector.hal.ReplyException(e.getMessage());
        }
    }

    @Override public void u8(HidlCode k, int v) throws RemoteException { send(k, request().i8(v), RET_VOID); }
    @Override public boolean u8RetBool(HidlCode k, int v) throws RemoteException { return send(k, request().i8(v), RET_BOOL); }
    @Override public void i32(HidlCode k, int v) throws RemoteException { send(k, request().i32(v), RET_VOID); }
    @Override public boolean i32RetBool(HidlCode k, int v) throws RemoteException { return send(k, request().i32(v), RET_BOOL); }
    @Override public int i32RetI32(HidlCode k, int v) throws RemoteException { return send(k, request().i32(v), RET_I32); }
    @Override public byte i32RetI8(HidlCode k, int v) throws RemoteException { return send(k, request().i32(v), RET_I8); }
    @Override public void i32I32(HidlCode k, int a, int b) throws RemoteException {
        send(k, request().i32(a).i32(b), RET_VOID);
    }
    @Override public boolean i32I32RetBool(HidlCode k, int a, int b) throws RemoteException {
        return send(k, request().i32(a).i32(b), RET_BOOL);
    }
    @Override public int i32I32RetI32(HidlCode k, int a, int b) throws RemoteException {
        return send(k, request().i32(a).i32(b), RET_I32);
    }
    @Override public boolean i32BoolRetBool(HidlCode k, int a, boolean b) throws RemoteException {
        return send(k, request().i32(a).bool(b), RET_BOOL);
    }
    @Override public int i32BoolRetI32(HidlCode k, int a, boolean b) throws RemoteException {
        return send(k, request().i32(a).bool(b), RET_I32);
    }
    @Override public boolean i32F32RetBool(HidlCode k, int a, float b) throws RemoteException {
        return send(k, request().i32(a).f32(b), RET_BOOL);
    }
    @Override public boolean i32x3RetBool(HidlCode k, int a, int b, int c) throws RemoteException {
        return send(k, request().i32(a).i32(b).i32(c), RET_BOOL);
    }
    @Override public int i32x4RetI32(HidlCode k, int a, int b, int c, int d) throws RemoteException {
        return send(k, request().i32(a).i32(b).i32(c).i32(d), RET_I32);
    }
    @Override public void bool(HidlCode k, boolean v) throws RemoteException { send(k, request().bool(v), RET_VOID); }
    @Override public boolean boolRetBool(HidlCode k, boolean v) throws RemoteException { return send(k, request().bool(v), RET_BOOL); }
    @Override public int boolRetI32(HidlCode k, boolean v) throws RemoteException { return send(k, request().bool(v), RET_I32); }
    @Override public boolean boolI32RetBool(HidlCode k, boolean a, int b) throws RemoteException {
        return send(k, request().bool(a).i32(b), RET_BOOL);
    }
    @Override public int boolI32I32RetI32(HidlCode k, boolean a, int b, int c) throws RemoteException {
        return send(k, request().bool(a).i32(b).i32(c), RET_I32);
    }
    @Override public boolean retBool(HidlCode k) throws RemoteException { return send(k, request(), RET_BOOL); }
    @Override public int retI32(HidlCode k) throws RemoteException { return send(k, request(), RET_I32); }
    @Override public int retU8(HidlCode k) throws RemoteException { return send(k, request(), RET_U8); }
    @Override public byte retI8(HidlCode k) throws RemoteException { return send(k, request(), RET_I8); }

    @Override public byte strI32I32RetI8(HidlCode k, String s, int a, int b) throws RemoteException {
        return send(k, request().str(s).i32(a).i32(b), RET_I8);
    }

    @Override public boolean strI32RetBool(HidlCode k, String s, int a) throws RemoteException { return send(k, request().str(s).i32(a), RET_BOOL); }

    @Override public boolean i32StrRetBool(HidlCode k, int a, String s) throws RemoteException { return send(k, request().i32(a).str(s), RET_BOOL); }

    @Override public byte strRetI8(HidlCode k, String s) throws RemoteException {
        return send(k, request().str(s), RET_I8);
    }

    /** hidl_string argument (the proxy's writeBuffer of the string), int reply: IGmpf2 279 getExtDecInfo. */
    @Override public int strRetI32(HidlCode k, String s) throws RemoteException {
        return send(k, request().str(s), RET_I32);
    }

    /** no argument, hidl_string reply (the proxy's callback string): IGmpf2 getLightUsageInfo. */
    @Override public String retString(HidlCode k) throws RemoteException { return send(k, request(), HwParcel::readString); }

    /** hidl_string argument, bool reply: IGmpf2 setCustomized3DLut. */
    @Override public boolean strRetBool(HidlCode k, String s) throws RemoteException { return send(k, request().str(s), RET_BOOL); }

    /** The pair of the T10 alone: IGmpf2 getVibrantHDRXCoeff and setVibrantHDRXCoeff. */
    @Override public double retF64(HidlCode k) throws RemoteException { return send(k, request(), HwParcel::readDouble); }
    @Override public boolean f64RetBool(HidlCode k, double v) throws RemoteException { return send(k, request().f64(v), RET_BOOL); }

    /** u8 argument, float reply: IGmpf 439 getTemperatureFromSensor (W=writeUint8 R=readFloat). */
    @Override public float u8RetF32(HidlCode k, int v) throws RemoteException {
        return send(k, request().i8(v), HwParcel::readFloat);
    }

    /** connectProjectorFocusManager / setProjectorFocusListener(pid, callback): never a null callback. */
    @Override public void focusCallback(HidlCode k) throws RemoteException {
        IHwBinder cb = HidlFocusCallback.get();
        if (cb == null) throw new RemoteException("callback must be non-null");
        send(k, request().i32(Process.myPid()).binder(cb), RET_VOID);
    }

    /** IGmpf setGmTvListener(getpid(), cb), as libgmpftvmanager_hidl GmTvManagerWrapper::HIDLconnect. */
    @Override public void tvCallback(HidlCode k, TvEventSink sink) throws RemoteException {
        HidlTvCallback.attach(sink);
        send(k, request().i32(Process.myPid()).binder(HidlTvCallback.get()), RET_VOID);
    }

    /** IGmpf setAudioListener(getpid(), cb): the stock GmAudioManager listener registration of the HIDL line. */
    @Override public void audioCallback(HidlCode k, AudioEventSink sink) throws RemoteException {
        HidlAudioCallback.attach(sink);
        send(k, request().i32(Process.myPid()).binder(HidlAudioCallback.get()), RET_VOID);
    }

    /** IGmpf setSystemListener(id, cb) of the T10: the vendor keeps one listener for each id. */
    @Override public void systemCallback(HidlCode k, SystemEventSink sink) throws RemoteException {
        HidlSystemCallback.attach(sink);
        send(k, request().i32(Process.myPid()).binder(HidlSystemCallback.get()), RET_VOID);
    }

    @Override public int[] i32Struct(HidlCode k, int n) throws RemoteException {
        return send(k, request(), r -> {
            int ret = r.readInt32();
            HwBlob b = r.readBuffer((long) n * I32);
            int[] o = new int[n + 1];
            o[0] = ret;
            for (int i = 0; i < n; i++) o[i + 1] = b.getInt32((long) i * I32);
            return o;
        });
    }

    @Override public int[] boolStruct(HidlCode k, int n) throws RemoteException {
        return send(k, request(), r -> ints(k, r, n, null));
    }

    @Override public float[] boolFloats(HidlCode k, int n, Check<float[]> check) throws RemoteException {
        return send(k, request(), r -> {
            ok(k, r);
            HwBlob b = r.readBuffer((long) n * I32);
            float[] v = new float[n];
            for (int i = 0; i < n; i++) v[i] = b.getFloat((long) i * I32);
            check.check(v);
            return v;
        });
    }

    @Override public int[] i32BoolStruct(HidlCode k, int a, int n, Check<int[]> check) throws RemoteException {
        return send(k, request().i32(a), r -> ints(k, r, n, check));
    }

    @Override public int[] i32I32BoolBytes(HidlCode k, int a, int b, int n, Check<int[]> check) throws RemoteException {
        return send(k, request().i32(a).i32(b), r -> {
            ok(k, r);
            HwBlob blob = r.readBuffer(n);
            int[] v = new int[n];
            for (int i = 0; i < n; i++) v[i] = blob.getInt8(i);
            check.check(v);
            return v;
        });
    }

    @Override public boolean i32I32BytesRetBool(HidlCode k, int a, int b, byte[] v) throws RemoteException {
        HwBlob blob = new HwBlob(v.length);
        for (int i = 0; i < v.length; i++) blob.putInt8(i, v[i]);
        return send(k, request().i32(a).i32(b).buffer(blob), RET_BOOL);
    }

    @Override public boolean i32StructRetBool(HidlCode k, int a, int[] fields) throws RemoteException {
        return send(k, request().i32(a).buffer(struct(fields)), RET_BOOL);
    }

    @Override public int structRetI32(HidlCode k, int[] fields) throws RemoteException { return send(k, request().buffer(struct(fields)), RET_I32); }

    private static HwBlob struct(int[] fields) {
        HwBlob blob = new HwBlob(fields.length * I32);
        for (int i = 0; i < fields.length; i++) blob.putInt32((long) i * I32, fields[i]);
        return blob;
    }

    /** MsensorDataStruct, 14 bytes: int16 acc x, y, z and gyro x, y, z, u8 type, 1 pad. */
    @Override public int[] motion(HidlCode k) throws RemoteException {
        return send(k, request(), r -> {
            HwBlob b = r.readBuffer(MOTION_SIZE);
            int[] o = new int[MOTION_AXES + 1];
            for (int i = 0; i < MOTION_AXES; i++) o[i] = b.getInt16((long) i * I16);
            o[MOTION_AXES] = b.getInt8(MOTION_TYPE_AT) & 0xff;
            return o;
        });
    }

    /** A false boolean return fails the reply. */
    private static void ok(HidlCode code, HwParcel r) {
        if (!r.readBool()) throw new IllegalStateException(code.code + " returned false");
    }

    private static int[] ints(HidlCode code, HwParcel r, int n, Check<int[]> check) {
        ok(code, r);
        HwBlob b = r.readBuffer((long) n * I32);
        int[] v = new int[n];
        for (int i = 0; i < n; i++) v[i] = b.getInt32((long) i * I32);
        if (check != null) check.check(v);
        return v;
    }
}

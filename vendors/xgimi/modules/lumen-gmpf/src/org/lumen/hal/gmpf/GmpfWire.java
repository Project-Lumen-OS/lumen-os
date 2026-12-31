// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

import android.os.RemoteException;

/**
 * The transport of one projector's vendor HAL: typed calls keyed by that HAL's transaction key (K: a HIDL code, an
 * AIDL Call). Each method is one two-way transaction with exactly these argument and reply types, laid out as the
 * stock proxies of that transport do. A failure inside the transaction is a RemoteException (not delivered); a reply
 * that does not parse, a false return of a struct call or a struct its Check refuses is a ReplyException (delivered:
 * never repeat one-shot calls). Calls on the main thread are refused before anything is sent.
 */
public interface GmpfWire<K> {
    /** Refuses a reply struct (IllegalStateException): the call fails as a bad reply. */
    interface Check<T> { void check(T v); }

    /** The vendor code of key, for messages. */
    int code(K k);

    /** The interface and code of key (AIDL: and its stock method), for messages. */
    String name(K k);

    /** Connects now when this interface connects on first use; RemoteException when it cannot. */
    void ready() throws RemoteException;

    boolean connected();

    /** Forgets the connection after a vendor death (no call). */
    void drop();

    void u8(K k, int v) throws RemoteException;
    boolean u8RetBool(K k, int v) throws RemoteException;
    void i32(K k, int v) throws RemoteException;
    boolean i32RetBool(K k, int v) throws RemoteException;
    int i32RetI32(K k, int v) throws RemoteException;
    byte i32RetI8(K k, int v) throws RemoteException;
    /** void(int, int): sent only by the transports whose HAL has such a call (the AIDL and HIDL gmpf families). */
    default void i32I32(K k, int a, int b) throws RemoteException {
        throw new RemoteException("void(int, int) is not on this transport");
    }
    boolean i32I32RetBool(K k, int a, int b) throws RemoteException;
    int i32I32RetI32(K k, int a, int b) throws RemoteException;
    boolean i32BoolRetBool(K k, int a, boolean b) throws RemoteException;
    int i32BoolRetI32(K k, int a, boolean b) throws RemoteException;
    boolean i32F32RetBool(K k, int a, float b) throws RemoteException;
    boolean i32x3RetBool(K k, int a, int b, int c) throws RemoteException;
    void bool(K k, boolean v) throws RemoteException;
    boolean boolRetBool(K k, boolean v) throws RemoteException;
    int boolRetI32(K k, boolean v) throws RemoteException;
    boolean boolI32RetBool(K k, boolean a, int b) throws RemoteException;
    int boolI32I32RetI32(K k, boolean a, int b, int c) throws RemoteException;
    boolean retBool(K k) throws RemoteException;
    int retI32(K k) throws RemoteException;
    /** A byte reply as 0..255. */
    int retU8(K k) throws RemoteException;
    byte retI8(K k) throws RemoteException;
    int i32x4RetI32(K k, int a, int b, int c, int d) throws RemoteException;

    /** The watchdog of the vendor's screen (uiHeartBeatSet, uiHeartBeatDo): on HIDL only. */
    default byte strI32I32RetI8(K k, String s, int a, int b) throws RemoteException { throw new UnsupportedOperationException(name(k) + ": not on this transport"); }
    default byte strRetI8(K k, String s) throws RemoteException { throw new UnsupportedOperationException(name(k) + ": not on this transport"); }

    /** A string and an int32 argument, a boolean return (setConsoleID). */
    default boolean strI32RetBool(K k, String s, int a) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no string and int write on this transport");
    }

    /** An int32 and a string argument, a boolean return (createNimbleOpticalPos). */
    default boolean i32StrRetBool(K k, int a, String s) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no int and string write on this transport");
    }

    /** Registers the transport's one focus callback object with the vendor. */
    void focusCallback(K k) throws RemoteException;

    /** Registers the transport's one TV event callback object (GmTvManager events to sink) with the vendor. */
    default void tvCallback(K k, TvEventSink sink) throws RemoteException {
        throw new RemoteException(name(k) + ": no TV event callback on this transport");
    }

    /** Registers the transport's one audio event callback object (the vendor's audio events to sink) with the vendor. */
    default void audioCallback(K k, AudioEventSink sink) throws RemoteException {
        throw new RemoteException(name(k) + ": no audio event callback on this transport");
    }

    /** Registers the transport's one system event callback object (the vendor's system events to sink) with the vendor. */
    default void systemCallback(K k, SystemEventSink sink) throws RemoteException {
        throw new RemoteException(name(k) + ": no system event callback on this transport");
    }

    /** Registers the transport's one heat event callback object (the events of the vendor's guard over the heat to sink) with the vendor. */
    default void temperatureCallback(K k, TemperatureEventSink sink) throws RemoteException {
        throw new RemoteException(name(k) + ": no heat event callback on this transport");
    }

    /** An int32 return, then a struct of n int32: {ret, f0 .. fn-1}. */
    int[] i32Struct(K k, int n) throws RemoteException;

    /** A boolean return (false fails), then a struct of n int32. */
    int[] boolStruct(K k, int n) throws RemoteException;

    /** A boolean return (false fails), then a struct of n float32. */
    float[] boolFloats(K k, int n, Check<float[]> check) throws RemoteException;

    /** One int32 argument; a boolean return (false fails), then a struct of n int32. */
    int[] i32BoolStruct(K k, int a, int n, Check<int[]> check) throws RemoteException;

    /** Two int32 arguments; a boolean return (false fails), then n signed bytes. */
    int[] i32I32BoolBytes(K k, int a, int b, int n, Check<int[]> check) throws RemoteException;

    /** Two int32 arguments and a byte array; a boolean return. */
    boolean i32I32BytesRetBool(K k, int a, int b, byte[] v) throws RemoteException;

    /** One int32 argument and a struct of int32; a boolean return. */
    boolean i32StructRetBool(K k, int a, int[] fields) throws RemoteException;

    /** The motion sensor struct: {acc x, y, z, gyro x, y, z, type}. */
    int[] motion(K k) throws RemoteException;

    // ---- reads of the signal panel (lumen-signal); a transport without them refuses before anything is sent

    /** One string argument, an int reply (getExtDecInfo). */
    default int strRetI32(K k, String s) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no string read on this transport");
    }

    /** One u8 argument, a float reply (Z9X getTemperatureFromSensor). */
    default float u8RetF32(K k, int v) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no float read on this transport");
    }

    /** No argument, a string reply (getLightUsageInfo: the Z9X IGmpf2 hidl_string, the HB DisplayManager String). */
    default String retString(K k) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no string reply on this transport");
    }

    /** One string argument, a boolean reply (setCustomized3DLut). */
    default boolean strRetBool(K k, String s) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no string write on this transport");
    }

    /** No argument, a double reply (getVibrantHDRXCoeff). */
    default double retF64(K k) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no double read on this transport");
    }

    /** One double argument, a boolean reply (setVibrantHDRXCoeff). */
    default boolean f64RetBool(K k, double v) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no double write on this transport");
    }

    /** One struct of ints, an int reply (SetScreenMetaData). */
    default int structRetI32(K k, int[] fields) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no struct write on this transport");
    }

    /** One int argument, a returned parcelable of {@code n} int words (HB getHdmiHwConfig). */
    default int[] i32RetObject(K k, int a, int n) throws RemoteException {
        throw new UnsupportedOperationException(name(k) + ": no parcelable read on this transport");
    }
}

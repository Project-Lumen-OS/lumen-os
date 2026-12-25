// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.Wire;

import org.lumen.testkit.Check;

/**
 * lumen-hal host test: no vendor call leaves the main thread. Every entry of {@link AidlTransport} that reaches the
 * vendor (call, registerCallback, sendCallback) refuses on the main thread with a RemoteException before the service
 * lookup, while the interface is still unknown and once it is connected, and the same entries go through from a
 * worker thread. Runs on the recording android.os stubs of vendors/xgimi/modules/lumen-gmpf/test/wire (Looper.main marks the
 * main thread, Wire.LOG records every lookup and transaction).
 */
public final class AidlTransportTest {
    private static final String HASH = "908de964b7da427ad21df846e629b80ffdc183ab";   // the stubs' getInterfaceHash
    private static final String CB = "xgimi.hardware.gmpf.IGmTvCallback";

    private static final String OWN_HASH = "54aac0d19bbd5023d286347396c1febb6b404864";   // an interface's own guard

    enum Iface implements AidlTransport.Service {
        TV("xgimi.hardware.gmpf.IGmTvManager"),
        /** another vendor's service with its own guard (version 1, its own hash) */
        CAPTURE("vendor.mediatek.tv.mtkvsscapture.IMtkVssCapture"),
        /** another vendor's service whose own guard wants version 2 (the stubs answer 1) */
        CAPTURE_V2("vendor.mediatek.tv.mtkvsscapture.IMtkVssCaptureNext"),
        /** a second interface of the app's own HAL (the transport's guard) */
        DISPLAY("xgimi.hardware.gmpf.IDisplayManager"),
        FOCUS("xgimi.hardware.gmpf.IProjectorFocusManager");

        private final String descriptor;

        Iface(String d) { descriptor = d; }

        @Override public String descriptor() { return descriptor; }

        @Override public AidlTransport.Guard guard() {
            if (this == CAPTURE) return new AidlTransport.Guard(1, new HashRule(OWN_HASH));
            return this == CAPTURE_V2 ? new AidlTransport.Guard(2, new HashRule(OWN_HASH)) : null;
        }
    }

    enum Call implements AidlTransport.Method {
        VERSION(null, AidlTransport.META_VERSION, "getInterfaceVersion"),
        HASH(null, AidlTransport.META_HASH, "getInterfaceHash"),
        GET(Iface.TV, 7, "getValue"),
        SET_CALLBACK(Iface.TV, 8, "setCallback"),
        CAPTURE_INIT(Iface.CAPTURE, 1, "vssInit"),
        CAPTURE_V2_INIT(Iface.CAPTURE_V2, 1, "vssInit"),
        DISPLAY_GET(Iface.DISPLAY, 9, "getMode"),
        /** 107 is the page flag on the RS30 Ultra and writes the lens memory on the X50 */
        PAGE_FLAG(Iface.FOCUS, 107, "getUitiltShiftSwithStatus", GmpfFirmware.SHIFT_PAGE_107),
        LENS_APPLY(Iface.FOCUS, 107, "executeNimbleOpticalPos", GmpfFirmware.LENS_MEMORY);

        private final Iface iface;
        private final int code;
        private final String method;
        private final GmpfFirmware firmware;

        Call(Iface iface, int code, String method) { this(iface, code, method, null); }

        Call(Iface iface, int code, String method, GmpfFirmware firmware) {
            this.iface = iface;
            this.code = code;
            this.method = method;
            this.firmware = firmware;
        }

        @Override public AidlTransport.Service iface() { return iface; }
        @Override public int code() { return code; }
        @Override public String method() { return method; }
        @Override public GmpfFirmware firmware() { return firmware; }
    }

    static class Hal extends AidlTransport<Call> {
        Hal() { super("HalTest", 1, new HashRule(HASH), Call.VERSION, Call.HASH); }
        int get() throws RemoteException { return call(Call.GET, null, Parcel::readInt); }
        boolean register() throws RemoteException { return registerCallback(Call.SET_CALLBACK, CB, (t, m) -> { }); }
        void send() throws RemoteException { sendCallback(Call.SET_CALLBACK, CB, (t, m) -> { }); }
        int captureInit() throws RemoteException { return call(Call.CAPTURE_INIT, null, Parcel::readInt); }
        int displayGet() throws RemoteException { return call(Call.DISPLAY_GET, null, Parcel::readInt); }
        int captureV2Init() throws RemoteException { return call(Call.CAPTURE_V2_INIT, null, Parcel::readInt); }
    }

    interface Entry { void run() throws Exception; }

    private static final Check T = new Check("lumen-hal AidlTransport");

    /** e on the main thread: refused with a RemoteException, nothing looked up or sent. */
    private static void refused(String what, Entry e) {
        Wire.LOG.clear();
        Looper.main = Thread.currentThread();
        Throwable got = null;
        try {
            e.run();
        } catch (Throwable t) {
            got = t;
        } finally {
            Looper.main = null;
        }
        T.ok(what + " on the main thread: refused (" + got + ")",
                got instanceof RemoteException && String.valueOf(got.getMessage()).contains("main thread"));
        T.eq(what + " on the main thread: nothing reaches the vendor", "[]", Wire.LOG.toString());
    }

    /** e off the main thread: no error, and the log shows the transaction of code. */
    private static void sent(String what, Entry e, int code) {
        Wire.LOG.clear();
        Looper.main = new Thread(() -> { });   // a main thread that is not this one
        Throwable got = null;
        try {
            e.run();
        } catch (Throwable t) {
            got = t;
        } finally {
            Looper.main = null;
        }
        T.ok(what + " off the main thread: no error (" + got + ")", got == null);
        T.ok(what + " off the main thread: sent " + code + " " + Wire.LOG,
                Wire.LOG.stream().anyMatch(l -> l.startsWith("TX " + Iface.TV.descriptor() + " " + code + " ")));
    }

    /** The per-interface guard: an interface with its own Guard answers to its rule only, the others to the transport's. */
    private static void ownGuard(Hal hal) {
        Wire.PROPS.put("hash", OWN_HASH);   // the hash of the interface with its own guard, no hash of the transport's rule
        Looper.main = new Thread(() -> { });
        try {
            Wire.LOG.clear();
            Throwable got = null;
            try {
                hal.captureInit();
            } catch (Throwable t) {
                got = t;
            }
            T.ok("own guard: the interface's own hash passes its guard (" + got + ")", got == null);
            T.ok("own guard: the call went out after the guard " + Wire.LOG, Wire.LOG.stream().anyMatch(
                    l -> l.startsWith("TX " + Iface.CAPTURE.descriptor() + " " + Call.CAPTURE_INIT.code() + " ")));
            Wire.LOG.clear();
            got = null;
            try {
                hal.displayGet();
            } catch (Throwable t) {
                got = t;
            }
            T.ok("own guard: that hash closes an interface of the transport's guard (" + got + ")",
                    got instanceof RemoteException && String.valueOf(got.getMessage()).contains("version/hash mismatch"));
            T.ok("own guard: nothing but the guard reached the closed interface " + Wire.LOG,
                    Wire.LOG.stream().noneMatch(l -> l.startsWith("TX " + Iface.DISPLAY.descriptor() + " 9 ")));
            Wire.LOG.clear();
            got = null;
            try {
                hal.captureV2Init();
            } catch (Throwable t) {
                got = t;
            }
            T.ok("own guard: its own version counts, not the transport's (" + got + ")",
                    got instanceof RemoteException && String.valueOf(got.getMessage()).contains("version/hash mismatch"));
        } finally {
            Looper.main = null;
            Wire.PROPS.remove("hash");
        }
    }

    /** One number, two calls: each firmware gets only the one that its own code table has. */
    private static void firmware() {
        AidlTransport<Call> hal = new AidlTransport<Call>("HalTest", 1, new HashRule(GmpfHash.X50), Call.VERSION, Call.HASH) { };
        Wire.PROPS.put("hash", GmpfHash.X50);
        Looper.main = new Thread(() -> { });
        try {
            Wire.LOG.clear();
            Throwable got = null;
            try {
                hal.call(Call.PAGE_FLAG, null, p -> null);
            } catch (Throwable t) {
                got = t;
            }
            T.ok("firmware: the page flag of the RS30 Ultra is refused on the X50 (" + got + ")", got instanceof IllegalStateException);
            T.ok("firmware: nothing with its number has reached the vendor " + Wire.LOG, Wire.LOG.stream().noneMatch(l -> l.contains(" 107 ")));
            got = null;
            try {
                hal.call(Call.LENS_APPLY, null, p -> null);
            } catch (Throwable t) {
                got = t;
            }
            T.ok("firmware: the call that the X50 has there goes out (" + got + ")",
                    got == null && Wire.LOG.stream().anyMatch(l -> l.contains(" 107 ")));
        } finally {
            Looper.main = null;
            Wire.PROPS.remove("hash");
        }
    }

    /** A model whose data refuses the GET call and the callback (AidlTransport.offered). */
    static final class GatedHal extends Hal {
        @Override protected boolean offered(Call c) { return c != Call.GET && c != Call.SET_CALLBACK; }
    }

    /** What a model does not offer is refused by every entry before the lookup, and the rest of its calls goes out. */
    private static void gate() {
        GatedHal g = new GatedHal();
        Entry[] all = {g::get, g::register, g::send};
        String[] names = {"call", "registerCallback", "sendCallback"};
        for (int k = 0; k < all.length; k++) {
            Wire.LOG.clear();
            Throwable got = null;
            try {
                all[k].run();
            } catch (Throwable t) {
                got = t;
            }
            T.ok("call gate: " + names[k] + " of a call the model does not offer refused (" + got + ")",
                    got instanceof AidlTransport.NotOffered);
            T.eq("call gate: " + names[k] + ": no lookup, no guard, no transaction", "[]", Wire.LOG.toString());
        }
    }

    public static void main(String[] args) {
        Wire.reset(0);
        gate();
        Hal hal = new Hal();
        ownGuard(hal);
        firmware();
        // before the interface is known: the refusal comes first, not after the lookup and the guard
        refused("call", hal::get);
        refused("registerCallback", hal::register);
        refused("sendCallback", hal::send);
        sent("call", hal::get, Call.GET.code());
        T.ok("call off the main thread: the guard ran first " + Wire.LOG,
                Wire.LOG.size() == 4 && Wire.LOG.get(0).startsWith("CHECKSERVICE ")
                        && Wire.LOG.get(1).contains(" " + AidlTransport.META_VERSION + " ")
                        && Wire.LOG.get(2).contains(" " + AidlTransport.META_HASH + " "));
        sent("registerCallback", hal::register, Call.SET_CALLBACK.code());
        sent("sendCallback", hal::send, Call.SET_CALLBACK.code());
        // a connected interface is refused on the main thread all the same
        refused("call (connected)", hal::get);
        refused("registerCallback (connected)", hal::register);
        refused("sendCallback (connected)", hal::send);
        T.done();
    }
}

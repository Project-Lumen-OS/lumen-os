// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowServiceManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** What of the one way from an app to the AIDL services of a vendor reaches them, and what is refused before anything is sent. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = AidlTransportTest.Services.class)
public final class AidlTransportTest {
    private static final String TV = "test.ITv", CAPTURE = "test.ICapture", LATER = "test.ICaptureLater", FOCUS = "test.IFocus", CALLBACK = "test.ICallback";
    private static final String CAPTURE_HASH = "54aac0d19bbd5023d286347396c1febb6b404864";

    /** The hash that every service answers; everything that was asked; the services that run. */
    private static String hash;
    /** Every call but those of the guard ends with an error; none of them is known. */
    private static boolean broken, absent;
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<>());
    private static final Map<String, Service> RUNNING = new HashMap<>();

    /** The service manager of a projector. */
    @Implements(value = ServiceManager.class, isInAndroidSdk = false)
    public static class Services extends ShadowServiceManager {
        @Implementation protected static IBinder checkService(String name) {
            if (!name.startsWith("test.")) return ShadowServiceManager.checkService(name);
            ASKED.add("look " + name);
            return RUNNING.computeIfAbsent(name, n -> new Service(n.substring(0, n.indexOf('/'))));
        }
    }

    private static final class Service extends Binder {
        private final String descriptor;
        private boolean alive = true;

        Service(String descriptor) { this.descriptor = descriptor; }

        @Override public boolean isBinderAlive() { return alive; }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            data.enforceInterface(descriptor);
            ASKED.add(code == AidlTransport.META_VERSION ? "version" : code == AidlTransport.META_HASH ? "hash" : descriptor + " " + code);
            boolean guard = code == AidlTransport.META_VERSION || code == AidlTransport.META_HASH;
            if (absent && !guard) return false;
            if (broken && !guard) {
                reply.writeException(new IllegalStateException("vendor"));
                return true;
            }
            reply.writeNoException();
            if (code == AidlTransport.META_HASH) reply.writeString(hash);
            else reply.writeInt(1);
            return true;
        }
    }

    private static AidlTransport.Service service(String descriptor, AidlTransport.Guard own) {
        return new AidlTransport.Service() {
            @Override public String descriptor() { return descriptor; }
            @Override public AidlTransport.Guard guard() { return own; }
        };
    }

    private static final AidlTransport.Service TV_OF_APP = service(TV, null), FOCUS_OF_APP = service(FOCUS, null),
            OTHER_VENDOR = service(CAPTURE, new AidlTransport.Guard(1, new HashRule(CAPTURE_HASH))),
            OTHER_VENDOR_LATER = service(LATER, new AidlTransport.Guard(2, new HashRule(CAPTURE_HASH)));

    enum Call implements AidlTransport.Method {
        VERSION(null, AidlTransport.META_VERSION, "getInterfaceVersion", null, null),
        HASH(null, AidlTransport.META_HASH, "getInterfaceHash", null, null),
        GET(TV_OF_APP, 7, "getValue", null, null),
        SET_CALLBACK(TV_OF_APP, 8, "setCallback", null, null),
        RANGE(TV_OF_APP, 9, "setValue", null, "0..3"),
        CAPTURE_INIT(OTHER_VENDOR, 1, "init", null, null),
        LATER_INIT(OTHER_VENDOR_LATER, 1, "init", null, null),
        /** One number: the page flag of an RS30 Ultra, and what writes the lens memory of an X50. */
        PAGE_FLAG(FOCUS_OF_APP, 107, "getUitiltShiftSwithStatus", GmpfFirmware.SHIFT_PAGE_107, null),
        LENS_APPLY(FOCUS_OF_APP, 107, "executeNimbleOpticalPos", GmpfFirmware.LENS_MEMORY, null);

        private final AidlTransport.Service iface;
        private final int code;
        private final String method, args;
        private final GmpfFirmware firmware;

        Call(AidlTransport.Service iface, int code, String method, GmpfFirmware firmware, String args) {
            this.iface = iface;
            this.code = code;
            this.method = method;
            this.firmware = firmware;
            this.args = args;
        }

        @Override public AidlTransport.Service iface() { return iface; }
        @Override public int code() { return code; }
        @Override public String method() { return method; }
        @Override public GmpfFirmware firmware() { return firmware; }
        @Override public String args() { return args; }
    }

    private static final class Hal extends AidlTransport<Call> {
        private final Call absent;

        Hal(Call absent) {
            super("HalTest", 1, GmpfHash.X50_RULE, Call.VERSION, Call.HASH);
            this.absent = absent;
        }

        @Override protected boolean offered(Call c) { return c != absent; }

        Integer get(Call c) throws RemoteException { return call(c, null, Parcel::readInt); }

        Integer set(int v) throws RemoteException { return call(Call.RANGE, p -> p.writeInt(v), Parcel::readInt); }

        Boolean register() throws RemoteException { return registerCallback(Call.SET_CALLBACK, CALLBACK, (t, m) -> { }); }

        Void send() throws RemoteException {
            sendCallback(Call.SET_CALLBACK, CALLBACK, (t, m) -> { });
            return null;
        }
    }

    private final Hal hal = new Hal(null);

    @Before public void aProjector() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        RUNNING.clear();
        ASKED.clear();
        hash = GmpfHash.X50;
        broken = absent = false;
        for (String said : new String[] {"last", "at", "skipped"}) ReflectionHelpers.<Map<?, ?>>getField(ReflectionHelpers.getStaticField(AidlTransport.class, "LOG"), said).clear();
    }

    private static <T> T worker(Callable<T> what) throws Exception {
        FutureTask<T> t = new FutureTask<>(what);
        new Thread(t, "worker").start();
        try {
            return t.get();
        } catch (ExecutionException e) {
            throw (Exception) e.getCause();
        }
    }

    private static List<String> asked() {
        List<String> now = new ArrayList<>(ASKED);
        ASKED.clear();
        return now;
    }

    /** The vendor may take seconds to answer. */
    @Test public void theMainThreadNeverWaitsForTheVendor() throws Exception {
        for (int connected = 0; connected < 2; connected++) {
            for (Callable<?> entry : List.<Callable<?>>of(() -> hal.get(Call.GET), hal::register, hal::send)) {
                assertThat(assertThrows(RemoteException.class, entry::call)).hasMessageThat().contains("main thread");
            }
            assertThat(asked()).isEmpty();
            worker(() -> hal.get(Call.GET));
            asked();
        }
    }

    @Test public void theFirstCallAsksWhoItIsAndTheNextOnesDoNot() throws Exception {
        worker(() -> hal.get(Call.GET));
        assertThat(asked()).containsExactly("look test.ITv/default", "version", "hash", "test.ITv 7").inOrder();
        worker(() -> hal.get(Call.GET));
        assertThat(asked()).containsExactly("test.ITv 7");
    }

    @Test public void aServiceThatStartsAgainIsAskedAgain() throws Exception {
        worker(() -> hal.get(Call.GET));
        RUNNING.remove("test.ITv/default").alive = false;
        asked();
        hash = CAPTURE_HASH;
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.GET)));
        assertThat(asked()).containsExactly("look test.ITv/default", "version", "hash").inOrder();
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.GET)));
        assertThat(asked()).isEmpty();
    }

    /** One process has one callback for the vendor, which gets it once, or with each call where its stock does so. */
    @Test public void theCallbackGoesOutOnceForEachService() throws Exception {
        assertThat(worker(hal::register)).isTrue();
        assertThat(asked()).contains("test.ITv 8");
        assertThat(worker(hal::register)).isFalse();
        assertThat(asked()).isEmpty();
        worker(hal::send);
        assertThat(asked()).containsExactly("test.ITv 8");
        RUNNING.remove("test.ITv/default").alive = false;
        assertThat(worker(hal::register)).isTrue();
    }

    @Test public void whatTheModelDoesNotOfferIsRefusedBeforeTheServiceIsLookedUp() {
        assertThrows(AidlTransport.NotOffered.class, () -> worker(() -> new Hal(Call.GET).get(Call.GET)));
        assertThrows(AidlTransport.NotOffered.class, () -> worker(new Hal(Call.SET_CALLBACK)::register));
        assertThrows(AidlTransport.NotOffered.class, () -> worker(new Hal(Call.SET_CALLBACK)::send));
        assertThat(asked()).isEmpty();
    }

    @Test public void aValueOutsideItsRangeIsNotSent() throws Exception {
        for (int v : new int[] {0, 3}) worker(() -> hal.set(v));
        assertThat(asked()).containsAtLeast("test.ITv 9", "test.ITv 9");
        for (int v : new int[] {-1, 4}) assertThrows(IllegalArgumentException.class, () -> worker(() -> hal.set(v)));
        assertThat(asked()).isEmpty();
    }

    /** XGIMI changes an interface without changing its version, so an older hash counts on its own firmware only. */
    @Test public void theFirmwareThatRunsDecidesWhichHashCounts() throws Exception {
        hash = GmpfHash.X50_V1254;
        ShadowSystemProperties.override(HashRule.FIRMWARE_PROP, "v1.2.64");
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.GET)));
        aProjector();
        hash = GmpfHash.X50_V1254;
        ShadowSystemProperties.override(HashRule.FIRMWARE_PROP, GmpfHash.X50_V1254_FIRMWARE);
        worker(() -> hal.get(Call.GET));
        assertThat(asked()).contains("test.ITv 7");
    }

    /** A problem report shows what the projector was asked and what it said, also when it said nothing. */
    @Test public void everyCallIsInTheLogWithItsAnswer() throws Exception {
        worker(() -> hal.set(3));
        worker(hal::register);
        broken = true;
        assertThrows(RemoteException.class, () -> worker(() -> hal.set(2)));
        broken = false;
        absent = true;
        assertThrows(RemoteException.class, () -> worker(() -> hal.set(1)));
        assertThrows(IllegalArgumentException.class, () -> worker(() -> hal.set(4)));
        List<String> lines = new ArrayList<>();
        for (ShadowLog.LogItem l : ShadowLog.getLogsForTag("HalTest")) if (l.msg.contains(" setValue(") || l.msg.contains(" setCallback(")) lines.add(l.msg);
        assertThat(lines).containsExactly("hal setValue(3) -> 1", "hal setCallback((binder)) -> done", "hal setValue(2) -> error java.lang.IllegalStateException: vendor",
                "hal setValue(1) -> unimplemented", "hal setValue(4) -> refused: outside 0..3").inOrder();
    }

    /** The frame capture of MediaTek has a version and a hash of its own, and those of the projector's own services do not count there. */
    @Test public void aServiceOfAnotherVendorHasItsOwnGuard() throws Exception {
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.CAPTURE_INIT)));
        assertThat(asked()).doesNotContain("test.ICapture 1");
        aProjector();
        hash = CAPTURE_HASH;
        worker(() -> hal.get(Call.CAPTURE_INIT));
        assertThat(asked()).contains("test.ICapture 1");
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.GET)));
        assertThrows(RemoteException.class, () -> worker(() -> hal.get(Call.LATER_INIT)));
        assertThat(asked()).containsNoneOf("test.ITv 7", "test.ICaptureLater 1");
    }

    @Test public void aNumberThatIsAnotherCallOnThisFirmwareIsNotSent() throws Exception {
        assertThrows(IllegalStateException.class, () -> worker(() -> hal.get(Call.PAGE_FLAG)));
        assertThat(asked()).doesNotContain("test.IFocus 107");
        worker(() -> hal.get(Call.LENS_APPLY));
        assertThat(asked()).containsExactly("test.IFocus 107");
    }
}

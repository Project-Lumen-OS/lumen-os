// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.DeadObjectException;
import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.IHwInterface;
import android.os.RemoteException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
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
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowLog;

/** The calls as the service of the stock reads them (vendors/jmgo/hal-tables/shark/transactions.tsv), and a service that is gone or has started again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {SharkHidlTest.Words.class, SharkHidlTest.Services.class})
public final class SharkHidlTest {
    private static final int LEVEL = 480;

    /** What reached the vendor. */
    private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
    private static boolean running, refuses;
    private static int level;
    /** The process of the service: a binder of an earlier one is dead. */
    private static int process;

    private final SharkHidl shark = new SharkHidl();

    /** A HIDL parcel: its values in their order. */
    @Implements(value = HwParcel.class, isInAndroidSdk = false)
    public static class Words {
        final Deque<Object> values = new ArrayDeque<>();

        @Implementation protected static void __staticInitializer__() { }
        @Implementation protected void __constructor__() { }
        @Implementation protected void writeInterfaceToken(String descriptor) { values.add(descriptor); }
        @Implementation protected void writeInt32(int v) { values.add(v); }
        @Implementation protected void writeString(String v) { values.add(v); }
        @Implementation protected void writeInt32Vector(ArrayList<Integer> v) { values.add(v); }
        @Implementation protected int readInt32() { return (Integer) values.remove(); }
        @Implementation protected String readString() { return (String) values.remove(); }
        @Implementation @SuppressWarnings("unchecked") protected ArrayList<Integer> readInt32Vector() { return (ArrayList<Integer>) values.remove(); }
        @Implementation protected void verifySuccess() { if (refuses) throw new IllegalStateException("status of the vendor"); }
        @Implementation protected void releaseTemporaryStorage() { }
        @Implementation protected void release() { }
    }

    /** The service manager of the projector. */
    @Implements(value = HwBinder.class, isInAndroidSdk = false)
    public static class Services {
        @Implementation protected static void __staticInitializer__() { }

        @Implementation protected static IHwBinder getService(String descriptor, String name, boolean retry) {
            CALLS.add("look " + descriptor + "/" + name);
            return running ? new Door() : null;
        }
    }

    private static final class Door implements IHwBinder {
        private final int of = process;

        @Override public void transact(int code, HwParcel q, HwParcel r, int flags) throws RemoteException {
            if (of != process) throw new DeadObjectException();
            CALLS.add(code + " " + Shadow.<Words>extract(q).values);
            Deque<Object> answer = Shadow.<Words>extract(r).values;
            answer.add(code == SharkWire.GET_STRING.code || code == SharkWire.READ_SYSFS.code ? "a text" : code == SharkWire.GET_INT_ARRAY.code ? new ArrayList<>(List.of(41, 42)) : (Object) level);
        }

        @Override public IHwInterface queryLocalInterface(String descriptor) { return null; }

        @Override public boolean linkToDeath(DeathRecipient recipient, long cookie) { return true; }

        @Override public boolean unlinkToDeath(DeathRecipient recipient) { return true; }
    }

    @Before public void aProjector() {
        CALLS.clear();
        running = true;
        refuses = false;
        level = LEVEL;
    }

    /** Off the main thread, as the app calls. */
    private static <T> T worker(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        new Thread(task).start();
        try {
            return task.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    private static SharkCall first(SharkWire wire) {
        for (SharkCall c : SharkCall.values()) if (c.wire == wire) return c;
        throw new AssertionError(wire);
    }

    private static List<String> sent() {
        List<String> out = new ArrayList<>(CALLS);
        out.removeIf(c -> c.startsWith("look"));
        CALLS.clear();
        return out;
    }

    @Test public void eachCallHasItsHeadAndItsOwnWords() throws Exception {
        String head = " [vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager, 0, ";
        SharkCall put = first(SharkWire.PUT_INT), get = first(SharkWire.GET_INT), array = first(SharkWire.GET_INT_ARRAY);
        assertThat(worker(() -> shark.put(put, 7))).isEqualTo(LEVEL);
        assertThat(worker(() -> shark.get(get))).isEqualTo(LEVEL);
        assertThat(worker(() -> shark.getArray(array, "tmp", 3))).isEqualTo(new int[] {41, 42});
        assertThat(CALLS).containsExactly("look " + SharkHidl.DESCRIPTOR + "/default", "5" + head + put.id + ", , 7]", "6" + head + get.id + ", ]",
                "8" + head + array.id + ", tmp, [3]]").inOrder();
    }

    @Test public void numbersGoInOneListAndANodeHasNoModule() throws Exception {
        String of = " [vendor.hardware.jmgohwmanager@1.0::IJmgohwmanager, ";
        SharkHidl quiet = SharkHidl.quiet();
        assertThat(worker(() -> quiet.putArray(SharkCall.FAN_SET_DUTY, 50, 60))).isEqualTo(LEVEL);
        assertThat(worker(() -> quiet.getArray(SharkCall.FAN_GET_TACHOMETER, ""))).isEqualTo(new int[] {41, 42});
        assertThat(worker(() -> quiet.readNode(SharkCall.GPIO_GET_VALUE))).isEqualTo("a text");
        assertThat(sent()).containsExactly("7" + of + "0, 230, , [50, 60]]", "8" + of + "0, 233, , []]", "2" + of + "/sys/class/gpio/gpio1023/value, ]").inOrder();
    }

    /** The light of a wake, or a press on the remote, went to the dead process and was lost. */
    @Test public void theFirstCallAfterARestartArrivesAndOnlyOnce() throws Exception {
        SharkCall put = first(SharkWire.PUT_INT);
        worker(() -> shark.put(put, 7));
        sent();
        process++;
        assertThat(worker(() -> shark.put(put, 8))).isEqualTo(LEVEL);
        assertThat(sent()).hasSize(1);
        process++;
        running = false;
        assertThrows(SharkException.class, () -> worker(() -> shark.put(put, 9)));
        running = true;
        assertThat(worker(() -> shark.put(put, 9))).isEqualTo(LEVEL);
        assertThat(sent()).hasSize(1);
    }

    /** It took the call and says no: a second one would only be the same. */
    @Test public void aCallThatTheVendorRefusesIsNotSentAgain() throws Exception {
        SharkCall put = first(SharkWire.PUT_INT);
        worker(() -> shark.put(put, 7));
        sent();
        refuses = true;
        assertThrows(SharkException.class, () -> worker(() -> shark.put(put, 8)));
        assertThat(sent()).hasSize(1);
    }

    /** The lasers are read every second of a sleep that something keeps from the kernel: those lines pushed the rest of the night out of the log. */
    @Test public void aReadThatSaysTheSameIsInTheLogOnce() throws Exception {
        SharkCall get = first(SharkWire.GET_INT);
        ShadowLog.clear();
        for (int i = 0; i < 3; i++) worker(() -> shark.get(get));
        assertThat(ShadowLog.getLogsForTag(SharkHidl.TAG)).hasSize(1);
        level++;
        worker(() -> shark.get(get));
        assertThat(ShadowLog.getLogsForTag(SharkHidl.TAG)).hasSize(2);
    }

    @Test public void nothingIsSentFromTheMainThreadOrOnAnotherWire() {
        SharkCall put = first(SharkWire.PUT_INT);
        assertThrows(SharkException.class, () -> shark.put(put, 7));
        assertThrows(IllegalArgumentException.class, () -> worker(() -> shark.get(put)));
        assertThat(CALLS).isEmpty();
    }
}

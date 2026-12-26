// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.HwBlob;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.Process;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** A HIDL parcel in a test: its values in their order, a number is read back in every width. */
@Implements(value = HwParcel.class, isInAndroidSdk = false)
public class FakeHwParcel {
    private final Deque<Object> values = new ArrayDeque<>();
    /** The answer is no success of the vendor. */
    boolean refused;

    /** What a call carries: numbers, "pid" and "callback". */
    String arguments() {
        List<String> out = new ArrayList<>();
        for (Object v : values) out.add(v instanceof IHwBinder ? "callback" : v.equals(Process.myPid()) ? "pid" : String.valueOf(v));
        return String.join(", ", out);
    }

    /** The last value when it is a number, else null: what a write brings, after the window that it is for. */
    Integer last() { return values.peekLast() instanceof Number ? ((Number) values.peekLast()).intValue() : null; }

    private int number() { return ((Number) values.remove()).intValue(); }

    @Implementation protected static void __staticInitializer__() {}

    @Implementation protected void __constructor__() {}

    @Implementation protected void writeInterfaceToken(String descriptor) {}

    @Implementation protected void enforceInterface(String descriptor) {}

    @Implementation protected void writeStatus(int status) {}

    @Implementation protected void verifySuccess() {
        if (refused) throw new IllegalStateException("status of the vendor");
    }

    @Implementation protected void releaseTemporaryStorage() {}

    @Implementation protected void release() {}

    @Implementation protected void send() {}

    @Implementation protected void writeBool(boolean v) { values.add(v ? 1 : 0); }

    @Implementation protected void writeInt8(byte v) { values.add((int) v); }

    @Implementation protected void writeInt32(int v) { values.add(v); }

    @Implementation protected void writeFloat(float v) { values.add(v); }

    @Implementation protected void writeDouble(double v) { values.add(v); }

    @Implementation protected void writeString(String v) { values.add(v); }

    @Implementation protected void writeStrongBinder(IHwBinder v) { values.add(v); }

    /** A struct of the vendor, for {@link #readBuffer}. */
    void writeStruct(int[] fields) { values.add(fields); }

    /** The same for an array of bytes. */
    void writeBytes(byte[] bytes) { values.add(bytes); }

    /** What the last buffer brought to the vendor, in a test with {@link FakeHwBlob}. */
    static volatile FakeHwBlob sent;

    @Implementation protected void writeBuffer(HwBlob blob) {
        values.add("buffer");
        Object shadow = Shadow.extract(blob);
        if (shadow instanceof FakeHwBlob) sent = (FakeHwBlob) shadow;
    }

    /** With {@link FakeHwBlob}: the struct of the answer, else nothing but zeros. */
    @Implementation protected HwBlob readBuffer(long size) {
        HwBlob b = new HwBlob((int) size);
        Object v = values.poll();
        if (v instanceof int[]) Shadow.<FakeHwBlob>extract(b).fill((int[]) v);
        if (v instanceof byte[]) Shadow.<FakeHwBlob>extract(b).putInt8Array(0, (byte[]) v);
        return b;
    }

    /** What a vector of the answer points at. */
    @Implementation protected HwBlob readEmbeddedBuffer(long size, long parent, long at, boolean nullable) { return readBuffer(size); }

    @Implementation protected boolean readBool() { return number() != 0; }

    @Implementation protected byte readInt8() { return (byte) number(); }

    @Implementation protected int readInt32() { return number(); }

    @Implementation protected float readFloat() { return number(); }

    @Implementation protected double readDouble() { return ((Number) values.remove()).doubleValue(); }

    @Implementation protected String readString() { return (String) values.remove(); }

    @Implementation protected IHwBinder readStrongBinder() { return (IHwBinder) values.remove(); }
}

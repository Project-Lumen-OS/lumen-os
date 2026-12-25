// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.HwBlob;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** The memory of a HIDL struct in a test. */
@Implements(value = HwBlob.class, isInAndroidSdk = false)
public class FakeHwBlob {
    private ByteBuffer bytes;

    void fill(int[] fields) {
        for (int i = 0; i < fields.length; i++) bytes.putInt(i * Integer.BYTES, fields[i]);
    }

    /** The first {@code n} numbers of 32 bits. */
    int[] fields(int n) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = getInt32((long) i * Integer.BYTES);
        return out;
    }

    byte[] bytes() { return bytes.array().clone(); }

    @Implementation protected static void __staticInitializer__() {}

    @Implementation protected void __constructor__(int size) { bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }

    @Implementation protected long handle() { return 0; }

    @Implementation protected void copyToInt8Array(long at, byte[] out, int size) { for (int i = 0; i < size; i++) out[i] = bytes.get((int) at + i); }

    @Implementation protected boolean getBool(long at) { return bytes.get((int) at) != 0; }

    @Implementation protected byte getInt8(long at) { return bytes.get((int) at); }

    @Implementation protected short getInt16(long at) { return bytes.getShort((int) at); }

    @Implementation protected int getInt32(long at) { return bytes.getInt((int) at); }

    @Implementation protected float getFloat(long at) { return bytes.getFloat((int) at); }

    @Implementation protected void putInt8(long at, byte v) { bytes.put((int) at, v); }

    @Implementation protected void putInt16(long at, short v) { bytes.putShort((int) at, v); }

    @Implementation protected void putInt32(long at, int v) { bytes.putInt((int) at, v); }

    @Implementation protected void putInt8Array(long at, byte[] v) { for (int i = 0; i < v.length; i++) bytes.put((int) at + i, v[i]); }
}

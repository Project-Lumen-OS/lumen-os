// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.os.Parcel;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowParcel;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * A parcel that is made of 32-bit words, as the one of a device: a float, a double, a text and an array of bytes can be read back as the
 * words that they fill.
 * Robolectric's own refuses that, so a class that looks at the words of a call before it sends them needs this one.
 */
@Implements(Parcel.class)
public class WordParcel extends ShadowParcel {
    @RealObject private Parcel parcel;

    /** Android keeps used parcels for the next caller, which may be a test with Robolectric's own: these come new and go for good. */
    @Implementation protected static Parcel obtain() { return ReflectionHelpers.callConstructor(Parcel.class, ClassParameter.from(long.class, 0L)); }

    @Implementation protected void recycle() { ReflectionHelpers.callInstanceMethod(parcel, "freeBuffer"); }

    @Implementation protected static int nativeWriteFloat(long p, float v) { return nativeWriteInt(p, Float.floatToRawIntBits(v)); }

    @Implementation protected static float nativeReadFloat(long p) { return Float.intBitsToFloat(nativeReadInt(p)); }

    @Implementation protected static int nativeWriteDouble(long p, double v) {
        long bits = Double.doubleToRawLongBits(v);
        nativeWriteInt(p, (int) bits);
        return nativeWriteInt(p, (int) (bits >>> 32));
    }

    @Implementation protected static double nativeReadDouble(long p) {
        long low = nativeReadInt(p) & 0xffffffffL;
        return Double.longBitsToDouble(low | (long) nativeReadInt(p) << 32);
    }

    /** Its length, then its characters and a zero, two in a word. */
    @Implementation protected static void nativeWriteString16(long p, String v) {
        nativeWriteInt(p, v == null ? -1 : v.length());
        for (int i = 0; v != null && i <= v.length(); i += 2) nativeWriteInt(p, at(v, i) | at(v, i + 1) << 16);
    }

    private static int at(String v, int i) { return i < v.length() ? v.charAt(i) : 0; }

    @Implementation protected static String nativeReadString16(long p) {
        int length = nativeReadInt(p);
        if (length < 0) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i <= length; i += 2) {
            int two = nativeReadInt(p);
            b.append((char) two).append((char) (two >>> 16));
        }
        b.setLength(length);
        return b.toString();
    }

    /** Its length, then four bytes in a word, the first one lowest. */
    @Override @Implementation protected void writeByteArray(byte[] v, int offset, int length) {
        parcel.writeInt(v == null ? -1 : length);
        for (int i = 0; v != null && i < length; i += 4) {
            int word = 0;
            for (int k = 0; k < 4 && i + k < length; k++) word |= (v[offset + i + k] & 0xff) << 8 * k;
            parcel.writeInt(word);
        }
    }

    @Implementation protected static byte[] nativeCreateByteArray(long p) {
        int length = nativeReadInt(p);
        if (length < 0) return null;
        byte[] out = new byte[length];
        bytes(p, out);
        return out;
    }

    @Implementation protected static boolean nativeReadByteArray(long p, byte[] out, int length) {
        if (nativeReadInt(p) != length) return false;
        bytes(p, out);
        return true;
    }

    private static void bytes(long p, byte[] out) {
        for (int i = 0; i < out.length; i += 4) {
            int word = nativeReadInt(p);
            for (int k = 0; k < 4 && i + k < out.length; k++) out[i + k] = (byte) (word >>> 8 * k);
        }
    }
}

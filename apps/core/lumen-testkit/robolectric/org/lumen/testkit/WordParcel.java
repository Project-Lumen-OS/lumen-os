// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.os.Parcel;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowParcel;

/**
 * A parcel that is made of 32-bit words, as the one of a device: a float, a double and a text can be read back as the words that they fill.
 * Robolectric's own refuses that, so a class that looks at the words of a call before it sends them needs this one.
 */
@Implements(Parcel.class)
public class WordParcel extends ShadowParcel {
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
}

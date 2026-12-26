// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;
import android.os.HwParcel;
import android.os.IHwBinder;

import java.util.Arrays;

/** A request under construction: the interface token, then the arguments in the order of the call. It remembers their words for {@link HidlCode#check}. */
final class HidlRequest {
    private static final int MOST = 8;

    final HwParcel parcel = new HwParcel();
    private final int[] words = new int[MOST];
    private int count;
    /** A text, a struct or a binder is no word. A call with one has no list of values. */
    private boolean other;

    HidlRequest(String descriptor) { parcel.writeInterfaceToken(descriptor); }

    HidlRequest i8(int v) { parcel.writeInt8((byte) v); return word(v); }
    HidlRequest i32(int v) { parcel.writeInt32(v); return word(v); }
    HidlRequest bool(boolean v) { parcel.writeBool(v); return word(v ? 1 : 0); }
    HidlRequest f32(float v) { parcel.writeFloat(v); return word(Float.floatToRawIntBits(v)); }
    /** Two words for {@link HidlCode#check}, the low half first, as the grammar of its values has it. */
    HidlRequest f64(double v) {
        parcel.writeDouble(v);
        long bits = Double.doubleToRawLongBits(v);
        return word((int) bits).word((int) (bits >>> 32));
    }
    HidlRequest str(String v) { parcel.writeString(v); return noWord(); }
    HidlRequest buffer(HwBlob v) { parcel.writeBuffer(v); return noWord(); }
    HidlRequest binder(IHwBinder v) { parcel.writeStrongBinder(v); return noWord(); }

    private HidlRequest word(int v) { words[count++] = v; return this; }
    private HidlRequest noWord() { other = true; return this; }

    /** The arguments as words, null when one of them is none. */
    int[] words() { return other ? null : Arrays.copyOf(words, count); }

    @Override public String toString() { return other ? "(...)" : Arrays.toString(words()); }
}

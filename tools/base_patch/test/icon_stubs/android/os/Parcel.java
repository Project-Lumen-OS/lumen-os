// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host stub: keeps what was written. */
public final class Parcel {
    public String string;
    public Parcelable parcelable;
    public int integer;

    public String readString() {
        return string;
    }

    public <T> T readParcelable(ClassLoader l, Class<T> c) {
        return c.cast(parcelable);
    }

    public int readInt() {
        return integer;
    }

    public void writeString(String s) {
        string = s;
    }

    public void writeParcelable(Parcelable p, int flags) {
        parcelable = p;
    }

    public void writeInt(int i) {
        integer = i;
    }
}

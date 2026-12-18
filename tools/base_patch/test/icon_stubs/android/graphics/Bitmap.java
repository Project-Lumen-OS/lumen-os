// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

import android.os.Parcel;
import android.os.Parcelable;

/** Host stub with the framework's size check (Bitmap.checkWidthHeight: "width and height must be > 0"). */
public final class Bitmap implements Parcelable {
    public enum Config { ARGB_8888 }

    public final int width, height;
    public final boolean scaled;
    public boolean recycled;

    private Bitmap(int w, int h, boolean scaled) {
        this.width = w;
        this.height = h;
        this.scaled = scaled;
    }

    public static Bitmap createBitmap(int w, int h, Config c) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("width and height must be > 0");
        return new Bitmap(w, h, false);
    }

    public static Bitmap createScaledBitmap(Bitmap src, int w, int h, boolean filter) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("width and height must be > 0");
        return new Bitmap(w, h, true);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void recycle() {
        recycled = true;
    }

    @Override public int describeContents() {
        return 0;
    }

    @Override public void writeToParcel(Parcel p, int flags) {
    }
}

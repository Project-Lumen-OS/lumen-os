// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

/** Host stub. */
public final class Rect {
    public int left, top, right, bottom;

    public Rect() {
    }

    public Rect(int l, int t, int r, int b) {
        left = l;
        top = t;
        right = r;
        bottom = b;
    }

    @Override public String toString() {
        return "[" + left + "," + top + "," + right + "," + bottom + "]";
    }
}

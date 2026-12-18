// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics.drawable;

import android.graphics.Canvas;
import android.graphics.Rect;

/** Host stub: a drawable of a given intrinsic size that records where it was drawn. */
public class Drawable {
    public int intrinsicW, intrinsicH;
    private final Rect bounds = new Rect();
    /** The bounds at each draw, in order. */
    public final StringBuilder drawn = new StringBuilder();

    public int getIntrinsicWidth() {
        return intrinsicW;
    }

    public int getIntrinsicHeight() {
        return intrinsicH;
    }

    public final Rect copyBounds() {
        return new Rect(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    public void setBounds(int l, int t, int r, int b) {
        bounds.left = l;
        bounds.top = t;
        bounds.right = r;
        bounds.bottom = b;
    }

    public void setBounds(Rect r) {
        setBounds(r.left, r.top, r.right, r.bottom);
    }

    public void draw(Canvas c) {
        drawn.append(drawn.length() == 0 ? "" : " ").append(bounds);
    }
}

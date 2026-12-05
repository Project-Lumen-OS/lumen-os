// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics.drawable;

import android.graphics.Canvas;

/** Host stub: bounds, tint and draw. */
public abstract class Drawable {
    protected int left, top, right, bottom;
    /** the colour given by setTint, 0 = none (Android: the tint list replaces the drawable's own colours) */
    protected int tint;

    public void setBounds(int l, int t, int r, int b) { left = l; top = t; right = r; bottom = b; }

    public Drawable mutate() { return this; }

    public void setTint(int color) { tint = color; }

    public abstract void draw(Canvas c);
}

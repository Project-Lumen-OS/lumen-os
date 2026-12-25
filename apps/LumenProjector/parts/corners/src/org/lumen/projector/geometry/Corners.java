// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.menu.PictureSpot;

/**
 * The four corners of the picture (top left, top right, bottom right, bottom left) on the panel of the projector, in the
 * pixels that its vendor counts. An adapter may extend it with the form its vendor sends; {@link #copy} keeps that kind.
 */
public class Corners {
    public static final int TL = 0, TR = 1, BR = 2, BL = 3;

    /** The panel. A vendor may report the edge itself (x = width), never more. */
    public final int width, height;
    /** The last place that a key can move a corner to. */
    public final int lastX, lastY;

    private final int[] x = new int[4], y = new int[4];

    public Corners(int width, int height, int lastX, int lastY) {
        this.width = width;
        this.height = height;
        this.lastX = lastX;
        this.lastY = lastY;
    }

    public final int x(int corner) { return x[corner]; }

    public final int y(int corner) { return y[corner]; }

    /** Refuses a corner outside of the panel. */
    public Corners set(int corner, int px, int py) {
        if (corner < 0 || corner > 3) throw new IllegalArgumentException("corner " + corner);
        check("x", px, width);
        check("y", py, height);
        x[corner] = px;
        y[corner] = py;
        return this;
    }

    private static void check(String what, int v, int max) {
        if (v < 0 || v > max) throw new IllegalArgumentException(what + " " + v + " not in 0.." + max);
    }

    public Corners copy() {
        Corners c = blank();
        System.arraycopy(x, 0, c.x, 0, 4);
        System.arraycopy(y, 0, c.y, 0, 4);
        return c;
    }

    /** An empty set of the same kind. */
    protected Corners blank() { return new Corners(width, height, lastX, lastY); }

    /** What the vendor reported for this set, for the log; "-" for a set made here. */
    public String raw() { return "-"; }

    /** No corner is further than {@code tolerance} pixels from the one of {@code other}. */
    public final boolean near(Corners other, int tolerance) {
        for (int c = 0; c < 4; c++) {
            if (Math.abs(x[c] - other.x[c]) > tolerance || Math.abs(y[c] - other.y[c]) > tolerance) return false;
        }
        return true;
    }

    /** Each corner is on its side of the others, and the picture bends inwards nowhere. A vendor that counts the corners in another order fails here. */
    public final boolean plausible() {
        if (x[TL] >= x[TR] || x[BL] >= x[BR] || y[TL] >= y[BL] || y[TR] >= y[BR]) return false;
        for (int a = 0; a < 4; a++) {
            int b = (a + 1) % 4, c = (a + 2) % 4;
            if ((long) (x[b] - x[a]) * (y[c] - y[b]) - (long) (y[b] - y[a]) * (x[c] - x[b]) <= 0) return false;
        }
        return true;
    }

    /**
     * The picture in its panel, for the screen that moves it: {@code c} null = the corners were not read; {@code checks} are the
     * vendor's answers for up, down, left and right, 0 = it can go that way.
     */
    public static PictureSpot spot(Corners c, int[] checks) {
        int[] xy = new int[8];
        for (int i = 0; c != null && i < 4; i++) {
            xy[2 * i] = c.x[i];
            xy[2 * i + 1] = c.y[i];
        }
        int ways = PictureSpot.ways(checks[0], checks[1], checks[2], checks[3]);
        return c == null ? PictureSpot.UNKNOWN.withWays(ways) : PictureSpot.of(xy, c.width, c.height, ways);
    }

    @Override public String toString() {
        return getClass().getSimpleName() + "{TL " + x[TL] + "," + y[TL] + " TR " + x[TR] + "," + y[TR]
                + " BR " + x[BR] + "," + y[BR] + " BL " + x[BL] + "," + y[BL] + "}";
    }
}

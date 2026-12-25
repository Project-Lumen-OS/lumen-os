// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * Where the picture stands inside the projector's panel, for the shift pad of the zoom and shift screen. The corners
 * are the vendor's own (getCorrectKeystoneFullPiont mode 0, 186 on the Z9X: the four corners of the picture in panel
 * pixels, 3840 x 2160; stock PtzViewModel reads the same at open and close), so the pad shows the picture where it
 * really is: smaller than the panel after the digital zoom or a keystone, moved by the digital shift. The ways the
 * picture can still go are the stock four way check (PtzViewModel.refresh: 141 translationKst(dir, true) per
 * direction, 0 = possible, -1 = at the edge), shown as lit or dimmed arrows. Pure Java: any adapter reads, the shared
 * view draws. Stock itself draws its pad frame in the middle whatever the shift (the design notes
 * section 4); this is the Lumen addition the user asked for: seeing the free pixels and where the picture sits in them.
 */
public final class PictureSpot {
    /** Ways the picture can still move (bits of {@link #ways()}). */
    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, ALL = UP | DOWN | LEFT | RIGHT;
    /** Corner order of {@link #of}: top left, top right, bottom right, bottom left (KstPoint TL TR BR BL). */
    public static final int TL = 0, TR = 1, BR = 2, BL = 3;
    /** Below this share of the panel a corner set is no picture (a broken read): the spot stays unknown. */
    static final float MIN_FILL = 0.05f;
    /** A picture covering this share of the panel or more fills it: there are no free pixels to move into. */
    static final float FULL = 0.995f;

    private final float[] xy;
    private final int ways;

    private PictureSpot(float[] xy, int ways) {
        this.xy = xy;
        this.ways = ways & ALL;
    }

    /** No corners known yet (or the read made no sense); the ways still count. */
    public static final PictureSpot UNKNOWN = new PictureSpot(null, 0);

    /**
     * From the vendor's corners in panel pixels {TLx, TLy, TRx, TRy, BRx, BRy, BLx, BLy}: each corner held to the
     * panel, the set refused (unknown) when it is not 8 numbers, a corner lies outside the panel, the panel size is
     * not positive or the four corners do not make a picture (a crossed or a tiny shape).
     */
    public static PictureSpot of(int[] corners, int panelW, int panelH, int ways) {
        if (corners == null || corners.length != 8 || panelW <= 0 || panelH <= 0) return new PictureSpot(null, ways);
        float[] n = new float[8];
        for (int i = 0; i < 8; i++) {
            int lim = i % 2 == 0 ? panelW : panelH;
            if (corners[i] < 0 || corners[i] > lim) return new PictureSpot(null, ways);
            n[i] = corners[i] / (float) lim;
        }
        if (!convex(n) || area(n) < MIN_FILL) return new PictureSpot(null, ways);
        return new PictureSpot(n, ways);
    }

    /** The ways from the four stock checks, each 0 = possible (any other answer = at the edge or refused). */
    public static int ways(int up, int down, int left, int right) {
        return (up == 0 ? UP : 0) | (down == 0 ? DOWN : 0) | (left == 0 ? LEFT : 0) | (right == 0 ? RIGHT : 0);
    }

    /** The same corners with other ways (the checks run after the corners are read). */
    public PictureSpot withWays(int newWays) { return new PictureSpot(xy, newWays); }

    public boolean known() { return xy != null; }

    /** Both are known and the picture stands where it stood. */
    public boolean samePlace(PictureSpot o) { return xy != null && java.util.Arrays.equals(xy, o.xy); }

    public int ways() { return ways; }

    public boolean can(int way) { return (ways & way) == way; }

    /** A corner as a share of the panel, 0..1 (x of TL is 0 at the panel's left edge); NaN when unknown. */
    public float x(int corner) { return xy == null ? Float.NaN : xy[corner * 2]; }

    public float y(int corner) { return xy == null ? Float.NaN : xy[corner * 2 + 1]; }

    /** Share of the panel the picture covers, 0..1; 1 when unknown (nothing to show as free). */
    public float fill() { return xy == null ? 1f : area(xy); }

    /** True when the picture covers the whole panel (or nothing is known): no free pixels to move into. */
    public boolean full() { return fill() >= FULL; }

    /** Shoelace area of the quad in panel shares. */
    static float area(float[] n) {
        float s = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            s += n[i * 2] * n[j * 2 + 1] - n[j * 2] * n[i * 2 + 1];
        }
        return Math.abs(s) / 2f;
    }

    /** The corners in TL TR BR BL order turn the same way at every corner (no crossed or folded shape). */
    static boolean convex(float[] n) {
        int sign = 0;
        for (int i = 0; i < 4; i++) {
            float ax = n[((i + 1) % 4) * 2] - n[i * 2], ay = n[((i + 1) % 4) * 2 + 1] - n[i * 2 + 1];
            float bx = n[((i + 2) % 4) * 2] - n[((i + 1) % 4) * 2], by = n[((i + 2) % 4) * 2 + 1] - n[((i + 1) % 4) * 2 + 1];
            float cross = ax * by - ay * bx;
            int s = cross > 0 ? 1 : cross < 0 ? -1 : 0;
            if (s == 0) return false;
            if (sign == 0) sign = s;
            else if (s != sign) return false;
        }
        return true;
    }
}

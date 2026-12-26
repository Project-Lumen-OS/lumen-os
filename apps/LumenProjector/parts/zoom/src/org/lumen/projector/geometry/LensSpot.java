// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * Where the lens shift stands, which way it can still go and whether it moves: only what the vendor answered. The
 * position are its two reads (ProjectorFocusManager 98 getTiltShiftMovePositionPercentage, orientation 0 horizontal and 1
 * vertical) by the rule of the stock newsettings DisplacementUtils, the model the stock shift page draws
 * (DisplacementCell): each read is "a,b", the two side fractions 0..1 (absolute values); which one is the right / up side
 * depends on how the projector is put (desk = stock isPositiveDirection, put mode 0 or 2). An answer that is missing or
 * makes no sense is unknown, never the centre. Pure Java: any device adapter reads, the shared view draws.
 */
public final class LensSpot {
    /** A side at or beyond this fraction is the end of the travel: its arrow is shown spent (stock arrow tint off). */
    static final float END = 0.99f;
    /** A little more than the whole travel is still the end; from here on the number is no fraction (a percent, a step). */
    static final float NO_FRACTION = 2f;

    /** What the vendor says of the motor (97 getTiltShiftMoveStatus). */
    public enum Motion { RESTS, MOVES, UNKNOWN }

    /** -1 (left end) .. 1 (right end), -1 (bottom) .. 1 (top); NaN when the position is unknown. */
    public final float x, y;
    public final Motion motion;

    private LensSpot(float x, float y, Motion motion) {
        this.x = x;
        this.y = y;
        this.motion = motion;
    }

    /** Nothing was read yet, or the vendor answered nothing usable. */
    public static final LensSpot UNKNOWN = new LensSpot(Float.NaN, Float.NaN, Motion.UNKNOWN);

    /**
     * Stock DisplacementUtils: getXPlusOffset = h[desk ? 1 : 0], getXMinusOffset = h[desk ? 0 : 1], getYPlusOffset =
     * v[desk ? 0 : 1], getYMinusOffset = v[desk ? 1 : 0]; DisplacementCell.initRectangle: plus when it is above 0, else
     * minus the other side.
     */
    public static LensSpot of(String horizontal, String vertical, int putMode, Motion motion) {
        float[] h = pair(horizontal), v = pair(vertical);
        if (h == null || v == null) return UNKNOWN.with(motion);
        boolean desk = putMode == 0 || putMode == 2;
        float xPlus = h[desk ? 1 : 0], xMinus = h[desk ? 0 : 1];
        float yPlus = v[desk ? 0 : 1], yMinus = v[desk ? 1 : 0];
        return new LensSpot(xPlus > 0 ? xPlus : 0f - xMinus, yPlus > 0 ? yPlus : 0f - yMinus, motion);
    }

    /** Both axes in one word, null = this axis did not answer. */
    public static Motion motion(Boolean horizontal, Boolean vertical) {
        if (Boolean.TRUE.equals(horizontal) || Boolean.TRUE.equals(vertical)) return Motion.MOVES;
        return horizontal == null || vertical == null ? Motion.UNKNOWN : Motion.RESTS;
    }

    public LensSpot with(Motion m) { return m == motion ? this : new LensSpot(x, y, m); }

    /** The position is known. */
    public boolean known() { return !Float.isNaN(x) && !Float.isNaN(y); }

    public boolean moves() { return motion == Motion.MOVES; }

    public boolean atRight() { return known() && x >= END; }

    public boolean atLeft() { return known() && x <= -END; }

    public boolean atTop() { return known() && y >= END; }

    public boolean atBottom() { return known() && y <= -END; }

    /** At one of the four ends. */
    public boolean atEnd() { return atRight() || atLeft() || atTop() || atBottom(); }

    /** The same position, or both unknown. */
    public boolean samePlace(LensSpot o) { return Float.compare(x, o.x) == 0 && Float.compare(y, o.y) == 0; }

    /** Stock split(",") + abs(parseFloat) of two fractions, each held to 0..1; null when it is not that. */
    static float[] pair(String s) {
        if (s == null) return null;
        String[] p = s.trim().split(",");
        if (p.length != 2) return null;
        float[] f = new float[2];
        for (int i = 0; i < 2; i++) {
            try {
                f[i] = Math.abs(Float.parseFloat(p[i].trim()));
            } catch (NumberFormatException e) {
                return null;
            }
            if (Float.isNaN(f[i]) || f[i] >= NO_FRACTION) return null;
            f[i] = Math.min(1f, f[i]);
        }
        return f;
    }
}

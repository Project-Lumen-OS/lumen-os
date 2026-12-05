// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The manual four-corner keystone of the stock X50 (plain Java, host-tested), copied from newsettings
 * keystone/KeyStoneManager (coordinatesValue, handleOrientation, handleVertical, setCorrectKeystoneExs) and
 * keystone/view/keystone/KeyStoneWind.setCorrectKeystone:
 *  - the corners live in the 9 x 9 KeyStoneFullCoordinates grid (middle DisplayManagerWrapper: point (i, j) = index
 *    i * 9 + j of the 81 KstPoint points); in the four-point mode (kstMode 0) the focus points 0, 1, 2, 3 are the grid
 *    cells [0][0], [0][1], [1][1], [1][0] (stock arrow directions 0, 2, 4, 6: clockwise from the top left);
 *  - DPAD_UP / DOWN move the focused corner by -1 / +1 times TRAPEZOIDADJUST_Y_2, LEFT / RIGHT by -1 / +1 times
 *    TRAPEZOIDADJUST_X_2, rounded like Kotlin roundToInt; the X50 feature.xml has no user_manu_keystone_step_x / _y,
 *    so the stock defaults 6.0 and 3.375 apply;
 *  - OK moves the focus to the next corner (KeyStoneWind.onKeyEnter, modulo 4).
 */
final class Keystone {
    private Keystone() {}

    static final int MODE_FOUR_POINT = 0;
    static final int POINTS = 81;
    static final float STEP_X = 6.0f;
    static final float STEP_Y = 3.375f;
    /** Grid index of focus point 0..3 in the four-point mode. */
    static final int[] CORNER = {0, 1, 10, 9};

    static final class Grid {
        final int mode;
        final int[] x = new int[POINTS];
        final int[] y = new int[POINTS];

        Grid(int mode) {
            this.mode = mode;
        }

        Grid copy() {
            Grid g = new Grid(mode);
            System.arraycopy(x, 0, g.x, 0, POINTS);
            System.arraycopy(y, 0, g.y, 0, POINTS);
            return g;
        }
    }

    static void requireFourPoint(Grid g) {
        if (g == null || g.mode != MODE_FOUR_POINT) throw new IllegalArgumentException("not a four-point keystone grid");
    }

    /** The corner moved one stock step; the other 80 points unchanged. */
    static Grid move(Grid g, int corner, KeystoneDir d) {
        requireFourPoint(g);
        if (corner < 0 || corner > 3) throw new IllegalArgumentException("corner " + corner);
        Grid n = g.copy();
        int i = CORNER[corner];
        switch (d) {
            case UP: n.y[i] = Math.round(n.y[i] + (-1 * STEP_Y)); break;
            case DOWN: n.y[i] = Math.round(n.y[i] + (1 * STEP_Y)); break;
            case LEFT: n.x[i] = Math.round(n.x[i] + (-1 * STEP_X)); break;
            case RIGHT: n.x[i] = Math.round(n.x[i] + (1 * STEP_X)); break;
            default: throw new IllegalArgumentException(String.valueOf(d));
        }
        return n;
    }

    static int next(int corner) {
        return (corner + 1) % 4;
    }
}

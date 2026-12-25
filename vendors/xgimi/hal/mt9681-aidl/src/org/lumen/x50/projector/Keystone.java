// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The vendor's keystone grid on the MT9681 projectors (plain Java, host-tested), from newsettings keystone/KeyStoneManager: 9 x 9
 * points (KeyStoneFullCoordinates; middle DisplayManagerWrapper: point (i, j) = index i * 9 + j of the 81 KstPoint points). In the
 * four point mode (kstMode 0) the corners 0, 1, 2, 3 are the cells [0][0], [0][1], [1][1], [1][0], clockwise from the top left.
 */
final class Keystone {
    private Keystone() {}

    static final int MODE_FOUR_POINT = 0;
    static final int POINTS = 81;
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

    /** x, y of the four corners (CORNER order: top left, top right, bottom right, bottom left), null outside the four-point mode. */
    static int[] corners(Grid g) {
        if (g == null || g.mode != MODE_FOUR_POINT) return null;
        int[] c = new int[8];
        for (int i = 0; i < 4; i++) {
            c[2 * i] = g.x[CORNER[i]];
            c[2 * i + 1] = g.y[CORNER[i]];
        }
        return c;
    }
}

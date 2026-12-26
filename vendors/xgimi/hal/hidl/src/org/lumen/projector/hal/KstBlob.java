// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;

import org.lumen.projector.geometry.Corners;

/**
 * The four corners of the keystone as IGmpf 150, 185 and 186 carry them: xgimi.hardware.gmpf@1.0::IDisplayType::KstPoint, 326 bytes in one buffer (BpHwGmpf
 * _hidl_correctKeystoneFullPiont and checkTrapezoidCoordinate write 0x146 of them, on the Z9X, the RS 20 and the Play 6).
 *
 * <pre>
 * offset 0   u8  kstMode      0 = four points, 1 = eight points in a grid of 3 x 3
 * offset 2   pointData[9][9]  each {int16 S16X; int16 S16Y}, a row is 36 bytes: point [r][c] at 2 + r * 36 + c * 4
 * </pre>
 *
 * In mode 0 the corners are [0][0] top left, [0][1] top right, [1][1] bottom right and [1][0] bottom left. Every other point, such as [0][2] and [2][0] of the
 * eight point mode, is sent as 0 and only written to the log of a read. In which space the points lie says the class of each panel.
 */
final class KstBlob {
    static final int SIZE = 326, FOUR_POINTS = 0;
    private static final int POINTS = 2, ROW = 36, POINT = 4;
    /** Where the corners TL, TR, BR, BL are in the grid. */
    private static final int[][] CORNERS = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
    private static final int[][] LOGGED = {{0, 0}, {0, 1}, {1, 1}, {1, 0}, {0, 2}, {2, 0}};

    private KstBlob() {}

    private static long at(int[] cell) { return POINTS + cell[0] * ROW + cell[1] * POINT; }

    static HwBlob of(Corners corners) {
        HwBlob b = new HwBlob(SIZE);
        b.putInt8Array(0, new byte[SIZE]);
        b.putInt8(0, (byte) FOUR_POINTS);
        for (int c = 0; c < CORNERS.length; c++) {
            b.putInt16(at(CORNERS[c]), (short) corners.x(c));
            b.putInt16(at(CORNERS[c]) + 2, (short) corners.y(c));
        }
        return b;
    }

    /** Sets the corners of {@code into} and answers {@link #raw}. A corner outside of its panel throws, with the raw values, so that a log settles the space. */
    static String read(HwBlob b, Corners into) {
        try {
            for (int c = 0; c < CORNERS.length; c++) into.set(c, b.getInt16(at(CORNERS[c])), b.getInt16(at(CORNERS[c]) + 2));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage() + "; raw " + raw(b), e);
        }
        return raw(b);
    }

    /** The mode, the corners and the two points that only the eight point mode has. */
    private static String raw(HwBlob b) {
        StringBuilder s = new StringBuilder("mode=").append(b.getInt8(0));
        for (int[] cell : LOGGED) {
            s.append(" [").append(cell[0]).append("][").append(cell[1]).append("]=").append(b.getInt16(at(cell))).append(',').append(b.getInt16(at(cell) + 2));
        }
        return s.toString();
    }
}

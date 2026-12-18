// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * The vectorscope of a feed frame: every sample of the 80 x 45 Cb, Cr planes as a point, Cb to the right and Cr up,
 * the circle of {@link #RADIUS} pixels = a chroma of 0.5, on a {@link #SIZE} square plot. The feed's chroma is BT.709
 * of the captured R', G', B'; a BT.2020 view decodes each sample with the Y' of its 2 x 2 block and encodes it again
 * with BT.2020, so the points sit where a BT.2020 signal's own Cb, Cr put them. The graticule: the targets of the 75 %
 * colour bars (red, yellow, green, cyan, blue, magenta) of the chosen encoding, the centre, and the skin tone line
 * ({@link #SKIN_DEGREES}, the I axis between red and yellow where skin of every complexion lies). Plain Java.
 */
public final class Vectorscope {
    public static final int SIZE = 128, RADIUS = 60;
    /** A plot pixel's samples that make it full: one sixty-fourth of the samples. */
    public static final int SAT = 64;
    /** The skin tone line, degrees counter-clockwise from +Cb. */
    public static final double SKIN_DEGREES = 123.0;
    /** The level of the colour bars the targets mark. */
    public static final double BARS = 0.75;
    /** The bars in vectorscope order: red, yellow, green, cyan, blue, magenta (R', G', B' at 1). */
    static final int[][] BAR_RGB = {{1, 0, 0}, {1, 1, 0}, {0, 1, 0}, {0, 1, 1}, {0, 0, 1}, {1, 0, 1}};
    /** Half side of a target box. */
    public static final int TARGET = 3;

    private Vectorscope() {}

    /** The plot column of a Cb (-0.5..0.5). */
    public static int x(double cb) { return (int) Math.round((SIZE - 1) / 2.0 + cb / 0.5 * RADIUS); }

    /** The plot row of a Cr (-0.5..0.5), up = positive. */
    public static int y(double cr) { return (int) Math.round((SIZE - 1) / 2.0 - cr / 0.5 * RADIUS); }

    /** Cb, Cr of the 75 % bar {@code i} (BAR_RGB order) in {@code m}. */
    public static double[] target(Matrix m, int i) {
        int[] c = BAR_RGB[i];
        double[] e = m.encode(BARS * c[0], BARS * c[1], BARS * c[2]);
        return new double[] {e[1], e[2]};
    }

    /** The vectorscope of a frame in encoding {@code m}, null without the chroma planes. */
    public static Plot of(Feed f, Matrix m) {
        if (f == null || f.cb == null || f.cr == null) return null;
        int cw = f.fw / 2, ch = f.fh / 2;
        boolean other = m != Matrix.BT709;
        if (other && f.luma == null) return null;
        Plot p = new Plot(SIZE, SIZE);
        int[] counts = new int[SIZE * SIZE];
        for (int j = 0; j < ch; j++) {
            for (int i = 0; i < cw; i++) {
                int k = j * cw + i;
                double cb = Feed.chroma(f.cb[k]), cr = Feed.chroma(f.cr[k]);
                if (other) {
                    double[] rgb = Matrix.BT709.decode(block(f, 2 * i, 2 * j), cb, cr);
                    double[] e = m.encode(rgb[0], rgb[1], rgb[2]);
                    cb = e[1];
                    cr = e[2];
                }
                int x = x(cb), y = y(cr);
                if (x >= 0 && y >= 0 && x < SIZE && y < SIZE) counts[y * SIZE + x]++;
            }
        }
        graticule(p, m);
        p.trace(counts, cw * ch, SAT);
        return p;
    }

    /** The mean Y' (0..1) of the 2 x 2 luma block at {@code (x, y)}. */
    static double block(Feed f, int x, int y) {
        int s = 0, n = 0;
        for (int dy = 0; dy < 2 && y + dy < f.fh; dy++) {
            for (int dx = 0; dx < 2 && x + dx < f.fw; dx++) {
                s += f.luma[(y + dy) * f.fw + x + dx] & 0xff;
                n++;
            }
        }
        return n == 0 ? 0 : s / (255.0 * n);
    }

    /** The targets of {@code m}, the centre and the skin tone line. */
    public static void graticule(Plot p, Matrix m) {
        for (int i = 0; i < BAR_RGB.length; i++) {
            double[] t = target(m, i);
            p.box(x(t[0]), y(t[1]), TARGET, Plot.MARK);
        }
        int c = (SIZE - 1) / 2;
        for (int d = -2; d <= 2; d++) {
            p.dot(c + d, c, Plot.LINE);
            p.dot(c, c + d, Plot.LINE);
        }
        p.ray((SIZE - 1) / 2.0, (SIZE - 1) / 2.0, SKIN_DEGREES, RADIUS, Plot.LINE);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;

/**
 * What the option "Dynamic laser (beta)" ({@link DynamicLight}) reads of one captured frame, in one pass over the same
 * RGBA8888 buffer the frame capture fills for Full frame to black (one capture, no second one): the rows of the black
 * bars (letterbox, at most {@link #MAX_BAR_PERMILLE} each side), and over the picture between them, without its bottom band where subtitles sit, the luma histogram,
 * the mean and the bright end (the luma that only {@link #HIGH_PERMILLE} per mille of the pixels exceed). Luma is
 * BT.709 on the 8-bit codes, (54 R + 183 G + 19 B) / 256. Plain Java, host tests feed it buffers.
 */
public final class FrameStats {
    /** Bins of the luma histogram (8 codes each). */
    public static final int BINS = 32;
    /** The bright end: the luma code that this many per mille of the scene's pixels exceed. */
    public static final int HIGH_PERMILLE = 10;
    /** A black bar is at most this share of the height on each side (2.76:1 in 16:9 is 18 %): a dark picture below
     *  the bars stays picture. */
    public static final int MAX_BAR_PERMILLE = 300;

    /** Mean luma of the scene area, 0..255. */
    public final int mean;
    /** The bright end of the scene area, 0..255. */
    public final int high;
    /** The first and the last row of the picture between the black bars (the whole frame when it has none). */
    public final int top, bottom;
    /** Scene pixels per bin; {@link #pixels} in total. */
    public final int[] hist;
    public final int pixels;

    FrameStats(int mean, int high, int top, int bottom, int[] hist, int pixels) {
        this.mean = mean;
        this.high = high;
        this.top = top;
        this.bottom = bottom;
        this.hist = hist;
        this.pixels = pixels;
    }

    /**
     * The level of the brightest {@code perTenThousand} parts per ten thousand of the scene (5 = 0.05 %, the bright area
     * a TITAN's DBLE counts, FenceMan's measurement): the middle code of the histogram bin where that share is reached
     * from the top, 0..255; 0 for an empty scene.
     */
    public int bright(int perTenThousand) {
        long need = Math.max(1L, (long) pixels * Math.max(0, perTenThousand) / 10000L);
        long n = 0;
        for (int b = BINS - 1; b >= 0; b--) {
            n += hist[b];
            if (n >= need) return b * 8 + 4;
        }
        return 0;
    }

    /** The stats as Lumen Core's "frames.stats" answers them (a Store module rebuilds them in its own process). */
    public static FrameStats values(int mean, int high, int top, int bottom, int[] hist, int pixels) {
        int[] h = new int[BINS];
        if (hist != null) System.arraycopy(hist, 0, h, 0, Math.min(BINS, hist.length));
        return new FrameStats(mean, high, top, bottom, h, pixels);
    }

    /** One frame for host tests: a flat picture of one luma code over {@code rows} rows. */
    public static FrameStats flat(int luma, int rows) {
        int[] h = new int[BINS];
        h[Math.max(0, Math.min(255, luma)) >> 3] = 1000;
        return new FrameStats(luma, luma, 0, rows - 1, h, 1000);
    }

    /** The luma of one little endian RGBA8888 pixel (R in the low byte). */
    static int luma(int px) {
        return (54 * (px & 0xff) + 183 * ((px >>> 8) & 0xff) + 19 * ((px >>> 16) & 0xff)) >> 8;
    }

    /**
     * The stats of {@code w} x {@code h} pixels, {@code pitch} bytes a row. A row is a bar when no pixel of it is above
     * {@code barLuma}; bars are counted from the top and the bottom edge only (a dark row inside the picture is
     * picture). The bottom {@code subtitlePermille} of the picture between the bars is left out of the scene (a subtitle
     * must not raise the light of a dark scene). A frame that is bars from edge to edge is a black scene (mean 0).
     */
    public static FrameStats of(ByteBuffer b, int w, int h, int pitch, int barLuma, int subtitlePermille) {
        int top = 0;
        while (top < h && barRow(b, w, top, pitch, barLuma)) top++;
        if (top == h) return new FrameStats(0, 0, 0, h - 1, emptyBlack(w * h), w * h);
        int maxBar = (int) ((long) h * MAX_BAR_PERMILLE / 1000);
        top = Math.min(top, maxBar);                       // a dark picture under its bars is picture, not bar
        int bottom = h - 1;
        while (bottom > top && h - 1 - bottom < maxBar && barRow(b, w, bottom, pitch, barLuma)) bottom--;
        int rows = bottom - top + 1;
        int sceneBottom = bottom - (int) ((long) rows * Math.max(0, Math.min(500, subtitlePermille)) / 1000);
        if (sceneBottom < top) sceneBottom = top;
        int[] hist = new int[BINS];
        int[] codes = new int[256];
        long sum = 0;
        int n = 0;
        for (int y = top; y <= sceneBottom; y++) {
            int row = y * pitch;
            for (int x = 0; x < w; x++) {
                int l = luma(b.getInt(row + x * 4));
                codes[l]++;
                sum += l;
                n++;
            }
        }
        for (int c = 0; c < 256; c++) hist[c >> 3] += codes[c];
        int above = (int) ((long) n * HIGH_PERMILLE / 1000), seen = 0, high = 0;
        for (int c = 255; c >= 0; c--) {
            seen += codes[c];
            if (seen > above) {
                high = c;
                break;
            }
        }
        return new FrameStats(n == 0 ? 0 : (int) (sum / n), high, top, bottom, hist, n);
    }

    private static int[] emptyBlack(int n) {
        int[] h = new int[BINS];
        h[0] = n;
        return h;
    }

    private static boolean barRow(ByteBuffer b, int w, int y, int pitch, int barLuma) {
        int row = y * pitch;
        for (int x = 0; x < w; x++) if (luma(b.getInt(row + x * 4)) > barLuma) return false;
        return true;
    }

    /**
     * How different two frames' scenes are, 0 (the same histogram) .. 1000 (nothing in common): half the L1 distance
     * of the normalised histograms. A cut between two shots is far, a pan or a fade is near.
     */
    public int distance(FrameStats o) {
        if (o == null || pixels == 0 || o.pixels == 0) return 1000;
        long d = 0;
        for (int i = 0; i < BINS; i++) {
            long a = (long) hist[i] * 1_000_000 / pixels, c = (long) o.hist[i] * 1_000_000 / o.pixels;
            d += Math.abs(a - c);
        }
        return (int) Math.min(1000, d / 2000);
    }
}

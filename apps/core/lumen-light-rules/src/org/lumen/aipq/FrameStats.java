// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * What the light rules read of one captured frame, in ONE pass over the RGBA8888 buffer the frame capture fills (one
 * capture for every rule, no second pass): the rows of the black bars (letterbox, at most {@link #MAX_BAR_PERMILLE}
 * each side); over the picture between them without its bottom band where subtitles sit (the scene), the luma
 * histogram, the mean and the bright end (the luma that only {@link #HIGH_PERMILLE} per mille of the pixels exceed),
 * Dynamic laser's numbers; over the whole picture between the bars, subtitles included (what the projector's own
 * dynamic black sees), the peak and the white count of the dynamic black model (below); and, when asked, the lit
 * pixels of Turn off light on black frames. Luma is BT.709 on the 8-bit codes, (54 R + 183 G + 19 B) / 256. Plain
 * Java, host tests feed it buffers.
 *
 * <p>The dynamic black model (ClipGuard by FenceMan, GPL module clipguard of lumen-modules, his meter measurements in
 * ClipGuard.h 2.46.0 .. 2.60.0): the dynamic black goes by the brightest area of the picture, whatever its colour, so
 * {@link #peak} is the level of the brightest {@link #PEAK_AREA} parts per ten thousand by each pixel's brightest
 * channel (his measure pass: the largest of R, G and B), exact to the code; and it counts a tiny near-white light too
 * (his 2.49.0 diffuser test), so {@link #white} counts the pixels whose brightest channel is {@link #WHITE_MIN} or
 * more and that are not warm (red minus blue at most a tenth of red: his kDbleWhiteWarm 0.1; red and orange lights
 * were not counted). The rule that uses them lives in the module; Core only counts.
 */
public final class FrameStats {
    /** Bins of the luma histogram (8 codes each). */
    public static final int BINS = 32;
    /** The bright end: the luma code that this many per mille of the scene's pixels exceed. */
    public static final int HIGH_PERMILLE = 10;
    /** A black bar is at most this share of the height on each side (2.76:1 in 16:9 is 18 %): a dark picture below
     *  the bars stays picture. */
    public static final int MAX_BAR_PERMILLE = 300;
    /** The bright area the dynamic black goes by: 5 parts per ten thousand (0.05 %, kDbleArea 0.0005). */
    public static final int PEAK_AREA = 5;
    /** A near-white pixel: its brightest channel at this code or more (kDbleWhiteMin 250 / 255). */
    public static final int WHITE_MIN = 250;
    /** Not warm: red minus blue at most this many tenths of red (kDbleWhiteWarm 0.1). */
    public static final int WHITE_WARM_TENTHS = 1;
    /** {@link #lit} of a pass that counted no lit pixels. */
    public static final int NO_LIT = Integer.MIN_VALUE;

    /** Mean luma of the scene area, 0..255. */
    public final int mean;
    /** The bright end of the scene area, 0..255. */
    public final int high;
    /** The first and the last row of the picture between the black bars (the whole frame when it has none). */
    public final int top, bottom;
    /** Scene pixels per bin; {@link #pixels} in total. */
    public final int[] hist;
    public final int pixels;
    /** The level of the brightest {@link #PEAK_AREA} parts per ten thousand of the picture by the brightest channel. */
    public final int peak;
    /** The near-white, not warm pixels of the picture ({@link #WHITE_MIN}); {@link #area} pixels counted in all. */
    public final int white, area;
    /** The lit pixels of the whole frame as BlackFrame counts them ({@link #lit(ByteBuffer, int, int, int, int, int,
     *  int)}), {@link #NO_LIT} when not asked. */
    public final int lit;

    FrameStats(int mean, int high, int top, int bottom, int[] hist, int pixels) {
        this(mean, high, top, bottom, hist, pixels, 0, 0, pixels, NO_LIT);
    }

    FrameStats(int mean, int high, int top, int bottom, int[] hist, int pixels, int peak, int white, int area, int lit) {
        this.mean = mean;
        this.high = high;
        this.top = top;
        this.bottom = bottom;
        this.hist = hist;
        this.pixels = pixels;
        this.peak = peak;
        this.white = white;
        this.area = area;
        this.lit = lit;
    }

    /**
     * The level of the brightest {@code perTenThousand} parts per ten thousand of the scene by luma (the histogram's
     * resolution): the middle code of the histogram bin where that share is reached from the top, 0..255; 0 for an
     * empty scene. The dynamic black's own measure is {@link #peak}.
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

    /** One frame for host tests: a flat grey picture of one luma code over {@code rows} rows. */
    public static FrameStats flat(int luma, int rows) {
        int[] h = new int[BINS];
        int l = Math.max(0, Math.min(255, luma));
        h[l >> 3] = 1000;
        return new FrameStats(l, l, 0, rows - 1, h, 1000, l, l >= WHITE_MIN ? 1000 : 0, 1000, NO_LIT);
    }

    /** The luma of one little endian RGBA8888 pixel (R in the low byte). */
    static int luma(int px) {
        return (54 * (px & 0xff) + 183 * ((px >>> 8) & 0xff) + 19 * ((px >>> 16) & 0xff)) >> 8;
    }

    /** The stats of a frame without the lit count ({@link #scan}). */
    public static FrameStats of(ByteBuffer b, int w, int h, int pitch, int barLuma, int subtitlePermille) {
        return scan(b, w, h, pitch, barLuma, subtitlePermille, -1, 0, 0);
    }

    /** Only the lit count of a frame ({@link #scan}): Turn off light on black frames' measure. */
    public static int lit(ByteBuffer b, int w, int h, int pitch, int black, int noiseMax, int allow) {
        return scan(b, w, h, pitch, -1, 0, black, noiseMax, allow).lit;
    }

    /**
     * One pass over {@code w} x {@code h} little endian RGBA8888 pixels (R in the low byte), {@code pitch} bytes a row.
     *
     * <p>Stats ({@code barLuma} &gt;= 0): a row is a bar when no pixel of it is above {@code barLuma}; bars are counted
     * from the top and the bottom edge only (a dark row inside the picture is picture). The bottom
     * {@code subtitlePermille} of the picture between the bars is left out of the scene (a subtitle must not raise the
     * light of a dark scene) but not out of {@link #peak} and {@link #white} (the projector's dynamic black sees it). A
     * frame that is bars from edge to edge is a black scene (mean 0, peak 0).
     *
     * <p>Lit ({@code black} &gt;= 0), as BlackFrame's capture counts it: a pixel is lit when its brightest channel is
     * above {@code black}; in row order, a pixel above {@code noiseMax} makes the frame a picture
     * ({@link BlackFrame#PICTURE}) and more than {@code allow} lit pixels give {@code allow + 1}, whichever comes first.
     */
    public static FrameStats scan(ByteBuffer b, int w, int h, int pitch, int barLuma, int subtitlePermille, int black,
            int noiseMax, int allow) {
        boolean stats = barLuma >= 0, countLit = black >= 0;
        IntBuffer px = ints(b);
        int[] row = new int[w];
        int top = 0, bottom = h - 1, sceneBottom = h - 1;
        boolean allBars = false;
        if (stats) {
            while (top < h && barRow(px, row, w, top, pitch, barLuma)) top++;
            if (top == h) {
                allBars = true;
                top = 0;
            } else {
                int maxBar = (int) ((long) h * MAX_BAR_PERMILLE / 1000);
                top = Math.min(top, maxBar);                       // a dark picture under its bars is picture, not bar
                while (bottom > top && h - 1 - bottom < maxBar && barRow(px, row, w, bottom, pitch, barLuma)) bottom--;
                int rows = bottom - top + 1;
                sceneBottom = bottom - (int) ((long) rows * Math.max(0, Math.min(500, subtitlePermille)) / 1000);
                if (sceneBottom < top) sceneBottom = top;
            }
        }
        int[] codes = new int[256], brightest = new int[256];
        long sum = 0;
        int n = 0, white = 0, area = 0, lit = 0, litAnswer = NO_LIT;
        boolean decided = !countLit;
        for (int y = 0; y < h; y++) {
            boolean content = stats && !allBars && y >= top && y <= bottom;
            boolean scene = content && y <= sceneBottom;
            if (decided && !content) continue;
            load(px, row, w, y, pitch);
            for (int x = 0; x < w; x++) {
                int v = row[x];
                int r = v & 0xff, g = (v >>> 8) & 0xff, bl = (v >>> 16) & 0xff;
                int m = Math.max(r, Math.max(g, bl));
                if (!decided && m > black) {
                    if (m > noiseMax) {
                        litAnswer = BlackFrame.PICTURE;
                        decided = true;
                    } else if (++lit > allow) {
                        litAnswer = allow + 1;
                        decided = true;
                    }
                }
                if (!content) continue;
                brightest[m]++;
                if (m >= WHITE_MIN && 10 * (r - bl) <= WHITE_WARM_TENTHS * r) white++;
                if (scene) {
                    int l = (54 * r + 183 * g + 19 * bl) >> 8;
                    codes[l]++;
                    sum += l;
                    n++;
                }
            }
            if (content) area += w;
        }
        if (countLit && litAnswer == NO_LIT) litAnswer = lit;
        if (!stats) return new FrameStats(0, 0, 0, h - 1, new int[BINS], 0, 0, 0, 0, litAnswer);
        if (allBars) return new FrameStats(0, 0, 0, h - 1, emptyBlack(w * h), w * h, 0, 0, w * h, litAnswer);
        int[] hist = new int[BINS];
        for (int c = 0; c < 256; c++) hist[c >> 3] += codes[c];
        int above = (int) ((long) n * HIGH_PERMILLE / 1000), seen = 0, high = 0;
        for (int c = 255; c >= 0; c--) {
            seen += codes[c];
            if (seen > above) {
                high = c;
                break;
            }
        }
        return new FrameStats(n == 0 ? 0 : (int) (sum / n), high, top, bottom, hist, n, peakOf(brightest, area), white,
                area, litAnswer);
    }

    /** The brightest code whose area and above reaches {@link #PEAK_AREA} per ten thousand of {@code area}; 0 none. */
    static int peakOf(int[] brightest, int area) {
        if (area <= 0) return 0;
        long acc = 0;
        for (int c = 255; c > 0; c--) {
            acc += brightest[c];
            if (acc * 10000L >= (long) PEAK_AREA * area) return c;
        }
        return 0;
    }

    /** The buffer's pixels as little endian ints from its start (the capture's map, any position or order it has). */
    private static IntBuffer ints(ByteBuffer b) {
        ByteBuffer d = b.duplicate();
        d.clear();
        return d.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
    }

    /** Row {@code y} into {@code row}: a bulk read when the rows are int aligned, else pixel by pixel. */
    private static void load(IntBuffer px, int[] row, int w, int y, int pitch) {
        if ((pitch & 3) == 0) {
            px.position(y * (pitch >> 2));
            px.get(row, 0, w);
        } else {
            for (int x = 0; x < w; x++) row[x] = px.get((y * pitch + x * 4) >> 2);
        }
    }

    private static int[] emptyBlack(int n) {
        int[] h = new int[BINS];
        h[0] = n;
        return h;
    }

    private static boolean barRow(IntBuffer px, int[] row, int w, int y, int pitch, int barLuma) {
        load(px, row, w, y, pitch);
        for (int x = 0; x < w; x++) if (luma(row[x]) > barLuma) return false;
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

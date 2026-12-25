// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.nio.ByteBuffer;

/**
 * One frame of Core's analysis feed (Core API level 9, {@code frames.feed}
 * "Level 9"): the per-frame numbers every overlay shares, reduced ONCE from the one capture whoever asks (the picture
 * HUD, a waveform, a vectorscope, a brightness dashboard), so no overlay ever starts a capture of its own.
 *
 * <p>Y' is the BT.709 luma of the captured 8-bit R, G, B (the weights of FrameStats.luma), full range 0..255, over the
 * whole frame (bars included). {@link #apl} is the mean Y' in per mille of 255, {@link #p995} the lowest code at or
 * below which 99.5 % of the pixels lie, {@link #max} the highest code, {@link #peak} the level of the brightest
 * {@link #PEAK_AREA} parts per ten thousand by each pixel's brightest channel (what the dynamic black sees, the rule of
 * FrameStats.peak over the whole frame). The planes are box averages: {@link #luma}
 * {@link #W} x {@link #H}, {@link #cb} / {@link #cr} {@link #CW} x {@link #CH} (BT.709, 128 neutral). No full frame
 * leaves Core. Plain Java, one pass, any thread.
 */
public final class FrameFeed {
    /** The thumbnail planes (CoreProtocol.FEED_W x FEED_H, chroma half each way). */
    public static final int W = 160, H = 90, CW = W / 2, CH = H / 2;
    /** Y' codes of the histogram. */
    public static final int LEVELS = 256;
    /** The peak's area, parts per ten thousand (FrameStats.PEAK_AREA). */
    public static final int PEAK_AREA = 5;

    public final long seq;
    public final int[] hist;
    public final int max, apl, p995, peak, pixels;
    /** Null unless the planes were asked for ({@link #reduce} planes). */
    public final byte[] luma, cb, cr;

    private FrameFeed(long seq, int[] hist, int max, int apl, int p995, int peak, int pixels, byte[] luma, byte[] cb,
            byte[] cr) {
        this.seq = seq;
        this.hist = hist;
        this.max = max;
        this.apl = apl;
        this.p995 = p995;
        this.peak = peak;
        this.pixels = pixels;
        this.luma = luma;
        this.cb = cb;
        this.cr = cr;
    }

    /** The Y' of one little endian RGBA8888 pixel (R in the low byte), as FrameStats.luma. */
    static int luma(int r, int g, int b) {
        return (54 * r + 183 * g + 19 * b) >> 8;
    }

    /**
     * Reduces {@code w} x {@code h} little endian RGBA8888 pixels, {@code pitch} bytes a row. {@code planes}: also the
     * luma and chroma thumbnails (a waveform, a vectorscope); without them only the numbers (the HUD).
     */
    public static FrameFeed reduce(long seq, ByteBuffer b, int w, int h, int pitch, boolean planes) {
        if (w <= 0 || h <= 0 || pitch < w * 4) throw new IllegalArgumentException("frame " + w + "x" + h + " pitch " + pitch);
        int[] hist = new int[LEVELS], brightest = new int[LEVELS];
        long sum = 0;
        int max = 0;
        long[] ys = planes ? new long[W * H] : null, rs = null, gs = null, bs = null;
        int[] n = planes ? new int[W * H] : null, cn = null;
        if (planes) {
            rs = new long[CW * CH];
            gs = new long[CW * CH];
            bs = new long[CW * CH];
            cn = new int[CW * CH];
        }
        int base = b.position();
        for (int y = 0; y < h; y++) {
            int row = base + y * pitch;
            int ty = (int) ((long) y * H / h), cy = ty / 2;
            for (int x = 0; x < w; x++) {
                int i = row + x * 4;
                int r = b.get(i) & 0xff, g = b.get(i + 1) & 0xff, bl = b.get(i + 2) & 0xff;
                int v = luma(r, g, bl);
                hist[v]++;
                brightest[Math.max(r, Math.max(g, bl))]++;
                sum += v;
                max = Math.max(max, v);
                if (planes) {
                    int tx = (int) ((long) x * W / w), cell = ty * W + tx, c = cy * CW + tx / 2;
                    ys[cell] += v;
                    n[cell]++;
                    rs[c] += r;
                    gs[c] += g;
                    bs[c] += bl;
                    cn[c]++;
                }
            }
        }
        int pixels = w * h;
        int apl = (int) ((sum * 1000L + pixels * 255L / 2) / (pixels * 255L));
        int p995 = 0, peak = LEVELS - 1;                  // both sums reach every pixel, so both searches end
        for (long dark = hist[0]; dark * 1000L < pixels * 995L; dark += hist[p995]) p995++;
        for (long bright = brightest[peak]; bright * 10000L < (long) PEAK_AREA * pixels; bright += brightest[peak]) peak--;
        byte[] luma = null, cbs = null, crs = null;
        if (planes) {
            luma = new byte[W * H];
            for (int k = 0; k < luma.length; k++) luma[k] = (byte) (n[k] == 0 ? 0 : ys[k] / n[k]);
            cbs = new byte[CW * CH];
            crs = new byte[CW * CH];
            for (int k = 0; k < cbs.length; k++) {
                if (cn[k] == 0) {
                    cbs[k] = crs[k] = (byte) 128;
                    continue;
                }
                long r = rs[k] / cn[k], g = gs[k] / cn[k], bl = bs[k] / cn[k];
                cbs[k] = (byte) (128 + ((-29 * r - 99 * g + 128 * bl) >> 8));        // 0 to 255, for the weights of each sign sum up to 128
                crs[k] = (byte) (128 + ((128 * r - 116 * g - 12 * bl) >> 8));
            }
        }
        return new FrameFeed(seq, hist, max, apl, p995, peak, pixels, luma, cbs, crs);
    }
}

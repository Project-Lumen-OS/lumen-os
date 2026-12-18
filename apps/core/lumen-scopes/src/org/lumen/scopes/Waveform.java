// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.ArrayList;
import java.util.List;

/**
 * The waveform of a feed frame: for every column of the 160 x 90 Y' plane, where its pixels lie from black (bottom) to
 * white (top), {@link #LEVELS} rows for the 256 codes; the RGB parade does the same for R', G' and B' side by side
 * (each 80 columns wide), rebuilt from Y' and the half-size Cb, Cr planes by BT.709 (the feed's encoding; the chroma
 * of a 2 x 2 block is shared, as the feed gives it). The graticule: 0, 50 and 100 IRE (the feed is full range) on an SDR or
 * screen scale (HLG too: its 75 % is reference white); on a PQ signal scale lines at {@link #NITS_LINES} nits, so the axis
 * reads in nits ({@link #lines}). Plain Java.
 */
public final class Waveform {
    /** Rows of the plot: two codes a row. */
    public static final int LEVELS = 128;
    /** Columns of a parade panel per Y' column (two: 80 of 160) and the gap between panels. */
    public static final int PARADE_STEP = 2, GAP = 4;
    /** A column's samples that make a pixel full: one eighth (a flat area is solid, a gradient still shows). */
    public static final int SAT = 8;
    /** IRE lines of an SDR or screen scale. */
    public static final int[] IRE_LINES = {0, 50, 100};
    /** Nits lines of a PQ scale. */
    public static final int[] NITS_LINES = {10, 100, 1000};

    private Waveform() {}

    /** The row of a code (0 = top = code 255). */
    public static int row(int code, int levels) {
        int c = Math.max(0, Math.min(255, code));
        return levels - 1 - (c * (levels - 1) + 127) / 255;
    }

    /** The axis reads in nits: a PQ signal scale (absolute light); every other scale reads in IRE. */
    static boolean nits(Scale s) { return Scale.PQ.equals(s.kind); }

    /** The codes of the graticule's lines on {@code s} for codes of that range. */
    public static int[] lines(Scale s) {
        List<Integer> out = new ArrayList<>();
        if (nits(s)) {
            for (int n : NITS_LINES) out.add(s.code(n));
        } else {
            for (int ire : IRE_LINES) out.add(Transfer.code(ire / 100.0, false));
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /** The card line naming the graticule's lines. */
    public static String linesText(Scale s, Words w) {
        if (!nits(s)) return w.text("lumen_scopes_lines_ire");
        StringBuilder b = new StringBuilder();
        for (int n : NITS_LINES) {
            if (b.length() > 0) b.append(", ");
            b.append(n);
        }
        return w.text("lumen_scopes_lines_nits", b.toString());
    }

    /** The luma waveform of a frame's Y' plane, null without one. */
    public static Plot luma(Feed f, Scale s) {
        if (f == null || f.luma == null) return null;
        Plot p = new Plot(f.fw, LEVELS);
        int[] counts = new int[p.w * p.h];
        for (int y = 0; y < f.fh; y++) {
            for (int x = 0; x < f.fw; x++) counts[row(f.luma[y * f.fw + x] & 0xff, LEVELS) * p.w + x]++;
        }
        grid(p, 0, p.w - 1, s);
        p.trace(counts, f.fh, SAT);
        return p;
    }

    /** The RGB parade of a frame (R', G', B' panels), null without the Y' and the chroma planes. */
    public static Plot parade(Feed f, Scale s) {
        if (f == null || f.luma == null || f.cb == null) return null;
        int pw = f.fw / PARADE_STEP, cw = f.fw / 2;
        Plot p = new Plot(3 * pw + 2 * GAP, LEVELS);
        int[] counts = new int[p.w * p.h];
        for (int y = 0; y < f.fh; y++) {
            for (int x = 0; x < f.fw; x++) {
                int ci = (y / 2) * cw + x / 2;
                double[] rgb = Matrix.BT709.decode(Transfer.level(f.luma[y * f.fw + x] & 0xff, false),
                        Feed.chroma(f.cb[ci]), Feed.chroma(f.cr[ci]));
                for (int k = 0; k < 3; k++) {
                    int code = Transfer.code(rgb[k], false);
                    counts[row(code, LEVELS) * p.w + k * (pw + GAP) + x / PARADE_STEP]++;
                }
            }
        }
        for (int k = 0; k < 3; k++) grid(p, k * (pw + GAP), k * (pw + GAP) + pw - 1, s);
        p.trace(counts, f.fh * PARADE_STEP, SAT);
        return p;
    }

    private static void grid(Plot p, int x0, int x1, Scale s) {
        for (int code : lines(s)) p.hline(row(code, p.h), x0, x1, Plot.LINE);
    }
}

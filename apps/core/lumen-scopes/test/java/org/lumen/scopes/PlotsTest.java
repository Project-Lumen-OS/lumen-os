// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The plots of synthetic frames: the waveform of flat fields, ramps and bars in full and limited range (sources in
 * Y'CbCr of both ranges), its IRE and PQ nits lines, the RGB parade, the vectorscope's points on the 75 % bar targets of
 * BT.709 and BT.2020, the skin tone line; the alpha8 drawing primitives under them.
 */
public final class PlotsTest {
    static final int L = Waveform.LEVELS;

    @Test
    public void plotPrimitives() {
        Plot p = new Plot(10, 8);
        p.dot(2, 3, 50);
        p.dot(2, 3, 20);                                   // never lowers
        assertThat(p.at(2, 3)).isEqualTo(50);
        p.dot(2, 3, 300);                                  // capped at full
        assertThat(p.at(2, 3)).isEqualTo(255);
        p.dot(-1, 0, 99);
        p.dot(0, -1, 99);
        p.dot(10, 0, 99);
        p.dot(0, 8, 99);
        int sum = 0;
        for (byte b : p.px) sum += b & 0xff;
        assertThat(sum).isEqualTo(255);
        Plot h = new Plot(10, 3);
        h.hline(1, 0, 9, 40);
        for (int x = 0; x < 10; x++) assertThat(h.at(x, 1)).isEqualTo(x % 2 == 0 ? 40 : 0);
        assertThat(h.at(0, 0)).isEqualTo(0);
        Plot b = new Plot(9, 9);
        b.box(4, 4, 2, 77);
        assertThat(b.at(2, 2)).isEqualTo(77);
        assertThat(b.at(6, 6)).isEqualTo(77);
        assertThat(b.at(4, 2)).isEqualTo(77);
        assertThat(b.at(2, 4)).isEqualTo(77);
        assertThat(b.at(6, 4)).isEqualTo(77);
        assertThat(b.at(4, 6)).isEqualTo(77);
        assertThat(b.at(4, 4)).isEqualTo(0);
        assertThat(b.at(3, 3)).isEqualTo(0);
        Plot r = new Plot(21, 21);
        r.ray(10, 10, 0, 10, 60);
        assertThat(r.at(10, 10)).isEqualTo(60);
        assertThat(r.at(20, 10)).isEqualTo(60);
        assertThat(r.at(11, 10)).isEqualTo(0);              // dotted
        assertThat(r.at(9, 10)).isEqualTo(0);
        Plot up = new Plot(21, 21);
        up.ray(10, 10, 90, 10, 60);
        assertThat(up.at(10, 0)).isEqualTo(60);
        assertThat(up.at(10, 20)).isEqualTo(0);
        Plot t = new Plot(4, 1);
        t.dot(3, 0, 200);
        t.trace(new int[] {0, 1, 5, 9}, 90, 10);           // full = 9 hits
        assertThat(t.at(0, 0)).isEqualTo(0);
        assertThat(t.at(1, 0)).isEqualTo(Plot.FAINT);
        assertThat(t.at(2, 0)).isEqualTo(Plot.FAINT + (Plot.FULL - Plot.FAINT) * 4 / 8);
        assertThat(t.at(3, 0)).isEqualTo(255);
        Plot u = new Plot(2, 1);
        u.dot(1, 0, 250);
        u.trace(new int[] {1, 1}, 90, 10);                 // a trace never darkens a brighter mark
        assertThat(u.at(1, 0)).isEqualTo(250);
        Plot one = new Plot(2, 1);
        one.trace(new int[] {1, 2}, 1, 5);                 // full at least one hit
        assertThat(one.at(0, 0)).isEqualTo(255);
        Plot zero = new Plot(1, 1);
        zero.trace(new int[] {3}, 10, 0);                  // sat 0 counts as 1: full = all samples
        assertThat(zero.at(0, 0)).isEqualTo(Plot.FAINT + (Plot.FULL - Plot.FAINT) * 2 / 9);
        Plot even = new Plot(10, 2);
        even.hline(0, 2, 8, 40);                           // the last pixel of a line ending on its own step
        assertThat(even.at(8, 0)).isEqualTo(40);
        assertThat(even.at(0, 0)).isEqualTo(0);
        Plot shortCounts = new Plot(3, 1);
        shortCounts.trace(new int[] {0, 4}, 4, 1);         // fewer counts than pixels: the rest stays clear
        assertThat(shortCounts.at(1, 0)).isEqualTo(255);
        assertThat(shortCounts.at(2, 0)).isEqualTo(0);
        Plot longCounts = new Plot(2, 1);
        longCounts.trace(new int[] {0, 4, 9}, 4, 1);       // more counts than pixels: the extra ones are not drawn
        assertThat(longCounts.at(1, 0)).isEqualTo(255);
    }

    /** A frame whose rows differ: every row of the Y' plane (and of the chroma planes) counts in its column. */
    @Test
    public void everyRowCounts() {
        int[] px = Frames.flat(0);                          // the top 5 rows white, the bottom half blue, black between
        for (int i = 0; i < px.length; i++) {
            int y = i / Frames.W;
            if (y < 5) px[i] = Frames.rgb(255, 255, 255);
            else if (y >= Frames.H / 2) px[i] = Frames.rgb(0, 0, 255);
        }
        Feed f = Frames.of(px, "sdr");
        Scale s = Scale.pick("sdr", false, 100);
        Plot w = Waveform.luma(f, s);
        int blue = Frames.luma(Frames.rgb(0, 0, 255));
        // 5 white of 90 samples a column, full at 90 / 8 = 11: partial coverage; 45 blue and 40 black: full
        assertThat(w.at(1, 0)).isEqualTo(Plot.FAINT + (Plot.FULL - Plot.FAINT) * 4 / 10);
        assertThat(w.at(1, Waveform.row(blue, L))).isEqualTo(255);
        assertThat(w.at(1, L - 1)).isEqualTo(255);
        Plot p = Waveform.parade(f, s);
        int pw = Frames.W / Waveform.PARADE_STEP, b0 = 2 * (pw + Waveform.GAP);
        // the parade: 10 white of 180 samples a panel column, full at 180 / 8 = 22
        assertThat(p.at(1, 0)).isEqualTo(Plot.FAINT + (Plot.FULL - Plot.FAINT) * 9 / 21);
        assertThat(top(p, b0 + 1)).isTrue();                // blue's B at the top: the lower rows' chroma counts
        assertThat(p.at(1, L - 1)).isEqualTo(255);          // blue's and black's R at the bottom
        Plot v = Vectorscope.of(f, Matrix.BT709);                 // the lower rows' blue (Cb 0.5, Cr -0.046) is plotted
        assertThat(hit(v, new double[] {0.5, -Matrix.BT709.kb / (2 * (1 - Matrix.BT709.kr))})).isTrue();
    }

    /** The parade's graticule stays in its three panels: lines from each panel's first to its last column, none in the gaps. */
    @Test
    public void paradeGridStaysInItsPanels() {
        Plot p = Waveform.parade(Frames.of(Frames.flat(0), "sdr"), Scale.pick("sdr", false, 100));
        int pw = Frames.W / Waveform.PARADE_STEP;
        for (int row : new int[] {0, Waveform.row(128, L)}) {
            for (int k = 0; k < 3; k++) {
                int x0 = k * (pw + Waveform.GAP);
                assertThat(p.at(x0, row)).isEqualTo(Plot.LINE);
                assertThat(p.at(x0 + pw - 2, row)).isEqualTo(Plot.LINE);
                if (k < 2) for (int g = 0; g < Waveform.GAP; g++) assertThat(p.at(x0 + pw + g, row)).isEqualTo(0);
            }
        }
    }

    /** A sample's coverage is its share of the frame's 3600 chroma samples; a BT.2020 view reaches the plot's left edge. */
    @Test
    public void vectorscopeSamples() {
        int[] px = Frames.flat(Frames.rgb(128, 128, 128));
        for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) px[y * Frames.W + x] = Frames.rgb(191, 0, 0);
        Plot one = Vectorscope.of(Frames.of(px, "sdr"), Matrix.BT709);     // one red chroma sample of 3600
        boolean faint = false;
        double[] red = Vectorscope.target(Matrix.BT709, 0);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (one.at(Vectorscope.x(red[0]) + dx, Vectorscope.y(red[1]) + dy) == Plot.FAINT) faint = true;
            }
        }
        assertThat(faint).isTrue();
        assertThat(one.at(65, 63)).isEqualTo(Plot.LINE);                   // the centre cross, both arms
        assertThat(one.at(63, 65)).isEqualTo(Plot.LINE);
        // Cb code 0 and Cr code 255: in BT.2020 terms Cb = 0.9953 Cb709 - 0.0512 Cr709 = -0.525, the plot's column 0
        java.util.Map<String, Object> m = Frames.feed(Frames.flat(0), "pq", 1);
        java.util.Arrays.fill((byte[]) m.get(org.lumen.moduleapi.CoreProtocol.KEY_CB), (byte) 0);
        java.util.Arrays.fill((byte[]) m.get(org.lumen.moduleapi.CoreProtocol.KEY_CR), (byte) 255);
        Plot edge = Vectorscope.of(Feed.of(m), Matrix.BT2020);
        int col0 = 0;
        for (int y = 0; y < Vectorscope.SIZE; y++) col0 = Math.max(col0, edge.at(0, y));
        assertThat(col0).isEqualTo(255);
    }

    @Test
    public void waveformRows() {
        assertThat(Waveform.row(255, L)).isEqualTo(0);
        assertThat(Waveform.row(0, L)).isEqualTo(L - 1);
        assertThat(Waveform.row(300, L)).isEqualTo(0);
        assertThat(Waveform.row(-3, L)).isEqualTo(L - 1);
        assertThat(Waveform.row(128, L)).isEqualTo(63);
        for (int c = 1; c < 256; c++) assertThat(Waveform.row(c, L)).isAtMost(Waveform.row(c - 1, L));
    }

    @Test
    public void waveformOfAFlatGreyAndAStep() {
        Feed f = Frames.of(Frames.flat(Frames.rgb(100, 100, 100)), "sdr");
        Plot p = Waveform.luma(f, Scale.pick(f.transfer, false, 100));
        assertThat(p.w).isEqualTo(Frames.W);
        assertThat(p.h).isEqualTo(L);
        for (int x = 0; x < p.w; x++) {
            assertThat(p.at(x, Waveform.row(100, L))).isEqualTo(255);
            assertThat(p.at(x, Waveform.row(140, L))).isEqualTo(0);
        }
        int[] px = Frames.flat(0);                          // left half black, right half white
        for (int i = 0; i < px.length; i++) if (i % Frames.W >= Frames.W / 2) px[i] = Frames.rgb(255, 255, 255);
        Plot s = Waveform.luma(Frames.of(px, "sdr"), Scale.pick("sdr", false, 100));
        assertThat(s.at(10, L - 1)).isEqualTo(255);
        assertThat(s.at(10, 0)).isEqualTo(Plot.LINE);       // 100 IRE line, no trace there
        assertThat(s.at(150, 0)).isEqualTo(255);
        assertThat(s.at(150, L - 1)).isEqualTo(Plot.LINE);
        assertThat(s.at(151, L - 1)).isEqualTo(0);
    }

    @Test
    public void waveformOfALumaRamp() {
        int[] px = new int[Frames.W * Frames.H];
        for (int i = 0; i < px.length; i++) {
            int c = (i % Frames.W) * 255 / (Frames.W - 1);
            px[i] = Frames.rgb(c, c, c);
        }
        Plot p = Waveform.luma(Frames.of(px, "sdr"), Scale.pick("sdr", false, 100));
        for (int x = 0; x < Frames.W; x += 7) assertThat(p.at(x, Waveform.row(x * 255 / (Frames.W - 1), L))).isEqualTo(255);
    }

    @Test
    public void ireLinesInBothRangesAndPqNitsLines() {
        assertThat(Waveform.lines(Scale.pick("sdr", false, 100))).asList().containsExactly(0, 128, 255).inOrder();
        assertThat(Waveform.lines(Scale.pick("hlg", false, 100))).asList().containsExactly(0, 128, 255).inOrder();
        assertThat(Waveform.lines(Scale.pick("sdr", true, 100))).asList().containsExactly(0, 128, 255).inOrder();
        Scale pq = Scale.pick("pq", false, 100);
        assertThat(pq.code(10)).isIn(com.google.common.collect.Range.closed(75, 78));
        assertThat(Waveform.lines(pq)).asList().containsExactly(pq.code(10), 130, 192).inOrder();
        assertThat(Waveform.linesText(pq, En.WORDS)).isEqualTo("Lines: 10, 100, 1000 nits");
        assertThat(Waveform.linesText(Scale.pick("sdr", false, 100), En.WORDS)).isEqualTo("Lines: 0, 50 and 100 IRE");
        Plot p = Waveform.luma(Frames.of(Frames.flat(0), "pq"), pq);
        assertThat(p.at(0, Waveform.row(130, L))).isEqualTo(Plot.LINE);
        assertThat(p.at(1, Waveform.row(130, L))).isEqualTo(0);
        assertThat(p.at(0, Waveform.row(128, L) - 5)).isEqualTo(0);
    }

    /** A Y'CbCr source in limited or full range reaches the capture expanded: black, mid grey and white sit on the same rows. */
    @Test
    public void yuvSourcesOfBothRangesReadTheSame() {
        int[][] levels = {{16, 0}, {126, 128}, {235, 255}};
        for (int[] l : levels) {
            int lim = Frames.fromYcc(l[0], 128, 128, true, Matrix.BT709);
            int full = Frames.fromYcc(l[1], 128, 128, false, Matrix.BT709);
            assertThat(Math.abs(Frames.luma(lim) - Frames.luma(full))).isAtMost(1);
            Plot a = Waveform.luma(Frames.of(Frames.flat(lim), "sdr"), Scale.pick("sdr", false, 100));
            Plot b = Waveform.luma(Frames.of(Frames.flat(full), "sdr"), Scale.pick("sdr", false, 100));
            assertThat(a.at(5, Waveform.row(Frames.luma(lim), L))).isEqualTo(255);
            assertThat(b.at(5, Waveform.row(Frames.luma(lim), L))).isEqualTo(255);
        }
        // white of either range on the 100 IRE line (top row), black on the 0 IRE line (bottom row)
        Plot w = Waveform.luma(Frames.of(Frames.flat(Frames.fromYcc(235, 128, 128, true, Matrix.BT709)), "sdr"),
                Scale.pick("sdr", false, 100));
        assertThat(w.at(0, 0)).isEqualTo(255);
        // a limited source the display path did not expand (a wrong range setting) shows its black at 16, above 0 IRE
        Plot raised = Waveform.luma(Frames.of(Frames.flat(Frames.rgb(16, 16, 16)), "sdr"), Scale.pick("sdr", false, 100));
        assertThat(raised.at(5, Waveform.row(16, L))).isEqualTo(255);
        assertThat(Waveform.row(16, L)).isLessThan(L - 1);
    }

    @Test
    public void rgbParade() {
        Feed red = Frames.of(Frames.flat(Frames.rgb(255, 0, 0)), "sdr");
        Plot p = Waveform.parade(red, Scale.pick("sdr", false, 100));
        int pw = Frames.W / Waveform.PARADE_STEP;
        assertThat(p.w).isEqualTo(3 * pw + 2 * Waveform.GAP);
        assertThat(p.h).isEqualTo(L);
        assertThat(top(p, 3)).isTrue();                                          // R at the top
        assertThat(p.at(pw + Waveform.GAP + 3, L - 1)).isEqualTo(255);            // G at the bottom
        assertThat(p.at(2 * (pw + Waveform.GAP) + 3, L - 1)).isEqualTo(255);      // B at the bottom
        assertThat(p.at(pw + Waveform.GAP + 3, 0)).isEqualTo(0);
        assertThat(p.at(pw + 1, L - 1)).isEqualTo(0);                             // the gap
        assertThat(top(p, pw - 1)).isTrue();
        assertThat(p.at(3 * pw + 2 * Waveform.GAP - 1, L - 1)).isEqualTo(255);
        Feed grey = Frames.of(Frames.flat(Frames.rgb(180, 180, 180)), "sdr");
        Plot g = Waveform.parade(grey, Scale.pick("sdr", false, 100));
        for (int k = 0; k < 3; k++) assertThat(g.at(k * (pw + Waveform.GAP) + 10, Waveform.row(180, L))).isEqualTo(255);
        int[] px = Frames.flat(Frames.rgb(0, 0, 0));                              // left quarter blue: B panel's left
        for (int i = 0; i < px.length; i++) if (i % Frames.W < Frames.W / 4) px[i] = Frames.rgb(0, 0, 255);
        Plot q = Waveform.parade(Frames.of(px, "sdr"), Scale.pick("sdr", false, 100));
        assertThat(top(q, 2 * (pw + Waveform.GAP) + 5)).isTrue();
        assertThat(q.at(2 * (pw + Waveform.GAP) + pw - 6, 0)).isEqualTo(Plot.LINE);
        assertThat(Waveform.parade(null, Scale.pick("sdr", false, 100))).isNull();
        assertThat(Waveform.luma(null, Scale.pick("sdr", false, 100))).isNull();
        java.util.Map<String, Object> noChroma = Frames.feed(Frames.flat(0), "sdr", 1);
        noChroma.remove(org.lumen.moduleapi.CoreProtocol.KEY_CB);
        assertThat(Waveform.parade(Feed.of(noChroma), Scale.pick("sdr", false, 100))).isNull();
        java.util.Map<String, Object> noLuma = Frames.feed(Frames.flat(0), "sdr", 1);
        noLuma.remove(org.lumen.moduleapi.CoreProtocol.KEY_LUMA);
        assertThat(Waveform.luma(Feed.of(noLuma), Scale.pick("sdr", false, 100))).isNull();
        assertThat(Waveform.parade(Feed.of(noLuma), Scale.pick("sdr", false, 100))).isNull();
    }

    /** A full trace in the top row or the one below (Core rounds chroma down: a full primary rebuilds 1 or 2 codes low). */
    static boolean top(Plot p, int x) { return p.at(x, 0) == 255 || p.at(x, 1) == 255; }

    /** 75 % colour bars, 24 pixels each (whole chroma blocks), the rest black. */
    static int[] bars(Matrix m) {
        int[] px = new int[Frames.W * Frames.H];
        for (int i = 0; i < px.length; i++) {
            int bar = (i % Frames.W) / 24;
            if (bar >= 6) continue;
            int[] c = Vectorscope.BAR_RGB[bar];
            px[i] = Frames.rgb(0.75 * c[0], 0.75 * c[1], 0.75 * c[2]);
        }
        return px;
    }

    static boolean hit(Plot p, double[] t) {
        int x = Vectorscope.x(t[0]), y = Vectorscope.y(t[1]);
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) if (p.at(x + dx, y + dy) == 255) return true;
        return false;
    }

    @Test
    public void vectorscopeAxes() {
        assertThat(Vectorscope.x(0)).isEqualTo(64);
        assertThat(Vectorscope.y(0)).isEqualTo(64);
        assertThat(Vectorscope.x(0.5)).isEqualTo(124);
        assertThat(Vectorscope.x(-0.5)).isEqualTo(4);
        assertThat(Vectorscope.y(0.5)).isEqualTo(4);
        assertThat(Vectorscope.y(-0.5)).isEqualTo(124);
        double[] red = Vectorscope.target(Matrix.BT709, 0);
        assertThat(red[0]).isWithin(1e-4).of(-0.0859);
        assertThat(red[1]).isWithin(1e-9).of(0.375);
        double[] yellow = Vectorscope.target(Matrix.BT709, 1);
        assertThat(yellow[0]).isWithin(1e-9).of(-0.375);
    }

    @Test
    public void barsLandOnTheirTargets() {
        Feed f = Frames.of(bars(Matrix.BT709), "sdr");
        Plot p = Vectorscope.of(f, Matrix.BT709);
        assertThat(p.w).isEqualTo(Vectorscope.SIZE);
        for (int i = 0; i < 6; i++) assertThat(hit(p, Vectorscope.target(Matrix.BT709, i))).isTrue();
        assertThat(p.at(64, 64)).isEqualTo(255);                               // the black quarter: the centre
        // the 2020 view puts the same R', G', B' bars on the 2020 targets, red 2 px left of the 709 one
        Plot q = Vectorscope.of(f, Matrix.BT2020);
        for (int i = 0; i < 6; i++) assertThat(hit(q, Vectorscope.target(Matrix.BT2020, i))).isTrue();
        double[] r709 = Vectorscope.target(Matrix.BT709, 0), r2020 = Vectorscope.target(Matrix.BT2020, 0);
        assertThat(Vectorscope.x(r709[0]) - Vectorscope.x(r2020[0])).isEqualTo(2);
        assertThat(q.at(Vectorscope.x(r709[0]), Vectorscope.y(r709[1]))).isLessThan(255);
        assertThat(p.at(Vectorscope.x(r2020[0]), Vectorscope.y(r2020[1]))).isLessThan(255);
    }

    @Test
    public void vectorscopeGraticule() {
        Plot g = Vectorscope.of(Frames.of(Frames.flat(Frames.rgb(128, 128, 128)), "sdr"), Matrix.BT709);
        assertThat(g.at(64, 64)).isEqualTo(255);
        for (int i = 0; i < 6; i++) {
            double[] t = Vectorscope.target(Matrix.BT709, i);
            assertThat(g.at(Vectorscope.x(t[0]) + Vectorscope.TARGET, Vectorscope.y(t[1]))).isEqualTo(Plot.MARK);
            assertThat(g.at(Vectorscope.x(t[0]), Vectorscope.y(t[1]) - Vectorscope.TARGET)).isEqualTo(Plot.MARK);
        }
        double c = (Vectorscope.SIZE - 1) / 2.0, a = Math.toRadians(Vectorscope.SKIN_DEGREES);
        int sx = (int) Math.round(c + 40 * Math.cos(a)), sy = (int) Math.round(c - 40 * Math.sin(a));
        assertThat(g.at(sx, sy)).isEqualTo(Plot.LINE);
        assertThat(g.at(63, 61)).isEqualTo(Plot.LINE);                         // the centre cross
        assertThat(g.at(61, 63)).isEqualTo(Plot.LINE);
        assertThat(g.at(5, 120)).isEqualTo(0);
        assertThat(Vectorscope.of(null, Matrix.BT709)).isNull();
        java.util.Map<String, Object> m = Frames.feed(Frames.flat(0), "sdr", 1);
        m.remove(org.lumen.moduleapi.CoreProtocol.KEY_LUMA);
        assertThat(Vectorscope.of(Feed.of(m), Matrix.BT2020)).isNull();
        assertThat(Vectorscope.of(Feed.of(m), Matrix.BT709)).isNotNull();
        m.remove(org.lumen.moduleapi.CoreProtocol.KEY_CR);
        assertThat(Vectorscope.of(Feed.of(m), Matrix.BT709)).isNull();
    }

    @Test
    public void lumaBlockMean() {
        int[] px = Frames.flat(Frames.rgb(0, 0, 0));
        px[0] = Frames.rgb(255, 255, 255);
        Feed f = Frames.of(px, "sdr");
        assertThat(Vectorscope.block(f, 0, 0)).isWithin(1e-9).of(0.25);
        assertThat(Vectorscope.block(f, 2, 0)).isWithin(1e-9).of(0);
        Feed g = Frames.of(Frames.flat(Frames.rgb(51, 51, 51)), "sdr");
        assertThat(Vectorscope.block(g, Frames.W - 2, Frames.H - 2)).isWithin(1e-9).of(0.2);
        assertThat(Vectorscope.block(g, Frames.W - 1, Frames.H - 1)).isWithin(1e-9).of(0.2);   // edge: one pixel
    }

    @Test
    public void shapesOfTheRoom() {
        Plot l = new Plot(20, 12);
        l.line(2, 3, 12, 3, 80);                               // a horizontal line: both ends and every pixel between
        for (int x = 2; x <= 12; x++) assertThat(l.at(x, 3)).isEqualTo(80);
        assertThat(l.at(1, 3)).isEqualTo(0);
        assertThat(l.at(13, 3)).isEqualTo(0);
        assertThat(l.at(7, 2)).isEqualTo(0);
        l.line(5, 5, 5, 5, 90);                                // a point
        assertThat(l.at(5, 5)).isEqualTo(90);
        Plot cross = new Plot(20, 12);
        cross.line(-5, 8, 15, 8, 55);                          // from outside to inside: every pixel of the part inside
        for (int x = 0; x <= 15; x++) assertThat(cross.at(x, 8)).isEqualTo(55);
        assertThat(cross.at(16, 8)).isEqualTo(0);
        Plot down = new Plot(20, 12);
        down.line(9, -5, 9, 11, 45);                           // the same down a column
        for (int y = 0; y <= 11; y++) assertThat(down.at(9, y)).isEqualTo(45);
        Plot far = new Plot(20, 12);
        far.line(0, 5, 1000, 5, 50);                           // a long line is walked in at most 4 * (w + h) steps
        assertThat(far.at(0, 5)).isEqualTo(50);
        assertThat(far.at(8, 5)).isEqualTo(50);
        assertThat(far.at(16, 5)).isEqualTo(50);
        l.line(0, 11, 19, 0, 70);                              // a slope reaches both corners
        assertThat(l.at(0, 11)).isEqualTo(70);
        assertThat(l.at(19, 0)).isEqualTo(70);
        l.line(-50, -50, 70, 40, 60);                          // far outside: clipped, nothing breaks
        l.line(Float.NaN, 0, 5, 5, 255);
        l.line(0, 0, Float.POSITIVE_INFINITY, 5, 255);
        l.line(0, Float.NaN, 5, 5, 255);
        l.line(0, 0, 5, Float.NaN, 255);
        assertThat(l.at(19, 11)).isEqualTo(0);
        assertThat(l.at(0, 0)).isEqualTo(0);
        l.line(2, 3, 12, 3, 10);                               // never lowers what is there
        assertThat(l.at(7, 3)).isEqualTo(80);

        Plot d = new Plot(20, 20);
        d.disc(10, 10, 3, 200);
        assertThat(d.at(10, 10)).isEqualTo(200);
        assertThat(d.at(13, 10)).isEqualTo(200);               // on the radius
        assertThat(d.at(10, 7)).isEqualTo(200);
        assertThat(d.at(10, 13)).isEqualTo(200);               // the bottom of the radius, the last row
        assertThat(d.at(7, 10)).isEqualTo(200);
        assertThat(d.at(14, 10)).isEqualTo(0);
        assertThat(d.at(13, 13)).isEqualTo(0);                 // the corner of the box is outside the circle
        Plot d0 = new Plot(20, 20);
        d0.disc(10, 10, 0, 200);                               // no radius, no disc
        d0.disc(10, 10, -2, 200);
        d0.disc(10, 10, Float.NaN, 200);
        d0.disc(Float.NaN, 10, 3, 200);
        d0.disc(10, Float.NaN, 3, 200);
        for (byte b : d0.px) assertThat(b).isEqualTo((byte) 0);
        Plot big = new Plot(10, 10);
        big.disc(5, 5, 1e9f, 100);                             // a huge radius is cut to the picture's width
        assertThat(big.at(0, 0)).isEqualTo(100);
        assertThat(big.at(9, 9)).isEqualTo(100);

        Plot q = new Plot(20, 20);
        q.square(10, 10, 3, 140, false);
        assertThat(q.at(7, 7)).isEqualTo(140);                 // the four corners and the edges
        assertThat(q.at(13, 13)).isEqualTo(140);
        assertThat(q.at(7, 13)).isEqualTo(140);
        assertThat(q.at(13, 7)).isEqualTo(140);
        assertThat(q.at(10, 7)).isEqualTo(140);
        assertThat(q.at(7, 10)).isEqualTo(140);
        assertThat(q.at(10, 10)).isEqualTo(0);                 // hollow
        assertThat(q.at(14, 10)).isEqualTo(0);
        Plot f = new Plot(20, 20);
        f.square(10, 10, 3, 140, true);
        assertThat(f.at(10, 10)).isEqualTo(140);
        assertThat(f.at(8, 12)).isEqualTo(140);
        assertThat(f.at(14, 10)).isEqualTo(0);
        Plot q0 = new Plot(20, 20);
        q0.square(10, 10, 0, 140, true);
        q0.square(10, 10, -1, 140, true);
        q0.square(10, 10, Float.NaN, 140, true);
        q0.square(Float.NaN, 10, 3, 140, true);
        q0.square(10, Float.NaN, 3, 140, true);
        for (byte b : q0.px) assertThat(b).isEqualTo((byte) 0);
        Plot qc = new Plot(10, 10);
        qc.square(5, 5, 1e9f, 60, true);                       // cut to the picture's width, the loops stay short
        assertThat(qc.at(0, 0)).isEqualTo(60);
    }

    private static String art(Plot p) {
        StringBuilder b = new StringBuilder();
        for (int y = 0; y < p.h; y++) {
            for (int x = 0; x < p.w; x++) b.append(p.at(x, y) != 0 ? '#' : '.');
            b.append('\n');
        }
        return b.toString();
    }

    /** The reference: every pixel of the picture against r*r - r < d <= r*r + r (the centre alone for r = 0). */
    private static Plot brute(int w, int h, int cx, int cy, int r, int a) {
        Plot p = new Plot(w, h);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long dx = x - cx, dy = y - cy, d = dx * dx + dy * dy;
                if (r == 0 ? d == 0 : d > (long) r * r - r && d <= (long) r * r + r) p.dot(x, y, a);
            }
        }
        return p;
    }

    @Test
    public void ringPictures() {
        Plot p1 = new Plot(7, 7);
        p1.ring(3, 3, 1, 200);
        assertThat(art(p1)).isEqualTo(".......\n.......\n..###..\n..#.#..\n..###..\n.......\n.......\n");
        assertThat(p1.at(2, 2)).isEqualTo(200);
        Plot p2 = new Plot(9, 9);
        p2.ring(4, 4, 2, 200);
        assertThat(art(p2)).isEqualTo(".........\n.........\n...###...\n..#...#..\n..#...#..\n..#...#..\n...###...\n"
                + ".........\n.........\n");
        Plot p3 = new Plot(9, 9);
        p3.ring(4, 4, 3, 200);
        assertThat(art(p3)).isEqualTo(".........\n...###...\n..#...#..\n.#.....#.\n.#.....#.\n.#.....#.\n..#...#..\n"
                + "...###...\n.........\n");
        Plot dot = new Plot(3, 3);
        dot.ring(1, 1, 0.3f, 90);                              // under half a pixel: the centre pixel
        assertThat(art(dot)).isEqualTo("...\n.#.\n...\n");
        Plot lost = new Plot(3, 3);
        lost.ring(7, 7, 0.3f, 90);                             // that pixel is outside: nothing, and nothing breaks
        assertThat(art(lost)).isEqualTo("...\n...\n...\n");
    }

    @Test
    public void ringRoundsItsCentreAndRadius() {
        Plot a = new Plot(15, 15), b = new Plot(15, 15);
        a.ring(7.6f, 6.4f, 4, 100);                            // the centre is the pixel it rounds to: (8, 6)
        b.ring(8, 6, 4, 100);
        assertThat(a.px).isEqualTo(b.px);
        Plot c = new Plot(15, 15), d = new Plot(15, 15);
        c.ring(7.4f, 6.6f, 4, 100);                            // (7, 7)
        d.ring(7, 7, 4, 100);
        assertThat(c.px).isEqualTo(d.px);
        for (float[] rr : new float[][] {{1.4f, 1}, {1.6f, 2}, {2.4f, 2}, {2.5f, 3}, {5.49f, 5}}) {
            Plot x = new Plot(15, 15), y = new Plot(15, 15);
            x.ring(7, 7, rr[0], 100);
            y.ring(7, 7, rr[1], 100);                          // the radius rounds to whole pixels
            assertThat(x.px).isEqualTo(y.px);
        }
        Plot e = new Plot(15, 15), f = new Plot(15, 15);
        e.ring(-3.5f, 7, 5, 100);                              // -3.5 rounds to -3
        f.ring(-3, 7, 5, 100);
        assertThat(e.px).isEqualTo(f.px);
    }

    @Test
    public void ringIsTheSameOnEverySideAndClipped() {
        for (int cy = -3; cy <= 15; cy++) {
            for (int cx = -3; cx <= 17; cx++) {
                for (int r = 0; r <= 7; r++) {
                    Plot p = new Plot(15, 13);
                    p.ring(cx, cy, r == 0 ? 0.2f : r, 77);
                    assertThat(p.px).isEqualTo(brute(15, 13, cx, cy, r, 77).px);
                }
            }
        }
    }

    @Test
    public void ringOnAWideThinPicture() {
        int[][] cases = {{1611, 0, 1}, {1611, 1, 2}, {0, 0, 1}, {800, 0, 800}, {0, 1, 1611}, {1611, 0, 1611}, {1611, 1, 1612},
                {805, 1, 3}, {1600, 0, 40}};
        for (int[] c : cases) {
            Plot p = new Plot(1612, 2);
            p.ring(c[0], c[1], c[2], 255);
            assertThat(p.px).isEqualTo(brute(1612, 2, c[0], c[1], c[2], 255).px);
        }
        Plot top = new Plot(1612, 2);
        top.ring(1.5f, 0.5f, 1, 255);                          // (2, 1) is the centre: the pixel (1, 0) is on the ring
        assertThat(top.at(1, 0)).isEqualTo(255);
        assertThat(top.at(2, 0)).isEqualTo(255);
        Plot big = new Plot(1612, 2);
        big.ring(800, 1, 1e9f, 255);                           // the radius is cut to the picture's width
        assertThat(big.px).isEqualTo(brute(1612, 2, 800, 1, 1612, 255).px);
        Plot inf = new Plot(30, 4);
        inf.ring(5, 2, Float.POSITIVE_INFINITY, 255);
        assertThat(inf.px).isEqualTo(brute(30, 4, 5, 2, 30, 255).px);
    }

    @Test
    public void ringFarAwayOrNotARingDrawsNothing() {
        for (float[] c : new float[][] {{1e30f, 1e30f, 5}, {-1e30f, 3, 1e9f}, {3, 1e30f, 4}, {3, -1e30f, 4}, {1e30f, 3, 0.2f},
                {3, -1e30f, 0.2f}, {Float.NaN, 3, 4}, {3, Float.NaN, 4}, {3, 3, 0}, {3, 3, -2}, {3, 3, Float.NaN},
                {Float.POSITIVE_INFINITY, 3, 4}, {3, Float.NEGATIVE_INFINITY, 4}}) {
            Plot p = new Plot(10, 10);
            p.ring(c[0], c[1], c[2], 255);
            for (byte b : p.px) assertThat(b).isEqualTo((byte) 0);
        }
        Plot edge = new Plot(10, 10);
        edge.ring(2147483000f, 3, 5, 255);                     // the centre rounds to the largest int: no overflow
        for (byte b : edge.px) assertThat(b).isEqualTo((byte) 0);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import org.lumen.testkit.Check;

/**
 * FrameStats.scan, the one pass of Lumen Core's capture thread: the dynamic black model's peak (by the brightest channel,
 * exact code) and white count (ClipGuard.h 2.49.0: code 250 or more, not warm), Dynamic laser's stats as the two-pass
 * code gave them, Turn off light on black frames' lit pixels exactly as VssWire.lit counts them on the asked RGBA
 * layout, on random frames; and the CPU of the pass against the two passes it replaces (a host benchmark, printed).
 */
public final class FrameScanTest {
    private static final Check C = new Check("frame scan");

    public static void main(String[] a) {
        peak();
        white();
        bands();
        sameAsBefore();
        litSameAsVssWire();
        bench();
        C.done();
    }

    /** A little endian RGBA8888 frame (R in the low byte) of one colour. */
    static ByteBuffer fill(int w, int h, int r, int g, int b) {
        ByteBuffer f = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) f.putInt(i * 4, px(r, g, b));
        return f;
    }

    static int px(int r, int g, int b) { return 0xff000000 | b << 16 | g << 8 | r; }

    /** {@code n} pixels of a colour from the frame's centre row on. */
    static void spot(ByteBuffer f, int w, int h, int n, int r, int g, int b) {
        int start = (h / 2) * w;
        for (int i = 0; i < n; i++) f.putInt((start + i) * 4, px(r, g, b));
    }

    static void peak() {
        int w = 200, h = 100, area = w * h;                   // 0.05 % of 20000 = 10 pixels
        ByteBuffer f = fill(w, h, 20, 20, 20);
        spot(f, w, h, 10, 0, 0, 255);
        FrameStats s = FrameStats.scan(f, w, h, w * 4, 10, 0, -1, 0, 0);
        C.eq("peak: a pure blue light of 0.05 % counts at its brightest channel (luma would be 18)", 255, s.peak);
        C.ok("peak: the old luma measure missed it", s.bright(5) < 40);
        ByteBuffer small = fill(w, h, 20, 20, 20);
        spot(small, w, h, 9, 0, 0, 255);
        C.eq("peak: a light under 0.05 % is not counted: the background", 20, FrameStats.scan(small, w, h, w * 4, 10, 0, -1, 0, 0).peak);
        ByteBuffer red = fill(w, h, 30, 30, 30);
        spot(red, w, h, 10, 201, 0, 0);
        C.eq("peak: exact to the code (no 8-code bins)", 201, FrameStats.scan(red, w, h, w * 4, 10, 0, -1, 0, 0).peak);
        C.eq("peak: the area counted is the picture", area, FrameStats.scan(red, w, h, w * 4, 10, 0, -1, 0, 0).area);
        C.eq("peak: a black frame (bars edge to edge): 0", 0, FrameStats.scan(fill(w, h, 0, 0, 0), w, h, w * 4, 10, 0, -1, 0, 0).peak);
        C.eq("peak: peakOf of nothing: 0", 0, FrameStats.peakOf(new int[256], 0));
    }

    static void white() {
        int w = 200, h = 100;
        int[][] counted = {{255, 255, 255}, {250, 250, 250}, {200, 220, 255}, {255, 255, 230}, {0, 255, 0}};
        int[][] not = {{249, 249, 249}, {255, 160, 0}, {255, 0, 0}, {255, 250, 225}, {240, 240, 240}};
        for (int[] c : counted) {
            ByteBuffer f = fill(w, h, 10, 10, 10);
            spot(f, w, h, 3, c[0], c[1], c[2]);
            C.eq("white: " + c[0] + "," + c[1] + "," + c[2] + " is near white, not warm", 3,
                    FrameStats.scan(f, w, h, w * 4, 5, 0, -1, 0, 0).white);
        }
        for (int[] c : not) {
            ByteBuffer f = fill(w, h, 10, 10, 10);
            spot(f, w, h, 3, c[0], c[1], c[2]);
            C.eq("white: " + c[0] + "," + c[1] + "," + c[2] + " is not (under 250 or warm: red minus blue over a tenth)", 0,
                    FrameStats.scan(f, w, h, w * 4, 5, 0, -1, 0, 0).white);
        }
    }

    /** Letterbox bars are out of every number; the subtitle band is out of the scene but in the peak and white count. */
    static void bands() {
        int w = 100, h = 100;
        ByteBuffer f = fill(w, h, 0, 0, 0);
        for (int y = 12; y < 88; y++) for (int x = 0; x < w; x++) f.putInt((y * w + x) * 4, px(40, 40, 40));
        for (int y = 84; y < 88; y++) for (int x = 40; x < 60; x++) f.putInt((y * w + x) * 4, px(255, 255, 255));
        FrameStats s = FrameStats.scan(f, w, h, w * 4, 24, 120, -1, 0, 0);
        C.eq("bands: the bars found", 12, s.top);
        C.eq("bands: the bottom bar found", 87, s.bottom);
        C.eq("bands: the area of the peak is the picture between the bars, subtitles included", 76 * w, s.area);
        C.eq("bands: the white subtitle counts for the dynamic black", 80, s.white);
        C.eq("bands: and sets its peak", 255, s.peak);
        C.eq("bands: but not the scene's bright end (Dynamic laser leaves subtitles out)", 40, s.high);
    }

    /** The old two passes (bars, then the scene) as they were: the reference for random frames. */
    static int[] before(ByteBuffer b, int w, int h, int pitch, int bar, int sub) {
        int top = 0;
        while (top < h && barRow(b, w, top, pitch, bar)) top++;
        if (top == h) return new int[] {0, 0, 0, h - 1, w * h};
        int maxBar = (int) ((long) h * FrameStats.MAX_BAR_PERMILLE / 1000);
        top = Math.min(top, maxBar);
        int bottom = h - 1;
        while (bottom > top && h - 1 - bottom < maxBar && barRow(b, w, bottom, pitch, bar)) bottom--;
        int rows = bottom - top + 1;
        int sceneBottom = bottom - (int) ((long) rows * Math.max(0, Math.min(500, sub)) / 1000);
        if (sceneBottom < top) sceneBottom = top;
        int[] codes = new int[256];
        long sum = 0;
        int n = 0;
        for (int y = top; y <= sceneBottom; y++) {
            for (int x = 0; x < w; x++) {
                int l = FrameStats.luma(b.getInt(y * pitch + x * 4));
                codes[l]++;
                sum += l;
                n++;
            }
        }
        int above = (int) ((long) n * FrameStats.HIGH_PERMILLE / 1000), seen = 0, high = 0;
        for (int c = 255; c >= 0; c--) {
            seen += codes[c];
            if (seen > above) {
                high = c;
                break;
            }
        }
        return new int[] {n == 0 ? 0 : (int) (sum / n), high, top, bottom, n};
    }

    static boolean barRow(ByteBuffer b, int w, int y, int pitch, int bar) {
        for (int x = 0; x < w; x++) if (FrameStats.luma(b.getInt(y * pitch + x * 4)) > bar) return false;
        return true;
    }

    static ByteBuffer random(Random r, int w, int h) {
        ByteBuffer f = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        int bars = r.nextInt(4) == 0 ? r.nextInt(h / 3) : 0, kind = r.nextInt(4);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v;
                if (y < bars || y >= h - bars) v = kind == 0 ? px(r.nextInt(3), 0, r.nextInt(3)) : px(0, 0, 0);
                else if (kind == 1) v = px(r.nextInt(6), r.nextInt(6), r.nextInt(6));          // near black, noise
                else if (kind == 2 && r.nextInt(500) != 0) v = px(0, 0, 0);                      // black with specks
                else v = px(r.nextInt(256), r.nextInt(256), r.nextInt(256));
                f.putInt((y * w + x) * 4, v);
            }
        }
        return f;
    }

    static void sameAsBefore() {
        Random r = new Random(1213);
        boolean same = true;
        for (int i = 0; i < 200 && same; i++) {
            int w = 8 + r.nextInt(60), h = 8 + r.nextInt(40), bar = r.nextInt(40), sub = r.nextInt(200);
            ByteBuffer f = random(r, w, h);
            int[] old = before(f, w, h, w * 4, bar, sub);
            FrameStats s = FrameStats.scan(f, w, h, w * 4, bar, sub, r.nextInt(30), 40, r.nextInt(50));
            same = s.mean == old[0] && s.high == old[1] && s.top == old[2] && s.bottom == old[3] && s.pixels == old[4];
            if (!same) System.out.println("frame " + i + ": before " + java.util.Arrays.toString(old) + ", now " + s.mean
                    + " " + s.high + " " + s.top + " " + s.bottom + " " + s.pixels);
        }
        C.ok("one pass: Dynamic laser's stats are the two passes' on 200 random frames (with the lit counted too)", same);
    }

    static void litSameAsVssWire() {
        Random r = new Random(1214);
        VssWire.Layout l = VssWire.Layout.of(VssWire.REQUEST);
        boolean same = true;
        for (int i = 0; i < 400 && same; i++) {
            int w = 8 + r.nextInt(60), h = 8 + r.nextInt(40);
            ByteBuffer f = random(r, w, h);
            int black = r.nextInt(20), noise = black + r.nextInt(80), allow = r.nextInt(3) == 0 ? 0 : r.nextInt(400);
            int want = VssWire.lit(f, w, h, w * 4, l, black, noise, allow);
            int got = FrameStats.scan(f, w, h, w * 4, r.nextBoolean() ? r.nextInt(40) : -1, r.nextInt(200), black, noise, allow).lit;
            same = want == got && got == FrameStats.lit(f, w, h, w * 4, black, noise, allow);
            if (!same) System.out.println("frame " + i + ": VssWire " + want + ", scan " + got);
        }
        C.ok("one pass: the lit pixels are VssWire.lit's on 400 random frames (picture, over the allowance, black)", same);
        C.eq("lit: not asked", FrameStats.NO_LIT, FrameStats.of(fill(8, 8, 9, 9, 9), 8, 8, 32, 24, 0).lit);
        ByteBuffer f = fill(20, 10, 0, 0, 0);
        for (int i = 0; i < 4; i++) f.putInt((40 + i) * 4, px(30, 30, 30));
        f.putInt(44 * 4, px(200, 200, 200));
        C.eq("lit: over the allowance before a picture pixel: the allowance + 1, as VssWire", VssWire.lit(f, 20, 10, 80, l, 5, 50, 3),
                FrameStats.scan(f, 20, 10, 80, -1, 0, 5, 50, 3).lit);
        C.eq("lit: that answer is 4", 4, FrameStats.lit(f, 20, 10, 80, 5, 50, 3));
    }

    /**
     * The CPU of one 640x360 frame (the capture size of black_frame.tsv): the old two stats passes plus VssWire.lit's
     * pass against the one pass. Printed for the kit (the design notes "Frames"); no timing assert.
     */
    static void bench() {
        int w = 640, h = 360, n = 300;
        Random r = new Random(7);
        ByteBuffer f = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) f.putInt(i * 4, px(r.nextInt(64), r.nextInt(64), r.nextInt(64)));
        VssWire.Layout l = VssWire.Layout.of(VssWire.REQUEST);
        long sink = 0;
        for (int i = 0; i < 60; i++) {
            sink += before(f, w, h, w * 4, 24, 120)[0] + VssWire.lit(f, w, h, w * 4, l, 16, 255, Integer.MAX_VALUE - 1);
            sink += FrameStats.scan(f, w, h, w * 4, 24, 120, 16, 255, Integer.MAX_VALUE - 1).mean;
        }
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            sink += before(f, w, h, w * 4, 24, 120)[0] + VssWire.lit(f, w, h, w * 4, l, 16, 255, Integer.MAX_VALUE - 1);
        }
        long t1 = System.nanoTime();
        for (int i = 0; i < n; i++) sink += FrameStats.scan(f, w, h, w * 4, 24, 120, 16, 255, Integer.MAX_VALUE - 1).mean;
        long t2 = System.nanoTime();
        double old = (t1 - t0) / 1e6 / n, one = (t2 - t1) / 1e6 / n;
        System.out.printf("bench: 640x360, stats + lit: two passes %.3f ms/frame, one pass %.3f ms/frame (%.0f %% of before);"
                + " at the 40 ms pace one pass is %.1f %% of one core of this host (%d)%n", old, one, 100 * one / old,
                100 * one / 40.0, sink & 1);
        C.ok("bench: both ran", old > 0 && one > 0);
    }
}

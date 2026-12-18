// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * An alpha8 picture of a scope (row-major, one byte of coverage a pixel, 0 = clear): Lumen Core draws it in the card
 * with one theme ink (overlay.show img, img_w, img_h), so a trace and its graticule differ only by coverage. Counts of
 * a trace become coverage by {@link #trace}: a pixel hit once is clearly visible, a pixel hit by {@code 1/sat} of the
 * samples behind it is full. Graticule marks ({@link #dot}, {@link #hline}, {@link #box}, {@link #ray}) never darken
 * the trace under them. Plain Java.
 */
public final class Plot {
    /** Coverage of a pixel hit once, of the graticule's lines, of a target. */
    public static final int FAINT = 72, LINE = 96, MARK = 160, FULL = 255;

    public final int w, h;
    public final byte[] px;

    public Plot(int w, int h) {
        this.w = w;
        this.h = h;
        this.px = new byte[w * h];
    }

    public int at(int x, int y) { return px[y * w + x] & 0xff; }

    /** Raises the pixel to {@code a} (never lowers it); outside the picture nothing happens. */
    public void dot(int x, int y, int a) {
        if (x < 0 || y < 0 || x >= w || y >= h) return;
        raise(y * w + x, a);
    }

    /** A dotted horizontal line at row {@code y} from {@code x0} to {@code x1} (every other pixel). */
    public void hline(int y, int x0, int x1, int a) {
        for (int x = x0; x <= x1; x += 2) dot(x, y, a);
    }

    /** The outline of a square of half side {@code r} around {@code (cx, cy)}. */
    public void box(int cx, int cy, int r, int a) {
        for (int d = -r; d <= r; d++) {
            dot(cx + d, cy - r, a);
            dot(cx + d, cy + r, a);
            dot(cx - r, cy + d, a);
            dot(cx + r, cy + d, a);
        }
    }

    /** A dotted ray from {@code (cx, cy)} at {@code degrees} (counter-clockwise from the right, up positive), {@code len} long. */
    public void ray(double cx, double cy, double degrees, double len, int a) {
        double rad = Math.toRadians(degrees);
        for (int s = 0; s <= len; s += 2) {
            dot((int) Math.round(cx + s * Math.cos(rad)), (int) Math.round(cy - s * Math.sin(rad)), a);
        }
    }

    /**
     * Coverage of a trace from hit counts ({@code counts.length == w * h}): 0 stays clear, one hit is {@link #FAINT},
     * {@code samples / sat} hits or more are {@link #FULL}, linear between.
     */
    public void trace(int[] counts, int samples, int sat) {
        int full = Math.max(1, samples / Math.max(1, sat));
        for (int i = 0; i < px.length && i < counts.length; i++) {
            int c = counts[i];
            if (c <= 0) continue;
            int a = c >= full ? FULL : FAINT + (FULL - FAINT) * (c - 1) / Math.max(1, full - 1);
            if ((px[i] & 0xff) < a) px[i] = (byte) a;
        }
    }

    /** A line from {@code (x0, y0)} to {@code (x1, y1)}, fractions rounded to pixels, clipped to the picture. */
    public void line(float x0, float y0, float x1, float y1, int a) {
        if (!finite(x0, y0) || !finite(x1, y1)) return;
        int steps = (int) Math.min(4 * (w + h), Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
        for (int i = 0; i <= steps; i++) {
            float t = steps == 0 ? 0 : i / (float) steps;
            dot(Math.round(x0 + (x1 - x0) * t), Math.round(y0 + (y1 - y0) * t), a);
        }
    }

    /** A filled disc of radius {@code r} around {@code (cx, cy)}. */
    public void disc(float cx, float cy, float r, int a) {
        if (!finite(cx, cy) || !(r > 0)) return;
        r = Math.min(r, w);
        for (int y = (int) Math.floor(cy - r); y <= Math.ceil(cy + r); y++) {
            for (int x = (int) Math.floor(cx - r); x <= Math.ceil(cx + r); x++) {
                float dx = x - cx, dy = y - cy;
                if (dx * dx + dy * dy <= r * r) dot(x, y, a);
            }
        }
    }

    /**
     * The outline of a circle around {@code (cx, cy)} (the pixel it rounds to) of radius {@code r} (whole pixels, at most
     * the picture's width): the pixels whose squared distance {@code d} from the centre has {@code r*r - r < d <= r*r + r},
     * all in integers: no angle, no float to round at a pixel's edge, no step count that can overflow, the same ring on
     * every side of the centre. A radius under half a pixel is the centre pixel. The walk is the square around the
     * centre, (2 * radius + 1) squared pixels at most, whatever is outside the picture is dropped.
     */
    public void ring(float cx, float cy, float r, int a) {
        if (!finite(cx, cy) || !(r > 0)) return;
        long ri = Math.round(Math.min(r, w));
        long x0 = Math.round(cx), y0 = Math.round(cy);
        if (ri == 0) {
            put(x0, y0, a);
            return;
        }
        long inner = ri * ri - ri, outer = ri * ri + ri;
        for (long y = y0 - ri; y <= y0 + ri; y++) {
            for (long x = x0 - ri; x <= x0 + ri; x++) {
                long dx = x - x0, dy = y - y0, d = dx * dx + dy * dy;
                if (d > inner && d <= outer) put(x, y, a);
            }
        }
    }

    /** A square of half side {@code half} around {@code (cx, cy)}: its outline, or filled. */
    public void square(float cx, float cy, float half, int a, boolean fill) {
        if (!finite(cx, cy) || !(half > 0)) return;
        half = Math.min(half, w);
        int x0 = Math.round(cx - half), x1 = Math.round(cx + half), y0 = Math.round(cy - half), y1 = Math.round(cy + half);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (fill || y == y0 || y == y1 || x == x0 || x == x1) dot(x, y, a);
            }
        }
    }

    private static boolean finite(float x, float y) { return Float.isFinite(x) && Float.isFinite(y); }

    /** {@link #dot} for a pixel given as longs (a ring around a centre far outside the picture). */
    private void put(long x, long y, int a) {
        if (x < 0 || y < 0 || x >= w || y >= h) return;
        raise((int) (y * w + x), a);
    }

    private void raise(int i, int a) {
        if ((px[i] & 0xff) < a) px[i] = (byte) Math.min(FULL, a);
    }
}

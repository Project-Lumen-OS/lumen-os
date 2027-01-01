// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/** A straight line through the last samples (x, y), by least squares. It turns readings with noise into a clock that is good to a few microseconds. Plain Java. */
final class Line {
    private final double[] xs, ys;
    private int count, next;
    /** The line through what is there, made when somebody asks after a new sample: a screen adds 120 of them in a second. */
    private boolean made;
    private double mx, my, slope;

    Line(int samples) {
        xs = new double[samples];
        ys = new double[samples];
    }

    void add(double x, double y) {
        xs[next] = x;
        ys[next] = y;
        next = (next + 1) % xs.length;
        if (count < xs.length) count++;
        made = false;
    }

    void clear() {
        count = next = 0;
        made = false;
    }

    int size() { return count; }

    private void make() {
        if (made) return;
        made = true;
        // from the first sample on, for the sum of a thousand times since the start has no room for parts of a microsecond
        double x0 = xs[0], y0 = ys[0], sx = 0, sy = 0, top = 0, below = 0;
        for (int i = 0; i < count; i++) {
            sx += xs[i] - x0;
            sy += ys[i] - y0;
        }
        mx = count == 0 ? 0 : x0 + sx / count;
        my = count == 0 ? 0 : y0 + sy / count;
        for (int i = 0; i < count; i++) {
            double x = xs[i] - mx;
            top += x * (ys[i] - my);
            below += x * x;
        }
        slope = below == 0 ? 0 : top / below;
    }

    double slope() {
        make();
        return slope;
    }

    double at(double x) {
        make();
        return my + slope * (x - mx);
    }

    /** How far the samples lie from the line, as a standard deviation. */
    double noise() {
        make();
        double s = 0;
        for (int i = 0; i < count; i++) {
            double d = ys[i] - my - slope * (xs[i] - mx);
            s += d * d / count;
        }
        return Math.sqrt(s);
    }
}

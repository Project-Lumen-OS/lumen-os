// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/** A straight line through the last samples (x, y), by least squares. It turns readings with noise into a clock that is good to a few microseconds. Plain Java. */
final class Line {
    private final double[] xs, ys;
    private int count, next;

    Line(int samples) {
        xs = new double[samples];
        ys = new double[samples];
    }

    void add(double x, double y) {
        xs[next] = x;
        ys[next] = y;
        next = (next + 1) % xs.length;
        if (count < xs.length) count++;
    }

    void clear() { count = next = 0; }

    int size() { return count; }

    private double mean(double[] v) {
        double s = 0;
        for (int i = 0; i < count; i++) s += v[i] / count;
        return s;
    }

    double slope() {
        double mx = mean(xs), my = mean(ys), top = 0, below = 0;
        for (int i = 0; i < count; i++) {
            top += (xs[i] - mx) * (ys[i] - my);
            below += (xs[i] - mx) * (xs[i] - mx);
        }
        return below == 0 ? 0 : top / below;
    }

    double at(double x) { return mean(ys) + slope() * (x - mean(xs)); }

    /** The x whose y is {@code y}. */
    double back(double y) { return mean(xs) + (y - mean(ys)) / slope(); }

    /** How far the samples lie from the line, as a standard deviation. */
    double noise() {
        double k = slope(), mx = mean(xs), my = mean(ys), s = 0;
        for (int i = 0; i < count; i++) {
            double d = ys[i] - my - k * (xs[i] - mx);
            s += d * d / count;
        }
        return Math.sqrt(s);
    }
}

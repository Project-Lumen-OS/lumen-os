// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/** The beat of the screen out of the times of its vsyncs: when one was, and how long it is to the next. Plain Java. */
final class Frames implements Beat {
    /** Some seconds. Glasses listen every half a second and go by the period in between, and a hundredth of a per cent of it lets the flash of DLP-Link in. */
    private final Line line = new Line(1_200);
    /** So many in a row beside the line are no hiccup but another beat. */
    private static final int OTHER = 30;
    private int beside;
    /** A vsync that is told so much too late or too early says nothing about the screen. */
    private static final double LATE_US = 400;
    private double lastUs, period;
    private long lastNo;

    synchronized void seen(long ns) {
        double us = ns / 1000.0;
        if (line.size() == 0) {
            begin(us);
            return;
        }
        if (line.size() == 1) period = us - lastUs;
        double from = line.size() < 3 ? lastUs : line.at(lastNo);
        long no = lastNo + Math.max(1, Math.round((us - from) / period));
        if (line.size() >= 8 && Math.abs(us - line.at(no)) > (line.size() < 60 ? period / 4 : LATE_US)) {
            if (line.size() >= 60 && ++beside < OTHER) return;
            line.clear();                                        // another mode of the screen: from the start
            begin(us);
            return;
        }
        beside = 0;
        line.add(no, us);
        lastNo = no;
        lastUs = us;
        if (line.size() >= 3) period = line.slope();
    }

    private void begin(double us) {
        beside = 0;
        lastNo = 0;
        lastUs = us;
        line.add(0, us);
    }

    @Override public synchronized boolean known() { return line.size() >= 60; }

    synchronized double periodUs() { return period; }

    /** The last beat that is not later than {@code us}. */
    synchronized double before(double us) {
        long no = lastNo + (long) Math.floor((us - line.at(lastNo)) / period);
        return line.at(no);
    }

    /** The screen of Android beats once for both eyes at 60 Hz, and once for each at 120. */
    private int each() { return period < 12_000 ? 2 : 1; }

    @Override public synchronized double pairUs() { return each() * period; }

    /** Of two vsyncs for one pair it is always the same one, or the eyes would change with every beacon. */
    @Override public synchronized double pairBefore(double us) {
        long no = lastNo + (long) Math.floor((us - line.at(lastNo)) / period);
        return line.at(no - Math.floorMod(no, (long) each()));
    }

    @Override public synchronized String words() { return String.format("%.4f Hz, noise %.0f us, %d frames", 1e6 / period, line.noise(), line.size()); }
}

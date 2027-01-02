// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.function.Consumer;

/**
 * The beat of the screen out of the times of its vsyncs: when one was, and how long it is to the next. At 60 Hz a pair begins with each vsync, so the sides are known. At 120 Hz each eye has a vsync of
 * its own, and nothing in Android says which of two is the left one. So the count that begins is taken for right, and when the beat jumps, the next count goes on from the last pair of the one before: the
 * eyes do not change sides. Plain Java.
 */
final class Frames implements Beat {
    /** Some seconds. Glasses listen every half a second and go by the period in between, and a hundredth of a per cent of it lets the flash of DLP-Link in. */
    private static final int SAMPLES = 1_200;
    /** So many make a beat that one can go by, and the first of them show whether it is one at all. */
    private static final int ENOUGH = 60, FIRST = 8;
    /**
     * A vsync beside the line, or one that leaves a number out, weighs so much against one that is right. So thirty in a row are no hiccup but another beat, and so is every second one over a
     * longer time: that is how 60 Hz look on the line of 30, and the other way round.
     */
    private static final int STRANGE = 3, OTHER = 90;
    /** A vsync that is told so much too late or too early says nothing about the screen. */
    private static final double LATE_US = 400;
    /** So long after the last good vsync a beat still says where the next one is. */
    private static final double HOLDS_US = 10_000_000;

    /** The beat before a jump: where a pair began, how long it was, and the last vsync that fitted. */
    private record Former(double startUs, double pairUs, double lastUs) {}

    private final Consumer<String> say;
    private final Line line = new Line(SAMPLES);
    private Former former;
    private int strange;
    /** At 120 Hz: a pair does not begin with the vsync number 0 but with the next one. */
    private boolean second;
    private double lastUs, period;
    private long lastNo;

    Frames(Consumer<String> say) { this.say = say; }

    synchronized void seen(long ns) {
        double us = ns / 1000.0;
        if (line.size() == 0) {
            begin(us);
            return;
        }
        if (line.size() == 1) period = us - lastUs;
        double from = line.size() < 3 ? lastUs : line.at(lastNo);
        long no = lastNo + Math.max(1, Math.round((us - from) / period));
        boolean counted = line.size() >= ENOUGH, fits = line.size() < FIRST || Math.abs(us - line.at(no)) <= (counted ? LATE_US : period / 4);
        if (counted) strange = Math.max(0, strange + (fits && no == lastNo + 1 ? -1 : STRANGE));
        if (counted ? strange >= OTHER : !fits) {
            if (counted) former = new Former(start(lastUs), each() * period, lastUs);
            line.clear();                                        // another beat of the screen: from the start
            begin(us);
            return;
        }
        if (!fits) return;
        line.add(no, us);
        lastNo = no;
        lastUs = us;
        if (line.size() >= 3) period = line.slope();
        if ((line.size() == FIRST || line.size() == ENOUGH) && line.noise() > LATE_US) {
            line.clear();                                        // one was lost where the count began, and every number after it is wrong
            begin(us);
        }
        if (line.size() == ENOUGH && former != null) goOn();
    }

    private void begin(double us) {
        strange = 0;
        second = false;
        lastNo = 0;
        lastUs = us;
        line.add(0, us);
    }

    /** The new beat is known. Of two vsyncs for one pair the first is the one that lies nearer to where the former pairs would begin now. */
    private void goOn() {
        Former f = former;
        former = null;
        double pair = each() * period, at = line.at(0), gap = at - f.lastUs;
        double beside = Math.IEEEremainder(at - f.startUs, f.pairUs);           // from the nearest pair of the former beat to our number 0
        boolean one = each() == 1;
        if (!one && Math.abs(beside) > f.pairUs / 4) {
            second = true;
            beside -= Math.copySign(f.pairUs / 2, beside);
        }
        double drift = gap * Math.abs(pair - f.pairUs) / f.pairUs;
        boolean sure = one || Math.abs(beside) < pair / 8 && drift < pair / 8 && gap <= HOLDS_US;
        say.accept(String.format("the screen has another beat, %.4f Hz, %.0f us beside the former one after %.1f s%s", 1e6 / period, beside, gap / 1e6, sure ? "" : ": the eyes may have changed sides"));
    }

    private boolean bridges(double us) { return former != null && us - former.lastUs <= HOLDS_US; }

    @Override public synchronized boolean known(double us) { return line.size() >= ENOUGH ? us - lastUs <= HOLDS_US : bridges(us); }

    synchronized double periodUs() { return period; }

    /** The screen of Android beats once for both eyes at 60 Hz, and once for each at 120. */
    private int each() { return period < 12_000 ? 2 : 1; }

    @Override public synchronized double pairUs() { return former != null ? former.pairUs : each() * period; }

    /** Of two vsyncs for one pair it is always the same one, or the eyes would change with every beacon. */
    private double start(double us) {
        double later = second ? period : 0;
        long no = lastNo + (long) Math.floor((us - later - line.at(lastNo)) / period);
        return line.at(no - Math.floorMod(no, (long) each())) + later;
    }

    @Override public synchronized double pairBefore(double us) {
        return former != null ? former.startUs + Math.floor((us - former.startUs) / former.pairUs) * former.pairUs : start(us);
    }

    @Override public synchronized String words() { return String.format("%.4f Hz, noise %.0f us, %d frames", 1e6 / period, line.noise(), line.size()); }
}

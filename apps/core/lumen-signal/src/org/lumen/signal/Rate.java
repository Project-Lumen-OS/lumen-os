// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

/**
 * One rate, in mHz, with the step its vendor reads it in. The vendors speak three units: 1/100 Hz for an HDMI input,
 * mHz for the film of an app, whole Hz for the chip and the panel. Here they become one value, so nobody can take one
 * unit for another. Immutable, plain Java, host tested (RateTest).
 */
public final class Rate {
    /** The read steps of our vendors, mHz: the MI_EXTIN input timing (0.1 Hz) and a chip or panel rate cut to whole Hz. */
    public static final int TENTH_HZ = 100, WHOLE_HZ = 1000;
    /** Unknown: nothing read, or nothing plausible. */
    public static final Rate NONE = new Rate(0, 0);

    /** The nominal rates of the timing tables, mHz: CTA-861 and the common PC rates. */
    private static final int[] TABLE = {23976, 24000, 25000, 29970, 30000, 47952, 48000, 50000, 56000, 59940, 60000, 70000,
            72000, 75000, 85000, 90000, 100000, 119880, 120000, 143856, 144000, 165000, 239760, 240000};
    /** The whole rates whose 1000/1001 twin (23.976, 29.97, 59.94, 119.88) a rate in 1/100 Hz can stand for. */
    private static final int NTSC_MIN = 20, NTSC_MAX = 300;

    /** mHz, 0 = unknown */
    public final int milli;
    /** the step of the read in mHz, 0 = unknown (then nothing is said about judder) */
    public final int stepMilli;

    private Rate(int milli, int stepMilli) {
        this.milli = milli;
        this.stepMilli = stepMilli;
    }

    /**
     * A read in 1/100 Hz: the 1000/1001 rates exactly (2397 or 2398 is 23.976 Hz, 5994 is 59.94), any other one as it
     * is (5990 is 59.9). {@code stepMilli}: the step of that vendor's read, 0 = unknown.
     */
    public static Rate centi(int centi, int stepMilli) {
        if (centi <= 0) return NONE;
        int n = (int) Math.round(centi * 1001 / 100000.0);
        if (n >= NTSC_MIN && n <= NTSC_MAX && centi % 100 != 0 && Math.abs(centi - n * 100000.0 / 1001) < 1) {
            return new Rate((int) Math.round(n * 1000000.0 / 1001), stepMilli);
        }
        return new Rate(centi * 10, stepMilli);
    }

    /** A read in mHz, exact to one. */
    public static Rate milli(int milli) { return milli <= 0 ? NONE : new Rate(milli, 1); }

    /** A read in whole Hz, cut down: 23 is 23.0 up to 23.999. */
    public static Rate wholeHz(int hz) { return hz <= 0 ? NONE : new Rate(hz * WHOLE_HZ, WHOLE_HZ); }

    public boolean known() { return milli > 0; }

    /** In 1/100 Hz, cut down as the vendor writes it: 23.976 Hz is 2397, 59.94 is 5994. */
    public int centi() { return milli / 10; }

    /** The table rate this read stands for (within 0.5 %), {@link #NONE} when it is none of them. */
    public Rate nominal() {
        if (milli <= 0) return NONE;
        int best = 0, bestDiff = Integer.MAX_VALUE;
        for (int t : TABLE) {
            int d = Math.abs(milli - t);
            if (d < bestDiff) { best = t; bestDiff = d; }
        }
        return bestDiff * 200L <= best ? new Rate(best, stepMilli) : NONE;
    }

    /**
     * This rounded input read narrowed by the {@code chip} read of the same moment. The X50 family rounds the input to
     * 0.1 Hz, so 23.976 and 29.97 Hz read 24.0 and 30.0 like 24 and 30 Hz, while its chip read, the receiver's mHz cut
     * to whole Hz, says 23 and 29 (a tester's X50 Ultra with a signal generator, 2026-12-01). Where the read leaves two
     * table rates and a whole multiple of only one fits the chip read, that one; else the read as it is (a chip at
     * another rate fits neither, a read of 60.0 leaves 60 alone).
     */
    public Rate narrowed(Rate chip) {
        if (!known() || stepMilli <= 0 || !chip.known() || chip.stepMilli <= 0) return this;
        int half = stepMilli / 2, near = 0, fit = 0, fits = 0;
        for (int t : TABLE) {
            if (t < milli - half || t >= milli + half) continue;
            near++;
            long times = Math.max(1, (chip.milli + t - 1) / t);
            if (times * t < (long) chip.milli + chip.stepMilli) { fit = t; fits++; }
        }
        return near > 1 && fits == 1 ? new Rate(fit, stepMilli) : this;
    }

    /** Two reads that name the same rate: the same table rate, or within 0.5 % outside the table. */
    public boolean same(Rate o) {
        Rate a = nominal(), b = o.nominal();
        if (a.known() || b.known()) return a.milli == b.milli;
        return known() && o.known() && Math.abs(milli - o.milli) * 200L <= Math.max(milli, o.milli);
    }

    /** "23.976", "59.94", "60" (dec = the language's separator), empty when unknown. */
    public String text(char dec) {
        if (milli <= 0) return "";
        int whole = milli / 1000, frac = milli % 1000;
        if (frac == 0) return Integer.toString(whole);
        String f = String.valueOf(1000 + frac).substring(1);
        while (f.endsWith("0")) f = f.substring(0, f.length() - 1);
        return whole + String.valueOf(dec) + f;
    }

    @Override public boolean equals(Object o) {
        return o instanceof Rate && ((Rate) o).milli == milli && ((Rate) o).stepMilli == stepMilli;
    }

    @Override public int hashCode() { return milli * 31 + stepMilli; }

    @Override public String toString() { return known() ? text('.') + " Hz" : "unknown"; }
}

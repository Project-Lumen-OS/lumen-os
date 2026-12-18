// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * Code values to light, as a picture scope reads them: an 8-bit code of the feed, its range (full 0..255 or limited
 * 16..235, {@link #level}) to the normalised signal E' (0..1), and E' to nits by one transfer:
 * <ul>
 * <li>{@link #pq()}: SMPTE ST 2084 (HDR10, Dolby Vision), absolute, 0..10000 nits;</li>
 * <li>{@link #hlg(double)}: ITU-R BT.2100 HLG, the inverse OETF and the OOTF of a display of that peak
 *     (system gamma 1.2 at 1000 nits, BT.2100 note 5f); a grey code gives Lw * E^gamma;</li>
 * <li>{@link #gamma(double, double)}: a power law to a peak (SDR: BT.1886 gamma 2.4 with a zero black; the light on
 *     the screen of a projector's own output picture: gamma 2.2 and the screen's peak).</li>
 * </ul>
 * {@link #signal} is the inverse, for the lines of a graticule. Plain Java.
 */
public abstract class Transfer {
    /** Codes of black and of nominal white in the limited (video) range of 8 bits. */
    public static final int LIMITED_BLACK = 16, LIMITED_WHITE = 235, FULL_WHITE = 255;
    /** ST 2084 constants (m1, m2, c1, c2, c3) and its absolute peak. */
    static final double M1 = 2610.0 / 16384.0, M2 = 2523.0 / 4096.0 * 128.0, C1 = 3424.0 / 4096.0,
            C2 = 2413.0 / 4096.0 * 32.0, C3 = 2392.0 / 4096.0 * 32.0, PQ_PEAK = 10000.0;
    /** BT.2100 HLG constants. */
    static final double HLG_A = 0.17883277, HLG_B = 1.0 - 4.0 * 0.17883277, HLG_C = 0.5 - 0.17883277 * Math.log(4.0 * 0.17883277);

    /** Light in nits of the normalised signal {@code e} (clamped to 0..1). */
    public abstract double nits(double e);

    /** The normalised signal (0..1) of {@code nits} (clamped to the transfer's range). */
    public abstract double signal(double nits);

    /** The brightest light this transfer reaches (at E' = 1). */
    public double peak() { return nits(1.0); }

    /** E' of an 8-bit code: full range code/255, limited range (code - 16)/219; clamped to 0..1. */
    public static double level(int code, boolean limited) {
        double e = limited ? (code - LIMITED_BLACK) / (double) (LIMITED_WHITE - LIMITED_BLACK) : code / (double) FULL_WHITE;
        return clamp(e);
    }

    /** The 8-bit code nearest to E' {@code e} in that range. */
    public static int code(double e, boolean limited) {
        double c = limited ? LIMITED_BLACK + clamp(e) * (LIMITED_WHITE - LIMITED_BLACK) : clamp(e) * FULL_WHITE;
        return (int) Math.round(c);
    }

    /** Nits of every 8-bit code in that range (index = code). */
    public double[] lut(boolean limited) {
        double[] t = new double[256];
        for (int c = 0; c < 256; c++) t[c] = nits(level(c, limited));
        return t;
    }

    /** E' inside 0..1; -0.0 is 0 as well (a power of -0.0 would be -0.0 nits). */
    static double clamp(double e) { return e <= 0 ? 0 : e > 1 ? 1 : e; }

    /** SMPTE ST 2084 (PQ). */
    public static Transfer pq() {
        return new Transfer() {
            @Override public double nits(double e) {
                double p = Math.pow(clamp(e), 1.0 / M2);
                return PQ_PEAK * Math.pow(Math.max(p - C1, 0.0) / (C2 - C3 * p), 1.0 / M1);
            }

            @Override public double signal(double nits) {
                double y = Math.pow(Math.max(0.0, Math.min(PQ_PEAK, nits)) / PQ_PEAK, M1);
                return Math.pow((C1 + C2 * y) / (1.0 + C3 * y), M2);
            }
        };
    }

    /** BT.2100 HLG on a display of peak {@code lw} nits (at least 1). */
    public static Transfer hlg(double lw) { return new Hlg(lw); }

    /** BT.2100 HLG: the inverse OETF, then the OOTF of a display of that peak (a named class: PIT rows name it). */
    static final class Hlg extends Transfer {
        private final double peak, gamma;

        Hlg(double lw) {
            peak = Math.max(1.0, lw);
            gamma = 1.2 + 0.42 * Math.log10(peak / 1000.0);
        }

        @Override public double nits(double e) {
            double x = clamp(e);
            double scene = x <= 0.5 ? x * x / 3.0 : (Math.exp((x - HLG_C) / HLG_A) + HLG_B) / 12.0;
            return peak * Math.pow(scene, gamma);
        }

        @Override public double signal(double nits) {
            double scene = Math.pow(Math.max(0.0, Math.min(peak, nits)) / peak, 1.0 / gamma);
            return scene <= 1.0 / 12.0 ? Math.sqrt(3.0 * scene) : HLG_A * Math.log(12.0 * scene - HLG_B) + HLG_C;
        }
    }

    /** A power law {@code gamma} to {@code peak} nits (at least 1). */
    public static Transfer gamma(final double gamma, double peak) {
        final double top = Math.max(1.0, peak);
        return new Transfer() {
            @Override public double nits(double e) { return top * Math.pow(clamp(e), gamma); }

            @Override public double signal(double nits) { return Math.pow(Math.max(0.0, Math.min(top, nits)) / top, 1.0 / gamma); }
        };
    }
}

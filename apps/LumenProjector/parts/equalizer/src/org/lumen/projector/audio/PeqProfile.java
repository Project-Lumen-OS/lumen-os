// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import java.util.Arrays;

/**
 * What the equalizer of a projector can do, and the maths of its curves (plain Java). The vendor's filters of the built-in
 * speaker are peaking filters (RBJ, 48 kHz); a curve has one gain for each of the {@link #centres}, all with Q 1.0.
 * Gains are counted in half decibels, as the user steps them.
 *
 * <p>The filters have no preamp of their own, so a curve goes out lowered as a whole: 0.5 dB at a time until the filters
 * together lift nothing by more than +3 dB, and by at most 6 dB (the vendor's own DTS curve peaks at +5.5 dB). A curve
 * of the user may lift by up to +6 dB together, however far each band could go alone.
 */
public final class PeqProfile {
    /** The presets of every projector, in the order of their choice; {@link #custom} follows them. */
    public static final int FLAT = 0, BASS = 1, VOICE = 2, NIGHT = 3;
    /** The one curve of a projector that has the same for every sound mode. */
    public static final int ANY_MODE = 0;
    static final int Q_TENTH = 10;
    private static final int LOWEST_HALF = -12;
    private static final double OWN_CAP_DB = 6.0, SENT_PEAK_DB = 3.0, TOLERANCE_DB = 0.05, RATE = 48_000.0;
    private static final int MOST_SHIFT_HALF = 12, GRID = 600;
    /** 20 Hz to 20 kHz: the cosine and the sine of each point and of its double. */
    private static final double[] COS = new double[GRID], SIN = new double[GRID], COS2 = new double[GRID], SIN2 = new double[GRID];

    static {
        double lo = Math.log(20.0), hi = Math.log(20_000.0);
        for (int i = 0; i < GRID; i++) {
            double w = 2 * Math.PI * Math.exp(lo + (hi - lo) * i / (GRID - 1)) / RATE;
            COS[i] = Math.cos(w);
            SIN[i] = Math.sin(w);
            COS2[i] = Math.cos(2 * w);
            SIN2[i] = Math.sin(2 * w);
        }
    }

    /** The preferences file of the user's choice (device protected). */
    final String store;
    private final int[] centres;
    private final int[][] presets;
    private final int[] modes, highest;

    /**
     * @param centres the filters, Hz
     * @param presets their gains in the order of {@link #FLAT} to {@link #NIGHT}, half dB
     * @param modes   the sound modes, as the vendor numbers them, that have a curve each, none = one curve for all
     * @param highest how far the user may lift each band of a curve of their own, half dB; null = presets only
     */
    public PeqProfile(String store, int[] centres, int[][] presets, int[] modes, int[] highest) {
        this.store = store;
        this.centres = centres;
        this.presets = presets;
        this.modes = modes;
        this.highest = highest;
    }

    /**
     * Seven bands from 60 Hz, a curve for each of {@code modes}, the user may draw one. The first band goes up to +3 dB only: the
     * amplifier tables of the built-in speakers cut 60 Hz by 13 to 21 dB, and more would only eat the headroom.
     */
    public static PeqProfile drawn(String store, int... modes) {
        return new PeqProfile(store, new int[] {60, 150, 400, 1_000, 2_400, 6_000, 15_000}, new int[][] {
                {0, 0, 0, 0, 0, 0, 0},
                {4, 9, 3, 0, 0, 0, 1},
                {-4, -4, -1, 3, 6, 3, 0},
                {-8, -6, -2, 0, 3, 2, 0},
        }, modes, new int[] {6, 12, 12, 12, 12, 12, 12});
    }

    public int bands() { return centres.length; }

    int centre(int band) { return centres[band]; }

    /** Every sound mode has a curve of its own. */
    public boolean perMode() { return modes.length > 0; }

    /** There is a curve for the sound mode {@code mode}. */
    public boolean hasMode(int mode) {
        if (!perMode()) return true;
        for (int m : modes) if (m == mode) return true;
        return false;
    }

    /** The user can draw a curve. */
    public boolean own() { return highest != null; }

    /** The number that the user's own curve has among the presets. */
    public int custom() { return presets.length; }

    /** How many choices there are: the presets, and the own curve where there is one. */
    public int choices() { return presets.length + (own() ? 1 : 0); }

    public int[] lowest() {
        int[] out = new int[bands()];
        Arrays.fill(out, LOWEST_HALF);
        return out;
    }

    public int[] highest() { return highest.clone(); }

    int[] preset(int p) { return presets[p >= 0 && p < presets.length ? p : FLAT].clone(); }

    /** The preset with exactly this curve, else {@link #custom}. */
    public int match(int[] half) {
        for (int p = 0; p < presets.length; p++) if (Arrays.equals(presets[p], half)) return p;
        return custom();
    }

    /** Every band within its limits (a broken store reaches no vendor). */
    int[] within(int[] half) {
        int[] out = new int[bands()];
        for (int b = 0; b < out.length && b < half.length; b++) out[b] = Math.max(LOWEST_HALF, Math.min(highest[b], half[b]));
        return out;
    }

    static boolean flat(int[] half) {
        for (int v : half) if (v != 0) return false;
        return true;
    }

    /** The bands together stay within what a curve of the user may lift. */
    public boolean allowed(int[] half) { return peakDb(half, 0) <= OWN_CAP_DB + TOLERANCE_DB; }

    /** The gains that go to the vendor, in 0.1 dB. */
    int[] sent(int[] half) {
        int shift = 0;
        while (peakDb(half, shift) > SENT_PEAK_DB + TOLERANCE_DB && shift > -MOST_SHIFT_HALF) shift--;
        int[] out = new int[half.length];
        for (int b = 0; b < out.length; b++) out[b] = (half[b] + shift) * 5;
        return out;
    }

    /** The highest point of the filters together between 20 Hz and 20 kHz, each lowered by {@code shift}. */
    private double peakDb(int[] half, int shift) {
        double[] sum = new double[GRID];
        for (int b = 0; b < half.length; b++) if (half[b] + shift != 0) add(sum, centres[b], (half[b] + shift) / 2.0);
        double max = Double.NEGATIVE_INFINITY;
        for (double v : sum) max = Math.max(max, v);
        return max;
    }

    private static void add(double[] sum, double centre, double gainDb) {
        double a = Math.pow(10.0, gainDb / 40.0), w0 = 2 * Math.PI * centre / RATE, al = Math.sin(w0) / (2 * Q_TENTH / 10.0);
        double b0 = 1 + al * a, b1 = -2 * Math.cos(w0), b2 = 1 - al * a, a0 = 1 + al / a, a2 = 1 - al / a;
        for (int i = 0; i < GRID; i++) {
            double nr = b0 + b1 * COS[i] + b2 * COS2[i], ni = -(b1 * SIN[i] + b2 * SIN2[i]);
            double dr = a0 + b1 * COS[i] + a2 * COS2[i], di = -(b1 * SIN[i] + a2 * SIN2[i]);
            sum[i] += 10.0 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
        }
    }

    /** "+1.5", "−2", "0". */
    public static String label(int half) {
        int v = Math.abs(half);
        return (half > 0 ? "+" : half < 0 ? "−" : "") + v / 2 + (v % 2 == 0 ? "" : ".5");
    }

    /** The name of a band: 60, 400, 1k, 2.4k. */
    public String bandLabel(int band) {
        int f = centres[band];
        if (f < 1000) return Integer.toString(f);
        return f / 1000 + (f % 1000 == 0 ? "" : "." + f % 1000 / 100) + "k";
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The black floor (Tmin) of a Dolby Vision display target file, as the vendor's DV config parser reads it (plain Java,
 * no Android). On the families whose image carries the vendor's DV parser and the EDID bridge's dv verbs, the DM target
 * is built from a factory cfg overridden by a "user" text file the vendor writes itself, one block per picture mode:
 *
 * <pre>
 * [Global]
 * Tmax = 235.3316
 * Tmin = 0.1000
 * Tgamma = 2.200
 * TPrimaries = ...
 *
 * [PictureMode = 0]
 * ...
 * </pre>
 *
 * Every Tmin line of those files is written "Tmin = d.dddd" (the vendor's %.4f). Lumen Core's dv_black (Core API 11,
 * {@link DvBlackCap}) puts copies with another floor into the bridge's RAM layer: {@link #withTmin} rewrites only the
 * value bytes of those lines (same width, so the file keeps its length and every other byte), {@link #allowed} is the
 * gate before a copy goes to the bridge (the bridge runs the same rule itself), {@link #vsvdbMin} gives the inputs' EDID
 * Dolby block the matching floor for players that tone map themselves (low latency DV).
 *
 * <p>Why {@link #CORRECTED} = 0.005 nit: the stock files say 0.1 nit, so the DM squeezes everything darker into black
 * and its L2 power trims (trim_power below 2048) lift that black point visibly (0.1 nit is about 18 codes of 1023 at
 * trim_power 1341), which also keeps the projector's dynamic black from seeing a black frame. 0.005 is the default of
 * Dolby's own parser for Tmin (its parameter table: default 0.005, range 0.00001..2), the black of a typical mastering
 * display, and what a laser projector with dynamic black reaches in dark scenes (rated dynamic contrast 100,000:1 at a
 * Tmax of 300..500 nit). Numbers: the design notes, DvTargetTest,
 * DvModelTest.
 */
public final class DvTarget {
    /** The corrected black floor in nit. */
    public static final double CORRECTED = 0.005;
    /** The floors a copy may hold (the bridge's DV_TMIN_LO..DV_TMIN_HI): 0.0001..0.9999 nit, four decimals. */
    public static final double MIN = 0.0001, MAX = 0.9999;
    static final String PREFIX = "Tmin = ";
    /** "Tmin = d.dddd": the shape of every Tmin line the vendor writes. */
    static final int LINE = PREFIX.length() + 6;
    /** SMPTE ST 2084 constants. */
    private static final double M1 = 2610.0 / 16384, M2 = 2523.0 / 4096 * 128, C1 = 3424.0 / 4096, C2 = 2413.0 / 4096 * 32,
            C3 = 2392.0 / 4096 * 32;

    private DvTarget() {}

    /** The value of every Tmin line in file order. IllegalArgumentException for a Tmin line of another shape. */
    public static double[] tmins(byte[] text) {
        List<int[]> at = lines(text);
        double[] v = new double[at.size()];
        for (int k = 0; k < v.length; k++) v[k] = value(text, at.get(k)[0]);
        return v;
    }

    /**
     * A copy of {@code text} whose every Tmin line holds {@code nit} (four decimals): byte for byte the same file but
     * the six value bytes of those lines. IllegalArgumentException when the file has no Tmin line, a Tmin line of
     * another shape, or {@code nit} is outside {@link #MIN}..{@link #MAX}.
     */
    public static byte[] withTmin(byte[] text, double nit) {
        List<int[]> at = lines(text);
        double[] v = new double[at.size()];
        java.util.Arrays.fill(v, nit);
        return withTmins(text, v);
    }

    /**
     * A copy of {@code text} whose k-th Tmin line holds {@code nit[k]}: how Core puts another file's floors back (the
     * stock floor over a layer that held the corrected one). IllegalArgumentException as {@link #withTmin}, or when the
     * counts differ.
     */
    public static byte[] withTmins(byte[] text, double[] nit) {
        List<int[]> at = lines(text);
        if (at.isEmpty()) throw new IllegalArgumentException("no Tmin line");
        if (nit.length != at.size()) throw new IllegalArgumentException("Tmin lines " + at.size() + " != " + nit.length);
        byte[] c = text.clone();
        for (int k = 0; k < nit.length; k++) {
            byte[] v = format(nit[k]).getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(v, 0, c, at.get(k)[0] + PREFIX.length(), v.length);
        }
        return c;
    }

    /**
     * The gate before a copy goes to the bridge (and the bridge's own rule, lumen_edid.sh dv_tmin_only): the same
     * length, ending with a newline, and every line that differs is a Tmin line in both whose new value is "0.dddd"
     * within {@link #MIN}..{@link #MAX}. A copy equal to {@code base} passes.
     */
    public static boolean allowed(byte[] base, byte[] copy) {
        if (base == null || copy == null || base.length != copy.length || copy.length == 0) return false;
        if (copy[copy.length - 1] != '\n') return false;
        int s = 0;
        while (s < base.length) {
            int e = s;
            while (e < base.length && base[e] != '\n') e++;
            if (!same(base, copy, s, e + (e < base.length ? 1 : 0))) {
                if (!tminLine(base, s, e) || !tminLine(copy, s, e) || copy[s + PREFIX.length()] != '0') return false;
                if (e < base.length && copy[e] != base[e]) return false;
                double v = value(copy, s);
                if (v < MIN || v > MAX) return false;
            }
            s = e + 1;
        }
        return true;
    }

    /** True when both files hold the same Tmax lines (the vendor rewrote no screen size into {@code a}). */
    public static boolean sameTmax(byte[] a, byte[] b) {
        return keyLines(a, "Tmax").equals(keyLines(b, "Tmax"));
    }

    /** True when every Tmin line of {@code text} holds {@code nit} (and there is one). */
    public static boolean all(byte[] text, double nit) {
        try {
            double[] v = tmins(text);
            if (v.length == 0) return false;
            for (double x : v) if (!format(x).equals(format(nit))) return false;
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** The PQ signal (0..1, SMPTE ST 2084) of a luminance in nit. */
    public static double pq(double nit) {
        double y = Math.pow(Math.max(nit, 0) / 10000.0, M1);
        return Math.pow((C1 + C2 * y) / (1 + C3 * y), M2);
    }

    /** The luminance in nit of a PQ signal (0..1). */
    public static double nit(double pq) {
        if (pq <= 0) return 0;
        double e = Math.pow(pq, 1 / M2);
        return 10000.0 * Math.pow(Math.max(e - C1, 0) / (C2 - C3 * e), 1 / M1);
    }

    /** The 12-bit PQ code of a luminance (Dolby's tMinPq / tMaxPq). */
    public static int pq12(double nit) {
        return (int) Math.round(pq(nit) * 4095);
    }

    /**
     * The Target Min PQ code (5 bits, PQ = 20 x code) of a version 2 Dolby VSVDB for a floor of {@code tmin} nit: the
     * highest code whose PQ does not exceed it (0.005 nit -> 3 = PQ 60 = 0.0047 nit; the stock 0.1 nit -> 12 = PQ 240 =
     * 0.0865 nit, what the stock EDID files say).
     */
    public static int vsvdbMin(double tmin) {
        return Math.max(0, Math.min(31, pq12(tmin) / 20));
    }

    /** The value as the vendor writes it: four decimals, a dot. */
    static String format(double nit) {
        if (!(nit >= MIN && nit <= MAX)) throw new IllegalArgumentException("Tmin " + nit + " out of range");
        return String.format(Locale.ROOT, "%.4f", nit);
    }

    /** The start of every Tmin line (with its end); a line that starts "Tmin" in another shape is refused. */
    private static List<int[]> lines(byte[] text) {
        List<int[]> out = new ArrayList<>();
        int s = 0;
        while (s < text.length) {
            int e = s;
            while (e < text.length && text[e] != '\n') e++;
            if (startsWith(text, s, e, "Tmin")) {
                if (!tminLine(text, s, e)) {
                    throw new IllegalArgumentException("a Tmin line of another shape: "
                            + new String(text, s, e - s, StandardCharsets.US_ASCII));
                }
                out.add(new int[] {s, e});
            }
            s = e + 1;
        }
        return out;
    }

    /** The KEY lines of a file ("Tmax = 235.3316"), in order. */
    private static List<String> keyLines(byte[] text, String key) {
        List<String> out = new ArrayList<>();
        int s = 0;
        while (s < text.length) {
            int e = s;
            while (e < text.length && text[e] != '\n') e++;
            if (startsWith(text, s, e, key + " ") || startsWith(text, s, e, key + "=")) {
                out.add(new String(text, s, e - s, StandardCharsets.US_ASCII));
            }
            s = e + 1;
        }
        return out;
    }

    /** text[s..e) is "Tmin = d.dddd" exactly. */
    private static boolean tminLine(byte[] t, int s, int e) {
        if (e - s != LINE || !startsWith(t, s, e, PREFIX)) return false;
        int v = s + PREFIX.length();
        if (!digit(t[v]) || t[v + 1] != '.') return false;
        for (int k = v + 2; k < e; k++) if (!digit(t[k])) return false;
        return true;
    }

    private static double value(byte[] t, int lineStart) {
        return Double.parseDouble(new String(t, lineStart + PREFIX.length(), 6, StandardCharsets.US_ASCII));
    }

    private static boolean startsWith(byte[] t, int s, int e, String p) {
        if (e - s < p.length()) return false;
        for (int k = 0; k < p.length(); k++) if (t[s + k] != p.charAt(k)) return false;
        return true;
    }

    private static boolean same(byte[] a, byte[] b, int s, int e) {
        for (int k = s; k < e; k++) if (a[k] != b[k]) return false;
        return true;
    }

    private static boolean digit(byte b) {
        return b >= '0' && b <= '9';
    }
}

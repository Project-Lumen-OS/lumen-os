// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.Locale;

/**
 * Numbers and names of a scope card, the same in every language (digits, units Core's signal panel prints too): nits
 * with the precision a log axis needs, a refresh rate in 1/100 Hz with the 1000/1001 rates in full, a size, the HDR
 * kind of the signal reader, the receiver's colour format. Plain Java.
 */
public final class Fmt {
    private Fmt() {}

    /** The HDR kinds of the signal reader's hdr_type (vendor getHdrType: 0 SDR, 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid). */
    static final String[] HDR = {"SDR", "HDR10", "Dolby Vision", null, "HLG", "HDR10+", "HDR Vivid"};
    /** The 1000/1001 rates and how they read (signal panel rule). */
    static final int[] NTSC_CENTI = {2397, 2997, 4795, 5994, 11988};
    static final String[] NTSC_TEXT = {"23.976", "29.97", "47.952", "59.94", "119.88"};

    /** Nits: below 0.1 as "<0.1", below 10 with one decimal, else whole. */
    public static String nits(double n) {
        if (Double.isNaN(n) || n < 0) return "?";
        if (n < 0.1) return "<0.1";
        if (n < 10) return String.format(Locale.ROOT, "%.1f", n);
        return String.valueOf(Math.round(n));
    }

    /** A rate in 1/100 Hz: 2397 reads 23.976, 2400 reads 24, 5000 reads 50, 14385 reads 143.85. */
    public static String rate(int centi) {
        for (int i = 0; i < NTSC_CENTI.length; i++) if (Math.abs(centi - NTSC_CENTI[i]) <= 1) return NTSC_TEXT[i];
        if (centi % 100 == 0) return String.valueOf(centi / 100);
        String s = String.format(Locale.ROOT, "%.2f", centi / 100.0);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }

    /** "3840×2160 @ 23.976 Hz", the size alone without a rate, null without a size. */
    public static String mode(int w, int h, int centi) {
        if (w <= 0 || h <= 0) return null;
        String s = w + "\u00d7" + h;
        return centi > 0 ? s + " @ " + rate(centi) + " Hz" : s;
    }

    /** The HDR kind of a signal reader's hdr_type, null when unknown. */
    public static String hdr(Integer type) {
        if (type == null || type < 0 || type >= HDR.length) return null;
        return HDR[type];
    }

    /** The receiver's colour format token as people read it (RGB, YUV 4:2:2 ...), null when unknown. */
    public static String format(String token) {
        if (token == null) return null;
        switch (token) {
            case "rgb": return "RGB";
            case "yuv444": return "YUV 4:4:4";
            case "yuv422": return "YUV 4:2:2";
            case "yuv420": return "YUV 4:2:0";
            default: return null;
        }
    }

    /** The receiver's colorimetry token as people read it, null when unknown. */
    public static String colorimetry(String token) {
        if (token == null) return null;
        switch (token) {
            case "bt709": return "BT.709";
            case "bt2020": case "bt2020cl": return "BT.2020";
            case "bt601": return "BT.601";
            case "p3": return "DCI-P3";
            default: return null;
        }
    }

    /** Text cut to {@code max} characters with an ellipsis (Core refuses longer lines). */
    public static String cut(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, Math.max(0, max - 1)) + "\u2026";
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.ArrayList;
import java.util.List;

/**
 * The Brightness meter card: the frame's Y' code histogram on a log nits axis from {@link #LOW} to {@link #HIGH} nits
 * ({@link #BARS} bars, {@link #PER_DECADE} a decade; darker codes count in the first bar, brighter in the last), two
 * marks (the dynamic black's clip point while DBLE is on, the frame's brightest Y'), and the text lines: the input
 * signal, its format and HDR metadata, the picture on the chip, the frame's maximum and mean level, the laser level and
 * the dynamic black, and the scale the nits are read on. A field this unit cannot read is left out; when more than six
 * lines remain, the least needed go first ({@link #lines}).
 *
 * <p>The clip point: the projector's dynamic black dims the laser by the brightest 0.05 % of the picture by the
 * brightest channel (Lumen Core's {@code peak}, as FenceMan measured it for ClipGuard) and lifts the picture to match,
 * so with DBLE on whatever is brighter than that level can clip. Plain Java.
 */
public final class Brightness {
    public static final int BARS = 100, PER_DECADE = 20;
    public static final double LOW = 0.1, HIGH = 10000.0;
    /** log10 of {@link #LOW}, exact (log10 of 0.1 as a double is not exactly -1, so 1 nit would fall a bar short). */
    static final int LOW_DECADE = -1;
    /** Line priorities: a larger number goes first when the card has too many lines. */
    static final int P_INPUT = 1, P_OUTPUT = 2, P_FRAME = 3, P_LIGHT = 4, P_SCALE = 5, P_FORMAT = 6, P_META = 7;

    private Brightness() {}

    /** The bar of a light in nits: below {@link #LOW} the first, at or above {@link #HIGH} the last. */
    public static int bar(double nits) {
        if (!(nits > LOW)) return 0;
        int b = (int) Math.floor((Math.log10(nits) - LOW_DECADE) * PER_DECADE);
        return Math.max(0, Math.min(BARS - 1, b));
    }

    /** The bars of a frame's Y' histogram on {@code s}, null without one. */
    public static int[] bars(Feed f, Scale s) {
        if (f == null || f.hist == null) return null;
        int[] b = new int[BARS];
        for (int c = 0; c < 256; c++) b[bar(s.nits(c))] += f.hist[c];
        return b;
    }

    /** The tallest bar (Core scales the card's bars to it), at least 1. */
    public static int tallest(int[] bars) {
        int m = 1;
        for (int v : bars) m = Math.max(m, v);
        return m;
    }

    /** The dynamic black's clip point on {@code s}, -1 when DBLE is not known to be on or the frame has no peak. */
    public static int clipBar(Feed f, Scale s, Boolean dbleOn) {
        if (f == null || !Boolean.TRUE.equals(dbleOn) || f.peak < 0) return -1;
        return bar(s.nits(f.peak));
    }

    /** The frame's brightest Y' on {@code s}, -1 without it. */
    public static int maxBar(Feed f, Scale s) {
        return f == null || f.max < 0 ? -1 : bar(s.nits(f.max));
    }

    /** The whole card of a frame (null frame: the signal and light lines only, no bars). */
    public static Card card(String title, Feed f, Scale s, Reads r, Words w) {
        Card c = new Card().title(title);
        for (String l : lines(f, s, r, w)) c.line(l);
        int[] b = f != null && f.stats() ? bars(f, s) : null;
        if (b != null) {
            c.bars(b, tallest(b));
            int clip = clipBar(f, s, r.dble());
            if (clip >= 0) c.mark(clip, w.text("lumen_scopes_mark_dble"));
            int max = maxBar(f, s);
            if (max >= 0) c.mark(max, w.text("lumen_scopes_mark_max"));
        }
        return c;
    }

    /** The card's text lines in their order, at most six, the least needed dropped first. */
    public static List<String> lines(Feed f, Scale s, Reads r, Words w) {
        List<int[]> order = new ArrayList<>();
        List<String> text = new ArrayList<>();
        add(order, text, P_INPUT, input(r, w));
        add(order, text, P_FORMAT, format(r, w));
        add(order, text, P_META, meta(r, w));
        add(order, text, P_OUTPUT, output(r, w));
        boolean frame = f != null && f.stats();
        if (f != null && f.refused != null) {
            add(order, text, P_FRAME, w.text(Scopes.refusedKey(f.refused)));
        } else if (frame && f.max >= 0) {
            add(order, text, P_FRAME, w.text("lumen_scopes_frame", Fmt.nits(s.nits(f.max)), Math.max(0, f.apl) / 10));
        }
        add(order, text, P_LIGHT, light(f, r, w));
        if (frame) add(order, text, P_SCALE, s.words(w));
        while (text.size() > 6) {
            int worst = 0;
            for (int i = 1; i < order.size(); i++) if (order.get(i)[0] > order.get(worst)[0]) worst = i;
            order.remove(worst);
            text.remove(worst);
        }
        return text;
    }

    private static void add(List<int[]> order, List<String> text, int prio, String s) {
        if (s == null) return;
        order.add(new int[] {prio});
        text.add(s);
    }

    /** "Input: 3840×2160 @ 23.976 Hz, HDR10", null when neither the mode nor the HDR kind is known. */
    static String input(Reads r, Words w) {
        String mode = Fmt.mode(r.signalInt("width"), r.signalInt("height"), r.signalInt("rate_centi"));
        Integer t = r.signalInt("hdr_type") < 0 ? null : r.signalInt("hdr_type");
        String hdr = Fmt.hdr(t);
        if (mode == null && hdr == null) return null;
        return w.text("lumen_scopes_input", mode == null ? hdr : hdr == null ? mode : mode + ", " + hdr);
    }

    /** "YUV 4:2:2, 10-bit, limited range, BT.2020" from the receiver's report, null without it. */
    static String format(Reads r, Words w) {
        List<String> parts = new ArrayList<>();
        String fmt = Fmt.format(r.signalText("format"));
        if (fmt != null) parts.add(fmt);
        int depth = r.signalInt("depth");
        if (depth > 0) parts.add(w.text("lumen_scopes_bits", depth));
        String q = r.signalText("quant");
        if ("full".equals(q)) parts.add(w.text("lumen_scopes_range_full"));
        else if ("limited".equals(q)) parts.add(w.text("lumen_scopes_range_limited"));
        String col = Fmt.colorimetry(r.signalText("colorimetry"));
        if (col != null) parts.add(col);
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    /** "MaxCLL 1000, MaxFALL 400 nits" from the receiver's HDR packet, null without both. */
    static String meta(Reads r, Words w) {
        int cll = r.signalInt("max_cll"), fall = r.signalInt("max_fall");
        if (cll <= 0 || fall <= 0) return null;
        return w.text("lumen_scopes_hdr_meta", cll, fall);
    }

    /** "Output: 3840×2160 @ 24 Hz", the picture on the chip, null when unknown. */
    static String output(Reads r, Words w) {
        String mode = Fmt.mode(r.signalInt("chip_width"), r.signalInt("chip_height"), r.signalInt("chip_rate_centi"));
        return mode == null ? null : w.text("lumen_scopes_output", mode);
    }

    /** "Laser 800/1000, DBLE on, high": the user's light, the dynamic black switch and its strength; null without the light. */
    static String light(Feed f, Reads r, Words w) {
        if (r.light() < 0) return null;
        Boolean on = r.dble();
        if (on == null) return w.text("lumen_scopes_light", r.light());
        if (!on) return w.text("lumen_scopes_light_dble_off", r.light());
        String level = f == null ? "" : f.dbleLevel;
        if ("high".equals(level)) return w.text("lumen_scopes_light_dble_high", r.light());
        if ("low".equals(level)) return w.text("lumen_scopes_light_dble_low", r.light());
        return w.text("lumen_scopes_light_dble_on", r.light());
    }
}

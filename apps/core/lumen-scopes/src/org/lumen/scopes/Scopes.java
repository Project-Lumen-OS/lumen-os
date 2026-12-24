// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import org.lumen.moduleapi.CoreProtocol;

/**
 * The three scope cards and their module rows (each module's assets/lumen_module/rows.tsv names the same ids): what a
 * scope asks of the feed, and how a feed frame becomes its card. Plain Java; {@link ScopeLoop} runs one of them.
 */
public final class Scopes {
    private Scopes() {}

    /** One scope: its feed asks, its rows, its card. */
    public interface Scope {
        /** frames.feed want (CoreProtocol FEED_*). */
        String[] want();

        /** Its rows besides the one that runs it (their values come from Core: rows.value, feature events). */
        String[] rows();

        /** A row's value (the user's choice or the row's default). */
        void row(String id, String value);

        /** Whether the card reads the signal, the light and the dynamic black ({@link Reads}). */
        boolean reads();

        /** The card of a frame (a refused frame too); null shows nothing. */
        Card card(Feed f, Reads r, Words w);
    }

    /** The card line of a refused frame. */
    static String refusedKey(String reason) {
        return CoreProtocol.WHY_SECURE.equals(reason) ? "lumen_scopes_secure" : "lumen_scopes_no_video";
    }

    /** The line that says what a plot measures: the feed plane's size. */
    static String measured(Words w, int width, int height) { return w.text("lumen_scopes_measured", width, height); }

    /** Waveform (waveform of lumen-modules): rows waveform (runs it) and waveform_view (luma | parade). */
    public static final class WaveformScope implements Scope {
        public static final String ROW = "waveform", VIEW = "waveform_view", LUMA = "luma", PARADE = "parade";
        private final String title;
        private boolean parade;

        public WaveformScope(String title) { this.title = title; }

        @Override public String[] want() {
            return parade ? new String[] {CoreProtocol.FEED_LUMA, CoreProtocol.FEED_CHROMA} : new String[] {CoreProtocol.FEED_LUMA};
        }

        @Override public String[] rows() { return new String[] {VIEW}; }

        @Override public void row(String id, String value) {
            if (VIEW.equals(id)) parade = PARADE.equals(value);
        }

        @Override public boolean reads() { return false; }

        public boolean parade() { return parade; }

        @Override public Card card(Feed f, Reads r, Words w) {
            Card c = new Card().title(title);
            if (f.refused != null) return c.line(w.text(refusedKey(f.refused)));
            Scale s = Scale.pick(f.transfer, false, Scale.PEAK_DEFAULT);
            Plot p = parade ? Waveform.parade(f, s) : Waveform.luma(f, s);
            if (p == null) return c.line(w.text("lumen_scopes_no_video"));
            return c.plot(p, CoreProtocol.INK_ACCENT).line(Waveform.linesText(s, w)).line(measured(w, f.fw, f.fh));
        }
    }

    /** Vectorscope (vectorscope of lumen-modules): rows vectorscope (runs it) and vectorscope_targets (auto | bt709 | bt2020). */
    public static final class VectorScope implements Scope {
        public static final String ROW = "vectorscope", TARGETS = "vectorscope_targets", AUTO = "auto";
        private final String title;
        private String targets = AUTO;

        public VectorScope(String title) { this.title = title; }

        @Override public String[] want() { return new String[] {CoreProtocol.FEED_LUMA, CoreProtocol.FEED_CHROMA}; }

        @Override public String[] rows() { return new String[] {TARGETS}; }

        @Override public void row(String id, String value) {
            if (TARGETS.equals(id) && value != null) targets = value;
        }

        @Override public boolean reads() { return false; }

        /** The encoding of the view: the row's, or by the signal (HDR signals are BT.2020, SDR BT.709). */
        public Matrix matrix(Feed f) {
            Matrix m = Matrix.of(targets);
            if (m != null) return m;
            String t = f == null ? "" : f.transfer;
            return Scale.PQ.equals(t) || Scale.HLG.equals(t) ? Matrix.BT2020 : Matrix.BT709;
        }

        @Override public Card card(Feed f, Reads r, Words w) {
            Card c = new Card().title(title);
            if (f.refused != null) return c.line(w.text(refusedKey(f.refused)));
            Matrix m = matrix(f);
            Plot p = Vectorscope.of(f, m);
            if (p == null) return c.line(w.text("lumen_scopes_no_video"));
            String name = m == Matrix.BT2020 ? "Rec. 2020" : "Rec. 709";
            return c.plot(p, CoreProtocol.INK_ACCENT).line(w.text("lumen_scopes_targets", name)).line(w.text("lumen_scopes_skin"))
                    .line(measured(w, f.fw / 2, f.fh / 2));
        }
    }

    /**
     * Brightness meter (picture-brightness of lumen-modules): rows brightness (runs it), brightness_scale (signal |
     * screen) and brightness_peak (the user's peak in nits, {@link Scale#PEAK_MIN}..{@link Scale#PEAK_MAX}).
     */
    public static final class BrightnessScope implements Scope {
        public static final String ROW = "brightness", SCALE = "brightness_scale", PEAK = "brightness_peak",
                SIGNAL = "signal", SCREEN = "screen";
        private final String title;
        private boolean screen;
        private int peak = Scale.PEAK_DEFAULT;

        public BrightnessScope(String title) { this.title = title; }

        @Override public String[] want() { return new String[] {CoreProtocol.FEED_STATS}; }

        @Override public String[] rows() { return new String[] {SCALE, PEAK}; }

        @Override public void row(String id, String value) {
            if (SCALE.equals(id)) screen = SCREEN.equals(value);
            if (PEAK.equals(id)) {
                try {
                    peak = Integer.parseInt(value.trim());
                } catch (RuntimeException e) {
                    peak = Scale.PEAK_DEFAULT;
                }
            }
        }

        @Override public boolean reads() { return true; }

        public Scale scale(Feed f) { return Scale.pick(f == null ? "" : f.transfer, screen, peak); }

        @Override public Card card(Feed f, Reads r, Words w) { return Brightness.card(title, f, scale(f), r, w); }
    }
}

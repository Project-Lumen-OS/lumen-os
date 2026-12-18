// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;

/**
 * The Brightness meter card (the nits histogram of PQ and SDR frames, the DBLE clip point and the frame maximum, the
 * text lines and what hides them), the card limits Core enforces, the feed answer as a module reads it, and the reads
 * with their periods.
 */
public final class CardsTest {
    static final Words W = En.WORDS;

    static Map<String, Object> signal() {
        Map<String, Object> s = new HashMap<>();
        s.put(CoreProtocol.KEY_OK, true);
        s.put("width", 3840);
        s.put("height", 2160);
        s.put("rate_centi", 2397);
        s.put("hdr_type", 1);
        s.put("chip_width", 3840);
        s.put("chip_height", 2160);
        s.put("chip_rate_centi", 2400L);
        s.put("format", "yuv422");
        s.put("depth", 10);
        s.put("quant", "limited");
        s.put("colorimetry", "bt2020");
        s.put("max_cll", 1000);
        s.put("max_fall", 400);
        return s;
    }

    @Test
    public void barsOnALogNitsAxis() {
        assertThat(Brightness.bar(0)).isEqualTo(0);
        assertThat(Brightness.bar(0.05)).isEqualTo(0);
        assertThat(Brightness.bar(0.1)).isEqualTo(0);
        assertThat(Brightness.bar(0.13)).isEqualTo(2);
        assertThat(Brightness.bar(1)).isEqualTo(20);
        assertThat(Brightness.bar(10)).isEqualTo(40);
        assertThat(Brightness.bar(100)).isEqualTo(60);
        assertThat(Brightness.bar(1000)).isEqualTo(80);
        assertThat(Brightness.bar(9999)).isEqualTo(99);
        assertThat(Brightness.bar(10000)).isEqualTo(99);
        assertThat(Brightness.bar(1e7)).isEqualTo(99);
        assertThat(Brightness.bar(Double.NaN)).isEqualTo(0);
        assertThat(Brightness.tallest(new int[3])).isEqualTo(1);
        assertThat(Brightness.tallest(new int[] {4, 9, 2})).isEqualTo(9);
    }

    @Test
    public void pqFrameHistogramInNits() {
        int c100 = Transfer.code(Transfer.pq().signal(100), false);          // 130: about 100 nits as a PQ signal
        Feed f = Frames.of(Frames.flat(Frames.rgb(c100, c100, c100)), "pq");
        Scale s = Scale.pick(f.transfer, false, 100);
        int[] b = Brightness.bars(f, s);
        assertThat(b).hasLength(Brightness.BARS);
        assertThat(b[Brightness.bar(s.nits(c100))]).isEqualTo(Frames.W * Frames.H);
        assertThat(Brightness.bar(s.nits(c100))).isEqualTo(60);
        int sum = 0;
        for (int v : b) sum += v;
        assertThat(sum).isEqualTo(Frames.W * Frames.H);
        // the same codes on an SDR scale of 100 nits: 130/255 at gamma 2.4, about 20 nits
        int[] sdr = Brightness.bars(f, Scale.pick("sdr", false, 100));
        assertThat(sdr[Brightness.bar(100 * Math.pow(c100 / 255.0, 2.4))]).isEqualTo(Frames.W * Frames.H);
        assertThat(Brightness.bars(null, s)).isNull();
        Map<String, Object> m = Frames.feed(Frames.flat(0), "pq", 1);
        m.remove(CoreProtocol.KEY_HIST);
        assertThat(Brightness.bars(Feed.of(m), s)).isNull();
    }

    @Test
    public void clipPointAndFrameMax() {
        int[] px = Frames.flat(Frames.rgb(60, 60, 60));
        for (int i = 0; i < 40; i++) px[i] = Frames.rgb(250, 250, 250);       // 40 of 14400: above 0.05 %
        Feed f = Frames.of(px, "sdr");
        assertThat(f.peak).isEqualTo(250);
        assertThat(f.max).isEqualTo(250);
        Scale s = Scale.pick("sdr", false, 100);
        assertThat(Brightness.clipBar(f, s, Boolean.TRUE)).isEqualTo(Brightness.bar(s.nits(250)));
        assertThat(Brightness.clipBar(f, s, Boolean.FALSE)).isEqualTo(-1);
        assertThat(Brightness.clipBar(f, s, null)).isEqualTo(-1);
        assertThat(Brightness.clipBar(null, s, Boolean.TRUE)).isEqualTo(-1);
        assertThat(Brightness.maxBar(f, s)).isEqualTo(Brightness.bar(s.nits(250)));
        assertThat(Brightness.maxBar(null, s)).isEqualTo(-1);
        Map<String, Object> m = Frames.feed(px, "sdr", 1);
        m.remove(CoreProtocol.KEY_PEAK);
        m.remove(CoreProtocol.KEY_MAX);
        Feed none = Feed.of(m);
        assertThat(Brightness.clipBar(none, s, Boolean.TRUE)).isEqualTo(-1);
        assertThat(Brightness.maxBar(none, s)).isEqualTo(-1);
        // the whole card: the bars, the DBLE mark first, the frame max second
        Map<String, Object> a = Brightness.card("Brightness meter", f, s, Reads.of(signal(), 800, true), W).args();
        assertThat((int[]) a.get(CoreProtocol.KEY_BARS)).hasLength(Brightness.BARS);
        assertThat((int) a.get(CoreProtocol.KEY_BARS_MAX)).isEqualTo(Frames.W * Frames.H - 40);
        assertThat((int[]) a.get(CoreProtocol.KEY_MARKS)).asList()
                .containsExactly(Brightness.bar(s.nits(250)), Brightness.bar(s.nits(250))).inOrder();
        assertThat((String[]) a.get(CoreProtocol.KEY_MARK_LABELS)).asList().containsExactly("DBLE clip", "Frame max").inOrder();
        assertThat(a.get(CoreProtocol.KEY_TITLE)).isEqualTo("Brightness meter");
        Map<String, Object> off = Brightness.card("T", f, s, Reads.of(signal(), 800, false), W).args();
        assertThat((String[]) off.get(CoreProtocol.KEY_MARK_LABELS)).asList().containsExactly("Frame max");
        Map<String, Object> noFrame = Brightness.card("T", null, s, Reads.of(signal(), 800, true), W).args();
        assertThat(noFrame).doesNotContainKey(CoreProtocol.KEY_BARS);
        Map<String, Object> refused = new HashMap<>();
        refused.put(CoreProtocol.KEY_OK, true);
        refused.put(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_SECURE);
        Map<String, Object> sec = Brightness.card("T", Feed.of(refused), s, Reads.of(null, -1, null), W).args();
        assertThat(sec).doesNotContainKey(CoreProtocol.KEY_BARS);
        assertThat((String[]) sec.get(CoreProtocol.KEY_TEXT)).asList().containsExactly("Protected video: nothing to measure");
    }

    @Test
    public void linesShowWhatIsReadAndDropTheLeastNeeded() {
        Feed f = Frames.of(Frames.flat(Frames.rgb(200, 200, 200)), "pq");
        Scale s = Scale.pick("pq", false, 100);
        List<String> all = Brightness.lines(f, s, Reads.of(signal(), 800, true), W);
        assertThat(all).containsExactly("Input: 3840\u00d72160 @ 23.976 Hz, HDR10",
                "YUV 4:2:2, 10-bit, limited range, BT.2020", "Output: 3840\u00d72160 @ 24 Hz",
                "Frame max " + Fmt.nits(s.nits(200)) + " nits, APL 78 %", "Laser 800/1000, DBLE on, high",
                "Scale: PQ signal, an estimate").inOrder();
        Map<String, Object> sig = signal();
        sig.remove("format");
        sig.remove("depth");
        sig.remove("quant");
        sig.remove("colorimetry");
        List<String> meta = Brightness.lines(f, s, Reads.of(sig, 800, true), W);
        assertThat(meta).contains("MaxCLL 1000, MaxFALL 400 nits");
        assertThat(meta).hasSize(6);
        // nothing read but the frame: the frame and the scale
        assertThat(Brightness.lines(f, s, Reads.of(null, -1, null), W))
                .containsExactly("Frame max " + Fmt.nits(s.nits(200)) + " nits, APL 78 %", "Scale: PQ signal, an estimate");
        // no frame: the signal and the light only
        assertThat(Brightness.lines(null, s, Reads.of(signal(), 800, null), W)).containsExactly(
                "Input: 3840\u00d72160 @ 23.976 Hz, HDR10", "YUV 4:2:2, 10-bit, limited range, BT.2020",
                "MaxCLL 1000, MaxFALL 400 nits", "Output: 3840\u00d72160 @ 24 Hz", "Laser 800/1000").inOrder();
    }

    @Test
    public void eachFieldHidesAlone() {
        Reads r = Reads.of(new HashMap<>(), -1, null);
        assertThat(Brightness.input(r, W)).isNull();
        assertThat(Brightness.format(r, W)).isNull();
        assertThat(Brightness.meta(r, W)).isNull();
        assertThat(Brightness.output(r, W)).isNull();
        assertThat(Brightness.light(null, r, W)).isNull();
        Map<String, Object> s = new HashMap<>();
        s.put("hdr_type", 0);
        assertThat(Brightness.input(Reads.of(s, -1, null), W)).isEqualTo("Input: SDR");
        s.put("hdr_type", 3);
        s.put("width", 1920);
        s.put("height", 1080);
        assertThat(Brightness.input(Reads.of(s, -1, null), W)).isEqualTo("Input: 1920\u00d71080");
        s.put("max_cll", 1000);
        assertThat(Brightness.meta(Reads.of(s, -1, null), W)).isNull();
        s.put("max_cll", 0);
        s.put("max_fall", 400);
        assertThat(Brightness.meta(Reads.of(s, -1, null), W)).isNull();
        Map<String, Object> q = new HashMap<>();
        q.put("quant", "full");
        q.put("depth", 0);
        q.put("format", "weird");
        q.put("colorimetry", "");
        assertThat(Brightness.format(Reads.of(q, -1, null), W)).isEqualTo("full range");
        q.put("quant", "auto");
        assertThat(Brightness.format(Reads.of(q, -1, null), W)).isNull();
        Feed low = Feed.of(withLevel("low")), none = Feed.of(withLevel(""));
        assertThat(Brightness.light(low, Reads.of(null, 500, false), W)).isEqualTo("Laser 500/1000, DBLE off");
        assertThat(Brightness.light(low, Reads.of(null, 500, true), W)).isEqualTo("Laser 500/1000, DBLE on, low");
        assertThat(Brightness.light(none, Reads.of(null, 500, true), W)).isEqualTo("Laser 500/1000, DBLE on");
        assertThat(Brightness.light(null, Reads.of(null, 500, true), W)).isEqualTo("Laser 500/1000, DBLE on");
        assertThat(Brightness.light(low, Reads.of(null, 500, null), W)).isEqualTo("Laser 500/1000");
        assertThat(Brightness.light(low, Reads.of(null, 0, null), W)).isEqualTo("Laser 0/1000");
    }

    static Map<String, Object> withLevel(String level) {
        Map<String, Object> m = Frames.feed(Frames.flat(0), "sdr", 1);
        m.put(CoreProtocol.KEY_DBLE_LEVEL, level);
        return m;
    }

    /** A black frame: every mark at the first bar (peak and max are code 0, real values, not absent ones). */
    @Test
    public void blackFrame() {
        Feed f = Frames.of(Frames.flat(0), "sdr");
        Scale s = Scale.pick("sdr", false, 100);
        assertThat(f.peak).isEqualTo(0);
        assertThat(f.max).isEqualTo(0);
        assertThat(Brightness.clipBar(f, s, Boolean.TRUE)).isEqualTo(0);
        assertThat(Brightness.maxBar(f, s)).isEqualTo(0);
        Map<String, Object> a = Brightness.card("T", f, s, Reads.of(null, 300, true), W).args();
        assertThat((int[]) a.get(CoreProtocol.KEY_MARKS)).asList().containsExactly(0, 0);
        assertThat(Brightness.lines(f, s, Reads.of(null, -1, null), W)).contains("Frame max <0.1 nits, APL 0 %");
        Map<String, Object> sig = new HashMap<>();
        sig.put("max_cll", 1000);
        sig.put("max_fall", 0);
        assertThat(Brightness.meta(Reads.of(sig, -1, null), W)).isNull();
    }

    @Test
    public void cardLimits() {
        Card c = new Card().title("0123456789012345678901234567890123456789");
        for (int i = 0; i < 8; i++) c.line("line " + i);
        c.line(null).line("");
        assertThat(c.lines()).hasSize(8);
        c.line("x".repeat(60));
        Map<String, Object> a = c.args();
        assertThat(a.get(CoreProtocol.KEY_SLOT)).isEqualTo(CoreProtocol.SLOT_PANEL);
        assertThat((String) a.get(CoreProtocol.KEY_TITLE)).hasLength(CoreProtocol.CARD_TITLE_CHARS);
        assertThat((String) a.get(CoreProtocol.KEY_TITLE)).endsWith("\u2026");
        String[] text = (String[]) a.get(CoreProtocol.KEY_TEXT);
        assertThat(text).hasLength(CoreProtocol.CARD_LINES);
        assertThat(text[5]).isEqualTo("line 5");
        assertThat(a.get(CoreProtocol.KEY_GRID)).isEqualTo(CoreProtocol.GRID_NONE);
        assertThat(a).doesNotContainKey(CoreProtocol.KEY_IMG);
        assertThat(a).doesNotContainKey(CoreProtocol.KEY_BARS);
        Card longLine = new Card().line("y".repeat(60));
        assertThat(((String[]) longLine.args().get(CoreProtocol.KEY_TEXT))[0]).hasLength(CoreProtocol.CARD_LINE_CHARS);
        assertThat(new Card().args()).doesNotContainKey(CoreProtocol.KEY_TITLE);
        Map<String, Object> big = new Card().plot(new Plot(CoreProtocol.CARD_IMG + 1, 4), CoreProtocol.INK_MUTED).args();
        assertThat(big).doesNotContainKey(CoreProtocol.KEY_IMG);
        Map<String, Object> tall = new Card().plot(new Plot(4, CoreProtocol.CARD_IMG + 1), CoreProtocol.INK_MUTED).args();
        assertThat(tall).doesNotContainKey(CoreProtocol.KEY_IMG);
        Plot ok = new Plot(CoreProtocol.CARD_IMG, CoreProtocol.CARD_IMG);
        Map<String, Object> img = new Card().plot(ok, CoreProtocol.INK_WARNING).grid(CoreProtocol.GRID_IRE).args();
        assertThat(img.get(CoreProtocol.KEY_IMG)).isSameInstanceAs(ok.px);
        assertThat(img.get(CoreProtocol.KEY_IMG_W)).isEqualTo(CoreProtocol.CARD_IMG);
        assertThat(img.get(CoreProtocol.KEY_IMG_H)).isEqualTo(CoreProtocol.CARD_IMG);
        assertThat(img.get(CoreProtocol.KEY_IMG_INK)).isEqualTo(CoreProtocol.INK_WARNING);
        assertThat(img.get(CoreProtocol.KEY_GRID)).isEqualTo(CoreProtocol.GRID_IRE);
        assertThat(new Card().bars(new int[CoreProtocol.CARD_BARS + 1], 5).args()).doesNotContainKey(CoreProtocol.KEY_BARS);
        assertThat(new Card().bars(new int[0], 5).args()).doesNotContainKey(CoreProtocol.KEY_BARS);
        Card m = new Card().bars(new int[CoreProtocol.CARD_BARS], 0);
        m.mark(-1, "a").mark(CoreProtocol.CARD_BARS, "b").mark(0, "c").mark(255, null).mark(3, "z".repeat(60)).mark(4, "e")
                .mark(5, "f");
        Map<String, Object> marks = m.args();
        assertThat(marks.get(CoreProtocol.KEY_BARS_MAX)).isEqualTo(1);
        assertThat((int[]) marks.get(CoreProtocol.KEY_MARKS)).asList().containsExactly(0, 255, 3, 4).inOrder();
        String[] labels = (String[]) marks.get(CoreProtocol.KEY_MARK_LABELS);
        assertThat(labels[0]).isEqualTo("c");
        assertThat(labels[1]).isEqualTo("");
        assertThat(labels[2]).hasLength(CoreProtocol.CARD_LINE_CHARS);
        assertThat(new Card().bars(new int[4], 2).mark(9, "x").args()).doesNotContainKey(CoreProtocol.KEY_MARKS);
        assertThat(new Card().mark(1, "x").args()).doesNotContainKey(CoreProtocol.KEY_MARKS);
    }

    @Test
    public void feedAnswers() {
        assertThat(Feed.of(null)).isNull();
        Map<String, Object> failed = new HashMap<>();
        failed.put(CoreProtocol.KEY_OK, false);
        assertThat(Feed.of(failed)).isNull();
        Map<String, Object> m = Frames.feed(Frames.flat(Frames.rgb(10, 20, 30)), "hlg", 7);
        Feed f = Feed.of(m);
        assertThat(f.seq).isEqualTo(7);
        assertThat(f.transfer).isEqualTo("hlg");
        assertThat(f.pixels).isEqualTo(Frames.W * Frames.H);
        assertThat(f.stats()).isTrue();
        assertThat(f.dbleLevel).isEqualTo("high");
        assertThat(f.fw).isEqualTo(Frames.W);
        assertThat(f.fh).isEqualTo(Frames.H);
        assertThat(f.luma).hasLength(Frames.W * Frames.H);
        assertThat(f.cb).hasLength(Frames.W * Frames.H / 4);
        assertThat(f.apl).isEqualTo(Math.round(Frames.luma(Frames.rgb(10, 20, 30)) * 1000 / 255.0));   // rounded per mille
        assertThat(f.p995).isEqualTo(Frames.luma(Frames.rgb(10, 20, 30)));
        m.put(CoreProtocol.KEY_SEQ, 9);
        m.put(CoreProtocol.KEY_PIXELS, 5);
        m.put(CoreProtocol.KEY_LUMA, new byte[3]);
        m.put(CoreProtocol.KEY_CR, new byte[2]);
        m.remove(CoreProtocol.KEY_TRANSFER);
        m.remove(CoreProtocol.KEY_DBLE_LEVEL);
        Feed g = Feed.of(m);
        assertThat(g.seq).isEqualTo(9);
        assertThat(g.pixels).isEqualTo(5);
        assertThat(g.luma).isNull();
        assertThat(g.cb).isNull();
        assertThat(g.cr).isNull();
        assertThat(g.transfer).isEqualTo("");
        assertThat(g.dbleLevel).isEqualTo("");
        m.put(CoreProtocol.KEY_HIST, new int[255]);
        m.put(CoreProtocol.KEY_SEQ, "x");
        m.put(CoreProtocol.KEY_MAX, 12L);
        Feed h = Feed.of(m);
        assertThat(h.hist).isNull();
        assertThat(h.stats()).isFalse();
        assertThat(h.seq).isEqualTo(-1);
        assertThat(h.max).isEqualTo(12);
        Map<String, Object> r = new HashMap<>();
        r.put(CoreProtocol.KEY_OK, true);
        r.put(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_NO_VIDEO);
        r.put(CoreProtocol.KEY_FW, 0);
        Feed ref = Feed.of(r);
        assertThat(ref.refused).isEqualTo(CoreProtocol.WHY_NO_VIDEO);
        assertThat(ref.stats()).isFalse();
        assertThat(ref.pixels).isEqualTo(-1);
        assertThat(ref.max).isEqualTo(-1);
        assertThat(ref.luma).isNull();
        r.put(CoreProtocol.KEY_LUMA, new byte[0]);                 // no plane of size 0
        assertThat(Feed.of(r).luma).isNull();
        r.remove(CoreProtocol.KEY_LUMA);
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, CoreProtocol.WHY_SECURE);
        assertThat(Feed.of(r).refused).isEqualTo(CoreProtocol.WHY_SECURE);
        r.remove(CoreProtocol.KEY_REASON);
        assertThat(Feed.of(r).refused).isEqualTo(CoreProtocol.WHY_NO_VIDEO);
        r.put(CoreProtocol.KEY_REFUSED, "");
        assertThat(Feed.of(r).refused).isNull();
        r.put(CoreProtocol.KEY_REFUSED, false);
        assertThat(Feed.of(r).refused).isNull();
        Map<String, Object> hist = new HashMap<>();
        hist.put(CoreProtocol.KEY_OK, true);
        int[] hh = new int[256];
        hh[3] = 4;
        hh[200] = 6;
        hist.put(CoreProtocol.KEY_HIST, hh);
        assertThat(Feed.of(hist).pixels).isEqualTo(10);
        hist.put(CoreProtocol.KEY_PIXELS, 0);
        assertThat(Feed.of(hist).pixels).isEqualTo(10);
        assertThat(Feed.chroma(128)).isWithin(1e-9).of(0);
        assertThat(Feed.chroma(255)).isWithin(1e-9).of(127 / 255.0);
        assertThat(Feed.chroma(0)).isWithin(1e-9).of(-128 / 255.0);
        assertThat(Feed.chroma((byte) -1)).isWithin(1e-9).of(127 / 255.0);
    }

    /** A Core that answers the reads and counts them; its menu has the rows of {@link #rows} (another id fails). */
    static final class ReadsCore implements CorePort {
        final List<String> calls = new ArrayList<>();
        Map<String, Object> signal = signal();
        Object light = 640;
        final Map<String, Object> rows = new HashMap<>();
        boolean fail;

        ReadsCore() { rows.put("picture.dynamic_black", "on"); }

        @Override public Map<String, Object> call(String op, Map<String, Object> args) {
            calls.add(op + (args.containsKey(CoreProtocol.KEY_ID) ? " " + args.get(CoreProtocol.KEY_ID) : ""));
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, !fail);
            if (op.equals("signal.info")) return fail ? r : signal;
            if (op.equals("light.user")) r.put(CoreProtocol.KEY_USER, light);
            if (op.equals(CoreProtocol.OP_READ)) {
                Object v = rows.get(args.get(CoreProtocol.KEY_ID));
                if (v == null) r.put(CoreProtocol.KEY_OK, false);
                else r.put(CoreProtocol.KEY_VALUE, v);
            }
            return r;
        }
    }

    @Test
    public void readsAtTheirPeriods() {
        ReadsCore core = new ReadsCore();
        Reads r = new Reads();
        assertThat(r.light()).isEqualTo(-1);
        assertThat(r.dble()).isNull();
        r.refresh(core, 1000);
        // the v1.3.38 page's switch first; this menu has only the single row
        assertThat(core.calls).containsExactly("signal.info", "light.user", "read picture.db_page.switch",
                "read picture.dynamic_black").inOrder();
        assertThat(r.light()).isEqualTo(640);
        assertThat(r.dble()).isTrue();
        assertThat(r.signalInt("width")).isEqualTo(3840);
        assertThat(r.signalInt("chip_rate_centi")).isEqualTo(2400);
        assertThat(r.signalInt("nothing")).isEqualTo(-1);
        assertThat(r.signalInt("format")).isEqualTo(-1);
        assertThat(r.signalText("format")).isEqualTo("yuv422");
        assertThat(r.signalText("width")).isNull();
        core.calls.clear();
        r.refresh(core, 1000 + Reads.SIGNAL_MS - 1);
        assertThat(core.calls).isEmpty();
        r.refresh(core, 1000 + Reads.SIGNAL_MS);
        assertThat(core.calls).containsExactly("signal.info", "light.user").inOrder();
        core.calls.clear();
        core.rows.put("picture.dynamic_black", "off");
        r.refresh(core, 1000 + Reads.DBLE_MS);
        assertThat(core.calls).contains("read picture.dynamic_black");
        assertThat(r.dble()).isFalse();
        core.rows.put("picture.dynamic_black", "maybe");
        core.light = 1001;
        r.refresh(core, 1000 + 2 * Reads.DBLE_MS);
        assertThat(r.dble()).isNull();
        assertThat(r.light()).isEqualTo(-1);
        core.light = -2;
        core.rows.clear();                                         // a menu with neither row
        r.refresh(core, 1000 + 3 * Reads.DBLE_MS);
        assertThat(r.light()).isEqualTo(-1);
        assertThat(r.dble()).isNull();
        core.light = 1000;
        core.rows.put("picture.db_page.switch", "on");            // the v1.3.38 page: one read
        core.rows.put("picture.dynamic_black", "off");
        core.calls.clear();
        r.refresh(core, 1000 + 4 * Reads.DBLE_MS);
        assertThat(r.light()).isEqualTo(1000);
        assertThat(r.dble()).isTrue();
        assertThat(core.calls).doesNotContain("read picture.dynamic_black");
        core.light = 0;                                            // the laser at its floor is a value, not an absence
        r.refresh(core, 1000 + 4 * Reads.DBLE_MS + Reads.LIGHT_MS);
        assertThat(r.light()).isEqualTo(0);
        core.fail = true;
        r.refresh(core, 1000 + 5 * Reads.DBLE_MS);
        assertThat(r.light()).isEqualTo(-1);
        assertThat(r.dble()).isNull();
        assertThat(r.signalInt("width")).isEqualTo(-1);
        Map<String, Object> s = new HashMap<>();
        s.put("format", "");
        assertThat(Reads.of(s, 3, null).signalText("format")).isNull();
        assertThat(Reads.of(null, 3, null).signalInt("width")).isEqualTo(-1);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import static com.google.common.truth.Truth.assertThat;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;

/**
 * The scope loop against a scripted Lumen Core: the gate (Core API level 9 with the feed and the overlay host, else nothing at
 * all), the rows read at start and followed by events, the card pace (never faster than the host's rate), the hidden
 * card (no frames, the host asked once a second), a replaced card, a refused frame, the end on row_off; the three
 * scopes' asks and cards.
 */
public final class LoopTest {
    static final String PKG = "org.lumen.module.waveform";

    /** A Core with every level 9 part; each answer can be scripted, every call is logged. */
    static final class FakeCore implements CorePort {
        final List<String> calls = new ArrayList<>();
        final List<Map<String, Object>> shown = new ArrayList<>();
        final Deque<Map<String, Object>> showAnswers = new ArrayDeque<>();
        final Deque<Map<String, Object>> infoAnswers = new ArrayDeque<>();
        final Map<String, String> rows = new HashMap<>();
        Map<String, Object> lastFeedArgs;
        int api = 9, rate = 250;
        String frameVerbs = "info|lit|stats|level|close|feed", overlayVerbs = "info|show|hide";
        long seq;
        boolean feedFails, seqStuck, showNull;
        String refused;

        @Override public Map<String, Object> call(String op, Map<String, Object> args) {
            calls.add(op);
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, true);
            switch (op) {
                case CoreProtocol.OP_INFO:
                    r.put(CoreProtocol.KEY_API, api);
                    return r;
                case CoreProtocol.OP_CAPS:
                    r.put(CoreProtocol.KEY_NAMES, new String[] {"events", "frames", "overlay"});
                    r.put(CoreProtocol.KEY_VERBS, new String[] {"poll", frameVerbs, overlayVerbs});
                    return r;
                case "rows.value": {
                    String v = rows.get((String) args.get(CoreProtocol.KEY_ID));
                    if (v == null) r.put(CoreProtocol.KEY_OK, false);
                    else r.put(CoreProtocol.KEY_VALUE, v);
                    return r;
                }
                case "overlay.info":
                    if (!infoAnswers.isEmpty()) return infoAnswers.poll();
                    r.put(CoreProtocol.KEY_RATE_MS, rate);
                    r.put(CoreProtocol.KEY_SHOWN, true);
                    return r;
                case "frames.feed": {
                    lastFeedArgs = args;
                    if (feedFails) {
                        r.put(CoreProtocol.KEY_OK, false);
                        return r;
                    }
                    if (refused != null) {
                        r.put(CoreProtocol.KEY_REFUSED, refused);
                        r.put(CoreProtocol.KEY_SEQ, seq);
                        return r;
                    }
                    if (!seqStuck) seq++;
                    return Frames.feed(Frames.flat(Frames.rgb(90, 90, 90)), "sdr", seq);
                }
                case "overlay.show":
                    shown.add(args);
                    if (showNull) return null;
                    if (!showAnswers.isEmpty()) return showAnswers.poll();
                    r.put(CoreProtocol.KEY_SHOWN, true);
                    return r;
                default:
                    return r;
            }
        }

        long count(String op) { return calls.stream().filter(op::equals).count(); }
    }

    static Map<String, Object> answer(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_OK, true);
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static final class Clock implements java.util.function.LongSupplier {
        long now = 10_000;

        @Override public long getAsLong() { return now; }
    }

    static ScopeLoop loop(FakeCore core, Clock clock, Scopes.Scope scope) {
        return new ScopeLoop(core, scope, En.WORDS, clock, PKG);
    }

    @Test
    public void nothingWithoutTheFeedOrTheHost() {
        for (int k = 0; k < 4; k++) {
            FakeCore core = new FakeCore();
            if (k == 0) core.api = 8;
            if (k == 1) core.frameVerbs = "info|lit|stats|level|close";
            if (k == 2) core.overlayVerbs = "info|hide";
            if (k == 3) core.frameVerbs = "feedback";
            ScopeLoop l = loop(core, new Clock(), new Scopes.WaveformScope("Waveform"));
            assertThat(l.step()).isEqualTo(ScopeLoop.STOP);
            assertThat(l.supported()).isFalse();
            assertThat(l.step()).isEqualTo(ScopeLoop.STOP);
            assertThat(core.count("overlay.show")).isEqualTo(0);
            assertThat(core.count("frames.feed")).isEqualTo(0);
        }
        CorePort dead = (op, args) -> {
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, false);
            return r;
        };
        assertThat(new ScopeLoop(dead, new Scopes.WaveformScope("W"), En.WORDS, new Clock(), PKG).start()).isFalse();
        CorePort noCaps = (op, args) -> {
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, !op.equals(CoreProtocol.OP_CAPS));
            r.put(CoreProtocol.KEY_API, 9);
            return r;
        };
        assertThat(new ScopeLoop(noCaps, new Scopes.WaveformScope("W"), En.WORDS, new Clock(), PKG).start()).isFalse();
        CorePort badCaps = (op, args) -> {
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, true);
            r.put(CoreProtocol.KEY_API, 9);
            r.put(CoreProtocol.KEY_NAMES, "frames");
            return r;
        };
        assertThat(new ScopeLoop(badCaps, new Scopes.WaveformScope("W"), En.WORDS, new Clock(), PKG).start()).isFalse();
        // caps' names and verbs of unequal length: the pairs they have are read, nothing beyond
        assertThat(new ScopeLoop(caps(new String[] {"frames", "overlay"}, new String[] {"feed", "show", "poll"}),
                new Scopes.WaveformScope("W"), En.WORDS, new Clock(), PKG).start()).isTrue();
        assertThat(new ScopeLoop(caps(new String[] {"frames", "overlay", "events"}, new String[] {"feed", "show"}),
                new Scopes.WaveformScope("W"), En.WORDS, new Clock(), PKG).start()).isTrue();
    }

    static CorePort caps(String[] names, String[] verbs) {
        return (op, args) -> {
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_OK, true);
            r.put(CoreProtocol.KEY_API, 9);
            r.put(CoreProtocol.KEY_NAMES, names);
            r.put(CoreProtocol.KEY_VERBS, verbs);
            return r;
        };
    }

    @Test
    public void cardsAtTheHostsPace() {
        FakeCore core = new FakeCore();
        core.rate = 400;
        core.rows.put(Scopes.WaveformScope.VIEW, Scopes.WaveformScope.PARADE);
        Clock clock = new Clock();
        Scopes.WaveformScope scope = new Scopes.WaveformScope("Waveform");
        ScopeLoop l = loop(core, clock, scope);
        assertThat(l.start()).isTrue();
        assertThat(l.supported()).isTrue();
        assertThat(scope.parade()).isTrue();
        assertThat(l.step()).isEqualTo(0);
        assertThat(l.shows()).isEqualTo(1);
        assertThat((String[]) core.lastFeedArgs.get(CoreProtocol.KEY_WANT)).asList()
                .containsExactly(CoreProtocol.FEED_LUMA, CoreProtocol.FEED_CHROMA);
        assertThat(core.lastFeedArgs.get(CoreProtocol.KEY_AFTER)).isEqualTo(-1L);
        assertThat(core.lastFeedArgs.get(CoreProtocol.KEY_WAIT_MS)).isEqualTo(CoreProtocol.FEED_WAIT_MS);
        Map<String, Object> card = core.shown.get(0);
        assertThat(card.get(CoreProtocol.KEY_TITLE)).isEqualTo("Waveform");
        assertThat((int) card.get(CoreProtocol.KEY_IMG_W)).isEqualTo(3 * Frames.W / 2 + 2 * Waveform.GAP);
        clock.now += 100;
        assertThat(l.step()).isEqualTo(300);                  // a newer frame, but the host takes a card per 400 ms
        assertThat(l.shows()).isEqualTo(1);
        assertThat(core.lastFeedArgs.get(CoreProtocol.KEY_AFTER)).isEqualTo(1L);
        clock.now += 300;
        assertThat(l.step()).isEqualTo(0);
        assertThat(l.shows()).isEqualTo(2);
        core.seqStuck = true;
        clock.now += 1000;
        assertThat(l.step()).isEqualTo(0);                    // no newer frame within Core's wait: ask again
        assertThat(l.shows()).isEqualTo(2);
        // the rate floor: a host asking 100 ms still gets at most four cards a second
        FakeCore fast = new FakeCore();
        fast.rate = 100;
        Clock c2 = new Clock();
        ScopeLoop f = loop(fast, c2, new Scopes.WaveformScope("W"));
        assertThat(f.step()).isEqualTo(0);
        c2.now += 100;
        assertThat(f.step()).isEqualTo(ScopeLoop.MIN_MS - 100);
        FakeCore noInfo = new FakeCore();
        noInfo.infoAnswers.add(answer());
        Clock c3 = new Clock();
        ScopeLoop n = loop(noInfo, c3, new Scopes.WaveformScope("W"));
        assertThat(n.step()).isEqualTo(0);
        c3.now += 10;
        assertThat(n.step()).isEqualTo(ScopeLoop.MIN_MS - 10);
        FakeCore failedInfo = new FakeCore();
        Map<String, Object> no = new HashMap<>();
        no.put(CoreProtocol.KEY_OK, false);
        no.put(CoreProtocol.KEY_RATE_MS, 5000);
        failedInfo.infoAnswers.add(no);
        Clock c4 = new Clock();
        ScopeLoop fi = loop(failedInfo, c4, new Scopes.WaveformScope("W"));
        assertThat(fi.step()).isEqualTo(0);
        c4.now += 10;
        assertThat(fi.step()).isEqualTo(ScopeLoop.MIN_MS - 10);
    }

    @Test
    public void hiddenBehindAMenu() {
        FakeCore core = new FakeCore();
        Clock clock = new Clock();
        ScopeLoop l = loop(core, clock, new Scopes.WaveformScope("W"));
        // OverlayCap's answer to a show while a menu is up: accepted, not drawn
        core.showAnswers.add(answer(CoreProtocol.KEY_SHOWN, false, CoreProtocol.KEY_REASON, CoreProtocol.WHY_HIDDEN));
        assertThat(l.step()).isEqualTo(ScopeLoop.HIDDEN_MS);
        assertThat(l.hidden()).isTrue();
        assertThat(core.count("frames.close")).isEqualTo(1);   // no frames while hidden
        int feeds = (int) core.count("frames.feed");
        clock.now += 500;
        assertThat(l.step()).isEqualTo(500);
        assertThat(core.count("overlay.info")).isEqualTo(1);   // only the start's
        clock.now += 500;
        core.infoAnswers.add(answer(CoreProtocol.KEY_SHOWN, false, CoreProtocol.KEY_HIDDEN_BY, "menu"));
        assertThat(l.step()).isEqualTo(ScopeLoop.HIDDEN_MS);
        assertThat(core.count("overlay.info")).isEqualTo(2);
        assertThat(core.count("frames.feed")).isEqualTo(feeds);
        assertThat(core.count("frames.close")).isEqualTo(1);
        clock.now += ScopeLoop.HIDDEN_MS;
        core.infoAnswers.add(answer(CoreProtocol.KEY_SHOWN, false, CoreProtocol.KEY_HIDDEN_BY, ""));
        assertThat(l.step()).isEqualTo(0);                     // the menu went
        assertThat(l.hidden()).isFalse();
        clock.now += 1;
        assertThat(l.step()).isEqualTo(0);
        assertThat(core.count("frames.feed")).isEqualTo(feeds + 1);
        // hidden again, and shown again by the host's own word
        core.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.WHY_HIDDEN));
        clock.now += 1000;
        assertThat(l.step()).isEqualTo(ScopeLoop.HIDDEN_MS);
        assertThat(core.count("frames.close")).isEqualTo(2);
        clock.now += ScopeLoop.HIDDEN_MS;
        core.infoAnswers.add(answer(CoreProtocol.KEY_SHOWN, true, CoreProtocol.KEY_HIDDEN_BY, "menu"));
        assertThat(l.step()).isEqualTo(0);
        assertThat(l.hidden()).isFalse();
        // an info that fails keeps it hidden
        core.showAnswers.add(answer(CoreProtocol.KEY_SHOWN, false));
        clock.now += 1000;
        l.step();
        clock.now += ScopeLoop.HIDDEN_MS;
        Map<String, Object> bad = new HashMap<>();
        bad.put(CoreProtocol.KEY_OK, false);
        core.infoAnswers.add(bad);
        assertThat(l.step()).isEqualTo(ScopeLoop.HIDDEN_MS);
        assertThat(l.hidden()).isTrue();
        clock.now += ScopeLoop.HIDDEN_MS;
        core.infoAnswers.add(answer(CoreProtocol.KEY_SHOWN, false));
        assertThat(l.step()).isEqualTo(0);                     // no hidden_by at all: not hidden any more
    }

    @Test
    public void refusalsOfTheHost() {
        FakeCore core = new FakeCore();
        Clock clock = new Clock();
        ScopeLoop l = loop(core, clock, new Scopes.WaveformScope("W"));
        core.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.WHY_REPLACED));
        assertThat(l.step()).isEqualTo(ScopeLoop.REPLACED_MS);
        clock.now += 1000;
        assertThat(l.step()).isEqualTo(ScopeLoop.REPLACED_MS - 1000);
        assertThat(core.count("frames.feed")).isEqualTo(1);
        clock.now += 1000;
        core.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_RATE));
        assertThat(l.step()).isEqualTo(250);
        clock.now += 250;
        Map<String, Object> failed = new HashMap<>();
        failed.put(CoreProtocol.KEY_OK, false);
        core.showAnswers.add(failed);
        assertThat(l.step()).isEqualTo(ScopeLoop.RETRY_MS);
        clock.now += ScopeLoop.RETRY_MS;
        core.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, ""));
        assertThat(l.step()).isEqualTo(0);                     // an empty refusal is no refusal
        clock.now += 250;
        core.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, true, CoreProtocol.KEY_REASON, CoreProtocol.WHY_ROW_OFF));
        assertThat(l.step()).isEqualTo(ScopeLoop.STOP);
        assertThat(l.supported()).isFalse();
        assertThat(l.step()).isEqualTo(ScopeLoop.STOP);
        FakeCore c2 = new FakeCore();
        ScopeLoop s = loop(c2, new Clock(), new Scopes.WaveformScope("W"));
        c2.showAnswers.add(answer(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_NO_SESSION));
        assertThat(s.step()).isEqualTo(ScopeLoop.STOP);
        FakeCore c3 = new FakeCore();
        ScopeLoop n = loop(c3, new Clock(), new Scopes.WaveformScope("W"));
        c3.showNull = true;
        assertThat(n.step()).isEqualTo(ScopeLoop.RETRY_MS);
    }

    @Test
    public void framesThatDoNotCome() {
        FakeCore core = new FakeCore();
        Clock clock = new Clock();
        ScopeLoop l = loop(core, clock, new Scopes.WaveformScope("Waveform"));
        core.feedFails = true;
        assertThat(l.step()).isEqualTo(ScopeLoop.RETRY_MS);
        clock.now += 400;
        assertThat(l.step()).isEqualTo(600);
        assertThat(core.count("frames.feed")).isEqualTo(1);
        core.feedFails = false;
        core.refused = CoreProtocol.WHY_SECURE;
        clock.now += 600;
        assertThat(l.step()).isEqualTo(0);
        assertThat((String[]) core.shown.get(0).get(CoreProtocol.KEY_TEXT)).asList()
                .containsExactly("Protected video: nothing to measure");
        assertThat(core.shown.get(0)).doesNotContainKey(CoreProtocol.KEY_IMG);
        clock.now += 250;
        assertThat(l.step()).isEqualTo(0);                     // a refused frame still shows its card at the pace
        assertThat(l.shows()).isEqualTo(2);
        core.refused = null;
        clock.now += 250;
        assertThat(l.step()).isEqualTo(0);
        assertThat(core.shown.get(2)).containsKey(CoreProtocol.KEY_IMG);
    }

    @Test
    public void rowsFollowTheirEvents() {
        FakeCore core = new FakeCore();
        Scopes.WaveformScope w = new Scopes.WaveformScope("W");
        ScopeLoop l = loop(core, new Clock(), w);
        assertThat(l.start()).isTrue();
        assertThat(w.parade()).isFalse();                       // no stored value: Core's failed read changes nothing
        l.event(CoreProtocol.EV_FEATURE, PKG + "/waveform_view=parade");
        assertThat(w.parade()).isTrue();
        l.event(CoreProtocol.EV_FEATURE, "org.lumen.module.other/waveform_view=luma");
        l.event(CoreProtocol.EV_SOURCE, PKG + "/waveform_view=luma");
        l.event(CoreProtocol.EV_FEATURE, PKG + "/waveform_view");
        l.event(CoreProtocol.EV_FEATURE, PKG + "/waveform=off");
        l.event(CoreProtocol.EV_FEATURE, null);
        assertThat(w.parade()).isTrue();
        l.event(CoreProtocol.EV_FEATURE, PKG + "/waveform_view=luma");
        assertThat(w.parade()).isFalse();
        assertThat(w.want()).asList().containsExactly(CoreProtocol.FEED_LUMA);
        assertThat(w.rows()).asList().containsExactly(Scopes.WaveformScope.VIEW);
        w.row("other", "parade");
        assertThat(w.parade()).isFalse();
        assertThat(w.reads()).isFalse();
    }

    @Test
    public void theDashboardReadsTheSignalTheLightAndDble() {
        FakeCore core = new FakeCore();
        core.rows.put(Scopes.BrightnessScope.PEAK, "150");
        core.rows.put(Scopes.BrightnessScope.SCALE, Scopes.BrightnessScope.SCREEN);
        Scopes.BrightnessScope b = new Scopes.BrightnessScope("Brightness meter");
        ScopeLoop l = new ScopeLoop(core, b, En.WORDS, new Clock(), "org.lumen.module.picturebrightness");
        assertThat(l.step()).isEqualTo(0);
        assertThat(core.calls).containsAtLeast("frames.feed", "signal.info", "light.user", CoreProtocol.OP_READ,
                "overlay.show").inOrder();
        assertThat(b.scale(null).kind).isEqualTo(Scale.SCREEN);
        assertThat(b.scale(null).peak).isEqualTo(150);
        assertThat((String[]) core.lastFeedArgs.get(CoreProtocol.KEY_WANT)).asList().containsExactly(CoreProtocol.FEED_STATS);
        Map<String, Object> card = core.shown.get(0);
        assertThat((int[]) card.get(CoreProtocol.KEY_BARS)).hasLength(Brightness.BARS);
        assertThat((String[]) card.get(CoreProtocol.KEY_TEXT)).asList().contains("Scale: light on screen, peak 150 nits");
        b.row(Scopes.BrightnessScope.PEAK, " 200 ");
        assertThat(b.scale(null).peak).isEqualTo(200);
        b.row(Scopes.BrightnessScope.PEAK, "x");
        assertThat(b.scale(null).peak).isEqualTo(Scale.PEAK_DEFAULT);
        b.row(Scopes.BrightnessScope.PEAK, null);
        assertThat(b.scale(null).peak).isEqualTo(Scale.PEAK_DEFAULT);
        b.row(Scopes.BrightnessScope.SCALE, Scopes.BrightnessScope.SIGNAL);
        assertThat(b.scale(null).kind).isEqualTo(Scale.SDR);
        assertThat(b.scale(Frames.of(Frames.flat(0), "pq")).kind).isEqualTo(Scale.PQ);
        assertThat(b.rows()).asList().containsExactly(Scopes.BrightnessScope.SCALE, Scopes.BrightnessScope.PEAK);
        assertThat(b.reads()).isTrue();
    }

    @Test
    public void theVectorscopesTargets() {
        Scopes.VectorScope v = new Scopes.VectorScope("Vectorscope");
        assertThat(v.want()).asList().containsExactly(CoreProtocol.FEED_LUMA, CoreProtocol.FEED_CHROMA);
        assertThat(v.rows()).asList().containsExactly(Scopes.VectorScope.TARGETS);
        assertThat(v.reads()).isFalse();
        Feed sdr = Frames.of(Frames.flat(Frames.rgb(90, 40, 30)), "sdr"), pq = Frames.of(Frames.flat(0), "pq"),
                hlg = Frames.of(Frames.flat(0), "hlg");
        assertThat(v.matrix(sdr)).isSameInstanceAs(Matrix.BT709);
        assertThat(v.matrix(pq)).isSameInstanceAs(Matrix.BT2020);
        assertThat(v.matrix(hlg)).isSameInstanceAs(Matrix.BT2020);
        assertThat(v.matrix(null)).isSameInstanceAs(Matrix.BT709);
        Map<String, Object> c = v.card(sdr, null, En.WORDS).args();
        assertThat((String[]) c.get(CoreProtocol.KEY_TEXT)).asList().containsExactly("Targets: Rec. 709, 75 % bars",
                "Dotted line: skin tones", "Measured: 80 \u00d7 45 copy of the frame capture").inOrder();
        assertThat(c.get(CoreProtocol.KEY_IMG_W)).isEqualTo(Vectorscope.SIZE);
        assertThat(c.get(CoreProtocol.KEY_IMG_INK)).isEqualTo(CoreProtocol.INK_ACCENT);
        assertThat(((String[]) v.card(pq, null, En.WORDS).args().get(CoreProtocol.KEY_TEXT))[0])
                .isEqualTo("Targets: Rec. 2020, 75 % bars");
        v.row(Scopes.VectorScope.TARGETS, "bt709");
        assertThat(v.matrix(pq)).isSameInstanceAs(Matrix.BT709);
        v.row(Scopes.VectorScope.TARGETS, null);
        assertThat(v.matrix(pq)).isSameInstanceAs(Matrix.BT709);
        v.row("other", "bt2020");
        assertThat(v.matrix(pq)).isSameInstanceAs(Matrix.BT709);
        v.row(Scopes.VectorScope.TARGETS, "bt2020");
        assertThat(v.matrix(sdr)).isSameInstanceAs(Matrix.BT2020);
        Map<String, Object> m = Frames.feed(Frames.flat(0), "sdr", 1);
        m.remove(CoreProtocol.KEY_CB);
        assertThat((String[]) v.card(Feed.of(m), null, En.WORDS).args().get(CoreProtocol.KEY_TEXT)).asList()
                .containsExactly("No picture to measure");
        Map<String, Object> r = answer(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_NO_VIDEO);
        assertThat((String[]) v.card(Feed.of(r), null, En.WORDS).args().get(CoreProtocol.KEY_TEXT)).asList()
                .containsExactly("No picture to measure");
        Scopes.WaveformScope w = new Scopes.WaveformScope("Waveform");
        Map<String, Object> wc = w.card(Frames.of(Frames.flat(0), "pq"), null, En.WORDS).args();
        assertThat((String[]) wc.get(CoreProtocol.KEY_TEXT)).asList().containsExactly("Lines: 10, 100, 1000 nits",
                "Measured: 160 \u00d7 90 copy of the frame capture").inOrder();
        assertThat(wc.get(CoreProtocol.KEY_IMG_W)).isEqualTo(Frames.W);
        assertThat(wc.get(CoreProtocol.KEY_IMG_INK)).isEqualTo(CoreProtocol.INK_ACCENT);
        Map<String, Object> nl = Frames.feed(Frames.flat(0), "sdr", 1);
        nl.remove(CoreProtocol.KEY_LUMA);
        assertThat((String[]) w.card(Feed.of(nl), null, En.WORDS).args().get(CoreProtocol.KEY_TEXT)).asList()
                .containsExactly("No picture to measure");
        assertThat((String[]) w.card(Feed.of(answer(CoreProtocol.KEY_REFUSED, CoreProtocol.WHY_SECURE)), null, En.WORDS)
                .args().get(CoreProtocol.KEY_TEXT)).asList().containsExactly("Protected video: nothing to measure");
        assertThat(Scopes.refusedKey(CoreProtocol.WHY_SECURE)).isEqualTo("lumen_scopes_secure");
        assertThat(Scopes.refusedKey("other")).isEqualTo("lumen_scopes_no_video");
    }

    /** The work of one card per frame (of this thread, a busy computer adds nothing), well inside the CPU budget (under 3 % of a core at 4 to 10 cards a second). */
    @Test
    public void cardCost() {
        Feed f = Frames.of(PlotsTest.bars(Matrix.BT709), "pq");
        Reads r = Reads.of(CardsTest.signal(), 800, true);
        Scopes.Scope[] scopes = {new Scopes.WaveformScope("W"), new Scopes.VectorScope("V"), new Scopes.BrightnessScope("B")};
        scopes[0].row(Scopes.WaveformScope.VIEW, Scopes.WaveformScope.PARADE);
        ThreadMXBean work = ManagementFactory.getThreadMXBean();
        for (Scopes.Scope s : scopes) {
            for (int i = 0; i < 20; i++) s.card(f, r, En.WORDS).args();          // warm up
            long t0 = work.getCurrentThreadCpuTime();
            int n = 200;
            for (int i = 0; i < n; i++) s.card(f, r, En.WORDS).args();
            double ms = (work.getCurrentThreadCpuTime() - t0) / 1e6 / n;
            System.out.printf(java.util.Locale.ROOT, "card %s: %.3f ms%n", s.getClass().getSimpleName(), ms);
            assertThat(ms).isLessThan(30.0);                 // 3 % of a core at 10 cards a second, a slow host's margin
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/** The one card a module may show over the picture (Core API level 9): whose it is, its limits, and when it is hidden. */
public class OverlayCapTest {
    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "a", 10001, "org.lumen.module.a"),
            B = new CoreCalls.Caller(true, false, "b", 10002, "org.lumen.module.b"), C = new CoreCalls.Caller(true, false, "c", 10003, "org.lumen.module.c");

    static final class Drawn implements OverlayCap.Sink {
        final List<Map<String, Object>> cards = new ArrayList<>();

        @Override public void card(Map<String, Object> c) {
            cards.add(c);
        }

        Map<String, Object> last() {
            return cards.isEmpty() ? null : cards.get(cards.size() - 1);
        }
    }

    static Map<String, Object> card(String title) {
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_TITLE, title);
        return m;
    }

    @Test
    public void overlayOneCardTheNewestWins() {
        AtomicLong now = new AtomicLong(0);
        Drawn d = new Drawn();
        OverlayCap o = new OverlayCap(now::get, c -> true, d);
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("Waveform"), A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("Vectorscope"), B).get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        assertThat(d.last().get(CoreProtocol.KEY_TITLE)).isEqualTo("Vectorscope");
        now.set(1000);
        Map<String, Object> r = o.call(CoreProtocol.OVERLAY_SHOW, card("Waveform"), A);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_REPLACED);
        assertThat(d.last().get(CoreProtocol.KEY_TITLE)).isEqualTo("Vectorscope");
        o.call(CoreProtocol.OVERLAY_HIDE, new HashMap<>(), B);           // the panel is free again
        assertThat(d.last()).isNull();
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("Waveform"), A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        o.clientGone(A);                                                 // its death takes the card away
        assertThat(d.last()).isNull();
    }

    private static boolean shown(OverlayCap o, CoreCalls.Caller who) { return Boolean.TRUE.equals(o.call(CoreProtocol.OVERLAY_SHOW, card(who.pkg), who).get(CoreProtocol.KEY_SHOWN)); }

    /** The screen goes off, and the modules end one after the other. */
    private static void sleep(OverlayCap o, CoreCalls.Caller... ends) {
        o.setHidden(CoreProtocol.HIDDEN_SCREEN);
        for (CoreCalls.Caller who : ends) o.clientGone(who);
        o.setHidden("");
    }

    /** After a sleep all modules start anew, in any order. The fault: the slower one takes the panel, although the user has turned on the other one after it. */
    @Test
    public void aSleepLeavesThePanelToTheCardThatTheUserChoseLast() {
        for (boolean holderEndsFirst : new boolean[] {true, false}) {
            for (boolean holderStartsFirst : new boolean[] {true, false}) {
                AtomicLong now = new AtomicLong(0);
                Drawn d = new Drawn();
                OverlayCap o = new OverlayCap(() -> now.addAndGet(CoreProtocol.CARD_RATE_MS), c -> true, d);
                shown(o, A);
                shown(o, B);
                for (int nights = 0; nights < 3; nights++) {
                    if (holderEndsFirst) sleep(o, B, A);
                    else sleep(o, A, B);
                    if (!holderStartsFirst) assertThat(shown(o, A)).isTrue();
                    assertThat(shown(o, B)).isTrue();
                    assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("a"), A)).containsEntry(CoreProtocol.KEY_REASON, CoreProtocol.WHY_REPLACED);
                    assertThat(d.last()).containsEntry(CoreProtocol.KEY_TITLE, B.pkg);
                }
            }
        }
    }

    @Test
    public void afterASleepTheUserChoosesAnew() {
        AtomicLong now = new AtomicLong(0);
        OverlayCap o = new OverlayCap(() -> now.addAndGet(CoreProtocol.CARD_RATE_MS), c -> true, new Drawn());
        shown(o, A);
        shown(o, B);
        sleep(o, A, B);
        shown(o, B);
        assertThat(shown(o, A)).isFalse();
        o.clientGone(A);                                                 // its row off and on again
        assertThat(shown(o, A)).isTrue();
        assertThat(shown(o, B)).isFalse();
        sleep(o, A, B);
        shown(o, A);
        assertThat(shown(o, B)).isFalse();
        o.clientGone(A);                                                 // the other one off: the panel is free, and nobody stands behind
        shown(o, C);
        assertThat(shown(o, B)).isTrue();
    }

    /** Who had the panel when the screen went off has it again, although it once stood behind another one. */
    @Test
    public void whoeverHadThePanelLastPushesTheOthersOut() {
        AtomicLong now = new AtomicLong(0);
        OverlayCap o = new OverlayCap(() -> now.addAndGet(CoreProtocol.CARD_RATE_MS), c -> true, new Drawn());
        shown(o, A);
        shown(o, B);
        sleep(o, A, B);
        shown(o, A);
        sleep(o, A);
        shown(o, C);
        assertThat(shown(o, A)).isTrue();
    }

    /** The module before it ends while the card of the next one is on its way: what is drawn last is the card, not the end of the old one. */
    @Test
    public void theEndOfAModuleNeverTakesTheNextCardAway() throws Exception {
        List<Map<String, Object>> drawn = java.util.Collections.synchronizedList(new ArrayList<>());
        OverlayCap[] o = {null};
        Thread[] next = {null};
        o[0] = new OverlayCap(() -> 0L, c -> true, card -> {
            if (card == null && next[0] == null) {
                next[0] = new Thread(() -> o[0].call(CoreProtocol.OVERLAY_SHOW, card("next"), B));
                next[0].start();
                while (next[0].isAlive() && next[0].getState() != Thread.State.BLOCKED) Thread.onSpinWait();
            }
            drawn.add(card);
        });
        o[0].call(CoreProtocol.OVERLAY_SHOW, card("first"), A);
        o[0].clientGone(A);
        next[0].join(60_000);
        assertThat(drawn).hasSize(3);
        assertThat(drawn.get(1)).isNull();
        assertThat(drawn.get(2).get(CoreProtocol.KEY_TITLE)).isEqualTo("next");
    }

    @Test
    public void overlayHiddenUnderMenusAndBackByItself() {
        Drawn d = new Drawn();
        OverlayCap o = new OverlayCap(() -> 0L, c -> true, d);
        o.call(CoreProtocol.OVERLAY_SHOW, card("Brightness"), A);
        o.setHidden("menu");
        assertThat(d.last()).isNull();
        assertThat(o.call(CoreProtocol.OVERLAY_INFO, new HashMap<>(), A).get(CoreProtocol.KEY_HIDDEN_BY)).isEqualTo("menu");
        o.setHidden("");
        assertThat(d.last().get(CoreProtocol.KEY_TITLE)).isEqualTo("Brightness");
        o.setHidden("screen");
        int drawn = d.cards.size();
        Map<String, Object> r = o.call(CoreProtocol.OVERLAY_SHOW, card("Later"), B);
        assertThat(r.get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_HIDDEN);
        assertThat(d.cards).hasSize(drawn);                              // never drawn under a menu or at screen off
    }

    @Test
    public void overlayPaceRowAndLimits() {
        AtomicLong now = new AtomicLong(0);
        Drawn d = new Drawn();
        OverlayCap o = new OverlayCap(now::get, c -> c != B, d);
        o.call(CoreProtocol.OVERLAY_SHOW, card("a"), A);
        now.set(CoreProtocol.CARD_RATE_MS - 1);
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("a"), A).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_RATE);
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("b"), B).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_ROW_OFF);
        Map<String, Object> big = card("x".repeat(CoreProtocol.CARD_TITLE_CHARS + 1));
        assertThat(OverlayCap.check(big)).isEqualTo(CoreProtocol.WHY_SIZE);
        Map<String, Object> img = card("Waveform");
        img.put(CoreProtocol.KEY_IMG, new byte[160 * 128]);
        img.put(CoreProtocol.KEY_IMG_W, 160);
        img.put(CoreProtocol.KEY_IMG_H, 128);
        img.put(CoreProtocol.KEY_GRID, CoreProtocol.GRID_IRE);
        assertThat(OverlayCap.check(img)).isNull();
        img.put(CoreProtocol.KEY_IMG_H, 127);
        assertThat(OverlayCap.check(img)).isEqualTo(CoreProtocol.WHY_SIZE);
        img.put(CoreProtocol.KEY_IMG, new byte[257 * 2]);
        img.put(CoreProtocol.KEY_IMG_W, 257);
        img.put(CoreProtocol.KEY_IMG_H, 2);
        assertThat(OverlayCap.check(img)).isEqualTo(CoreProtocol.WHY_SIZE);
        Map<String, Object> bars = card("Brightness");
        bars.put(CoreProtocol.KEY_BARS, new int[256]);
        assertThat(OverlayCap.check(bars)).isEqualTo(CoreProtocol.WHY_SIZE);   // no bars_max
        bars.put(CoreProtocol.KEY_BARS_MAX, 100);
        bars.put(CoreProtocol.KEY_MARKS, new int[] {200, 250});
        bars.put(CoreProtocol.KEY_MARK_LABELS, new String[] {"DBLE", "max"});
        bars.put(CoreProtocol.KEY_TEXT, new String[] {"Max 1000 nits", "APL 2.5%"});
        assertThat(OverlayCap.check(bars)).isNull();
        bars.put(CoreProtocol.KEY_TEXT, new String[7]);
        assertThat(OverlayCap.check(bars)).isEqualTo(CoreProtocol.WHY_SIZE);
        Map<String, Object> curve = card("c");
        curve.put(CoreProtocol.KEY_CURVE, new int[3]);
        assertThat(OverlayCap.check(curve)).isEqualTo(CoreProtocol.WHY_SIZE);
        curve.put(CoreProtocol.KEY_GRID, "stars");
        curve.put(CoreProtocol.KEY_CURVE, new int[4]);
        assertThat(OverlayCap.check(curve)).isEqualTo(CoreProtocol.WHY_SIZE);
        assertThat(Arrays.asList(o.verbs())).containsExactly("info", "show", "hide");
        assertThat(o.limits()).containsExactly("max_w", "480", "max_h", "270", "rate_ms", "250");
        assertThat(o.call("nope", new HashMap<>(), A)).isNull();
    }

    @Test
    public void aCardsPlaceIsNeverARefusal() {
        Map<String, Object> c = new HashMap<>();
        c.put(CoreProtocol.KEY_TITLE, "Waveform");
        for (String p : new String[] {CoreProtocol.PLACE_TR, CoreProtocol.PLACE_BOTTOM, "middle"}) {
            c.put(CoreProtocol.KEY_PLACE, p);
            assertThat(OverlayCap.check(c)).isNull();           // an unknown place is the top right, never refused
        }
    }

    @Test
    public void aModuleKnowsWhetherItsCardIsSeen() {
        AtomicLong now = new AtomicLong(50_000);
        Drawn d = new Drawn();
        OverlayCap o = new OverlayCap(now::get, c -> true, d);
        o.call(CoreProtocol.OVERLAY_SHOW, card("a"), A);
        assertThat(o.call(CoreProtocol.OVERLAY_INFO, new HashMap<>(), A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        assertThat(o.call(CoreProtocol.OVERLAY_INFO, new HashMap<>(), B).get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        now.addAndGet(CoreProtocol.CARD_RATE_MS - 1);
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("b"), A).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_RATE);
        now.addAndGet(1);                                                // its pace, to the millisecond
        assertThat(o.call(CoreProtocol.OVERLAY_SHOW, card("b"), A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        o.setHidden("menu");
        assertThat(o.call(CoreProtocol.OVERLAY_INFO, new HashMap<>(), A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        o.setHidden("screen");                                           // the menu went, the screen saver came
        Map<String, Object> hidden = o.call(CoreProtocol.OVERLAY_HIDE, new HashMap<>(), A);
        assertThat(hidden.get(CoreProtocol.KEY_HIDDEN_BY)).isEqualTo("screen");
        assertThat(hidden.get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        o.setHidden("");
        o.setHidden(null);
        assertThat(o.call(CoreProtocol.OVERLAY_INFO, new HashMap<>(), A).get(CoreProtocol.KEY_HIDDEN_BY)).isEqualTo("");
        assertThat(d.last()).isNull();                                   // given up under the menu: it does not come back
    }

    /** A card with {@code kv} beside its title. */
    private static Map<String, Object> with(Object... kv) {
        Map<String, Object> c = card("t");
        for (int i = 0; i < kv.length; i += 2) c.put((String) kv[i], kv[i + 1]);
        return c;
    }

    private static Map<String, Object> image(int w, int h, int bytes, Object ink) {
        Map<String, Object> c = with(CoreProtocol.KEY_IMG, new byte[bytes], CoreProtocol.KEY_IMG_W, w, CoreProtocol.KEY_IMG_H, h);
        if (ink != null) c.put(CoreProtocol.KEY_IMG_INK, ink);
        return c;
    }

    private static String[] lines(int n, int chars) {
        String[] l = new String[n];
        Arrays.fill(l, "x".repeat(chars));
        return l;
    }

    /** Every part of a card as big as the API says goes through. */
    @Test
    public void aCardMayFillItsLimits() {
        List<Map<String, Object>> good = Arrays.asList(new HashMap<>(), card("x".repeat(CoreProtocol.CARD_TITLE_CHARS)),
                with(CoreProtocol.KEY_TEXT, lines(CoreProtocol.CARD_LINES, CoreProtocol.CARD_LINE_CHARS)),
                image(CoreProtocol.CARD_IMG, 1, CoreProtocol.CARD_IMG, CoreProtocol.INK_ACCENT), image(1, CoreProtocol.CARD_IMG, CoreProtocol.CARD_IMG, CoreProtocol.INK_MUTED),
                with(CoreProtocol.KEY_BARS, new int[CoreProtocol.CARD_BARS], CoreProtocol.KEY_BARS_MAX, 1),
                with(CoreProtocol.KEY_MARKS, new int[CoreProtocol.CARD_MARKS], CoreProtocol.KEY_MARK_LABELS, lines(CoreProtocol.CARD_MARKS, 1)),
                with(CoreProtocol.KEY_CURVE, new int[2 * CoreProtocol.CARD_CURVE_POINTS], CoreProtocol.KEY_GRID, CoreProtocol.GRID_VECTOR));
        for (Map<String, Object> c : good) assertThat(OverlayCap.check(c)).isNull();
    }

    /** One more of anything, or another kind of value, and the whole card is refused. */
    @Test
    public void aCardOverALimitIsRefused() {
        String[] hole = {"a", null};
        List<Map<String, Object>> bad = Arrays.asList(with(CoreProtocol.KEY_TITLE, 5),
                with(CoreProtocol.KEY_TEXT, "one line"), with(CoreProtocol.KEY_TEXT, lines(CoreProtocol.CARD_LINES + 1, 1)),
                with(CoreProtocol.KEY_TEXT, lines(1, CoreProtocol.CARD_LINE_CHARS + 1)), with(CoreProtocol.KEY_TEXT, hole),
                image(0, 1, 0, null), image(1, 0, 0, null), image(CoreProtocol.CARD_IMG + 1, 1, CoreProtocol.CARD_IMG + 1, null),
                image(1, CoreProtocol.CARD_IMG + 1, CoreProtocol.CARD_IMG + 1, null), image(2, 2, 4, "pink"), with(CoreProtocol.KEY_IMG, new byte[1]),
                with(CoreProtocol.KEY_BARS, new int[CoreProtocol.CARD_BARS + 1], CoreProtocol.KEY_BARS_MAX, 1),
                with(CoreProtocol.KEY_BARS, new int[1], CoreProtocol.KEY_BARS_MAX, 0),
                with(CoreProtocol.KEY_MARKS, new int[CoreProtocol.CARD_MARKS + 1]), with(CoreProtocol.KEY_MARKS, "1"),
                with(CoreProtocol.KEY_MARK_LABELS, lines(CoreProtocol.CARD_MARKS + 1, 1)), with(CoreProtocol.KEY_MARK_LABELS, new int[1]),
                with(CoreProtocol.KEY_CURVE, new int[2 * CoreProtocol.CARD_CURVE_POINTS + 2]), with(CoreProtocol.KEY_CURVE, new int[3]),
                with(CoreProtocol.KEY_GRID, "stars"));
        for (Map<String, Object> c : bad) assertThat(OverlayCap.check(c)).isEqualTo(CoreProtocol.WHY_SIZE);
    }

    /**
     * What no rule names counts too, for all of it goes to the window: a byte of an image one, a number four, a character
     * two. The title of these cards is two bytes, and a missing text none.
     */
    @Test
    public void aCardAsAWholeHasALimit() {
        int room = CoreProtocol.MAX_BYTES - 2;
        String[] texts = {"x".repeat(room / 2 - 1), null, "y"};
        for (Object full : new Object[] {new byte[room], new String[] {"x".repeat(room / 2)}, "x".repeat(room / 2), texts}) assertThat(OverlayCap.check(with("extra", full))).isNull();
        assertThat(OverlayCap.check(with("extra", new int[room / 4]))).isNull();
        for (Object over : new Object[] {new byte[room + 1], new String[] {"x".repeat(room / 2), "y"}, "x".repeat(room / 2 + 1), new int[room / 4 + 1]}) {
            assertThat(OverlayCap.check(with("extra", over))).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(OverlayCap.check(with("a", new byte[room], "b", "y"))).isEqualTo(CoreProtocol.WHY_SIZE);     // the parts together
        assertThat(OverlayCap.check(with("a", new byte[room - 3], "b", new int[1]))).isEqualTo(CoreProtocol.WHY_SIZE);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Core API level 9 (2026-12-15): the analysis feed's reduction (FrameFeed), the picture HUD (HudCap: its line,
 * its module fields, when it draws) and the overlay host (OverlayCap: one card, the limits, hidden under menus).
 */
public class OverlayLevel9Test {
    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "a", 10001, "org.lumen.module.a"),
            B = new CoreCalls.Caller(true, false, "b", 10002, "org.lumen.module.b");

    // ---- FrameFeed

    /** A w x h RGBA frame, every pixel {@code rgb} (0xRRGGBB), {@code pad} spare bytes a row. */
    static ByteBuffer frame(int w, int h, int pad, int rgb) {
        ByteBuffer b = ByteBuffer.allocate((w * 4 + pad) * h).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * (w * 4 + pad) + x * 4;
                b.put(i, (byte) (rgb >> 16));
                b.put(i + 1, (byte) (rgb >> 8));
                b.put(i + 2, (byte) rgb);
                b.put(i + 3, (byte) 0xff);
            }
        }
        return b;
    }

    @Test
    public void feedOfAWhiteAndABlackFrame() {
        FrameFeed white = FrameFeed.reduce(1, frame(64, 36, 0, 0xffffff), 64, 36, 256, false);
        assertThat(white.max).isEqualTo(255);
        assertThat(white.apl).isEqualTo(1000);
        assertThat(white.p995).isEqualTo(255);
        assertThat(white.hist[255]).isEqualTo(64 * 36);
        assertThat(white.luma).isNull();
        FrameFeed black = FrameFeed.reduce(2, frame(64, 36, 8, 0), 64, 36, 264, true);
        assertThat(black.max).isEqualTo(0);
        assertThat(black.apl).isEqualTo(0);
        assertThat(black.p995).isEqualTo(0);
        assertThat(black.seq).isEqualTo(2);
    }

    @Test
    public void feedP995AndAplOfAFewHighlights() {
        // 1000 x 10 pixels: 9 970 black, 30 white: 0.3 % bright, so P99.5 is still black, the max white
        int w = 1000, h = 10;
        ByteBuffer b = frame(w, h, 0, 0);
        for (int k = 0; k < 30; k++) for (int c = 0; c < 3; c++) b.put(k * 4 + c, (byte) 0xff);
        FrameFeed f = FrameFeed.reduce(3, b, w, h, w * 4, false);
        assertThat(f.p995).isEqualTo(0);
        assertThat(f.max).isEqualTo(255);
        assertThat(f.apl).isEqualTo(3);                 // 30 x 255 / (10 000 x 255) = 0.3 %
        for (int k = 30; k < 60; k++) for (int c = 0; c < 3; c++) b.put(k * 4 + c, (byte) 0xff);
        assertThat(FrameFeed.reduce(4, b, w, h, w * 4, false).p995).isEqualTo(255);   // 0.6 % bright
    }

    @Test
    public void feedPeakIsTheBrightestChannelOfTheBrightestPart() {
        // 10 000 pixels of dark grey, 6 pure blue (Y' 19 but channel 255): 6 >= 0.05 %, so the peak is 255 by its
        // brightest channel while the max Y' stays low; 4 blue pixels are below the area: the grey's 40
        int w = 1000, h = 10;
        ByteBuffer b = frame(w, h, 0, 0x282828);
        for (int k = 0; k < 6; k++) {
            b.put(k * 4, (byte) 0);
            b.put(k * 4 + 1, (byte) 0);
            b.put(k * 4 + 2, (byte) 0xff);
        }
        FrameFeed f = FrameFeed.reduce(7, b, w, h, w * 4, false);
        assertThat(f.peak).isEqualTo(255);
        assertThat(f.max).isEqualTo(40);
        assertThat(f.pixels).isEqualTo(w * h);
        for (int k = 0; k < 2; k++) {
            b.put(k * 4, (byte) 0x28);
            b.put(k * 4 + 1, (byte) 0x28);
            b.put(k * 4 + 2, (byte) 0x28);
        }
        assertThat(FrameFeed.reduce(8, b, w, h, w * 4, false).peak).isEqualTo(40);
        assertThat(FrameFeed.reduce(9, frame(8, 8, 0, 0), 8, 8, 32, false).peak).isEqualTo(0);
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
    public void hudSignalNamesAndTheFeedsTransfer() {
        // lumen-signal SignalFormat kinds: 0 SDR, 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid
        assertThat(HudCap.signalName(0)).isEqualTo("SDR");
        assertThat(HudCap.signalName(1)).isEqualTo("HDR10");
        assertThat(HudCap.signalName(2)).isEqualTo("DV");
        assertThat(HudCap.signalName(4)).isEqualTo("HLG");
        assertThat(HudCap.signalName(5)).isEqualTo("HDR10+");
        assertThat(HudCap.signalName(6)).isEqualTo("Vivid");
        assertThat(HudCap.signalName(3)).isNull();
        assertThat(HudCap.signalName(null)).isNull();
        assertThat(HudCap.transfer(0)).isEqualTo(CoreProtocol.TRANSFER_SDR);
        assertThat(HudCap.transfer(1)).isEqualTo(CoreProtocol.TRANSFER_PQ);
        assertThat(HudCap.transfer(5)).isEqualTo(CoreProtocol.TRANSFER_PQ);
        assertThat(HudCap.transfer(4)).isEqualTo(CoreProtocol.TRANSFER_HLG);
        assertThat(HudCap.transfer(2)).isEmpty();         // Dolby Vision: the kind does not tell the curve
        assertThat(HudCap.transfer(6)).isEmpty();
        assertThat(HudCap.transfer(null)).isEmpty();
    }

    @Test
    public void theLightTheHudShowsIsReadNeverWritten() throws Exception {
        LightGovernorTest.Hal hal = new LightGovernorTest.Hal();
        long[] now = {0};
        LightGovernor g = new LightGovernor(hal, LightGovernorTest.LIM, new LightGovernorTest.Marks(), () -> now[0],
                new CoreEvents());
        assertThat(g.full()).isEqualTo(1000);
        assertThat(g.shown()).isEqualTo(800);                // the user's own light, a read
        assertThat(hal.calls).containsExactly("user");
        Map<String, Object> dim = new HashMap<>();
        dim.put(CoreProtocol.KEY_PERMILLE, 420);
        g.call("dim", dim, A);
        assertThat(g.shown()).isEqualTo(420);                // a module's dim
        g.call("back", new HashMap<>(), A);
        g.call("off", new HashMap<>(), B);
        assertThat(g.shown()).isEqualTo(0);                  // a module holds it off
        hal.calls.clear();
        g.shown();
        assertThat(hal.calls).doesNotContain("dim 0");       // the HUD never writes the light
        g.call("on", new HashMap<>(), B);
        hal.user = -1;
        now[0] += 60_000;                                    // the cached user light is old: read again, unreadable
        LightGovernor fresh = new LightGovernor(hal, LightGovernorTest.LIM, new LightGovernorTest.Marks(), () -> now[0],
                new CoreEvents());
        assertThat(fresh.shown()).isEqualTo(-1);
    }

    @Test
    public void feedPlanes() {
        // left half red, right half blue: the thumbnail's luma and chroma follow, the size never the frame's
        int w = 320, h = 180;
        ByteBuffer b = frame(w, h, 0, 0xff0000);
        for (int y = 0; y < h; y++) for (int x = w / 2; x < w; x++) {
            int i = (y * w + x) * 4;
            b.put(i, (byte) 0);
            b.put(i + 2, (byte) 0xff);
        }
        FrameFeed f = FrameFeed.reduce(5, b, w, h, w * 4, true);
        assertThat(f.luma).hasLength(FrameFeed.W * FrameFeed.H);
        assertThat(f.cb).hasLength(FrameFeed.CW * FrameFeed.CH);
        assertThat(f.luma[0] & 0xff).isEqualTo(FrameFeed.luma(255, 0, 0));
        assertThat(f.luma[FrameFeed.W - 1] & 0xff).isEqualTo(FrameFeed.luma(0, 0, 255));
        assertThat(f.cr[0] & 0xff).isGreaterThan(200);                     // red: Cr high
        assertThat(f.cb[FrameFeed.CW - 1] & 0xff).isGreaterThan(200);      // blue: Cb high
        FrameFeed grey = FrameFeed.reduce(6, frame(w, h, 0, 0x808080), w, h, w * 4, true);
        assertThat(grey.cb[7] & 0xff).isEqualTo(128);
        assertThat(grey.cr[7] & 0xff).isEqualTo(128);
    }

    // ---- HudCap

    static Map<String, Object> fields(String... f) {
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_FIELDS, f);
        return m;
    }

    @Test
    public void hudLineAsTheTesterAskedFor() {
        AtomicLong now = new AtomicLong(1000);
        HudCap hud = new HudCap(null, now::get);
        hud.call(CoreProtocol.HUD_PUT, fields("lut=LUT 1.81x"), B);
        hud.call(CoreProtocol.HUD_PUT, fields("fftb=FFTB ARM"), A);
        String line = hud.line(new HudCap.Reading("HDR10", 25, 207, 553, 1000), now.get());
        assertThat(line).isEqualTo("HDR10 | APL 2.5% P99.5 81% | Laser 553/1000 (L=0.55) | FFTB ARM | LUT 1.81x");
    }

    @Test
    public void hudLeavesOutWhatTheUnitCannotRead() {
        HudCap hud = new HudCap(null, () -> 0L);
        assertThat(hud.line(new HudCap.Reading("SDR", -1, -1, -1, 0), 0)).isEqualTo("SDR");
        assertThat(hud.line(new HudCap.Reading(null, 100, -1, 300, 1000), 0)).isEqualTo("APL 10.0% | Laser 300/1000 (L=0.30)");
        assertThat(hud.line(null, 0)).isEmpty();
    }

    @Test
    public void hudFieldsOfAModuleAgeAndGo() {
        AtomicLong now = new AtomicLong(0);
        HudCap hud = new HudCap(null, now::get);
        hud.call(CoreProtocol.HUD_PUT, fields("dl=DL 420/1000"), A);
        now.set(CoreProtocol.HUD_TTL_MS);
        assertThat(hud.moduleTexts(now.get())).containsExactly("DL 420/1000");
        now.set(CoreProtocol.HUD_TTL_MS + 1);
        assertThat(hud.moduleTexts(now.get())).isEmpty();
        hud.call(CoreProtocol.HUD_PUT, fields("dl=DL 1"), A);
        hud.clientGone(A);
        assertThat(hud.moduleTexts(now.get())).isEmpty();
    }

    @Test
    public void hudRefusesFieldsOverTheLimits() {
        HudCap hud = new HudCap(null, () -> 0L);
        String[][] bad = {
            {"a=1", "b=2", "c=3", "d=4", "e=5"}, {"Bad=x"}, {"nokey"}, {"k="}, {"k=" + "x".repeat(25)}, {"k=a|b"},
            {"k_too_long_for_it=x"},
        };
        for (String[] f : bad) {
            Map<String, Object> r = hud.call(CoreProtocol.HUD_PUT, fields(f), A);
            assertThat(r.get(CoreProtocol.KEY_REFUSED)).isEqualTo(true);
            assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(hud.moduleTexts(0)).isEmpty();
        assertThat(hud.call(CoreProtocol.HUD_PUT, fields("k=" + "x".repeat(24)), A)).doesNotContainKey(CoreProtocol.KEY_REFUSED);
    }

    @Test
    public void hudOffByDefaultAndEveryChangeIsAnEvent() {
        CoreEvents ev = new CoreEvents();
        HudCap hud = new HudCap(ev, () -> 0L);
        assertThat(hud.on()).isFalse();
        assertThat(hud.call(CoreProtocol.HUD_INFO, new HashMap<>(), A).get(CoreProtocol.KEY_ON)).isEqualTo(false);
        hud.setOn(true);
        hud.setOn(true);
        hud.setOn(false);
        Map<String, Object> poll = ev.call("poll", new HashMap<>(), A);
        assertThat((String[]) poll.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("hud", "hud");
        assertThat((String[]) poll.get(CoreProtocol.KEY_VALUES)).asList().containsExactly("on", "off").inOrder();
    }

    @Test
    public void hudDrawsOnlyWhenShownChangedAndDue() {
        HudCap hud = new HudCap(null, () -> 0L);
        assertThat(hud.draw("SDR", false, 0)).isFalse();                // off by default
        hud.setOn(true);
        assertThat(hud.draw("SDR", false, 0)).isTrue();
        assertThat(hud.draw("SDR", false, 1000)).isFalse();             // same text: no redraw
        assertThat(hud.draw("HDR10", false, 100)).isFalse();            // changed, but sooner than the pace
        assertThat(hud.draw("HDR10", false, CoreProtocol.CARD_RATE_MS)).isTrue();
        assertThat(hud.draw("HDR10", true, 2000)).isFalse();            // a menu is up
        assertThat(hud.shows("HDR10", true)).isFalse();
        assertThat(hud.draw("HDR10", false, 2000)).isTrue();            // back by itself after the menu
        assertThat(hud.shows("", false)).isFalse();
    }

    // ---- OverlayCap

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
    }
}

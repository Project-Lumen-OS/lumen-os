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
 * What modules show over the picture (Core API level 9, the line of the HUD level 13): the analysis feed's reduction
 * (FrameFeed), the line at the top (HudCap: whose it is, the fields of the others, when it draws; HudHandover: the old
 * row's switch) and the overlay host (OverlayCap: one card, the limits, hidden under menus).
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
    public void theFeedsTransferFollowsTheSignal() {
        // lumen-signal SignalFormat kinds: 0 SDR, 1 HDR10, 2 Dolby Vision, 4 HLG, 5 HDR10+, 6 HDR Vivid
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

    /** The unit of the HUD tests: a clock, the modules whose row is on, the light, and every line that was drawn. */
    static final class Unit implements HudCap.Light, HudCap.Sink {
        final AtomicLong now = new AtomicLong(1000);
        final CoreEvents events = new CoreEvents();
        final List<String> drawn = new ArrayList<>();
        final List<Boolean> watched = new ArrayList<>();
        final java.util.Set<Object> off = new java.util.HashSet<>();
        int light = 553, full = 1000;
        final HudCap hud = new HudCap(events, now::get, c -> !off.contains(c), this, this);

        @Override public int shown() { return light; }

        @Override public int full() { return full; }

        @Override public void line(String text) { drawn.add(text == null ? "-" : text); }

        @Override public void on(boolean on) { watched.add(on); }

        Map<String, Object> line(String text, Object client) {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_TEXT, text);
            return hud.call(CoreProtocol.HUD_LINE, a, client);
        }

        Map<String, Object> put(Object client, String... f) {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_FIELDS, f);
            return hud.call(CoreProtocol.HUD_PUT, a, client);
        }

        Map<String, Object> info(Object client) { return hud.call(CoreProtocol.HUD_INFO, new HashMap<>(), client); }

        List<String> events() {
            Map<String, Object> p = events.call("poll", new HashMap<>(), A);
            List<String> out = new ArrayList<>();
            String[] n = (String[]) p.get(CoreProtocol.KEY_NAMES), v = (String[]) p.get(CoreProtocol.KEY_VALUES);
            for (int i = 0; i < n.length; i++) out.add(n[i] + "=" + v[i]);
            return out;
        }
    }

    private static final Object HUD = new CoreCalls.Caller(true, false, "hud", 10050, "org.lumen.module.picturehud");

    @Test
    public void hudTheLineOfItsModuleAndTheFieldsOfTheOthers() {
        Unit u = new Unit();
        assertThat(u.info(HUD).get(CoreProtocol.KEY_ON)).isEqualTo(false);
        u.put(B, "lut=LUT 1.81x");
        u.put(A, "fftb=FFTB ARM");
        assertThat(u.drawn).isEmpty();                                   // fields alone are no line
        Map<String, Object> r = u.line(" HDR10 | APL 2.5% P99.5 81% ", HUD);
        assertThat(u.drawn).containsExactly("HDR10 | APL 2.5% P99.5 81% | FFTB ARM | LUT 1.81x");
        assertThat(r.get(CoreProtocol.KEY_ON)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_HIDDEN_BY)).isEqualTo("");
        assertThat(r.get(CoreProtocol.KEY_LIGHT)).isEqualTo(553);
        assertThat(r.get(CoreProtocol.KEY_LIGHT_FULL)).isEqualTo(1000);
        assertThat(u.info(A).get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);   // the line is on, but not this module's
        assertThat(u.info(A).get(CoreProtocol.KEY_ON)).isEqualTo(true);
        assertThat(u.put(A, "fftb=FFTB DARK").get(CoreProtocol.KEY_ON)).isEqualTo(true);
        assertThat(Arrays.asList(u.hud.verbs())).containsExactly("info", "put", "line");
        assertThat(u.hud.limits()).containsAtLeast("fields", "4", "field_chars", "24", "ttl_ms", "2000", "line_chars", "96",
                "line_ttl_ms", "5000", "rate_ms", "250");
        assertThat(u.hud.call("show", new HashMap<>(), HUD)).isNull();
    }

    /** The user's switch takes effect at once: the first call draws, the end of the module takes the line away. */
    @Test
    public void hudOnAndOffWithItsModuleAtOnce() {
        Unit u = new Unit();
        assertThat(u.hud.on()).isFalse();
        u.line("SDR", HUD);
        assertThat(u.hud.on()).isTrue();
        u.now.addAndGet(300);
        u.line("SDR", HUD);
        u.hud.clientGone(A);
        assertThat(u.hud.on()).isTrue();
        u.hud.clientGone(HUD);
        assertThat(u.hud.on()).isFalse();
        assertThat(u.drawn).containsExactly("SDR", "-").inOrder();
        u.line("HDR10", HUD);                                            // on again, sooner than the pace: at once too
        assertThat(u.drawn).containsExactly("SDR", "-", "HDR10").inOrder();
        assertThat(u.events()).containsExactly("hud=on", "hud=off", "hud=on").inOrder();
        assertThat(u.watched).containsExactly(true, false, true).inOrder();
    }

    @Test
    public void hudDrawsOnlyWhatChangedAndAtItsPace() {
        Unit u = new Unit();
        u.line("a", HUD);
        u.now.addAndGet(1000);
        u.line("a", HUD);
        assertThat(u.drawn).containsExactly("a");                        // the same text: no redraw
        u.line("b", HUD);
        u.now.addAndGet(CoreProtocol.CARD_RATE_MS - HudCap.SLACK_MS - 1);
        u.line("c", HUD);                                                // changed, but sooner than the pace
        assertThat(u.drawn).containsExactly("a", "b").inOrder();
        u.now.addAndGet(1);
        u.line("c", HUD);                                                // a call a few ms early is on time
        assertThat(u.drawn).containsExactly("a", "b", "c").inOrder();
        u.now.addAndGet(1000);
        u.line("", HUD);                                                 // nothing readable: no line, but still on
        assertThat(u.drawn).containsExactly("a", "b", "c", "-").inOrder();
        assertThat(u.hud.on()).isTrue();
        u.put(A, "fftb=FFTB ARM");
        u.now.addAndGet(1000);
        u.line("", HUD);
        assertThat(u.drawn).containsExactly("a", "b", "c", "-", "FFTB ARM").inOrder();
    }

    /** Under a menu there is no line; it is back when the menu goes, also after a menu shorter than the line's pace. */
    @Test
    public void hudHiddenUnderAMenuAndBackAtOnce() {
        Unit u = new Unit();
        u.line("SDR", HUD);
        u.now.addAndGet(100);
        u.hud.setHidden("menu");
        assertThat(u.info(HUD).get(CoreProtocol.KEY_HIDDEN_BY)).isEqualTo("menu");
        assertThat(u.info(HUD).get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        Map<String, Object> r = u.line("SDR", HUD);
        assertThat(r.get(CoreProtocol.KEY_SHOWN)).isEqualTo(false);
        assertThat(r.get(CoreProtocol.KEY_ON)).isEqualTo(true);
        assertThat(u.drawn).containsExactly("SDR", "-").inOrder();
        u.now.addAndGet(50);
        u.hud.setHidden("");
        assertThat(u.drawn).containsExactly("SDR", "-", "SDR").inOrder();
        assertThat(u.events()).containsExactly("hud=on");                // a menu is no end of the HUD
        u.hud.setHidden(null);
        assertThat(u.drawn).hasSize(3);
    }

    @Test
    public void hudOneModuleGivesTheLine() {
        Unit u = new Unit();
        u.line("mine", HUD);
        u.now.addAndGet(1000);
        assertThat(u.line("yours", A).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_REPLACED);
        assertThat(u.drawn).containsExactly("mine");
        u.now.addAndGet(CoreProtocol.HUD_LINE_TTL_MS - 1000);
        u.hud.tick();
        assertThat(u.hud.on()).isTrue();
        u.now.addAndGet(1);
        assertThat(u.line("yours", A)).doesNotContainKey(CoreProtocol.KEY_REFUSED);   // the first one hangs
        assertThat(u.drawn).containsExactly("mine", "-", "yours").inOrder();
        u.off.add(HUD);
        assertThat(u.line("mine", HUD).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_ROW_OFF);
    }

    @Test
    public void hudAModuleThatHangsLosesTheLine() {
        Unit u = new Unit();
        u.line("SDR", HUD);
        u.now.addAndGet(CoreProtocol.HUD_LINE_TTL_MS + 1);
        u.line("SDR", HUD);                                              // late, but there: no flicker, no events
        assertThat(u.events()).containsExactly("hud=on");
        u.now.addAndGet(CoreProtocol.HUD_LINE_TTL_MS + 1);
        u.hud.tick();
        u.hud.tick();
        assertThat(u.drawn).containsExactly("SDR", "-").inOrder();
        assertThat(u.events()).containsExactly("hud=on", "hud=off").inOrder();
    }

    @Test
    public void hudLeavesOutTheLightThatNobodyCanRead() {
        Unit u = new Unit();
        u.light = -1;
        assertThat(u.info(HUD)).doesNotContainKey(CoreProtocol.KEY_LIGHT);
        u.light = 0;                                                     // a module holds the light off: a value
        assertThat(u.info(HUD).get(CoreProtocol.KEY_LIGHT)).isEqualTo(0);
        u.full = 0;
        assertThat(u.info(HUD)).doesNotContainKey(CoreProtocol.KEY_LIGHT);
        assertThat(u.info(HUD)).doesNotContainKey(CoreProtocol.KEY_LIGHT_FULL);
    }

    @Test
    public void hudFieldsOfAModuleAgeAndGo() {
        Unit u = new Unit();
        u.put(A, "dl=DL 420/1000");
        u.now.addAndGet(CoreProtocol.HUD_TTL_MS);
        u.line("SDR", HUD);
        u.now.addAndGet(300);
        u.line("SDR", HUD);
        assertThat(u.drawn).containsExactly("SDR | DL 420/1000", "SDR").inOrder();
        u.put(A, "dl=DL 1");
        u.hud.clientGone(A);
        u.put(B, "x=X");
        u.put(B);                                                        // none: the module takes its fields away
        u.now.addAndGet(300);
        u.line("SDR", HUD);
        assertThat(u.drawn).hasSize(2);
    }

    /** In the order of their packages, whoever came first; an app without one known stands under its log name. */
    @Test
    public void hudFieldsStandInTheOrderOfTheirPackages() {
        Unit u = new Unit();
        u.put(new CoreCalls.Caller(false, true, "uid 1000", 1000, null), "s=system");
        u.put(new CoreCalls.Caller(true, false, "a late one", 10009, "org.lumen.module.z"), "z=last");
        u.put(new CoreCalls.Caller(true, false, "z", 10008, "org.lumen.module.c"), "c=first");
        u.line("SDR", HUD);
        assertThat(u.drawn).containsExactly("SDR | first | last | system");
    }

    @Test
    public void hudRefusesWhatIsOverTheLimits() {
        Unit u = new Unit();
        String[][] bad = {
            {"a=1", "b=2", "c=3", "d=4", "e=5"}, {"Bad=x"}, {"nokey"}, {"k="}, {"k=" + "x".repeat(25)}, {"k=a|b"},
            {"k=|b"}, {"k=a\nb"}, {"k_too_long_for_it=x"}, {null},
        };
        for (String[] f : bad) {
            Map<String, Object> r = u.put(A, f);
            assertThat(r.get(CoreProtocol.KEY_REFUSED)).isEqualTo(true);
            assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(u.hud.call(CoreProtocol.HUD_PUT, null, A).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        assertThat(u.put(A, "k=" + "x".repeat(24))).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        assertThat(u.put(A, "a=1", "b=2", "c=3", "d=4")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        for (String t : new String[] {null, "a\nb", "x".repeat(CoreProtocol.HUD_LINE_CHARS + 1)}) {
            assertThat(u.line(t, HUD).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(u.hud.call(CoreProtocol.HUD_LINE, null, HUD).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        assertThat(u.hud.on()).isFalse();
        assertThat(u.line("x".repeat(CoreProtocol.HUD_LINE_CHARS), HUD)).doesNotContainKey(CoreProtocol.KEY_REFUSED);
    }

    // ---- HudHandover

    @Test
    public void whoeverHadTheRowOnHasTheModuleOn() {
        NetApiHandoverTest.Store s = new NetApiHandoverTest.Store();
        assertThat(HudHandover.move(null, s)).isFalse();
        assertThat(HudHandover.move(new HashMap<>(), s)).isFalse();
        Map<String, Object> old = new HashMap<>();
        old.put(HudHandover.OLD_ON, false);
        assertThat(HudHandover.move(old, s)).isTrue();
        assertThat(s.byPkg).isEmpty();                                   // off is the module's default
        old.put(HudHandover.OLD_ON, true);
        assertThat(HudHandover.move(old, s)).isTrue();
        assertThat(s.all("org.lumen.module.picturehud")).containsExactly("row.picture_hud", "on");
        s.put(HudHandover.MODULE, "row.picture_hud", "off");
        assertThat(HudHandover.move(old, s)).isTrue();
        assertThat(s.all(HudHandover.MODULE)).containsExactly("row.picture_hud", "off");   // a later choice stays
    }

    // ---- CoreHealth

    @Test
    public void aSettledCoreClearsOnlyItsOwnBoots() {
        String line = CoreHealth.line("org.lumen.projector", 12);
        assertThat(line).isEqualTo("org.lumen.projector 12");
        assertThat(CoreHealth.counts("org.lumen.projector 12 3", line)).isTrue();
        assertThat(CoreHealth.counts("org.lumen.projector 123 3", line)).isFalse();
        assertThat(CoreHealth.counts("org.lumen.x50.projector 12 3", line)).isFalse();
        assertThat(CoreHealth.counts("", line)).isFalse();
        assertThat(CoreHealth.counts(null, line)).isFalse();
        assertThat(CoreHealth.counts(" 3", CoreHealth.line("org.lumen.projector", 0))).isFalse();
    }

    @Test
    public void aCoreKnowsTheVerdictAboutItself() {
        String line = "org.lumen.projector 12";
        assertThat(CoreHealth.rolledBack("rolled-back org.lumen.projector 12 crash-loop", line)).isTrue();
        for (String other : new String[] {null, "", "watching org.lumen.projector 12", "good org.lumen.projector 12", "rolled-back org.lumen.projector 123 no-health",
                "rolled-back org.lumen.x50.projector 12 no-health", "failed org.lumen.projector 12 no-health", "image"}) {
            assertThat(CoreHealth.rolledBack(other, line)).isFalse();
        }
        assertThat(CoreHealth.judged("good org.lumen.projector 12", line)).isTrue();
        assertThat(CoreHealth.judged("failed org.lumen.projector 12 no-health", line)).isTrue();
        for (String other : new String[] {null, "", "watching org.lumen.projector 12", "good org.lumen.projector 123", "good org.lumen.projector 1", "rolled-back org.lumen.projector 12 no-health"}) {
            assertThat(CoreHealth.judged(other, line)).isFalse();
        }
        assertThat(CoreHealth.starts("org.lumen.projector 12 3", line)).isEqualTo(3);
        for (String none : new String[] {null, "", "org.lumen.projector 123 3", "org.lumen.projector 12 x", "org.lumen.projector 12 -4"}) {
            assertThat(CoreHealth.starts(none, line)).isEqualTo(0);
        }
        assertThat(CoreHealth.quiet(4, "watching " + line, line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "watching " + line, line, true)).isTrue();
        assertThat(CoreHealth.quiet(5, "", line, false)).isTrue();         // it crashes before the watchdog has begun
        assertThat(CoreHealth.quiet(50, "", line, true)).isFalse();        // an image without a watchdog
        assertThat(CoreHealth.quiet(50, "image", line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "watching " + line + "3", line, true)).isFalse();
        assertThat(CoreHealth.quiet(5, "good " + line, line, true)).isFalse();   // much later in a good boot
        assertThat(CoreHealth.quiet(9, "failed " + line + " crash-loop", line, true)).isFalse();
        assertThat(CoreHealth.condemned(line + " crash-loop", line)).isTrue();
        for (String no : new String[] {null, "", line, line + "3 crash-loop", "org.lumen.x50.projector 12 no-health"}) assertThat(CoreHealth.condemned(no, line)).isFalse();
    }

    /** Android's own services restart in a long uptime, and the watchdog runs again and counts from nothing. */
    @Test
    public void aGoodCoreIsNotCountedOverWeeks() {
        String line = "org.lumen.projector 12", count = "", watching = "watching " + line, good = "good " + line;
        for (int week = 0; week < 10; week++) {
            // one start that the watchdog sees, one crash in its window, the verdict (Core sets its count to 0), one start after it
            for (String said : new String[] {watching, watching, good}) {
                int start = CoreHealth.start(count, said, line);
                assertThat(CoreHealth.quiet(start, said, line, true)).isFalse();
                count = line + " " + start;
                if (said.equals(good)) count = line + " 0";
            }
        }
        assertThat(CoreHealth.start(line + " 4", good, line)).isEqualTo(1);          // nobody was alive at the verdict
        assertThat(CoreHealth.start(line + " 4", watching, line)).isEqualTo(5);
        assertThat(CoreHealth.start(line + " 0", watching, line)).isEqualTo(1);
    }

    @Test
    public void onlyTheUserProvesThatCoreWorks() {
        assertThat(CoreHealth.proves("1userrequested", false)).isTrue();
        for (String settled : new String[] {"0", "0userrequested", "1lumen-uires", "1lumen-ota"}) {
            assertThat(CoreHealth.proves(settled, true)).isTrue();
            assertThat(CoreHealth.proves(settled, false)).isFalse();
        }
        for (String never : new String[] {null, "", "1", "1lumen-core-rescue", "1recovery", "userrequested"}) {
            assertThat(CoreHealth.proves(never, true)).isFalse();
        }
    }

    /**
     * The watchdog of the images until 2026-12-19 (looks every 2 s, takes the update away at the fifth process and brings
     * nothing up again) and a Core that crashes some time after each start, in steps of 100 ms: whenever it crashes, a
     * process is alive when the verdict comes, and it is a quiet one.
     */
    @Test
    public void aCrashingCoreIsAliveWhenItIsTakenBack() {
        String line = "org.lumen.projector 12";
        for (int crash : new int[] {100, 300, 1_000, 2_000, 5_000, 20_000, 60_000}) {
            for (int boot : new int[] {0, 1_500, 30_000}) {
                int start = 0, born = 0, dead = -1, seen = -1, count = 0;
                boolean quiet = false, met = false;
                int pid = 0, takenAt = -1;
                for (int t = 0; t < 600_000 && takenAt < 0; t += 100) {
                    if (pid == 0 && t >= dead + 300) {                 // Android starts it again
                        pid = ++start;
                        born = t;
                        quiet = CoreHealth.quiet(start, t < boot ? "" : "watching " + line, line, t >= boot);
                    }
                    if (pid != 0 && t - born >= (quiet ? 10_000 : crash)) {
                        pid = 0;
                        dead = t;
                    }
                    if (t >= boot && (t - boot) % 2_000 == 0 && pid != 0 && pid != seen) {
                        seen = pid;
                        if (++count > 4) takenAt = t;
                    }
                }
                assertThat(takenAt).isAtLeast(0);
                // the reason stands there before the uninstall begins, and a quiet process does not end while it does
                met = pid != 0 && quiet;
                assertThat(met).isTrue();
            }
        }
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

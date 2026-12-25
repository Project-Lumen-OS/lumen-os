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

/** The line at the top of the picture (Core API level 13): whose it is, the fields of the others, when it draws; and the old row's switch. */
public class HudCapTest {
    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "a", 10001, "org.lumen.module.a"),
            B = new CoreCalls.Caller(true, false, "b", 10002, "org.lumen.module.b");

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
            {"k=|b"}, {"k=a\nb"}, {"=x"}, {"k_too_long_for_it=x"}, {null},
        };
        for (String[] f : bad) {
            Map<String, Object> r = u.put(A, f);
            assertThat(r.get(CoreProtocol.KEY_REFUSED)).isEqualTo(true);
            assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(u.hud.call(CoreProtocol.HUD_PUT, null, A).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        assertThat(u.put(A, "k=" + "x".repeat(24))).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        assertThat(u.put(A, "a=1", "b=2", "c=3", "d=4")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        assertThat(u.put(A, "a=1=2")).doesNotContainKey(CoreProtocol.KEY_REFUSED);       // the text may have one too
        for (String t : new String[] {null, "a\nb", "x".repeat(CoreProtocol.HUD_LINE_CHARS + 1)}) {
            assertThat(u.line(t, HUD).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        }
        assertThat(u.hud.call(CoreProtocol.HUD_LINE, null, HUD).get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_SIZE);
        assertThat(u.hud.on()).isFalse();
        assertThat(u.line("x".repeat(CoreProtocol.HUD_LINE_CHARS), HUD)).doesNotContainKey(CoreProtocol.KEY_REFUSED);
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
}

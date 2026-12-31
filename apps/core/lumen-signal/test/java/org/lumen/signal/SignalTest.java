// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lumen.ui.theme.Theme;
import org.junit.jupiter.api.Test;

/** Host tests of the pure signal panel logic: formatting, judder, the button, the HAL budget, row hiding, items, place. */
public final class SignalTest {
    /** Words that print the key and its arguments, so a test sees which text was chosen. */
    static final SignalText.Words WORDS = new SignalText.Words() {
        @Override public String get(String key, Object... args) {
            StringBuilder b = new StringBuilder(key);
            for (Object a : args) b.append('|').append(a);
            return b.toString();
        }

        @Override public char decimal() { return ','; }
    };

    @Test
    void format() {
        assertWithMessage("size").that(SignalFormat.size(3840, 2160)).isEqualTo("3840\u00d72160");
        assertWithMessage("mode: the maintainer's format, never glued")
                .that(SignalFormat.mode(SignalFormat.size(1920, 1080), "60 Hz")).isEqualTo("1920\u00d71080 @ 60 Hz");
        assertWithMessage("mode without a rate")
                .that(SignalFormat.mode("1920\u00d71080", null)).isEqualTo("1920\u00d71080");
        assertWithMessage("mode empty rate").that(SignalFormat.mode("1920\u00d71080", "")).isEqualTo("1920\u00d71080");
        assertWithMessage("mode no size").that(SignalFormat.mode(null, "60 Hz")).isEqualTo(null);
        assertWithMessage("temp").that(SignalFormat.temp(47.6)).isEqualTo(Integer.valueOf(48));
        assertWithMessage("temp no sensor").that(SignalFormat.temp(0)).isEqualTo(null);
        assertWithMessage("temp too hot").that(SignalFormat.temp(400)).isEqualTo(null);
        assertWithMessage("physical 1.0.0.0").that(SignalFormat.physical(0x1000)).isEqualTo("1.0.0.0");
        assertWithMessage("physical 2.1.0.0").that(SignalFormat.physical(0x2100)).isEqualTo("2.1.0.0");
        assertWithMessage("physical none").that(SignalFormat.physical(0)).isEqualTo(null);
        assertWithMessage("dv bright").that(SignalFormat.dvKey(0)).isEqualTo(SignalText.DV_BRIGHT);
        assertWithMessage("dv dark").that(SignalFormat.dvKey(1)).isEqualTo(SignalText.DV_DARK);
        assertWithMessage("dv bad").that(SignalFormat.dvKey(7)).isEqualTo(null);
        assertWithMessage("sound format 1").that(SignalFormat.soundFormatToken(1)).isEqualTo(SignalFormat.FMT_PCM);
        assertWithMessage("sound format 2").that(SignalFormat.soundFormatToken(2)).isEqualTo(SignalFormat.FMT_PASS);
        assertWithMessage("sound format bad").that(SignalFormat.soundFormatToken(9)).isEqualTo(null);
        assertWithMessage("aspect 1080p").that(SignalFormat.aspectOf(1920, 1080)).isEqualTo("16:9");
        assertWithMessage("aspect 2160p").that(SignalFormat.aspectOf(3840, 2160)).isEqualTo("16:9");
        assertWithMessage("aspect 720p").that(SignalFormat.aspectOf(1280, 720)).isEqualTo("16:9");
        assertWithMessage("aspect 1440x1080").that(SignalFormat.aspectOf(1440, 1080)).isEqualTo("4:3");
        assertWithMessage("aspect 1024x768").that(SignalFormat.aspectOf(1024, 768)).isEqualTo("4:3");
        assertWithMessage("aspect 2560x1080").that(SignalFormat.aspectOf(2560, 1080)).isEqualTo("21:9");
        assertWithMessage("aspect 3440x1440").that(SignalFormat.aspectOf(3440, 1440)).isEqualTo("21:9");
        assertWithMessage("aspect 1920x1200").that(SignalFormat.aspectOf(1920, 1200)).isEqualTo("16:10");
        assertWithMessage("aspect 1280x1024").that(SignalFormat.aspectOf(1280, 1024)).isEqualTo("5:4");
        assertWithMessage("aspect SD 720x480 is not told by its size")
                .that(SignalFormat.aspectOf(720, 480)).isEqualTo(null);
        assertWithMessage("aspect SD 720x576").that(SignalFormat.aspectOf(720, 576)).isEqualTo(null);
        assertWithMessage("aspect odd size").that(SignalFormat.aspectOf(1000, 1000)).isEqualTo(null);
        assertWithMessage("aspect setting 2 auto")
                .that(SignalFormat.aspectSettingToken(2)).isEqualTo(SignalFormat.ASPECT_AUTO);
        assertWithMessage("aspect setting 0").that(SignalFormat.aspectSettingToken(0)).isEqualTo("4:3");
        assertWithMessage("aspect setting 5").that(SignalFormat.aspectSettingToken(5)).isEqualTo("21:9");
        assertWithMessage("aspect setting 3 unknown").that(SignalFormat.aspectSettingToken(3)).isEqualTo(null);
        for (int h : new int[] {0, 1, 2, 4, 5, 6}) assertWithMessage("hdr kind named exactly " + h)
                .that(!SignalText.HDR_OTHER.equals(SignalFormat.hdrKey(h))).isTrue();
        assertWithMessage("hdr 1").that(SignalFormat.hdrKey(1)).isEqualTo(SignalText.HDR_HDR10);
        assertWithMessage("hdr 4").that(SignalFormat.hdrKey(4)).isEqualTo(SignalText.HDR_HLG);
        assertWithMessage("hdr 6").that(SignalFormat.hdrKey(6)).isEqualTo(SignalText.HDR_VIVID);
        assertWithMessage("edid 0").that(SignalFormat.edidToken(0)).isEqualTo("1.4");
        assertWithMessage("edid 1").that(SignalFormat.edidToken(1)).isEqualTo("2.0");
        assertWithMessage("edid 2").that(SignalFormat.edidToken(2)).isEqualTo("auto");
        assertWithMessage("edid 3").that(SignalFormat.edidToken(3)).isEqualTo("2.1");
        assertWithMessage("edid bad").that(SignalFormat.edidToken(7)).isEqualTo(null);
        assertWithMessage("range 0").that(SignalFormat.rangeToken(0)).isEqualTo("auto");
        assertWithMessage("range 2").that(SignalFormat.rangeToken(2)).isEqualTo("limited");
        assertWithMessage("range bad").that(SignalFormat.rangeToken(-1)).isEqualTo(null);
        assertWithMessage("hdr 2").that(SignalFormat.hdrKey(2)).isEqualTo(SignalText.HDR_DOLBY);
        assertWithMessage("hdr 5").that(SignalFormat.hdrKey(5)).isEqualTo(SignalText.HDR_HDR10_PLUS);
        assertWithMessage("hdr unknown kind").that(SignalFormat.hdrKey(3)).isEqualTo(SignalText.HDR_OTHER);
        assertWithMessage("hdr negative").that(SignalFormat.hdrKey(-1)).isEqualTo(null);
        assertWithMessage("sdr is not hdr").that(!SignalFormat.isHdr(0)).isTrue();
        assertWithMessage("hdr10 is hdr").that(SignalFormat.isHdr(1)).isTrue();
        assertWithMessage("plausible 4k").that(SignalFormat.plausible(3840, 2160, 2397)).isTrue();
        assertWithMessage("all zero is no signal").that(!SignalFormat.plausible(0, 0, 0)).isTrue();
        assertWithMessage("out earc").that(SignalFormat.outKey(SignalFormat.OUT_EARC)).isEqualTo(SignalText.OUT_EARC);
        assertWithMessage("out unknown").that(SignalFormat.outKey("x")).isEqualTo(SignalText.OUT_OTHER);
    }

    /** An input read in 0.1 Hz steps, a chip read cut to whole Hz, an exact read; all as 1/100 Hz. */
    static Rate in(int centi) { return Rate.centi(centi, Rate.TENTH_HZ); }

    static Rate chip(int centi) { return Rate.wholeHz(centi / 100); }

    static Rate exact(int centi) { return Rate.centi(centi, 10); }

    @Test
    void judder() {
        // the tester's card (2026-11-25, 4K Dolby Vision, no frame rate matching on the box): signal 24, chip 23
        assertWithMessage("signal 24 read, chip 23 read: 23.976 cut down, no warning")
                .that(Judder.of(in(2400), chip(2300))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("signal 23.976, chip 23").that(Judder.of(in(2397), chip(2300))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("signal 23.976, chip 24").that(Judder.of(in(2397), chip(2400))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("24 on 24").that(Judder.of(in(2400), chip(2400))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("59.94 on a chip read 59").that(Judder.of(in(5994), chip(5900))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("59.94 on a chip read 60").that(Judder.of(in(5994), chip(6000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("59.9 read on 60").that(Judder.of(in(5990), chip(6000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("24p on 120 Hz").that(Judder.of(in(2397), chip(12000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("24p on 119 read (119.88)").that(Judder.of(in(2397), chip(11900))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("29.97 on 60").that(Judder.of(in(2997), chip(6000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("25 on 50").that(Judder.of(in(2500), chip(5000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("50 on 50").that(Judder.of(in(5000), chip(5000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("24p on 60 Hz").that(Judder.of(in(2397), chip(6000))).isEqualTo(Judder.JUDDER);
        assertWithMessage("24 on 59 read").that(Judder.of(in(2400), chip(5900))).isEqualTo(Judder.JUDDER);
        assertWithMessage("50 on 60").that(Judder.of(in(5000), chip(6000))).isEqualTo(Judder.JUDDER);
        assertWithMessage("60 on 50").that(Judder.of(in(6000), chip(5000))).isEqualTo(Judder.JUDDER);
        assertWithMessage("25 on 60").that(Judder.of(in(2500), chip(6000))).isEqualTo(Judder.JUDDER);
        assertWithMessage("30 on 24").that(Judder.of(in(3000), chip(2400))).isEqualTo(Judder.JUDDER);
        assertWithMessage("120 on 60").that(Judder.of(in(12000), chip(6000))).isEqualTo(Judder.JUDDER);
        // exact reads tell 23.976 from 24 (0.1 %: one frame twice every 42 s)
        assertWithMessage("exact 23.976 on exact 24")
                .that(Judder.of(exact(2397), exact(2400))).isEqualTo(Judder.JUDDER);
        assertWithMessage("exact 59.94 on exact 60").that(Judder.of(exact(5994), exact(6000))).isEqualTo(Judder.JUDDER);
        assertWithMessage("exact 23.976 on exact 23.976")
                .that(Judder.of(exact(2397), exact(2397))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("exact 24 on exact 24").that(Judder.of(exact(2400), exact(2400))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("exact 23.976 on a chip read 23")
                .that(Judder.of(exact(2397), chip(2300))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("exact 24 on a chip read 23: 24 can read 23 on a cut chip only with slack")
                .that(Judder.of(exact(2400), chip(2300))).isEqualTo(Judder.SMOOTH);
        // too coarse to tell: never a warning
        assertWithMessage("input in whole Hz: 59 against 60")
                .that(Judder.of(chip(5900), chip(6000))).isEqualTo(Judder.SMOOTH);
        assertWithMessage("no source").that(Judder.of(in(0), chip(6000))).isEqualTo(Judder.UNKNOWN);
        assertWithMessage("no chip").that(Judder.of(in(2397), chip(0))).isEqualTo(Judder.UNKNOWN);
        assertWithMessage("source precision unknown").that(Judder.of(Rate.centi(2400, 0), chip(2300))).isEqualTo(Judder.UNKNOWN);
        assertWithMessage("chip precision unknown").that(Judder.of(in(2400), Rate.centi(2300, 0))).isEqualTo(Judder.UNKNOWN);
    }

    /** The card for the tester's signal: every model's reader sets its steps, the sheet warns only on a real mismatch. */
    @Test
    void judderSheet() {
        int[][] cases = {{2400, 2300}, {2397, 2300}, {5994, 5900}, {5994, 6000}, {2400, 2400}};
        for (int[] c : cases) {
            Shown v = full();
            v.rate = in(c[0]); v.chipRate = chip(c[1]);
            SignalSheet s = v.sheet(allItems(), WORDS);
            assertWithMessage("no warning for signal " + c[0] + " on chip " + c[1])
                    .that(s.judder).isEqualTo(Judder.SMOOTH);
            assertWithMessage("no words for signal " + c[0] + " on chip " + c[1]).that(s.verdict).isNull();
        }
        Shown v = full();
        v.rate = Rate.centi(2400, 0); v.chipRate = chip(2300);
        assertWithMessage("a reader without its input step: no line")
                .that(v.sheet(allItems(), WORDS).judder).isEqualTo(Judder.UNKNOWN);
        v = full();
        v.chipRate = Rate.centi(2400, 0);
        assertWithMessage("a reader without its chip step: no line")
                .that(v.sheet(allItems(), WORDS).judder).isEqualTo(Judder.UNKNOWN);
        v = full();
        v.rate = in(5000); v.chipRate = chip(6000);
        assertWithMessage("50 on 60 warns with both rates")
                .that(v.sheet(allItems(), WORDS).verdict).isEqualTo("verdict_judder|60|50");
        v = full();
        v.rate = in(2397); v.chipRate = chip(6000);
        assertWithMessage("24p on 60 warns with the film rate in full")
                .that(v.sheet(allItems(), WORDS).verdict).isEqualTo("verdict_judder|60|23,976");
    }

    @Test
    void toggle() {
        PanelToggle t = new PanelToggle();
        assertWithMessage("starts hidden").that(t.mode()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("back while hidden").that(t.back()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("press 1 card").that(t.press()).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("back on the card is not ours").that(t.back()).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("popup over keeps the card").that(t.popupOver()).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("signal change keeps the card")
                .that(t.signalChanged(true, true)).isEqualTo(PanelMode.COMPACT);
        assertWithMessage("press 2 full panel").that(t.press()).isEqualTo(PanelMode.DETAIL);
        assertWithMessage("press 3 hidden").that(t.press()).isEqualTo(PanelMode.HIDDEN);
        t.press();
        t.press();
        assertWithMessage("back closes the full panel").that(t.back()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("option off (the default): no popup")
                .that(t.signalChanged(false, true)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("option on, apps or Home on screen: no popup")
                .that(t.signalChanged(true, false)).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("option on, HDMI on screen: popup")
                .that(t.signalChanged(true, true)).isEqualTo(PanelMode.POPUP);
        assertWithMessage("popup ends").that(t.popupOver()).isEqualTo(PanelMode.HIDDEN);
        t.signalChanged(true, true);
        assertWithMessage("press on the popup opens the full panel").that(t.press()).isEqualTo(PanelMode.DETAIL);
        assertWithMessage("popup timer does not close the full panel").that(t.popupOver()).isEqualTo(PanelMode.DETAIL);
        assertWithMessage("hide").that(t.hide()).isEqualTo(PanelMode.HIDDEN);
        assertWithMessage("card look")
                .that(PanelMode.POPUP.card() && PanelMode.COMPACT.card() && !PanelMode.DETAIL.card()).isTrue();
    }

    /** The panel alone on a model with {@code items}, one call per read: what it reads now, booked. */
    static List<SignalItem> due(SignalBudget<SignalItem> b, Set<SignalItem> items, long t, PanelMode m, boolean hdmi) {
        Need n = Need.panel(items, m, SignalRefresh.NORMAL);
        List<SignalItem> due = b.due(t, i -> n.every(i, hdmi), i -> 1);
        for (SignalItem i : due) b.book(i, 1, t);
        return due;
    }

    @Test
    void budget() {
        Set<SignalItem> all = EnumSet.noneOf(SignalItem.class);
        for (SignalItem i : SignalItem.values()) if (i.by == SignalItem.By.HAL) all.add(i);
        for (PanelMode m : PanelMode.values()) {
            SignalBudget<SignalItem> b = new SignalBudget<>(SignalItem.HAL);
            List<long[]> calls = new ArrayList<>();
            Map<SignalItem, Integer> count = new HashMap<>();
            for (long t = 0; t <= 60_000; t += 500) {
                for (SignalItem i : due(b, all, t, m, true)) {
                    calls.add(new long[] {t});
                    count.merge(i, 1, Integer::sum);
                    assertWithMessage(m + ": only HAL items").that(i.by).isEqualTo(SignalItem.By.HAL);
                    assertWithMessage(m + ": slow items only in the full panel")
                            .that(i.card() || m == PanelMode.DETAIL).isTrue();
                }
            }
            if (m == PanelMode.HIDDEN) {
                assertWithMessage("hidden: no call at all").that(calls.size()).isEqualTo(0);
                continue;
            }
            int worst = 0;
            for (int s = 0; s < calls.size(); s++) {
                int n = 0;
                for (long[] c : calls) if (c[0] >= calls.get(s)[0] && c[0] < calls.get(s)[0] + 1000) n++;
                worst = Math.max(worst, n);
            }
            assertWithMessage(m + ": at most 2 calls in any second (worst " + worst + ")")
                    .that(worst <= SignalBudget.MAX_PER_SECOND).isTrue();
            for (SignalItem i : all) {
                if (!i.card() && m != PanelMode.DETAIL) continue;
                if (i.on == SignalItem.On.APPS) continue;               // read over the apps only (LocalVideoTest)
                assertWithMessage(m + ": " + i + " read").that(count.getOrDefault(i, 0) > 0).isTrue();
            }
        }
        Set<SignalItem> input = EnumSet.of(SignalItem.HDMI_INFO);
        SignalBudget<SignalItem> b = new SignalBudget<>(SignalItem.HAL);
        assertWithMessage("first tick reads it").that(due(b, input, 0, PanelMode.COMPACT, true).size()).isEqualTo(1);
        assertWithMessage("not again within 2 s").that(due(b, input, 1500, PanelMode.COMPACT, true).size()).isEqualTo(0);
        assertWithMessage("again after 2 s").that(due(b, input, 2000, PanelMode.COMPACT, true).size()).isEqualTo(1);
        b.forget(SignalItem.HDMI_INFO);
        assertWithMessage("a new signal reads at once").that(due(b, input, 2100, PanelMode.COMPACT, true).size()).isEqualTo(1);
        assertWithMessage("apps on screen: HDMI items wait")
                .that(due(b, input, 9000, PanelMode.COMPACT, false).size()).isEqualTo(0);
        Set<SignalItem> two = EnumSet.of(SignalItem.TEMP_SYSTEM, SignalItem.PORT_HW);
        SignalBudget<SignalItem> t2 = new SignalBudget<>(SignalItem.HAL);
        assertWithMessage("apps on screen: a projector item is read")
                .that(due(t2, two, 0, PanelMode.DETAIL, false)).isEqualTo(List.of(SignalItem.TEMP_SYSTEM));
        assertWithMessage("HDMI: the port once")
                .that(due(t2, two, 5000, PanelMode.DETAIL, true)).isEqualTo(List.of(SignalItem.PORT_HW));
        assertWithMessage("the port not again").that(due(t2, two, 60_000, PanelMode.DETAIL, true)).doesNotContain(SignalItem.PORT_HW);
        t2.forget(SignalItem.PORT_HW);
        assertWithMessage("the port again on a new input")
                .that(due(t2, two, 61_000, PanelMode.DETAIL, true)).contains(SignalItem.PORT_HW);
    }

    /** A read that costs more than a second allows goes alone, and everybody waits until it is paid for. */
    @Test
    void costs() {
        SignalBudget<SignalItem> b = new SignalBudget<>(SignalItem.HAL);
        Need n = Need.of(2_000, SignalItem.HDMI_INFO, SignalItem.HDR);
        java.util.function.ToIntFunction<SignalItem> cost = i -> i == SignalItem.HDMI_INFO ? 3 : 1;
        int calls = 0;
        for (long t = 0; t < 60_000; t += 500) {
            for (SignalItem i : b.due(t, i -> n.every(i, true), cost)) {
                b.book(i, cost.applyAsInt(i), t);
                calls += cost.applyAsInt(i);
            }
        }
        assertWithMessage("a minute of a timing that costs three calls and an HDR kind that costs one: " + calls)
                .that(calls).isAtMost(60 * SignalBudget.MAX_PER_SECOND + 2);
        assertWithMessage("and nearly all of it is used: " + calls).that(calls).isAtLeast(100);
        // somebody waited for ten values: read at once, then five seconds of nothing
        SignalBudget<SignalItem> d = new SignalBudget<>(SignalItem.HAL);
        for (int k = 0; k < 10; k++) d.book(SignalItem.values()[k], 1, 0);
        Need all = Need.of(1, SignalItem.HDMI_INFO);
        assertWithMessage("not before the ten are paid for").that(d.due(4_999, i -> all.every(i, true), i -> 1)).isEmpty();
        assertWithMessage("then again").that(d.due(5_000, i -> all.every(i, true), i -> 1)).containsExactly(SignalItem.HDMI_INFO);
        // a new signal does not wait for the old one's debt
        SignalBudget<SignalItem> f = new SignalBudget<>(SignalItem.HAL);
        for (int k = 0; k < 10; k++) f.book(SignalItem.values()[k], 1, 0);
        f.forgive(500);
        assertWithMessage("forgiven: only the last second counts").that(f.due(1_000, i -> all.every(i, true), i -> 1)).hasSize(1);
        SignalBudget<SignalItem> g = new SignalBudget<>(SignalItem.HAL);
        for (int k = 1; k <= SignalBudget.MAX_PER_SECOND; k++) g.book(SignalItem.values()[k], 1, 500);
        g.forgive(500);
        assertWithMessage("a call of this very moment was made: it counts").that(g.due(500, i -> all.every(i, true), i -> 1)).isEmpty();
    }

    /** No client can get an item in the unit of the other source. */
    @Test
    void needs() {
        Need every = Need.of(1_000, SignalItem.values());
        for (SignalItem i : SignalItem.values()) {
            assertWithMessage(i + " over HDMI").that(every.every(i, true) != Need.NEVER).isEqualTo(i.on != SignalItem.On.APPS);
            assertWithMessage(i + " over the apps").that(every.every(i, false) != Need.NEVER).isEqualTo(i.on != SignalItem.On.HDMI);
        }
        assertWithMessage("a film's HDR kind for who asks for it").that(every.localHdr().every(SignalItem.HDR, false)).isEqualTo(1_000);
        assertWithMessage("never its timing").that(every.localHdr().every(SignalItem.HDMI_INFO, false)).isEqualTo(Need.NEVER);
        Need n = Need.of(2_000, SignalItem.HDR).localHdr().once();
        assertWithMessage("as old as the signal").that(n.every(SignalItem.HDR, true)).isEqualTo(Need.ONCE);
        assertWithMessage("a film's too").that(n.every(SignalItem.HDR, false)).isEqualTo(Need.ONCE);
        assertWithMessage("nothing more").that(n.every(SignalItem.EDID, true)).isEqualTo(Need.NEVER);
        Need card = Need.panel(allItems(), PanelMode.COMPACT, SignalRefresh.FAST);
        assertWithMessage("the receiver at the user's pace").that(card.every(SignalItem.HDMI_FORMAT, true)).isEqualTo(1_000);
        assertWithMessage("the small card knows VRR").that(card.every(SignalItem.VRR, true)).isEqualTo(Need.SLOW_MS);
        assertWithMessage("a hidden panel wants nothing")
                .that(Need.panel(allItems(), PanelMode.HIDDEN, SignalRefresh.NORMAL).every(SignalItem.HDMI_INFO, true)).isEqualTo(Need.NEVER);
    }

    static Shown full() {
        Shown v = new Shown();
        v.port = 1;
        v.width = 3840; v.height = 2160; v.rate = Rate.centi(2397, Rate.TENTH_HZ); v.interlaced = false; v.dvi = false;
        v.hdrType = 2; v.chipWidth = 3840; v.chipHeight = 2160; v.chipRate = chip(2400);
        v.range = "auto"; v.edid = "2.1"; v.allm = false; v.vrr = false; v.game = false;
        v.freesync = false; v.imax = false; v.filmmaker = false; v.cec = true; v.arc = true; v.physicalAddress = 0x1000;
        v.dvMode = 1; v.hgig = false; v.toneMap = true; v.tempLight = 52; v.tempSystem = 41;
        v.soundFormat = SignalFormat.FMT_PASS; v.aspectSetting = SignalFormat.ASPECT_AUTO;
        v.screenWidth = 1920; v.screenHeight = 1080; v.screenRate = Rate.centi(6000, 0); v.audioOut = SignalFormat.OUT_EARC;
        return v;
    }

    static Set<SignalItem> allItems() { return EnumSet.allOf(SignalItem.class); }

    static List<String> keys(SignalSheet s) {
        List<String> out = new ArrayList<>();
        for (SignalSheet.Row r : s.valueRows()) out.add(r.key());
        return out;
    }

    @Test
    void sheet() {
        SignalSheet s = full().sheet(allItems(), WORDS);
        assertWithMessage("port").that(s.port).isEqualTo("port_hdmi|1");
        assertWithMessage("big: size @ rate on one line").that(s.big).isEqualTo("3840\u00d72160 @ hz|23,976");
        assertWithMessage("chips").that(s.chips.toString()).isEqualTo("[*hdr_dolby, edid_21]");
        assertWithMessage("smooth verdict").that(s.judder).isEqualTo(Judder.SMOOTH);
        assertWithMessage("nothing to warn of").that(s.verdict).isNull();
        assertWithMessage("card rows in the maintainer's order")
                .that(s.cardRows.toString())
                .isEqualTo("[r_aspect = 16:9 (aspect_setting|aspect_auto), r_range = range_auto, "
                + "r_hdr = hdr_dolby]");
        assertWithMessage("full panel rows (the maintainer's order: aspect, range, HDR, then the rest)")
                .that(keys(s).toString()).isEqualTo("[r_input, r_link, r_aspect, r_range, r_hdr, "
                + "r_imax, r_filmmaker, r_edid, r_port, r_allm, r_vrr, "
                + "r_freesync, r_chip, r_cadence, r_game_mode, r_hgig, r_tone_map, r_dv_mode, r_temp_light, r_temp_system, "
                + "r_out, r_sound_format]");
        assertWithMessage("input row: size @ rate, scan small")
                .that(s.valueRows().get(0).toString()).isEqualTo("r_input = 3840\u00d72160 @ hz|23,976 (progressive)");
        String chipRow = null, portRow = null;
        for (SignalSheet.Row r : s.valueRows()) {
            if (SignalText.R_CHIP.equals(r.key())) chipRow = r.value();
            if (SignalText.R_PORT.equals(r.key())) portRow = r.toString();
        }
        assertWithMessage("chip row: size @ rate").that(chipRow).isEqualTo("3840\u00d72160 @ hz|24");
        assertWithMessage("port row: the CEC address named as one")
                .that(portRow).isEqualTo("r_port = port_cec, port_arc (port_address|1.0.0.0)");
        int sections = 0;
        for (SignalSheet.Row r : s.rows) if (r.section()) sections++;
        assertWithMessage("three sections").that(sections).isEqualTo(3);
        Shown v = full();
        v.chipRate = chip(6000);
        SignalSheet j = v.sheet(allItems(), WORDS);
        assertWithMessage("judder verdict").that(j.verdict).isEqualTo("verdict_judder|60|23,976");
        RowTone motion = null;
        for (SignalSheet.Row r : j.rows) if (SignalText.R_CADENCE.equals(r.key())) motion = r.tone();
        assertWithMessage("judder row warns").that(motion).isEqualTo(RowTone.WARN);
        v = full();
        v.allm = true; v.vrr = true;
        s = v.sheet(allItems(), WORDS);
        assertWithMessage("game chips").that(s.chips.toString()).isEqualTo("[*hdr_dolby, edid_21, ALLM, VRR]");
        v.freesync = true; v.imax = true; v.filmmaker = true;
        assertWithMessage("every badge")
                .that(v.sheet(allItems(), WORDS).chips.toString())
                .isEqualTo("[*hdr_dolby, edid_21, IMAX Enhanced, Filmmaker Mode, ALLM, VRR, FreeSync]");
        v = full();
        v.hdrType = 1;
        assertWithMessage("Dolby Vision mode only with Dolby Vision")
                .that(!keys(v.sheet(allItems(), WORDS)).contains("r_dv_mode")).isTrue();
        v = full();
        v.interlaced = true; v.width = 1920; v.height = 1080; v.rate = Rate.centi(5000, Rate.TENTH_HZ);
        assertWithMessage("interlaced big")
                .that(v.sheet(allItems(), WORDS).big).isEqualTo("1920\u00d71080i @ hz|50");
        v = full();
        v.width = 720; v.height = 576; v.rate = Rate.centi(5000, Rate.TENTH_HZ); v.aspectSetting = "4:3";
        assertWithMessage("SD: the setting alone")
                .that(v.sheet(allItems(), WORDS).cardRows.toString())
                .isEqualTo("[r_aspect = 4:3, r_range = range_auto, r_hdr = hdr_dolby]");
        v.aspectSetting = null;
        assertWithMessage("SD without the setting: no aspect line")
                .that(v.sheet(allItems(), WORDS).cardRows.toString())
                .isEqualTo("[r_range = range_auto, r_hdr = hdr_dolby]");
        v = full();
        v.edid = "auto"; v.hdrType = 0;
        assertWithMessage("SDR chip plain, auto mode no chip")
                .that(v.sheet(allItems(), WORDS).chips.toString()).isEqualTo("[hdr_sdr]");
        v = new Shown();
        v.port = 2;
        s = v.sheet(allItems(), WORDS);
        assertWithMessage("no signal").that(s.big).isEqualTo("no_signal");
        assertWithMessage("no signal row only").that(keys(s).toString()).isEqualTo("[r_input]");
        assertWithMessage("no verdict without a signal").that(s.verdict).isEqualTo(null);
        v = full();
        v.port = 0;
        s = v.sheet(allItems(), WORDS);
        assertWithMessage("apps port").that(s.port).isEqualTo("port_apps");
        assertWithMessage("apps: no big mode line, Android's screen is a labelled row (the live bug '1920x108060' cannot come back)")
                .that(s.big).isNull();
        assertWithMessage("apps rows")
                .that(keys(s).toString())
                .isEqualTo("[r_source, r_video, r_screen, r_panel, r_game_mode, r_hgig, r_tone_map, r_temp_light, r_temp_system, "
                + "r_out, r_sound_format]");
        assertWithMessage("apps: no HDMI chips").that(s.chips.size()).isEqualTo(0);
        assertWithMessage("apps: no verdict").that(s.verdict).isEqualTo(null);
        assertWithMessage("apps: the card's three rates, none of them invented")
                .that(s.cardRows.toString()).isEqualTo("[r_video = unknown, r_screen = 1920\u00d71080 @ hz|60, r_panel = unknown]");
    }

    /** Each item off: exactly its rows go, the rest stays (the model hides what it cannot read). */
    @Test
    void hiding() {
        Map<SignalItem, List<String>> own = new HashMap<>();
        own.put(SignalItem.HDMI_INFO, List.of("r_input", "r_link", "r_aspect", "r_cadence"));
        own.put(SignalItem.HDR, List.of("r_hdr"));
        own.put(SignalItem.CHIP, List.of());       // CHIP_RATE still gives the chip row
        own.put(SignalItem.CHIP_RATE, List.of());
        own.put(SignalItem.RANGE, List.of("r_range"));
        own.put(SignalItem.ASPECT, List.of());     // the size still tells 16:9
        own.put(SignalItem.EDID, List.of("r_edid"));
        own.put(SignalItem.ALLM, List.of("r_allm"));
        own.put(SignalItem.VRR, List.of("r_vrr"));
        own.put(SignalItem.FREESYNC, List.of("r_freesync"));
        own.put(SignalItem.IMAX, List.of("r_imax"));
        own.put(SignalItem.FILMMAKER, List.of("r_filmmaker"));
        own.put(SignalItem.PORT_HW, List.of("r_port"));
        own.put(SignalItem.DV_MODE, List.of("r_dv_mode"));
        own.put(SignalItem.HGIG, List.of("r_hgig"));
        own.put(SignalItem.TONE_MAP, List.of("r_tone_map"));
        own.put(SignalItem.TEMP_LIGHT, List.of("r_temp_light"));
        own.put(SignalItem.TEMP_SYSTEM, List.of("r_temp_system"));
        own.put(SignalItem.SOUND_FORMAT, List.of("r_sound_format"));
        own.put(SignalItem.GAME, List.of("r_game_mode"));
        own.put(SignalItem.SCREEN, List.of());
        own.put(SignalItem.VIDEO, List.of());       // over the apps only (LocalVideoTest)
        own.put(SignalItem.PANEL, List.of());
        own.put(SignalItem.AUDIO_OUT, List.of("r_out"));
        own.put(SignalItem.HDMI_FORMAT, List.of());   // no receiver report in full(): its rows are in HdmiRxTest
        own.put(SignalItem.PICTURE_MODE, List.of());  // WORDS has no menu words: those rows are in menuRows()
        own.put(SignalItem.MEMC, List.of());
        own.put(SignalItem.COLOR_SPACE, List.of());   // a menu words row too (menuRows())
        List<String> base = keys(full().sheet(allItems(), WORDS));
        for (SignalItem i : SignalItem.values()) {
            Set<SignalItem> items = allItems();
            items.remove(i);
            List<String> want = new ArrayList<>(base);
            want.removeAll(own.get(i));
            assertWithMessage("without " + i)
                    .that(keys(full().sheet(items, WORDS)).toString()).isEqualTo(want.toString());
        }
        Set<SignalItem> noChip = allItems();
        noChip.remove(SignalItem.CHIP);
        noChip.remove(SignalItem.CHIP_RATE);
        SignalSheet s = full().sheet(noChip, WORDS);
        assertWithMessage("no chip read: no chip, no motion, no verdict")
                .that(!keys(s).contains("r_chip") && !keys(s).contains("r_cadence")
                && s.verdict == null).isTrue();
        Shown v = full();
        v.hdrType = null; v.range = null; v.edid = null; v.allm = null; v.vrr = null; v.game = null; v.audioOut = null;
        v.dvi = null; v.freesync = null; v.imax = null; v.filmmaker = null; v.cec = null; v.dvMode = null; v.hgig = null;
        v.toneMap = null; v.tempLight = null; v.tempSystem = null; v.soundFormat = null; v.aspectSetting = null;
        assertWithMessage("values not read: rows hidden")
                .that(keys(v.sheet(allItems(), WORDS)).toString())
                .isEqualTo("[r_input, r_aspect, r_chip, r_cadence]");
    }

    /** WORDS plus the menu's words: row "M:feature", option "feature=token" ("x" has no word in the menu). */
    static final SignalText.Words MENU = new SignalText.Words() {
        @Override public String get(String key, Object... args) { return WORDS.get(key, args); }

        @Override public char decimal() { return ','; }

        @Override public String menuTitle(String feature) { return "M:" + feature; }

        @Override public String menuOption(String feature, String token) {
            return "x".equals(token) ? null : feature + "=" + token;
        }
    };

    /** The receiver's report of a 3840x2160 signal on the given link (frl: Gbit/s per lane x lanes). */
    static HdmiRxInfo link(String link, int gbps, int lanes) {
        HdmiRxInfo rx = new HdmiRxInfo();
        rx.port = 2; rx.width = 3840; rx.height = 2160; rx.format = HdmiRxInfo.RGB; rx.depth = 10;
        rx.link = link; rx.frlGbps = gbps; rx.frlLanes = lanes;
        return rx;
    }

    /**
     * The HDMI mode on the card's chip and the full panel's row (a TITAN Noir Max user, 2026-11-30: an FRL 10 Gbit/s x 4
     * link read HDMI 2.0). FRL exists only in HDMI 2.1, so an FRL link reads HDMI 2.1 whatever the stock setting reads
     * (the vendor's game mode puts its 2.1 EDID on the port, getEdidVersion still says Enhanced = 2.0); TMDS and no
     * report keep the setting as the stock menu names it.
     */
    @Test
    void hdmiMode() {
        assertWithMessage("FRL over Enhanced (2.0)")
                .that(SignalFormat.hdmiMode("2.0", HdmiRxInfo.LINK_FRL)).isEqualTo("2.1");
        assertWithMessage("FRL over Compatible (1.4)")
                .that(SignalFormat.hdmiMode("1.4", HdmiRxInfo.LINK_FRL)).isEqualTo("2.1");
        assertWithMessage("FRL while the game mode picks")
                .that(SignalFormat.hdmiMode("auto", HdmiRxInfo.LINK_FRL)).isEqualTo("2.1");
        assertWithMessage("FRL, setting not read")
                .that(SignalFormat.hdmiMode(null, HdmiRxInfo.LINK_FRL)).isEqualTo("2.1");
        assertWithMessage("TMDS above 3.4 Gbit/s: the setting")
                .that(SignalFormat.hdmiMode("2.0", HdmiRxInfo.LINK_TMDS20)).isEqualTo("2.0");
        assertWithMessage("TMDS: the setting")
                .that(SignalFormat.hdmiMode("1.4", HdmiRxInfo.LINK_TMDS)).isEqualTo("1.4");
        assertWithMessage("no report: the setting").that(SignalFormat.hdmiMode("2.0", null)).isEqualTo("2.0");
        assertWithMessage("no report, nothing read").that(SignalFormat.hdmiMode(null, null)).isEqualTo(null);

        Set<SignalItem> items = allItems();
        Shown v = full();
        v.rate = Rate.centi(6000, Rate.TENTH_HZ); v.edid = "2.0"; v.rx = link(HdmiRxInfo.LINK_FRL, 10, 4);
        SignalSheet s = v.sheet(items, WORDS);
        assertWithMessage("FRL 10 x 4 with Enhanced: chip HDMI 2.1 (" + s.chips + ")")
                .that(s.chips.toString().contains("edid_21")
                && !s.chips.toString().contains("edid_20")).isTrue();
        String rows = s.valueRows().toString();
        assertWithMessage("FRL 10 x 4 with Enhanced: row HDMI 2.1 (" + rows + ")")
                .that(rows.contains("r_edid = edid_21")
                && rows.contains("r_link = link_hdmi (link_frl|10|4)")).isTrue();
        v.rx = link(HdmiRxInfo.LINK_TMDS20, 0, 0);
        s = v.sheet(items, WORDS);
        assertWithMessage("TMDS above 3.4 Gbit/s with Enhanced: HDMI 2.0 (" + s.chips + ")")
                .that(s.chips.toString().contains("edid_20")
                && s.valueRows().toString().contains("r_edid = edid_20")).isTrue();
        v.edid = "1.4"; v.rx = link(HdmiRxInfo.LINK_TMDS, 0, 0);
        s = v.sheet(items, WORDS);
        assertWithMessage("TMDS with Compatible: HDMI 1.4").that(s.chips.toString().contains("edid_14")
                && s.valueRows().toString().contains("r_edid = edid_14")).isTrue();
        v.edid = "auto"; v.rx = link(HdmiRxInfo.LINK_FRL, 12, 4);
        s = v.sheet(items, WORDS);
        assertWithMessage("FRL while the game mode picks the EDID: chip and row HDMI 2.1 (" + s.chips + ")")
                .that(s.chips.toString().contains("edid_21") && s.valueRows().toString().contains("r_edid = edid_21"))
                .isTrue();
        v.edid = "2.0";
        Set<SignalItem> noEdid = EnumSet.copyOf(items);
        noEdid.remove(SignalItem.EDID);
        v.rx = link(HdmiRxInfo.LINK_FRL, 10, 4);
        s = v.sheet(noEdid, WORDS);
        assertWithMessage("FRL on a model that reads no setting: still HDMI 2.1")
                .that(s.chips.toString().contains("edid_21")
                && s.valueRows().toString().contains("r_edid = edid_21")).isTrue();
        v.rx = link(HdmiRxInfo.LINK_TMDS20, 0, 0);
        s = v.sheet(noEdid, WORDS);
        assertWithMessage("TMDS on a model that reads no setting: no HDMI mode")
                .that(!s.chips.toString().contains("edid_")
                && !s.valueRows().toString().contains("r_edid")).isTrue();
        v.port = 0;
        v.rx = link(HdmiRxInfo.LINK_FRL, 10, 4);
        assertWithMessage("over apps: no HDMI mode")
                .that(!v.sheet(items, WORDS).chips.toString().contains("edid_")).isTrue();
    }

    /** Picture mode and motion smoothing (2026-11-19): the menu's reads and words, the card's last line. */
    @Test
    void menuRows() {
        Shown v = full();
        v.pictureMode = "standard";
        v.memc = "low";
        SignalSheet s = v.sheet(allItems(), MENU);
        assertWithMessage("card: picture mode last, after HDR (the stock RS30 card's order)")
                .that(s.cardRows.toString()).isEqualTo("[r_aspect = 16:9 (aspect_setting|aspect_auto), "
                + "r_range = range_auto, r_hdr = hdr_dolby, M:picture.mode = picture.mode=standard]");
        List<String> k = keys(s);
        int sec = -1;
        for (int i = 0; i < s.rows.size(); i++) if (s.rows.get(i).section() && SignalText.SEC_PROJECTOR.equals(s.rows.get(i).key())) sec = i;
        assertWithMessage("full panel: the projector section starts with picture mode and MEMC")
                .that(s.rows.subList(sec, sec + 3).toString())
                .isEqualTo("[[sec_projector], M:picture.mode = picture.mode=standard, M:picture.memc = picture.memc=low]");
        assertWithMessage("no picture mode among the input rows")
                .that(k.indexOf("picture_mode") > k.indexOf("r_freesync")).isTrue();
        assertWithMessage("without menu words: no rows (never a raw token)")
                .that(keys(v.sheet(allItems(), WORDS)).contains("picture_mode")).isEqualTo(false);
        v.game = true;
        v.pictureMode = "game";                             // the reader names the game picture itself (lumen-menu PictureNow)
        assertWithMessage("game mode on: the picture mode row says Game, once")
                .that(v.sheet(allItems(), MENU).cardRows.toString()).contains("M:picture.mode = picture.mode=game]");
        v.game = null;
        v.pictureMode = "x";
        v.memc = null;
        s = v.sheet(allItems(), MENU);
        assertWithMessage("a token the menu cannot name or a value not read: no row")
                .that(!keys(s).contains("picture_mode") && !keys(s).contains("memc")).isTrue();
        v = full();
        v.pictureMode = "ai";
        v.memc = "high";
        Set<SignalItem> items = allItems();
        items.remove(SignalItem.MEMC);
        s = v.sheet(items, MENU);
        assertWithMessage("a model without the MEMC item: picture mode only")
                .that(keys(s).contains("picture_mode") && !keys(s).contains("memc")).isTrue();
        v.port = 0;
        s = v.sheet(allItems(), MENU);
        assertWithMessage("over apps too: the card line and both rows")
                .that(s.cardRows.toString()).isEqualTo("[r_video = unknown, r_screen = 1920\u00d71080 @ hz|60, r_panel = unknown, "
                + "M:picture.mode = picture.mode=ai]");
        assertWithMessage("apps: both rows in the projector section")
                .that(keys(s).contains("picture_mode") && keys(s).contains("memc")).isTrue();
        assertWithMessage("picture mode on the card, MEMC only in the full panel")
                .that(SignalItem.PICTURE_MODE.card() && !SignalItem.MEMC.card()
                && SignalItem.PICTURE_MODE.on == SignalItem.On.ANY && SignalItem.PICTURE_MODE.by == SignalItem.By.HAL && SignalItem.MEMC.by == SignalItem.By.HAL).isTrue();
        assertWithMessage("colour space: a slow card read of the HAL, HDMI only")
                .that(SignalItem.COLOR_SPACE.card() && SignalItem.COLOR_SPACE.by == SignalItem.By.HAL
                && SignalItem.COLOR_SPACE.on == SignalItem.On.HDMI).isTrue();
    }

    /** The menu's words where its colour space row name is the panel's own Color space (as both are in every language). */
    static final SignalText.Words SAME = new SignalText.Words() {
        @Override public String get(String key, Object... args) { return WORDS.get(key, args); }

        @Override public char decimal() { return ','; }

        @Override public String menuTitle(String feature) {
            return SignalSheet.MENU_GAMUT.equals(feature) ? WORDS.get(SignalText.R_COLORIMETRY) : "M:" + feature;
        }

        @Override public String menuOption(String feature, String token) { return MENU.menuOption(feature, token); }
    };

    /** An HDR10 film from the receiver: 4K YUV 4:2:0 10 bit with the colorimetry {@code space}. */
    static Shown hdr10(String space, boolean byDefault) {
        Shown v = full();
        v.hdrType = 1;
        v.pictureMode = null;
        HdmiRxInfo rx = new HdmiRxInfo();
        rx.port = 1; rx.width = 3840; rx.height = 2160; rx.format = HdmiRxInfo.YUV420; rx.depth = 10;
        rx.colorimetry = space; rx.colorimetryDefault = byDefault; rx.quant = HdmiRxInfo.LIMITED;
        v.rx = rx;
        return v;
    }

    static List<String> labels(List<SignalSheet.Row> rows) {
        List<String> out = new ArrayList<>();
        for (SignalSheet.Row r : rows) if (!r.section()) out.add(r.label());
        return out;
    }

    static int count(List<String> l, String x) {
        int n = 0;
        for (String s : l) if (s.equals(x)) n++;
        return n;
    }

    /**
     * One Color space row (TITAN report 2026-11-30: it stood twice, once from the receiver's AVI InfoFrame and again
     * after the HDR kind from the stock OSD's vendor read, GmTvManager 204, which reads the same AVI colorimetry): for
     * every pair of reads a family has (Z9X, HB: the receiver; the MT9681 projectors on v1.3.38: both; TITAN H0061 or a
     * receiver report of another signal: the vendor's; Play 6: none), the card and the full panel.
     */
    @Test
    void colorSpace() {
        String cs = SignalText.R_COLORIMETRY;
        // both reads name BT.2020: one row, the receiver's, nothing beside it
        Shown v = hdr10(HdmiRxInfo.BT2020, false);
        v.colorSpace = "bt2020";
        SignalSheet s = v.sheet(allItems(), SAME);
        assertWithMessage("both BT.2020: one Color space row in the full panel")
                .that(count(labels(s.rows), cs)).isEqualTo(1);
        assertWithMessage("both BT.2020: one on the card").that(count(labels(s.cardRows), cs)).isEqualTo(1);
        assertWithMessage("both BT.2020: the receiver's name, no note")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString().equals(cs + " = BT.2020")).isTrue();
        assertWithMessage("no menu colour space row of its own any more")
                .that(!keys(s).contains(SignalItem.COLOR_SPACE.token)
                && !s.cardRows.toString().contains(SignalSheet.MENU_GAMUT)).isTrue();
        assertWithMessage("the row before the HDR kind (stock OSD order), card and panel")
                .that(keys(s).indexOf(cs) < keys(s).indexOf(SignalText.R_HDR)
                && s.cardRows.toString().indexOf(cs) < s.cardRows.toString().indexOf(SignalText.R_HDR + " =")).isTrue();
        v.rx.eotf = InfoFrames.EOTF_PQ;                                // the HDR packet: mastering display BT.2020
        v.rx.masterMax = 1000;
        v.rx.masterMin = 50;
        v.rx.masterPrimaries = HdmiRxInfo.BT2020;
        s = v.sheet(allItems(), SAME);
        assertWithMessage("the mastering primaries stay in their own row")
                .that(s.valueRows().get(keys(s).indexOf(SignalText.R_MASTERING)).toString())
                .isEqualTo(SignalText.R_MASTERING + " = nits|1000, BT.2020 (master_min|0,005)");
        assertWithMessage("and the Color space row is still one").that(count(labels(s.rows), cs)).isEqualTo(1);
        // every label once in the input section, whatever the panel reads (the old duplicate had two rows, one label)
        List<Set<SignalItem>> sets = new ArrayList<>();
        Set<SignalItem> both = allItems(), rxOnly = allItems(), vendorOnly = allItems(), none = allItems();
        rxOnly.remove(SignalItem.COLOR_SPACE);
        vendorOnly.remove(SignalItem.HDMI_FORMAT);
        none.remove(SignalItem.COLOR_SPACE);
        none.remove(SignalItem.HDMI_FORMAT);
        sets.add(both); sets.add(rxOnly); sets.add(vendorOnly); sets.add(none);
        String[][] pairs = {{HdmiRxInfo.BT2020, "bt2020"}, {HdmiRxInfo.BT709, "native"}, {HdmiRxInfo.P3, "p3"},
                {HdmiRxInfo.OPRGB, "adobe"}, {HdmiRxInfo.BT601, "bt709"}, {null, "bt2020"}, {HdmiRxInfo.BT2020, null}};
        for (Set<SignalItem> set : sets) {
            for (String[] p : pairs) {
                v = hdr10(p[0], false);
                v.colorSpace = p[1];
                s = v.sheet(set, SAME);
                List<String> l = labels(s.rows), c = labels(s.cardRows);
                boolean any = set.contains(SignalItem.HDMI_FORMAT) && p[0] != null || set.contains(SignalItem.COLOR_SPACE) && p[1] != null;
                String what = set.size() + " items, " + p[0] + " / " + p[1];
                assertWithMessage("one Color space row or none: " + what).that(count(l, cs)).isEqualTo(any ? 1 : 0);
                assertWithMessage("on the card the same: " + what).that(count(c, cs)).isEqualTo(any ? 1 : 0);
                assertWithMessage("no label twice in the full panel: " + what)
                        .that(new java.util.HashSet<>(l).size() == l.size()).isTrue();
            }
        }
        // the two reads disagree (no AVI colorimetry: the receiver's BT.709 by default, the vendor's Native): one row,
        // the receiver's value, the projector's word in its note beside the default note
        v = hdr10(HdmiRxInfo.BT709, true);
        v.colorSpace = "native";
        s = v.sheet(allItems(), SAME);
        assertWithMessage("they disagree: one row, the receiver's value, both notes")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString())
                .isEqualTo(cs + " = BT.709 (color_default, color_projector|picture.gamut=native)");
        assertWithMessage("they disagree: the card shows the value alone")
                .that(s.cardRows.toString().contains(cs + " = BT.709,")
                || s.cardRows.toString().contains(cs + " = BT.709]")).isTrue();
        v = hdr10(HdmiRxInfo.BT601, false);
        v.colorSpace = "bt709";
        s = v.sheet(allItems(), SAME);
        assertWithMessage("BT.601 against the vendor's BT.709: the note names it")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString())
                .isEqualTo(cs + " = BT.601 (color_projector|picture.gamut=bt709)");
        // only the vendor's read (no receiver item, or a receiver report of another size): its menu word
        v = hdr10(HdmiRxInfo.BT2020, false);
        v.colorSpace = "bt2020";
        s = v.sheet(vendorOnly, SAME);
        assertWithMessage("vendor only: the row with the menu's word")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString()).isEqualTo(cs + " = picture.gamut=bt2020");
        v.rx = null;
        s = v.sheet(allItems(), SAME);
        assertWithMessage("no report of this signal: the vendor's word")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString()).isEqualTo(cs + " = picture.gamut=bt2020");
        // a vendor token the menu has no word for: the receiver's row as it is, no empty note
        v = hdr10(HdmiRxInfo.BT2020, false);
        v.colorSpace = "x";
        s = v.sheet(allItems(), SAME);
        assertWithMessage("a vendor word the menu lacks: the receiver's row alone")
                .that(s.valueRows().get(keys(s).indexOf(cs)).toString()).isEqualTo(cs + " = BT.2020");
        v.rx = null;
        assertWithMessage("a vendor word the menu lacks and no receiver: no row")
                .that(!keys(v.sheet(allItems(), SAME)).contains(cs)).isTrue();
        // over the projector's apps: no HDMI colour space at all
        v = hdr10(HdmiRxInfo.BT2020, false);
        v.colorSpace = "bt2020";
        v.port = 0;
        s = v.sheet(allItems(), SAME);
        assertWithMessage("over apps: no colour space row")
                .that(!keys(s).contains(cs) && !labels(s.cardRows).contains(cs)).isTrue();
        // the same standard in the two vocabularies, Native never
        assertWithMessage("same: BT.2020 and BT.2020 CL").that(SignalFormat.sameSpace(HdmiRxInfo.BT2020, "bt2020")
                && SignalFormat.sameSpace(HdmiRxInfo.BT2020_CL, "bt2020")).isTrue();
        assertWithMessage("same: P3, BT.709, Adobe RGB = opRGB").that(SignalFormat.sameSpace(HdmiRxInfo.P3, "p3")
                && SignalFormat.sameSpace(HdmiRxInfo.BT709, "bt709") && SignalFormat.sameSpace(HdmiRxInfo.OPRGB, "adobe")).isTrue();
        assertWithMessage("not the same: Native, another standard, nothing")
                .that(!SignalFormat.sameSpace(HdmiRxInfo.BT709, "native")
                && !SignalFormat.sameSpace(HdmiRxInfo.BT709, "bt2020") && !SignalFormat.sameSpace(HdmiRxInfo.BT601, "bt709")
                && !SignalFormat.sameSpace(null, "bt709") && !SignalFormat.sameSpace(HdmiRxInfo.BT709, null)).isTrue();
    }

    /** One signal's reads of the input: w x h at centi (VRR on or off), the shown rate back in 1/100 Hz, and the card. */
    static final class Reads {
        final SteadyRate steady = new SteadyRate();
        final Shown v = new Shown();

        int read(int w, int h, Rate r, boolean vrr) {
            v.port = 1; v.width = w; v.height = h;
            v.rate = steady.next(w, h, r, vrr);
            v.vrrMoving = steady.vrrMoving();
            return v.rate.centi();
        }

        int read(int w, int h, int centi, boolean vrr) { return read(w, h, in(centi), vrr); }

        /** The big line; the raw read beside the shown one is what keeps a signal without a rate a signal. */
        String big() {
            Shown raw = new Shown();
            raw.port = 1; raw.width = v.width; raw.height = v.height; raw.rate = in(6000);
            Signal s = new Signal(1, raw, v.rate, v.vrrMoving, null, Rate.NONE, Rate.NONE, null, Set.of(SignalItem.HDMI_INFO));
            return new SignalSheet(s, null, EnumSet.of(SignalItem.HDMI_INFO), WORDS).big;
        }
    }

    /**
     * The MT9681 projectors' two rate reads (a tester's X50 Ultra beta24 with a PGenerator+ on HDMI 3, 2026-12-01
     * fps_b24 and log_2398): getVideoInfo rounds to 0.1 Hz, getDispOutputFps is the receiver's mHz cut to whole Hz.
     * {source, input read, chip read}: the card shows the source's rate.
     */
    static final int[][] X50_RATES = {{2397, 2400, 23}, {2400, 2400, 24}, {2500, 2500, 25}, {2997, 3000, 29},
            {3000, 3000, 30}, {5000, 5000, 50}, {5994, 5990, 59}, {6000, 6000, 60}};

    @Test
    void narrowed() {
        for (int[] c : X50_RATES) {
            Rate source = Rate.centi(c[0], 0);
            Reads r = new Reads();
            assertWithMessage("X50 " + source + " source: input read " + c[1] + ", chip " + c[2])
                    .that(r.read(1920, 1080, in(c[1]).narrowed(Rate.wholeHz(c[2])), false)).isEqualTo(c[0]);
            assertWithMessage("X50 " + source + " source: the card")
                    .that(r.big()).isEqualTo("1920\u00d71080 @ hz|" + source.text(','));
        }
        int[][] cases = {
            {2400, 23, 2397}, {2400, 24, 2400}, {3000, 29, 2997}, {3000, 30, 3000}, {4800, 47, 4795},
            {6000, 59, 6000},                                  // a read of 60.0 leaves 60 alone
            {5990, 59, 5990}, {2390, 23, 2390},                // no second table rate, as read
            {2400, 47, 2397}, {2400, 48, 2400},                // the chip at twice the source
            {2400, 119, 2397}, {2400, 120, 2400},              // at five times
            {2400, 60, 2400}, {2400, 59, 2400},                // pulldown fits neither, as read
            {2400, 0, 2400}, {0, 23, 0}};                      // no chip read, no signal
        for (int[] c : cases) assertWithMessage("input read " + c[0] + ", chip " + c[1])
                .that(in(c[0]).narrowed(Rate.wholeHz(c[1])).centi()).isEqualTo(c[2]);
        assertWithMessage("chip precision unknown: as read")
                .that(in(2400).narrowed(Rate.centi(2300, 0)).centi()).isEqualTo(2400);
        assertWithMessage("input precision unknown: as read")
                .that(Rate.centi(2400, 0).narrowed(chip(2300)).centi()).isEqualTo(2400);
        // the read covers half a step below it and up to half a step above it, that one not
        assertWithMessage("59.99 can be 59.94").that(in(5999).narrowed(Rate.wholeHz(59)).milli).isEqualTo(59_940);
        assertWithMessage("59.99 can be 60").that(in(5999).narrowed(Rate.wholeHz(60)).milli).isEqualTo(60_000);
        assertWithMessage("23.95 is not 24, that would read 24.0").that(in(2395).narrowed(Rate.wholeHz(24)).milli).isEqualTo(23_950);
        assertWithMessage("an exact read is never narrowed").that(exact(2400).narrowed(chip(2300)).centi()).isEqualTo(2400);
    }

    /** SteadyRate: the tester's 133 Hz in game mode (Z9X HB, 2026-11-19) and the rules around it. */
    @Test
    void steady() {
        // the bad sample: 60 Hz steady, one read of 133 Hz, 60 Hz again: 60 all along
        Reads v = new Reads();
        assertWithMessage("first read 60: shown at once").that(v.read(3840, 2160, 6000, false)).isEqualTo(6000);
        assertWithMessage("133 Hz once: 60 stays").that(v.read(3840, 2160, 13300, false)).isEqualTo(6000);
        assertWithMessage("133 Hz once: a confirming read is asked").that(v.steady.pending()).isTrue();
        assertWithMessage("card line keeps 60").that(v.big()).isEqualTo("3840\u00d72160 @ hz|60");
        assertWithMessage("60 again").that(v.read(3840, 2160, 6000, false)).isEqualTo(6000);
        assertWithMessage("60 again: nothing pending").that(v.steady.pending()).isFalse();
        // the same during the mode switch to 1080p 120 (size changed): size alone until two reads agree
        assertWithMessage("switch: 133 Hz with the new size: no rate").that(v.read(1920, 1080, 13342, false)).isEqualTo(0);
        assertWithMessage("switch: size alone").that(v.big()).isEqualTo("1920\u00d71080");
        assertWithMessage("switch: 120 once: not yet").that(v.read(1920, 1080, 12000, false)).isEqualTo(0);
        assertWithMessage("switch: 120 twice: 120").that(v.read(1920, 1080, 12000, false)).isEqualTo(12000);
        assertWithMessage("switch: card line").that(v.big()).isEqualTo("1920\u00d71080 @ hz|120");
        // a new table rate at the same size: the old one stays until confirmed
        assertWithMessage("50 once at the same size: 120 stays").that(v.read(1920, 1080, 5000, false)).isEqualTo(12000);
        assertWithMessage("50 twice: 50").that(v.read(1920, 1080, 5000, false)).isEqualTo(5000);
        // 133 Hz three times in a row (no VRR): a PC timing the table lacks shows after three reads
        Reads pc = new Reads();
        assertWithMessage("pc first 133: nothing").that(pc.read(1920, 1080, 13300, false)).isEqualTo(0);
        assertWithMessage("pc second 133: nothing").that(pc.read(1920, 1080, 13300, false)).isEqualTo(0);
        assertWithMessage("pc third 133: shown").that(pc.read(1920, 1080, 13300, false)).isEqualTo(13300);
        // VRR: moving reads say VRR, a rate that holds for two reads shows
        Reads g = new Reads();
        assertWithMessage("vrr first read: no number").that(g.read(1920, 1080, 11988, true)).isEqualTo(0);
        assertWithMessage("vrr first read: VRR").that(g.v.vrrMoving).isTrue();
        assertWithMessage("vrr card line").that(g.big()).isEqualTo("1920\u00d71080 @ VRR");
        assertWithMessage("vrr 119.88 twice: shown").that(g.read(1920, 1080, 11988, true)).isEqualTo(11988);
        assertWithMessage("vrr held: no VRR text").that(g.v.vrrMoving).isFalse();
        assertWithMessage("vrr 133 once: VRR").that(g.read(1920, 1080, 13300, true)).isEqualTo(0);
        assertWithMessage("vrr 133 once: moving").that(g.v.vrrMoving).isTrue();
        assertWithMessage("vrr 97 once: still VRR").that(g.read(1920, 1080, 9700, true)).isEqualTo(0);
        assertWithMessage("vrr 133 again (no table rate): still VRR").that(g.read(1920, 1080, 13300, true)).isEqualTo(0);
        assertWithMessage("vrr 120 once").that(g.read(1920, 1080, 12000, true)).isEqualTo(0);
        assertWithMessage("vrr 120 twice: 120").that(g.read(1920, 1080, 12000, true)).isEqualTo(12000);
        // no signal resets; after it a new signal waits for two reads (mid-session switch)
        assertWithMessage("no signal").that(v.read(0, 0, 0, false)).isEqualTo(0);
        assertWithMessage("back at 60 once: not yet").that(v.read(3840, 2160, 6000, false)).isEqualTo(0);
        assertWithMessage("back at 60 once: the size alone").that(v.big()).isEqualTo("3840\u00d72160");
        assertWithMessage("back at 60 twice: 60").that(v.read(3840, 2160, 6000, false)).isEqualTo(6000);
        // the budget asks the confirming read sooner than the card period
        Set<SignalItem> input = EnumSet.of(SignalItem.HDMI_INFO);
        SignalBudget<SignalItem> b = new SignalBudget<>(SignalItem.HAL);
        assertWithMessage("budget: first read")
                .that(due(b, input, 0, PanelMode.COMPACT, true)).isEqualTo(List.of(SignalItem.HDMI_INFO));
        b.soon(SignalItem.HDMI_INFO, 400, SteadyRate.CONFIRM_MS, Need.FAST_MS);
        assertWithMessage("budget: not due before the confirm time")
                .that(due(b, input, 400 + SteadyRate.CONFIRM_MS - 1, PanelMode.COMPACT, true)).isEmpty();
        assertWithMessage("budget: due at the confirm time")
                .that(due(b, input, 400 + SteadyRate.CONFIRM_MS, PanelMode.COMPACT, true))
                .isEqualTo(List.of(SignalItem.HDMI_INFO));
    }

    @Test
    void items() {
        Set<SignalItem> m = SignalItems.parse("# c\nitem\tcall\tnote\nhdmi_info\tIGmpf 662\tx\nhdr\tIGmpf 620\nbogus\tx\n"
                + "screen\tnone\n\n");
        assertWithMessage("parse: HAL items only, unknown skipped")
                .that(m).isEqualTo(EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR));
        assertWithMessage("parse null").that(SignalItems.parse(null)).isEqualTo(EnumSet.noneOf(SignalItem.class));
        Set<SignalItem> shown = SignalItems.shown(m, EnumSet.of(SignalItem.HDMI_INFO, SignalItem.CHIP));
        assertWithMessage("shown = model and reader, plus Android")
                .that(shown).isEqualTo(EnumSet.of(SignalItem.HDMI_INFO, SignalItem.SCREEN,
                SignalItem.AUDIO_OUT, SignalItem.SOUND_FORMAT));
        for (SignalItem i : SignalItem.values()) assertWithMessage("token round trip " + i)
                .that(SignalItem.of(i.token)).isEqualTo(i);
    }

    @Test
    void look() {
        org.lumen.ui.Palette lp = org.lumen.ui.Palette.of(false), dp = org.lumen.ui.Palette.of(true);
        SignalLook l = SignalLook.of(lp), d = SignalLook.of(dp);
        assertWithMessage("Lumen dark: dark").that(d.dark).isTrue();
        assertWithMessage("Lumen light: light").that(!l.dark).isTrue();
        assertWithMessage("ink = the palette's panel text").that(l.ink).isEqualTo(lp.ptext1);
        assertWithMessage("accent = the palette's accent").that(d.accent).isEqualTo(dp.accent);
        assertWithMessage("card = the palette's panel, a little see-through")
                .that(l.card).isEqualTo(org.lumen.ui.Palette.alpha(lp.panel, Theme.Alpha.CARD_OVER_VIDEO));
        assertWithMessage("tone ok").that(d.tone(RowTone.OK)).isEqualTo(d.ok);
        assertWithMessage("tone plain").that(d.tone(RowTone.PLAIN)).isEqualTo(d.ink);
        assertWithMessage("no old blue accent").that(l.accent != 0xFF3B78E7 && d.accent != 0xFF3B78E7).isTrue();
    }

    /** The live bug of 2026-11-18: the card covered Lumen Home's header. Title safe, below the header, smaller. */
    @Test
    void place() {
        assertWithMessage("card and sheet in the title safe area").that(Math.min(SignalPlace.CARD_RIGHT, SignalPlace.SHEET_RIGHT)).isAtLeast(SignalPlace.SAFE_X);
        assertWithMessage("a card of 260 px and the sheet in the title safe height")
                .that(Math.max(SignalPlace.CARD_TOP + 260, 1080 - SignalPlace.SHEET_BOTTOM)).isAtMost(1080 - SignalPlace.SAFE_Y);
        assertWithMessage("the sheet's top").that(SignalPlace.SHEET_TOP).isAtLeast(SignalPlace.SAFE_Y);
        assertWithMessage("card below the Home header").that(SignalPlace.CARD_TOP).isAtLeast(SignalPlace.HEADER_BOTTOM + 16);
        assertWithMessage("card smaller than the first one (600 px)").that(SignalPlace.CARD_W).isAtMost(460);
        assertWithMessage("sheet smaller than the first one (700 px)").that(SignalPlace.SHEET_W).isAtMost(580);
        assertWithMessage("sheet height at 1080").that(SignalPlace.sheetHeight(1080, 1f)).isEqualTo(972);
        assertWithMessage("sheet height at 2160").that(SignalPlace.sheetHeight(2160, 2f)).isEqualTo(1944);
    }
}

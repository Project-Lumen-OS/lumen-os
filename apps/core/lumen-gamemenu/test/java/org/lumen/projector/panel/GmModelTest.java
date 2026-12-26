// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The rules of the game menu: its items and what a model has of them, what refuses what, the presets and the frame counter. */
final class GmModelTest {
    private static void ok(boolean c, String what) {
        assertWithMessage(what).that(c).isTrue();
    }

    private static void eq(Object got, Object want, String what) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    /** What the profile of a model sets, as it is where a profile says nothing. */
    @BeforeEach void aProfileThatSaysNothing() {
        GmModel.setSounds(3);
        GmModel.setWideWire(null);
        GmModel.setCsOptions(null);
        GmModel.setVrrTopSpeed(false);
    }

    private static GmModel.Caps allCaps() {
        GmModel.Caps c = new GmModel.Caps();
        c.onRead(GmModel.VRR, 0); c.onRead(GmModel.PIC, 0); c.onRead(GmModel.DARK, 0); c.onRead(GmModel.SND, 190);
        return c;
    }

    private static GmModel.State state(int lat, int vrr, int hfr, int pic, int dark, int sr, int ar, int snd) {
        GmModel.State s = new GmModel.State();
        s.set(GmModel.LAT, lat); s.set(GmModel.VRR, vrr); s.set(GmModel.HFR, hfr); s.set(GmModel.PIC, pic);
        s.set(GmModel.DARK, dark); s.set(GmModel.SR, sr); s.set(GmModel.AR, ar); s.set(GmModel.SND, snd);
        s.width = 3840; s.height = 2160;
        return s;
    }

    /**
     * Stock screen shift (xhplayer SCREEN_OFFSET / ScreenOffsetDialog): shown only with the aspect item, refused on
     * picking unless the aspect is 21:9 / 32:9, the band in UI lines from the panel area (vOffset = 1080f / disp_height),
     * 3 lines per key kept on screen, the panel line sent = (int) (top / vOffset).
     */
    @Test void theShiftOfThePicture() {
        GmModel.setWideWire(java.util.Arrays.asList(5, 6));
        GmModel.Caps c = new GmModel.Caps();
        c.allow(java.util.Arrays.asList(GmModel.AR, GmModel.SO));
        c.gate(java.util.Arrays.asList(GmModel.AR));
        ok(!c.visible(GmModel.SO) && !c.visible(GmModel.AR), "so: hidden while the aspect item is not proven");
        c.onRead(GmModel.AR, 5);
        ok(c.visible(GmModel.SO), "so: shown with the aspect item");
        GmModel.Caps noAr = new GmModel.Caps();
        noAr.allow(java.util.Arrays.asList(GmModel.SO));
        ok(!noAr.visible(GmModel.SO), "so: never without the aspect item in the profile");
        eq(GmModel.visibleOrder(c), java.util.Arrays.asList(GmModel.AR, GmModel.SO), "so: right after the aspect tile");
        eq(GmModel.count(GmModel.SO), 0, "so: no option list");
        GmModel.State s = new GmModel.State();
        for (int[] ar : new int[][] {{GmModel.BAD, GmModel.R_SO_RATIO}, {0, GmModel.R_SO_RATIO}, {1, GmModel.R_SO_RATIO},
                {2, GmModel.OK}, {3, GmModel.OK}}) {
            s.set(GmModel.AR, ar[0]);
            eq(GmModel.popupRefused(GmModel.SO, s), ar[1], "so refusal with aspect " + ar[0]);
        }
    }

    @Test void theItems() {
        eq(GmModel.ORDER.length, 15, "15 tiles (v3: colour space and HDR of the HB bar; X50 stock FreeSync, screen shift, theme)");
        eq(String.join(",", GmModel.ORDER), "lat,vrr,hfr,fs,pic,cs,dark,sr,ar,so,hdr,snd,aim,fps,theme", "dock order of the prototype, FreeSync in Speed, screen shift after the aspect, the theme last as stock");
        eq(GmModel.GROUPS.length, 5, "5 groups (the theme in its own Menu group)");
        int n = 0;
        StringBuilder sb = new StringBuilder();
        for (String[] g : GmModel.GROUPS) { n += g.length; for (String k : g) sb.append(k).append(','); }
        eq(n, 15, "groups hold the 15 tiles");
        eq(sb.toString(), "lat,vrr,hfr,fs,pic,cs,dark,sr,ar,so,hdr,snd,aim,fps,theme,", "groups in dock order");
        eq(GmModel.count(GmModel.PIC), 5, "5 game pictures");
        eq(GmModel.count(GmModel.SND), 3, "3 game sounds");
        eq(GmModel.count(GmModel.FPS), 4, "frame counter off/left/centre/right");
        ok(GmModel.isPerf(GmModel.LAT, 1) && GmModel.isPerf(GmModel.VRR, 1) && GmModel.isPerf(GmModel.HFR, 1), "turbo/VRR/HFR yellow");
        ok(!GmModel.isPerf(GmModel.LAT, 0) && !GmModel.isPerf(GmModel.PIC, 1) && !GmModel.isPerf(GmModel.SR, 1), "others not yellow");
        eq(String.join(",", GmModel.GATED), "vrr,pic,dark,snd,cs,hdr,fs", "the new vendor calls are gated");
        // colour space: all five by default (HB bar, stock COLOR_SPACE), the profile's list where stock has fewer (X50 V2)
        eq(GmModel.options(GmModel.CS).toString(), "[0, 1, 2, 3, 4]", "colour space: all five by default");
        GmModel.setCsOptions(java.util.Arrays.asList("native", "bt2020", "p3", "bt709"));
        eq(GmModel.options(GmModel.CS).toString(), "[0, 1, 3, 4]", "X50 COLOR_SPACE_V2: native, BT.2020, DCI-P3, Rec.709");
        ok(!GmModel.optionOffered(GmModel.CS, 2), "X50: Adobe RGB not offered");
        eq(GmModel.refuse(GmModel.CS, 2, new GmModel.State()), GmModel.R_NOT_OFFERED, "X50: Adobe RGB refused");
        eq(GmModel.refuse(GmModel.CS, 3, new GmModel.State()), GmModel.OK, "X50: DCI-P3 allowed (no stock refusal)");
        GmModel.setCsOptions(null);
        eq(GmModel.options(GmModel.CS).toString(), "[0, 1, 2, 3, 4]", "colour space: null = all five");
        boolean threw = false;
        try { GmModel.setCsOptions(java.util.Arrays.asList("cmyk")); } catch (IllegalArgumentException e) { threw = true; }
        ok(threw, "a colour space list without a known value is refused");
        eq(GmModel.options(GmModel.FS).toString(), "[0, 1]", "FreeSync off / on");
        eq(GmModel.plain(GmModel.FS, 1), 1, "173 true = on");
        eq(GmModel.plain(GmModel.FS, 2), GmModel.BAD, "FreeSync 2 bad");
        eq(GmModel.plain(GmModel.CS, 5), GmModel.BAD, "colour space 5 bad");
        for (String k : GmModel.PROVEN) ok(!GmModel.isGated(k), "proven item not gated: " + k);
        // aspect: only Auto and 16:9 until the wide wire values are known
        eq(GmModel.options(GmModel.AR).toString(), "[0, 1]", "aspect offers Auto and 16:9");
        eq(GmModel.wideCount(), 0, "21:9 / 32:9 hidden where the profile names no wire values (Z9X)");
        eq(GmModel.arWire(0), 2, "Auto = 665(2)");
        eq(GmModel.arWire(1), 1, "16:9 = 665(1)");
        eq(GmModel.arWire(2), -1, "21:9 not sent");
        eq(GmModel.arWire(3), -1, "32:9 not sent");
        eq(GmModel.arOf(2), 0, "664 2 = Auto");
        eq(GmModel.arOf(1), 1, "664 1 = 16:9");
        eq(GmModel.arOf(0), -1, "664 0 (4:3) not a menu value");
        eq(GmModel.arOf(4), -1, "664 4 (Original) not a menu value");
        eq(GmModel.options(GmModel.PIC).toString(), "[0, 1, 2, 3, 4]", "game pictures 0..4");
    }

    @Test void whatAModelHas() {
        GmModel.Caps c = new GmModel.Caps();
        for (String k : GmModel.GATED) ok(!c.visible(k), "gated hidden before any read: " + k);
        for (String k : GmModel.PROVEN) ok(c.visible(k), "proven always visible: " + k);
        eq(GmModel.visibleOrder(c).toString(), "[lat, hfr, sr, ar, so, aim, fps, theme]", "dock without the gated items");
        c.onRead(GmModel.VRR, 7);
        ok(!c.visible(GmModel.VRR), "VRR read 7 (outside the stock range) stays hidden");
        c.onRead(GmModel.VRR, -1);
        ok(c.visible(GmModel.VRR), "VRR read -1 (stock: off) shows the tile");
        c.onRead(GmModel.PIC, 5);
        ok(!c.visible(GmModel.PIC), "game picture 5 hidden");
        c.onRead(GmModel.PIC, 4);
        ok(c.visible(GmModel.PIC), "game picture 4 shown");
        c.onRead(GmModel.SND, 189);
        ok(!c.visible(GmModel.SND), "sound 189 hidden");
        c.onRead(GmModel.SND, 0);
        ok(c.visible(GmModel.SND), "sound 0 (stock: off) shown");
        c.onRead(GmModel.SND, 7);
        ok(c.visible(GmModel.SND), "an item that has answered in this boot stays while its getter says nothing of use");
        c.close(java.util.Set.of("snd"));
        ok(!c.visible(GmModel.SND), "the projector has closed the item");
        c.onRead(GmModel.SND, 191);
        ok(!c.visible(GmModel.SND), "a closed item stays hidden although its getter answers");
        c.close(java.util.Set.of());
        ok(c.visible(GmModel.SND), "the projector says which are closed, the menu keeps no list of its own");
        c.gate(List.of(GmModel.SR));
        ok(!c.visible(GmModel.SR), "an item that the profile gates waits for its getter");
        c.onRead(GmModel.SR, 0);
        ok(c.visible(GmModel.SR), "and is there with the first answer");
        eq(GmModel.read(GmModel.SND, 192), 2, "sound read back 192 = story");
        eq(GmModel.read(GmModel.AR, 1), 1, "aspect read back 1 = 16:9");
        eq(GmModel.read(GmModel.AR, 4), GmModel.BAD, "a frame that the menu does not have is none of its values");
        eq(GmModel.read(GmModel.SR, GmModel.BAD), GmModel.BAD, "nothing read back");
        GmModel.Caps all = allCaps();
        eq(GmModel.visibleOrder(all).size(), 12, "all 12 after good reads");
        List<String[]> g = GmModel.visibleGroups(new GmModel.Caps());
        eq(g.size(), 4, "without the gated items the Sound group is empty and left out");
        StringBuilder sb = new StringBuilder();
        for (String[] r : g) sb.append(String.join("|", r)).append(' ');
        eq(sb.toString().trim(), "0|lat|hfr 1|sr|ar|so 3|aim|fps 4|theme", "empty Sound group left out");
    }

    @Test void theValuesOfTheVendor() {
        eq(GmModel.plain(GmModel.VRR, -1), 0, "300 -1 = off");
        eq(GmModel.plain(GmModel.VRR, 1), 1, "300 1 = on");
        eq(GmModel.plain(GmModel.VRR, 2), GmModel.BAD, "300 2 bad");
        eq(GmModel.plain(GmModel.PIC, -1), 0, "298 -1 = standard");
        eq(GmModel.plain(GmModel.PIC, 3), 3, "298 3 = RTS");
        eq(GmModel.plain(GmModel.PIC, -2), GmModel.BAD, "298 -2 bad");
        eq(GmModel.plain(GmModel.DARK, 1), 1, "296 true");
        eq(GmModel.plain(GmModel.DARK, 2), GmModel.BAD, "296 2 bad");
        eq(GmModel.plain(GmModel.SND, 0), 0, "1 -> 0 = off");
        eq(GmModel.plain(GmModel.SND, 190), 0, "190 off");
        eq(GmModel.plain(GmModel.SND, 191), 1, "191 surround");
        eq(GmModel.plain(GmModel.SND, 192), 2, "192 story");
        eq(GmModel.sndWire(0), 190, "off -> 190");
        eq(GmModel.sndWire(2), 192, "story -> 192");
        boolean threw = false;
        try { GmModel.sndWire(3); } catch (IllegalArgumentException e) { threw = true; }
        ok(threw, "sound 3 refused");
        eq(GmModel.plain(GmModel.SND, 193), GmModel.BAD, "193 not a value of a three-sound device");
        // X50 stock (xhplayer BaseConfigKt GAME_SOUND_EFFECT): also clarity 193 and balanced 194 (profile game_menu.sound)
        GmModel.setSounds(5);
        eq(GmModel.count(GmModel.SND), 5, "5 game sounds on a five-sound device");
        eq(GmModel.plain(GmModel.SND, 193), 3, "193 clarity");
        eq(GmModel.plain(GmModel.SND, 194), 4, "194 balanced");
        eq(GmModel.plain(GmModel.SND, 195), GmModel.BAD, "195 bad");
        eq(GmModel.plain(GmModel.SND, 189), GmModel.BAD, "189 bad");
        eq(GmModel.sndWire(3), 193, "clarity -> 193");
        eq(GmModel.sndWire(4), 194, "balanced -> 194");
        threw = false;
        try { GmModel.sndWire(5); } catch (IllegalArgumentException e) { threw = true; }
        ok(threw, "sound 5 refused");
        GmModel.Caps c5 = new GmModel.Caps();
        c5.onRead(GmModel.SND, 194);
        ok(c5.visible(GmModel.SND), "a unit left on 194 by stock keeps the tile");
        eq(GmModel.read(GmModel.SND, 193), 3, "read back 193 = clarity");
        for (int bad : new int[] {2, 6}) {
            threw = false;
            try { GmModel.setSounds(bad); } catch (IllegalArgumentException e) { threw = true; }
            ok(threw, bad + " game sounds refused");
        }
        GmModel.setSounds(3);
        eq(GmModel.plain(GmModel.SND, 194), GmModel.BAD, "back to three: 194 bad");
        for (int o = 0; o <= 3; o++) eq(GmModel.option(GmModel.latOf(o), GmModel.hfrOf(o)), o, "option round trip " + o);
        eq(GmModel.option(1, 1), 2, "turbo + HFR = 2");
        eq(GmModel.option(1, 0), 3, "turbo = 3");
        eq(GmModel.option(0, 1), 1, "standard + HFR = 1");
        eq(GmModel.option(0, 0), 0, "standard = 0");
        eq(GmModel.latOf(4), GmModel.BAD, "647 4 bad");
        eq(GmModel.hfrOf(-1), GmModel.BAD, "647 -1 bad");
    }

    @Test void whatRefusesWhat() {
        GmModel.State s = state(0, 0, 1, 0, 0, 0, 0, 0);
        eq(GmModel.refuse(GmModel.VRR, 1, s), GmModel.OK, "VRR on with Auto");
        s.set(GmModel.AR, 2);
        eq(GmModel.refuse(GmModel.VRR, 1, s), GmModel.R_VRR_WIDE, "VRR refused with 21:9");
        s.set(GmModel.AR, 3);
        eq(GmModel.refuse(GmModel.VRR, 1, s), GmModel.R_VRR_WIDE, "VRR refused with 32:9");
        eq(GmModel.refuse(GmModel.VRR, 0, s), GmModel.OK, "VRR off always allowed");
        s = state(0, 1, 1, 0, 0, 0, 0, 0);
        eq(GmModel.refuse(GmModel.AR, 1, s), GmModel.R_AR_VRR, "aspect refused while VRR on");
        eq(GmModel.refuse(GmModel.AR, 0, s), GmModel.R_AR_VRR, "the aspect item itself refused while VRR on (stock toast_close_vrr_retry)");
        eq(GmModel.refuse(GmModel.HFR, 0, s), GmModel.R_HFR_VRR, "HFR off refused while VRR on");
        eq(GmModel.refuse(GmModel.HFR, 1, s), GmModel.OK, "HFR on allowed while VRR on");
        s = state(0, 0, 0, 0, 0, 0, 0, 0);
        eq(GmModel.refuse(GmModel.HFR, 0, s), GmModel.OK, "HFR off allowed without VRR");
        eq(GmModel.refuse(GmModel.AR, 2, s), GmModel.R_NOT_OFFERED, "21:9 not offered on the Z9X yet");
        eq(GmModel.refuse(GmModel.PIC, 5, s), GmModel.R_NOT_OFFERED, "picture 5 not offered");
        eq(GmModel.refuse(GmModel.AIM, 0, s), GmModel.OK, "crosshair has no option list");
        // the RS30 (profile game_menu.vrr_top_speed, stock support_vrr_only_at_top_speed): VRR goes on only at top speed
        eq(GmModel.refuse(GmModel.VRR, 1, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.OK, "VRR on below top speed without the rule");
        GmModel.setVrrTopSpeed(true);
        eq(GmModel.refuse(GmModel.VRR, 1, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.R_VRR_SPEED, "VRR on refused below top speed");
        eq(GmModel.refuse(GmModel.VRR, 1, state(GmModel.BAD, 0, 1, 0, 0, 0, 0, 0)), GmModel.R_VRR_SPEED, "VRR on refused at an unknown speed");
        eq(GmModel.refuse(GmModel.VRR, 1, state(1, 0, 1, 0, 0, 0, 0, 0)), GmModel.OK, "VRR on at top speed");
        eq(GmModel.refuse(GmModel.VRR, 0, state(0, 1, 1, 0, 0, 0, 0, 0)), GmModel.OK, "VRR off below top speed allowed");
        eq(GmModel.refuse(GmModel.LAT, 0, state(1, 1, 1, 0, 0, 0, 0, 0)), GmModel.OK, "leaving top speed with VRR on (stock keeps VRR)");
        eq(GmModel.refuse(GmModel.HFR, 1, state(0, 1, 1, 0, 0, 0, 0, 0)), GmModel.OK, "the rule touches nothing but VRR on");
        GmModel.setVrrTopSpeed(false);
        eq(GmModel.refuse(GmModel.VRR, 1, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.OK, "the rule off again");
        // the unit's own stock value wins over the profile's (one RS30 Ultra Max Flagship image: true on stock v1.1.42,
        // false from v1.1.66); the profile's only when the unit gives none
        eq(GmModel.vrrRule(Boolean.FALSE, true) ? 1 : 0, 0, "the unit's false over the profile's true");
        eq(GmModel.vrrRule(Boolean.TRUE, false) ? 1 : 0, 1, "the unit's true over the profile's false");
        eq(GmModel.vrrRule(null, true) ? 1 : 0, 1, "no unit value: the profile's true");
        eq(GmModel.vrrRule(null, false) ? 1 : 0, 0, "no unit value: the profile's false");
        // FreeSync (stock X50 MutexManager on picking AMD_FREE_SYNC_PREMIUM, OtherFactory HIGH_FRAME_RATE_OFF)
        eq(GmModel.popupRefused(GmModel.FS, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.OK, "FreeSync opens below top speed without the rule");
        GmModel.setVrrTopSpeed(true);
        eq(GmModel.popupRefused(GmModel.FS, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.R_FS_SPEED, "FreeSync refused below top speed (rule)");
        eq(GmModel.popupRefused(GmModel.FS, state(GmModel.BAD, 0, 1, 0, 0, 0, 0, 0)), GmModel.R_FS_SPEED, "FreeSync refused at an unknown speed");
        eq(GmModel.refuse(GmModel.FS, 1, state(0, 0, 1, 0, 0, 0, 0, 0)), GmModel.R_FS_SPEED, "FreeSync value refused below top speed");
        eq(GmModel.popupRefused(GmModel.FS, state(1, 0, 1, 0, 0, 0, 0, 0)), GmModel.OK, "FreeSync opens at top speed");
        eq(GmModel.popupRefused(GmModel.FS, state(1, 0, 1, 0, 0, 0, 2, 0)), GmModel.R_FS_WIDE, "FreeSync refused with 21:9 (vrr_mutex)");
        eq(GmModel.popupRefused(GmModel.FS, state(0, 0, 1, 0, 0, 0, 3, 0)), GmModel.R_FS_SPEED, "speed is checked before the ratio (stock order)");
        GmModel.setVrrTopSpeed(false);
        eq(GmModel.popupRefused(GmModel.FS, state(0, 0, 1, 0, 0, 0, 3, 0)), GmModel.R_FS_WIDE, "FreeSync refused with 32:9");
        eq(GmModel.popupRefused(GmModel.FS, state(0, 0, 1, 0, 0, 0, 1, 0)), GmModel.OK, "FreeSync opens with 16:9");
        eq(GmModel.popupRefused(GmModel.VRR, state(0, 0, 1, 0, 0, 0, 3, 0)), GmModel.OK, "the FreeSync rule is the FreeSync item's only");
        GmModel.State fsOn = state(1, 0, 1, 0, 0, 0, 0, 0);
        fsOn.set(GmModel.FS, 1);
        eq(GmModel.refuse(GmModel.HFR, 0, fsOn), GmModel.R_HFR_FS, "HFR off refused while FreeSync is on");
        fsOn.set(GmModel.VRR, 1);
        eq(GmModel.refuse(GmModel.HFR, 0, fsOn), GmModel.R_HFR_FS, "FreeSync checked before VRR (stock order)");
        fsOn.set(GmModel.FS, 0);
        eq(GmModel.refuse(GmModel.HFR, 0, fsOn), GmModel.R_HFR_VRR, "VRR rule with FreeSync off");
        fsOn.set(GmModel.VRR, 0);
        eq(GmModel.refuse(GmModel.HFR, 0, fsOn), GmModel.OK, "HFR off allowed with both off");
        fsOn.set(GmModel.FS, 1);
        eq(GmModel.refuse(GmModel.HFR, 1, fsOn), GmModel.OK, "HFR on allowed with FreeSync on");
        GmModel.Caps fc = allCaps();
        fc.onRead(GmModel.FS, 1);
        boolean hfrOff = false;
        for (GmModel.Step st : GmModel.plan(GmModel.P_STORY, fsOn, fc)) if (st.key.equals(GmModel.SPEED) && GmModel.hfrOf(st.value) == 0) hfrOff = true;
        ok(!hfrOff, "a preset never turns HFR off while FreeSync is on");
        // the HDR item (stock X50 xhplayer HDR_SETTINGS, MutexManager: only while getHdrType reads HDR10)
        GmModel.State h = state(0, 0, 1, 0, 0, 0, 0, 0);
        eq(GmModel.popupRefused(GmModel.HDR, h), GmModel.R_HDR_SIGNAL, "HDR item refused with an unknown signal");
        for (int t : new int[] {GmModel.HDR_SDR, GmModel.HDR_DOLBY_VISION, GmModel.HDR_HLG, GmModel.HDR_HDR10_PLUS, GmModel.HDR_VIVID}) {
            h.hdr = t;
            eq(GmModel.popupRefused(GmModel.HDR, h), GmModel.R_HDR_SIGNAL, "HDR item refused with signal type " + t);
            for (int v = 0; v < 3; v++) eq(GmModel.refuse(GmModel.HDR, v, h), GmModel.R_HDR_SIGNAL, "HDR " + v + " refused with type " + t);
        }
        h.hdr = GmModel.HDR_HDR10;
        eq(GmModel.popupRefused(GmModel.HDR, h), GmModel.OK, "HDR item opens with HDR10");
        for (int v = 0; v < 3; v++) eq(GmModel.refuse(GmModel.HDR, v, h), GmModel.OK, "HDR " + v + " allowed with HDR10");
        eq(GmModel.refuse(GmModel.HDR, 3, h), GmModel.R_NOT_OFFERED, "HDR 3 not offered");
        h.hdr = GmModel.HDR_SDR;
        for (String k : new String[] {GmModel.VRR, GmModel.PIC, GmModel.SND, GmModel.DARK, GmModel.LAT})
            eq(GmModel.popupRefused(k, h), GmModel.OK, k + " opens without HDR10 (only the HDR item has the rule)");
        // 21:9 / 32:9 with the MT9681 projectors' wire values (profile ar_wide, TV 35: 5 / 6): offered without a 4K rule (stock
        // shows only the tip), refused while VRR is on (picking the item) and turning VRR / FreeSync on with a wide format
        GmModel.setWideWire(java.util.Arrays.asList(5, 6));
        eq(GmModel.options(GmModel.AR).toString(), "[0, 1, 2, 3]", "X50: Auto, 16:9, 21:9, 32:9");
        eq(GmModel.arWire(2), 5, "21:9 = TV 35(5)");
        eq(GmModel.arWire(3), 6, "32:9 = TV 35(6)");
        eq(GmModel.arOf(5), 2, "36 5 = 21:9");
        eq(GmModel.arOf(6), 3, "36 6 = 32:9");
        GmModel.State w = state(1, 0, 1, 0, 0, 0, 1, 0);
        w.width = 1920; w.height = 1080;
        eq(GmModel.refuse(GmModel.AR, 2, w), GmModel.OK, "21:9 with a 1080p signal: allowed (stock tip only)");
        w.set(GmModel.VRR, 1);
        eq(GmModel.popupRefused(GmModel.AR, w), GmModel.R_AR_VRR, "aspect item refused on picking while VRR is on");
        w.set(GmModel.VRR, 0); w.set(GmModel.AR, 3);
        eq(GmModel.popupRefused(GmModel.AR, w), GmModel.OK, "aspect item opens with VRR off");
        eq(GmModel.refuse(GmModel.VRR, 1, w), GmModel.R_VRR_WIDE, "VRR on refused with 32:9");
        boolean bad = false;
        try { GmModel.setWideWire(java.util.Arrays.asList(5)); } catch (IllegalArgumentException e) { bad = true; }
        ok(bad, "ar_wide must name both wide formats");
        GmModel.setWideWire(null);
        eq(GmModel.options(GmModel.AR).toString(), "[0, 1]", "no wide values: Auto and 16:9 only");
        ok(GmModel.askTurbo(0, 1, false), "turbo asks when the keystone is not the full frame");
        ok(GmModel.askTurbo(0, 1, null), "turbo asks when the keystone is unknown");
        ok(!GmModel.askTurbo(0, 1, true), "turbo does not ask at the full frame");
        ok(!GmModel.askTurbo(1, 1, false), "already turbo: no question");
        ok(!GmModel.askTurbo(1, 0, false), "back to standard: no question");
    }

    static String plan(int p, GmModel.State s, GmModel.Caps c) { return GmModel.plan(p, s, c).toString(); }

    @Test void thePresets() {
        GmModel.Caps c = allCaps();
        GmModel.State s = state(0, 0, 0, 0, 0, 0, 0, 0);
        eq(plan(GmModel.P_COMPETE, s, c), "[speed=2, vrr=1, pic=1, dark=1, snd=1]", "competitive from all off");
        s = state(1, 1, 1, 1, 1, 0, 0, 1);
        eq(plan(GmModel.P_COMPETE, s, c), "[]", "competitive already on: nothing sent");
        eq(GmModel.presetMatch(s, c), GmModel.P_COMPETE, "competitive matched");
        eq(plan(GmModel.P_STORY, s, c), "[vrr=0, speed=0, pic=2, dark=0, sr=1, snd=2]", "story: VRR off before HFR off");
        eq(plan(GmModel.P_BALANCE, s, c), "[vrr=0, speed=1, pic=0, dark=0, snd=0]", "balance from competitive");
        s = state(0, 0, 1, 0, 0, 0, 0, 0);
        eq(GmModel.presetMatch(s, c), GmModel.P_BALANCE, "balance matched");
        eq(plan(GmModel.P_BALANCE, s, c), "[]", "balance already on");
        s = state(0, 0, 1, 2, 1, 0, 0, 0);
        eq(plan(GmModel.P_BALANCE, s, c), "[pic=0, dark=0]", "dark scenes re-sent after the game picture");
        s = state(0, 0, 1, 2, 0, 0, 0, 0);
        eq(plan(GmModel.P_BALANCE, s, c), "[pic=0, dark=0]", "dark scenes of the new picture written too");
        // wide format goes to Auto before VRR on
        s = state(0, 0, 0, 0, 0, 0, 2, 0);
        eq(plan(GmModel.P_COMPETE, s, c).startsWith("[ar=0, speed=2, vrr=1"), true, "21:9 to Auto first: " + plan(GmModel.P_COMPETE, s, c));
        // gated items hidden: the preset skips them and never forces HFR for an invisible VRR
        GmModel.Caps none = new GmModel.Caps();
        s = state(0, 0, 0, 0, 0, 0, 0, 0);
        eq(plan(GmModel.P_COMPETE, s, none), "[speed=2]", "competitive with only proven items");
        eq(plan(GmModel.P_STORY, s, none), "[sr=1]", "story with only proven items");
        s = state(0, 0, 1, 0, 0, 0, 0, 0);
        eq(GmModel.presetMatch(s, none), GmModel.P_BALANCE, "balance matched on proven items only");
        s = state(0, 1, 1, 3, 1, 0, 0, 2);
        eq(GmModel.presetMatch(s, none), GmModel.P_BALANCE, "hidden items (VRR, picture, dark, sound) do not break a match");
        eq(GmModel.presetMatch(s, c), -1, "the same values with every item visible match no preset");
        // VRR stays on (hidden VRR read as on): HFR may not go off
        GmModel.Caps noVrr = allCaps();
        noVrr.close(java.util.Set.of(GmModel.VRR));
        s = state(0, 1, 1, 0, 0, 0, 0, 0);
        eq(plan(GmModel.P_STORY, s, noVrr), "[pic=2, dark=0, sr=1, snd=2]", "HFR kept on while a hidden VRR reads on");
        // the vendor does not say whether VRR is on: it is sent off before HFR may go off
        s = state(0, GmModel.BAD, 1, 0, 0, 0, 0, 0);
        eq(plan(GmModel.P_STORY, s, c), "[vrr=0, speed=0, pic=2, dark=0, sr=1, snd=2]", "story with a VRR that is not known");
        s = state(1, 0, 0, 0, 0, 0, 0, 0);
        eq(GmModel.presetMatch(s, c), -1, "no preset matches turbo without HFR");
        boolean threw = false;
        try { GmModel.preset(3); } catch (IllegalArgumentException e) { threw = true; }
        ok(threw, "preset 3 refused");
        eq(GmModel.preset(GmModel.P_COMPETE).toString(), "{lat=1, vrr=1, hfr=1, pic=1, dark=1, snd=1}", "competitive values");
        eq(GmModel.preset(GmModel.P_BALANCE).toString(), "{lat=0, vrr=0, hfr=1, pic=0, dark=0, sr=0, snd=0}", "balance values");
        eq(GmModel.preset(GmModel.P_STORY).toString(), "{lat=0, vrr=0, hfr=0, pic=2, dark=0, sr=1, snd=2}", "story values");
    }

    /** The menu theme row (stock MENU_THEME): shown wherever the profile names it, Default and Mecha not offered until their own art lands. */
    @Test void theThemeRow() {
        eq(GmModel.count(GmModel.TH), 6, "six theme values");
        eq(GmModel.options(GmModel.TH).toString(), "[1, 2, 3, 5]", "offered now: Switch, PlayStation, Xbox, Auto (Default and Mecha wait for their art)");
        ok(!GmModel.optionOffered(GmModel.TH, GmTheme.THEME_DEFAULT), "Default hidden");
        ok(!GmModel.optionOffered(GmModel.TH, GmTheme.THEME_MECHA), "Mecha hidden");
        eq(GmModel.refuse(GmModel.TH, GmTheme.THEME_MECHA, state(0, 0, 1, 0, 0, 0, 0, 190)), GmModel.R_NOT_OFFERED, "a hidden theme is refused");
        eq(GmModel.refuse(GmModel.TH, GmTheme.THEME_PS, state(0, 0, 1, 0, 0, 0, 0, 190)), GmModel.OK, "PlayStation may be picked");
        eq(GmModel.popupRefused(GmModel.TH, state(0, 1, 1, 0, 0, 0, 0, 190)), GmModel.OK, "the theme row opens in any state");
        GmModel.Caps c = new GmModel.Caps();
        ok(c.visible(GmModel.TH), "not gated: shown wherever the profile names it");
        ok(!GmModel.isGated(GmModel.TH), "no vendor call behind the theme");
        c.allow(java.util.Arrays.asList(GmModel.LAT, GmModel.AIM));
        ok(!c.visible(GmModel.TH), "a profile without theme (Z9X, HB) shows no theme tile");
        eq(GmModel.visibleGroups(c).size(), 2, "no empty Menu group");
    }

    @Test void theTimers() {
        eq(GmModel.fpsShown(5990), 60, "59.90 Hz shows 60");
        eq(GmModel.fpsShown(11988), 120, "119.88 Hz shows 120");
        eq(GmModel.fpsShown(2397), 24, "23.97 Hz shows 24");
        eq(GmModel.fpsShown(0), -1, "no signal");
        eq(GmModel.fpsShown(-3), -1, "negative");
        eq(GmModel.fpsShown(60000), -1, "implausible");
    }
}

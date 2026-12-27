// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** SignalRule: the picture modes follow the content, as the lists of the stock trees say, and no option in use is ever closed. */
final class SignalRuleTest {
    private static Set<String> set(String... s) { return new LinkedHashSet<>(Arrays.asList(s)); }

    private static MenuState at(ContentKind s, String mode) {
        return MenuState.builder().signal(s).put(FeatureId.PICTURE_MODE, mode).build();
    }

    private static Set<String> greyed(MenuProfile p, ContentKind s, String mode) {
        return SignalRule.greyed(p, FeatureId.PICTURE_MODE, at(s, mode));
    }

    /** Every picture mode of {@code p} except {@code keep}, in the profile's order. */
    private static Set<String> allBut(MenuProfile p, String keep) {
        Set<String> s = new LinkedHashSet<>(p.options(FeatureId.PICTURE_MODE));
        s.remove(keep);
        return s;
    }

    /** A choice with a mode of Dolby Vision, and one with IMAX Enhanced. */
    private static final MenuProfile dv = Model.made("\"picture.mode\": {\"options\": [\"ai\", \"dv_bright\", \"hdr_vivid\"], \"support\": "
            + "{\"dv_bright\": [\"dolby\"], \"hdr_vivid\": [\"hdr_vivid\"]}}"), im = Model.made("\"picture.mode\": {\"options\": [\"ai\", \"imax\", \"filmmaker\"], "
            + "\"support\": {\"imax\": [\"imax\", \"hdr10\"], \"filmmaker\": [\"sdr\", \"hdr\", \"hdr10\", \"filmmaker\"]}}");

    @Test void theKindOfContentFromTheVendorsNumber() {
        // ---- the vendor's getHdrType read, in the stock PictureUtils order
        assertWithMessage("hdr type 0 = SDR").that(ContentKind.of(HdrFormat.ofHdrType(0), false)).isEqualTo(ContentKind.SDR);
        assertWithMessage("hdr type 1 = HDR10").that(ContentKind.of(HdrFormat.ofHdrType(1), false)).isEqualTo(ContentKind.HDR10);
        assertWithMessage("hdr type 2 = Dolby Vision").that(ContentKind.of(HdrFormat.ofHdrType(2), false)).isEqualTo(ContentKind.DOLBY);
        assertWithMessage("HLG counts as HDR").that(ContentKind.of(HdrFormat.ofHdrType(4), false)).isEqualTo(ContentKind.HDR);
        assertWithMessage("HDR10+ counts as HDR").that(ContentKind.of(HdrFormat.ofHdrType(5), false)).isEqualTo(ContentKind.HDR);
        assertWithMessage("hdr type 6 = HDR Vivid").that(ContentKind.of(HdrFormat.ofHdrType(6), false)).isEqualTo(ContentKind.HDR_VIVID);
        assertWithMessage("no read = unknown").that(ContentKind.of(HdrFormat.ofHdrType(null), false)).isNull();
        assertWithMessage("a failed read = unknown").that(ContentKind.of(HdrFormat.ofHdrType(-1), false)).isNull();
        for (ContentKind s : ContentKind.values()) assertWithMessage("token " + s.token).that(ContentKind.of(s.token)).isEqualTo(s);
    }

    @Test void theModesOfTheZ9xAndTheHb() {
        // ---- Z9X HB and Z9X: the stock dapengse / dapeng lists (HDR Vivid only for HDR Vivid content, colour
        //      accuracy for SDR, HDR, HDR10)
        for (String dev : new String[]{"g0130", "g0082"}) {
            MenuProfile p = Model.of(dev).menu;
            assertWithMessage(dev + ": picture modes follow the content").that(p.ok() && p.hasSupport(FeatureId.PICTURE_MODE)).isTrue();
            assertWithMessage(dev + ": SDR greys HDR Vivid").that(greyed(p, ContentKind.SDR, "standard")).isEqualTo(set("hdr_vivid"));
            assertWithMessage(dev + ": HDR10 greys HDR Vivid").that(greyed(p, ContentKind.HDR10, "standard")).isEqualTo(set("hdr_vivid"));
            assertWithMessage(dev + ": HLG / HDR10+ grey HDR Vivid").that(greyed(p, ContentKind.HDR, "standard")).isEqualTo(set("hdr_vivid"));
            assertWithMessage(dev + ": HDR Vivid content greys colour accuracy").that(greyed(p, ContentKind.HDR_VIVID, "standard")).isEqualTo(set("color_accuracy"));
            assertWithMessage(dev + ": Dolby Vision closes every picture mode (stock handleDolbyVideo)")
                    .that(greyed(p, ContentKind.DOLBY, "standard")).isEqualTo(allBut(p, "standard"));
            assertWithMessage(dev + ": Dolby Vision with a vendor-only mode read closes the whole list")
                    .that(greyed(p, ContentKind.DOLBY, null)).isEqualTo(new LinkedHashSet<>(p.options(FeatureId.PICTURE_MODE)));
            assertWithMessage(dev + ": content not read counts as SDR").that(greyed(p, null, "standard")).isEqualTo(set("hdr_vivid"));
            assertWithMessage(dev + ": nothing read counts as SDR").that(SignalRule.greyed(p, FeatureId.PICTURE_MODE, null)).isEqualTo(set("hdr_vivid"));
            assertWithMessage(dev + ": the mode set now is never greyed").that(greyed(p, ContentKind.SDR, "hdr_vivid")).isEqualTo(Collections.emptySet());
            assertWithMessage(dev + ": current colour accuracy stays usable").that(greyed(p, ContentKind.HDR_VIVID, "color_accuracy")).isEqualTo(Collections.emptySet());
            assertWithMessage(dev + ": a choice without support lists is never greyed")
                    .that(SignalRule.greyed(p, FeatureId.PICTURE_COLOR_TEMP, at(ContentKind.SDR, "standard"))).isEqualTo(Collections.emptySet());
        }
    }

    @Test void theModesOfTheX50() {
        // ---- the other stock trees: X50 / RS30 colour accuracy and filmmaker, Play 6 none
        MenuProfile x50 = Model.of("g0111").menu;
        assertWithMessage("X50: HDR Vivid content")
                .that(new LinkedHashSet<>(greyed(x50, ContentKind.HDR_VIVID, "ai"))).isEqualTo(set("imax", "filmmaker", "color_accuracy", "dv_bright", "dv_dark"));
        assertWithMessage("X50: SDR greys IMAX Enhanced and the Dolby Vision modes")
                .that(greyed(x50, ContentKind.SDR, "ai")).isEqualTo(set("imax", "dv_bright", "dv_dark"));
        assertWithMessage("X50: HDR10 greys only the Dolby Vision modes").that(greyed(x50, ContentKind.HDR10, "ai")).isEqualTo(set("dv_bright", "dv_dark"));
        assertWithMessage("X50: IMAX Enhanced content greys Filmmaker, colour accuracy and the Dolby Vision modes")
                .that(new LinkedHashSet<>(greyed(x50, ContentKind.IMAX, "ai"))).isEqualTo(set("filmmaker", "color_accuracy", "dv_bright", "dv_dark"));
    }

    @Test void dolbyVisionOpensItsOwnModesAndClosesTheOthers() {
        // ---- the MT9681 projectors, five of the RS 20 and the T10: Dolby Vision Bright and Dark inside the picture mode list (stock
        //      image_mode_picture_dolby_bright / _soft, support DOLBY), the only open modes while Dolby Vision plays
        for (String dev : new String[]{"g0111", "g0100", "g0155", "g0170", "h0061", "h0062", "h0063", "g0067", "g0070", "g0077", "g0078", "g0088", "g0089"}) {
            MenuProfile p = Model.of(dev).menu;
            Set<String> normal = allBut(p, "dv_bright");
            normal.remove("dv_dark");
            assertWithMessage(dev + ": the Dolby Vision modes are in the list")
                    .that(p.options(FeatureId.PICTURE_MODE).containsAll(set("dv_bright", "dv_dark"))).isTrue();
            assertWithMessage(dev + ": Dolby Vision opens only its Bright and Dark").that(greyed(p, ContentKind.DOLBY, "dv_bright")).isEqualTo(normal);
            assertWithMessage(dev + ": Dolby Vision with no mode read yet: the same").that(greyed(p, ContentKind.DOLBY, null)).isEqualTo(normal);
            for (ContentKind k : new ContentKind[]{ContentKind.SDR, ContentKind.HDR10, ContentKind.HDR}) {
                Set<String> g = greyed(p, k, p.options(FeatureId.PICTURE_MODE).get(1));
                assertWithMessage(dev + " " + k.token + ": the Dolby Vision modes greyed, the normal ones open")
                        .that(g.contains("dv_bright") && g.contains("dv_dark") && Collections.disjoint(g, set("sport", "standard", "movie"))).isTrue();
            }
            // IMAX Enhanced per vendor getHdrType (stock getCurSourceType: only 1 is HDR10, 4 HLG and 5 HDR10+
            // are HDR; the vendor library's rule table settings_picmode_srcruler allows mode 2 only for hdr 1)
            if (p.options(FeatureId.PICTURE_MODE).contains("imax")) {
                String m0 = p.options(FeatureId.PICTURE_MODE).get(1);
                assertWithMessage(dev + " getHdrType 1 (HDR10): IMAX Enhanced open").that(greyed(p, ContentKind.of(HdrFormat.ofHdrType(1), false), m0).contains("imax")).isFalse();
                assertWithMessage(dev + " IMAX Enhanced content: IMAX Enhanced open").that(greyed(p, ContentKind.IMAX, m0).contains("imax")).isFalse();
                for (int t : new int[]{0, 2, 4, 5, 6}) {
                    assertWithMessage(dev + " getHdrType " + t + ": IMAX Enhanced greyed").that(greyed(p, ContentKind.of(HdrFormat.ofHdrType(t), false), m0).contains("imax")).isTrue();
                }
                for (int t : new int[]{0, 1, 4, 5, 6}) {
                    Set<String> g = greyed(p, ContentKind.of(HdrFormat.ofHdrType(t), false), m0);
                    assertWithMessage(dev + " getHdrType " + t + ": Dolby Vision modes greyed").that(g.contains("dv_bright") && g.contains("dv_dark")).isTrue();
                }
            }
        }
        for (String dev : new String[] {"g0130", "g0082", "g0063", "g0079", "g0086", "g0087"}) {
            assertWithMessage(dev + ": no Dolby Vision (support_dolby_vision), so no mode for it").that(Model.of(dev).menu.options(FeatureId.PICTURE_MODE)).doesNotContain("dv_bright");
        }
        MenuProfile rs30 = Model.of("g0155").menu;
        Set<String> rs30Normal = allBut(rs30, "ai");
        rs30Normal.removeAll(set("dv_bright", "dv_dark"));
        assertWithMessage("RS30: Dolby Vision closes every normal picture mode").that(greyed(rs30, ContentKind.DOLBY, "ai")).isEqualTo(rs30Normal);
    }

    @Test void aModeOfTheUserClosesForDolbyVisionToo() {
        // ---- Dolby Vision and the runtime list: user picture modes close too, other content leaves them open
        MenuProfile hb = Model.of("g0130").menu;
        List<String> withUser = new ArrayList<>(hb.options(FeatureId.PICTURE_MODE));
        withUser.add(CustomModes.token(101));
        MenuState dvUser = MenuState.builder().signal(ContentKind.DOLBY).put(FeatureId.PICTURE_MODE, "standard")
                .options(FeatureId.PICTURE_MODE, withUser).build();
        assertWithMessage("HB: Dolby Vision closes a user picture mode")
                .that(SignalRule.greyed(hb, FeatureId.PICTURE_MODE, dvUser).contains(CustomModes.token(101))).isTrue();
        MenuState sdrUser = MenuState.builder().signal(ContentKind.SDR).put(FeatureId.PICTURE_MODE, "standard")
                .options(FeatureId.PICTURE_MODE, withUser).build();
        assertWithMessage("HB: SDR leaves user picture modes open").that(SignalRule.greyed(hb, FeatureId.PICTURE_MODE, sdrUser)).isEqualTo(set("hdr_vivid"));
        // an option that names Dolby Vision in its support list stays open while Dolby Vision plays
    }

    @Test void aModeWithAListIsOfferedForWhatItNames() {
        assertWithMessage("a profile with a Dolby Vision mode parses").that(dv.ok()).isTrue();
        assertWithMessage("a Dolby Vision mode stays open in Dolby Vision").that(greyed(dv, ContentKind.DOLBY, null)).isEqualTo(set("ai", "hdr_vivid"));
        assertWithMessage("a Dolby Vision mode is closed on SDR").that(greyed(dv, ContentKind.SDR, "ai")).isEqualTo(set("dv_bright", "hdr_vivid"));
        for (ContentKind s : new ContentKind[]{ContentKind.HDR10, ContentKind.HDR, ContentKind.HDR_VIVID}) {
            assertWithMessage(s.token + ": the Dolby Vision mode closed, the normal modes open")
                    .that(greyed(dv, s, "ai").contains("dv_bright") && !greyed(dv, s, "dv_bright").contains("ai")).isTrue();
        }
        // one data rule for every choice with support lists: an option without one is everything but Dolby Vision
        assertWithMessage("no list = every kind but Dolby Vision")
                .that(SignalRule.offered(Collections.emptyList(), ContentKind.SDR) && SignalRule.offered(Collections.emptyList(), ContentKind.HDR10)
                        && !SignalRule.offered(Collections.emptyList(), ContentKind.DOLBY)).isTrue();
        assertWithMessage("a Dolby Vision list = Dolby Vision only")
                .that(SignalRule.offered(List.of(ContentKind.DOLBY), ContentKind.DOLBY) && !SignalRule.offered(List.of(ContentKind.DOLBY), ContentKind.SDR)).isTrue();
    }

    @Test void dolbyVisionBeforeImaxBeforeTheKindOfHdr() {
        // the content kind in the stock order (PictureUtils.getCurSourceType): Dolby Vision, IMAX Enhanced, the HDR kind
        HdrFormat sdr = HdrFormat.ofHdrType(0), hdr10 = HdrFormat.ofHdrType(1), dolby = HdrFormat.ofHdrType(2);
        assertWithMessage("Dolby Vision before IMAX Enhanced").that(ContentKind.of(dolby, true)).isEqualTo(ContentKind.DOLBY);
        assertWithMessage("IMAX Enhanced before HDR10").that(ContentKind.of(hdr10, true)).isEqualTo(ContentKind.IMAX);
        assertWithMessage("IMAX Enhanced before SDR").that(ContentKind.of(sdr, true)).isEqualTo(ContentKind.IMAX);
        assertWithMessage("IMAX Enhanced with the format not read").that(ContentKind.of(null, true)).isEqualTo(ContentKind.IMAX);
        assertWithMessage("no IMAX flag: the HDR kind").that(ContentKind.of(hdr10, false)).isEqualTo(ContentKind.HDR10);
        assertWithMessage("nothing read: no kind").that(ContentKind.of(null, false)).isNull();
        MenuState imaxState = MenuState.builder().hdr(hdr10, true).build();
        assertWithMessage("IMAX content: kind IMAX, the page names HDR10").that(imaxState.signal() == ContentKind.IMAX && imaxState.format() == hdr10).isTrue();
        assertWithMessage("one getHdrType read alone: its kind").that(MenuState.builder().hdr(hdr10).build().signal()).isEqualTo(ContentKind.HDR10);
    }

    @Test void imaxEnhancedNeedsItsContentOrHdr10() {
        // IMAX Enhanced (stock support IMAX, HDR10): offered only with IMAX Enhanced or HDR10 content
        assertWithMessage("a profile with IMAX Enhanced parses").that(im.ok()).isTrue();
        assertWithMessage("IMAX content: IMAX Enhanced open, Filmmaker closed").that(greyed(im, ContentKind.IMAX, "ai")).isEqualTo(set("filmmaker"));
        assertWithMessage("HDR10: IMAX Enhanced open").that(greyed(im, ContentKind.HDR10, "ai")).isEqualTo(Collections.emptySet());
        for (ContentKind s : new ContentKind[]{ContentKind.SDR, ContentKind.HDR, ContentKind.HDR_VIVID, ContentKind.FILMMAKER}) {
            assertWithMessage(s.token + ": IMAX Enhanced closed").that(greyed(im, s, "ai").contains("imax")).isTrue();
        }
        assertWithMessage("Dolby Vision: IMAX Enhanced closed").that(greyed(im, ContentKind.DOLBY, null)).isEqualTo(set("ai", "imax", "filmmaker"));
    }

    @Test void everyChoiceWithListsFollowsTheRule() {
        MenuProfile other = Model.made("\"sound.mode\": {\"options\": [\"movie\", \"night\"], \"support\": {\"night\": [\"sdr\", \"dolby\"]}}");
        assertWithMessage("another choice with a support list parses").that(other.ok()).isTrue();
        assertWithMessage("another choice follows the same rule in Dolby Vision")
                .that(SignalRule.greyed(other, FeatureId.SOUND_MODE, MenuState.builder().signal(ContentKind.DOLBY).build())).isEqualTo(set("movie"));
        assertWithMessage("another choice keeps both on SDR")
                .that(SignalRule.greyed(other, FeatureId.SOUND_MODE, MenuState.builder().signal(ContentKind.SDR).build())).isEqualTo(Collections.emptySet());
        assertWithMessage("Dolby Vision greys no choice without support lists")
                .that(SignalRule.greyed(dv, FeatureId.PICTURE_COLOR_TEMP, at(ContentKind.DOLBY, "ai"))).isEqualTo(Collections.emptySet());
    }

    @Test void whatAnAdapterReadsCarriesTheKind() {
        MenuState hdr = MenuState.builder().hdr(HdrFormat.DOLBY_VISION).put(FeatureId.PICTURE_MODE, "dv_bright").build();
        assertWithMessage("an adapter's hdr read carries the content kind").that(hdr.signal()).isEqualTo(ContentKind.DOLBY);
        assertWithMessage("and the format").that(hdr.format()).isEqualTo(HdrFormat.DOLBY_VISION);
        assertWithMessage("the hdr read alone greys by the kind").that(SignalRule.greyed(dv, FeatureId.PICTURE_MODE, hdr)).isEqualTo(set("ai", "hdr_vivid"));
        MenuState unread = MenuState.builder().hdr(null).build();
        assertWithMessage("no hdr read = nothing read").that(unread.signal() == null && unread.format() == null).isTrue();
    }

    @Test void thePlay6HasNoLists() {
        MenuProfile p6 = Model.of("g0058").menu;
        assertWithMessage("Play 6: its stock tree has no support lists").that(p6.hasSupport(FeatureId.PICTURE_MODE)).isFalse();
        for (ContentKind s : ContentKind.values()) assertWithMessage("Play 6 greys nothing on " + s.token).that(greyed(p6, s, "ai")).isEqualTo(Collections.emptySet());
    }

    @Test void theDeviceClosesAnOptionToo() {
        // ---- options the device closes now (MenuState.greyed): the TITAN enhanced rainbow reduction in the Boost
        MenuProfile titan = Model.of("h0063").menu;
        FeatureId rm = FeatureId.PICTURE_ANTI_RBE_MODE;
        assertWithMessage("TITAN: the rainbow reduction mode, no support list")
                .that(!titan.hasSupport(rm) && titan.options(rm).equals(List.of("standard", "enhanced"))).isTrue();
        MenuState boost = MenuState.builder().put(rm, "standard").greyIf(rm, "enhanced", true).build();
        assertWithMessage("a device grey closes the option without a support list").that(SignalRule.greyed(titan, rm, boost)).isEqualTo(set("enhanced"));
        assertWithMessage("greyIf false closes nothing")
                .that(SignalRule.greyed(titan, rm, MenuState.builder().put(rm, "standard").greyIf(rm, "enhanced", false).build())).isEqualTo(Collections.emptySet());
        assertWithMessage("the value set now stays usable")
                .that(SignalRule.greyed(titan, rm, MenuState.builder().put(rm, "enhanced").greyIf(rm, "enhanced", true).build())).isEqualTo(Collections.emptySet());
        assertWithMessage("a live part without greys keeps the device greys")
                .that(SignalRule.greyed(titan, rm, boost.with(MenuState.builder().put(FeatureId.LAMP, "5").build()))).isEqualTo(set("enhanced"));
        MenuState mixed = MenuState.builder().signal(ContentKind.SDR).put(FeatureId.PICTURE_MODE, "standard")
                .greyIf(FeatureId.PICTURE_MODE, "movie", true).build();
        assertWithMessage("a device grey adds to the content rule of a choice with support lists")
                .that(SignalRule.greyed(titan, FeatureId.PICTURE_MODE, mixed).contains("movie")
                        && SignalRule.greyed(titan, FeatureId.PICTURE_MODE, mixed).containsAll(greyed(titan, ContentKind.SDR, "standard"))).isTrue();
    }

    @Test void aLivePartKeepsTheKind() {
        // ---- a live part keeps the content kind unless it reads one
        MenuState base = at(ContentKind.HDR_VIVID, "standard");
        assertWithMessage("a live part keeps the kind").that(base.with(MenuState.builder().put(FeatureId.LAMP, "5").build()).signal()).isEqualTo(ContentKind.HDR_VIVID);
        assertWithMessage("a live part with a kind replaces it").that(base.with(MenuState.builder().signal(ContentKind.SDR).build()).signal()).isEqualTo(ContentKind.SDR);
    }

    @Test void aBrokenListIsNoProfile() {
        // ---- profile checks
        String pm = "\"picture.mode\": {\"options\": [\"ai\", \"hdr_vivid\"], \"support\": ";
        assertWithMessage("a valid support list").that(Model.made(pm + "{\"hdr_vivid\": [\"hdr_vivid\"]}}").ok()).isTrue();
        assertWithMessage("support of an option the choice lacks").that(Model.made(pm + "{\"vivid\": [\"hdr_vivid\"]}}").ok()).isFalse();
        assertWithMessage("support with an unknown content kind").that(Model.made(pm + "{\"hdr_vivid\": [\"hdr12\"]}}").ok()).isFalse();
        assertWithMessage("an unknown content kind next to a known one").that(Model.made(pm + "{\"hdr_vivid\": [\"hdr_vivid\", \"hdr12\"]}}").ok()).isFalse();
        assertWithMessage("an empty support list").that(Model.made(pm + "{\"hdr_vivid\": []}}").ok()).isFalse();
        assertWithMessage("an empty support object").that(Model.made(pm + "{}}").ok()).isFalse();
        assertWithMessage("support on a feature that is not a choice")
                .that(Model.made("\"eye\": {\"options\": [\"off\", \"on\"]}, \"lamp.off\": {\"support\": {\"x\": [\"sdr\"]}}").ok()).isFalse();
    }
}

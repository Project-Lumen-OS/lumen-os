// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;

/** The colour and screen pages of an MT9681 projector: the vendor takes whole structures, so a step sends the others as they were read. */
public final class ColorPagesTest extends Mt9681Evening {
    private static final int VIVID = 26, FILMMAKER = 27, IMAX = 2;
    private static final FeatureId[] PAGE = {FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET,
            FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
            FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS};
    private static final FeatureId[] RESETS = {FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET};
    private static final String[] RESET_CALLS = {"ResetPictureToDefault 0,0,458752", "ResetPictureToDefault 0,0,393216", "ResetPictureToDefault 0,0,851968"};

    /** The screen as the vendor gets it: that it is there, its 88 bytes, the gain and the size, the 54 bytes behind it. */
    private static String screenCall(int gain, int size) { return "SetScreenMetaData 1,88,0,0," + gain + "," + size + ",0,0,54,0,0,0,0,0,0,0,0,0,0,0,0,0,0"; }

    // ------------------------------------------------------------------ the white balance
    @Test public void eachOfTheTwoPointsIsACallOfItsOwn() {
        String[] calls = {"RedGain", "GreenGain", "BlueGain", "RedOffset", "GreenOffset", "BlueOffset"};
        everyModelWith(FeatureId.PICTURE_WB2_RED_GAIN, m -> {
            for (int i = 0; i < calls.length; i++) done(m, choose(PAGE[i], "" + (41 + i)), "setColorTemp" + calls[i] + " 0," + (41 + i));
            for (String bad : new String[] {"101", "-1", "x"}) failed(m + bad, choose(PAGE[0], bad));
        });
    }

    @Test public void aStepOfTheElevenPointsSendsItsWholeLevel() {
        everyModelWith(FeatureId.PICTURE_WB11_LEVEL, m -> {
            assertWithMessage(m).that(shows(FeatureId.PICTURE_WB11_LEVEL)).isEqualTo("5");
            point(40, 47, 48, 49);
            Result r = choose(FeatureId.PICTURE_WB11_LEVEL, "40");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_WB11_GREEN)).isEqualTo("48");
            done(m + ", a level is only looked at", r);
            done(m, choose(FeatureId.PICTURE_WB11_BLUE, "64"), "setOneOfMultiPointWB 40,1,20,40,47,48,64");
            done(m, choose(FeatureId.PICTURE_WB11_RED, "20"), "setOneOfMultiPointWB 40,1,20,40,20,48,64");
            failed(m, choose(FeatureId.PICTURE_WB11_LEVEL, "15"));
            for (int[] nothing : new int[][] {{0, 1, 20, 40, 47, 48, 49}, {1, 0}, {1, 1, 24, 40, 47, 48, 49, 0}, {1, 1, 20, 40, 47}}) {
                FakeVendor.answers("getOneOfMultiPointWB 40", nothing);
                failed(m + ", the others are not known", choose(FeatureId.PICTURE_WB11_RED, "30"));
            }
        });
    }

    @Test public void aStepOfTheColourCorrectionSendsAllSevenColours() {
        everyModelWith(FeatureId.PICTURE_CC_COLOR, m -> {
            assertWithMessage(m).that(shows(FeatureId.PICTURE_CC_COLOR)).isEqualTo("red");
            done(m, choose(FeatureId.PICTURE_CC_COLOR, "cyan"));
            Result r = choose(FeatureId.PICTURE_CC_HUE, "61");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_CC_HUE)).isEqualTo("61");
            done(m, r, "setHsyColorModel 0,0,7," + 0x3d323232 + "," + 0x00323232);
            choose(FeatureId.PICTURE_CC_COLOR, "skin");
            done(m, choose(FeatureId.PICTURE_CC_SATURATION, "70"), "setHsyColorModel 0,1,7," + 0x32323232 + "," + 0x00463232);
            choose(FeatureId.PICTURE_CC_COLOR, "red");
            done(m, choose(FeatureId.PICTURE_CC_LIGHTNESS, "0"), "setHsyColorModel 0,2,7," + 0x32323200 + "," + 0x00323232);
            colours(2, 0x32783232, 0x00323232);                                   // 120 at one of the others
            failed(m, choose(FeatureId.PICTURE_CC_LIGHTNESS, "10"));
            FakeVendor.answers("getHsyColorModel 0,2", 0, 7, 0x32323232, 0x00323232);
            failed(m, choose(FeatureId.PICTURE_CC_LIGHTNESS, "10"));
            failed(m, choose(FeatureId.PICTURE_CC_COLOR, "orange"));
        });
    }

    // ------------------------------------------------------------------ the resets
    @Test public void aResetOfAPageIsOneCallWithoutAQuestion() {
        on("g0155");
        choose(FeatureId.PICTURE_WB11_LEVEL, "40");
        choose(FeatureId.PICTURE_CC_COLOR, "cyan");
        for (int i = 0; i < RESETS.length; i++) {
            assertThat(menu.confirm(RESETS[i], null, read())).isNull();
            assertThat(run(RESETS[i]).kind).isEqualTo(ResultKind.DONE);
            assertThat(sent()).containsExactly(RESET_CALLS[i]);
        }
        MenuState now = read();
        assertThat(now.get(FeatureId.PICTURE_WB11_LEVEL)).isEqualTo("5");
        assertThat(now.get(FeatureId.PICTURE_CC_COLOR)).isEqualTo("red");
    }

    /** The vendor's reset turns the dynamic black off, puts its level to low, and leaves HDR10 without its screen. The user reset only the colours. */
    @Test public void aResetOfTheColoursChangesNothingBesideThem() {
        Object[][] units = {{"h0063", Stock.TITAN_V1344}, {"h0062", Stock.TITAN_V1299}, {"g0111", Stock.X50_V1338}, {"g0155", newest("g0155")}, {"g0109", Stock.MIRA}};
        for (Object[] u : units) {
            for (int hdr : new int[] {SDR, HDR10}) {
                on((String) u[0], (Stock) u[1]);
                boolean level = menu.implemented().contains(FeatureId.PICTURE_DB_LEVEL);
                content(hdr);
                screen(20, 80);
                Consumer<String> keeps = FakeVendor.effect;
                FakeVendor.effect = call -> {
                    keeps.accept(call);
                    if (!call.startsWith("ResetPictureToDefault")) return;
                    FakeVendor.answers("getDynamicBlackType", 0);
                    FakeVendor.answers("getDynamicBlackLevel", 1);
                };
                for (int i = 0; i < RESETS.length; i++) {
                    String what = u[0] + " " + RESETS[i] + " " + hdr;
                    FakeVendor.answers("getDynamicBlackType", 1);
                    FakeVendor.answers("getDynamicBlackLevel", 3);
                    List<String> want = new ArrayList<>(List.of(RESET_CALLS[i], "setDynamicBlackType 1"));
                    if (level) want.add("setDynamicBlackLevel 3");
                    if (hdr == HDR10) want.add(screenCall(20, 80));
                    assertWithMessage(what).that(run(RESETS[i]).kind).isEqualTo(ResultKind.DONE);
                    assertWithMessage(what).that(sent()).containsExactlyElementsIn(want).inOrder();
                    FakeVendor.answers("getDynamicBlackType", 0);
                    FakeVendor.answers("getDynamicBlackLevel", 1);
                    run(RESETS[i]);
                    assertWithMessage(what + ", it was off").that(sent()).doesNotContain("setDynamicBlackType 1");
                }
                for (FeatureId mode : new FeatureId[] {FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL}) {
                    FakeVendor.answers("getDynamicBlackType", 1);
                    run(mode);
                    List<String> all = sent();
                    assertWithMessage(u[0] + " " + mode).that(all.contains(screenCall(20, 80))).isEqualTo(hdr == HDR10);
                    assertWithMessage(u[0] + " " + mode + ": the dynamic black belongs to the mode").that(all).doesNotContain("setDynamicBlackType 1");
                }
            }
        }
    }

    /** In a game the vendor stores the defaults and keeps the picture. Each value again brings them on the screen. */
    @Test public void aResetInAGameSendsEveryValueOnceMore() {
        on("h0063");
        input(HDMI_2);
        game(ON, 0);
        FakeVendor.answers("getColorTempGreenGain", 48);
        FakeVendor.answers("getColorTempBlueOffset", 101);                         // no value of a slider, and no table of the styles here
        run(RESETS[0]);
        assertThat(sent()).containsExactly(RESET_CALLS[0], "setColorTempRedGain 0,50", "setColorTempGreenGain 0,48", "setColorTempBlueGain 0,50",
                "setColorTempRedOffset 0,50", "setColorTempGreenOffset 0,50").inOrder();
        point(30, 40, 41, 42);
        point(90, 40, 141, 42);
        run(RESETS[1]);
        List<String> all = sent();
        assertThat(all).hasSize(1 + ColorSequences.WB_LEVELS.length - 1);
        assertThat(all).contains("setOneOfMultiPointWB 30,1,20,30,40,41,42");
        assertThat(all.stream().filter(c -> c.startsWith("setOneOfMultiPointWB 90"))).isEmpty();
        colours(1, 0x32783232, 0x00323232);
        run(RESETS[2]);
        assertThat(sent()).containsExactly(RESET_CALLS[2], "setHsyColorModel 0,0,7," + 0x32323232 + "," + 0x00323232, "setHsyColorModel 0,2,7," + 0x32323232 + "," + 0x00323232).inOrder();
    }

    // ------------------------------------------------------------------ the screen of HDR and of Dolby Vision
    @Test public void theHdrScreenIsOneOfHdr() {
        everyModelWith(FeatureId.PICTURE_HDR_SCREEN_SIZE, m -> {
            for (int none : new int[] {SDR, DOLBY, -1}) {
                content(none);
                assertWithMessage(m + none).that(read().hidden(FeatureId.PICTURE_HDR)).isTrue();
                refused(m + none, choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "120"), "unavailable");
                refused(m + none, choose(FeatureId.PICTURE_HDR_SCREEN_GAIN, "12"), "unavailable");
            }
            for (int hdr : new int[] {HDR10, HLG, 5, 6}) {
                content(hdr);
                screen(13, 100);
                MenuState now = read();
                assertWithMessage(m + hdr).that(now.hidden(FeatureId.PICTURE_HDR)).isFalse();
                assertWithMessage(m + hdr).that(now.options(FeatureId.PICTURE_HDR_SCREEN_SIZE)).hasSize(15);
                done(m + hdr, choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "150"), screenCall(13, 150));
                done(m + hdr, choose(FeatureId.PICTURE_HDR_SCREEN_GAIN, "18"), screenCall(18, 150));
            }
            screen(0, 100);
            failed(m + ", the gain is not known", choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "150"));
            for (String bad : new String[] {"85", "x"}) failed(m + bad, choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, bad));
            failed(m, choose(FeatureId.PICTURE_HDR_SCREEN_GAIN, "21"));
        });
    }

    @Test public void imaxHasThreeSizesAndItsOwnGain() {
        on("g0155");
        content(HDR10);
        pictureMode(IMAX);
        screen(18, 80);
        MenuState now = read();
        assertThat(now.options(FeatureId.PICTURE_HDR_SCREEN_SIZE)).containsExactly("80", "120", "150").inOrder();
        assertThat(now.get(FeatureId.PICTURE_HDR_SCREEN_GAIN)).isEqualTo("10");
        refused("gain", choose(FeatureId.PICTURE_HDR_SCREEN_GAIN, "15"), "lumen_m_imax_no_gain");
        refused("200", choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "200"), "unavailable");
        done("120", choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "120"), screenCall(18, 120));
    }

    @Test public void theDolbyScreenIsOneOfDolbyVision() {
        everyModelWith(FeatureId.PICTURE_DV_SCREEN, m -> {
            assertWithMessage(m).that(read().disabled(FeatureId.PICTURE_DV_SCREEN)).isTrue();
            refused(m, choose(FeatureId.PICTURE_DV_SCREEN_SIZE, "88"), "unavailable");
            refused(m, choose(FeatureId.PICTURE_DV_SCREEN_GAIN, "12"), "unavailable");
            content(DOLBY);
            assertWithMessage(m).that(read().disabled(FeatureId.PICTURE_DV_SCREEN)).isFalse();
            done(m, choose(FeatureId.PICTURE_DV_SCREEN_GAIN, "12"), "setDolbyVisionTmax 12,100");
            done(m, choose(FeatureId.PICTURE_DV_SCREEN_SIZE, "88"), "setDolbyVisionTmax 12,88");
            FakeVendor.answers("getDolbyVisionTmaxGain", 0);
            done(m + ", the gain of the stock", choose(FeatureId.PICTURE_DV_SCREEN_SIZE, "90"), "setDolbyVisionTmax 10,90");
            FakeVendor.answers("getDolbyVisionTmaxSize", 0);
            done(m + ", the size of the stock", choose(FeatureId.PICTURE_DV_SCREEN_GAIN, "7"), "setDolbyVisionTmax 7,100");
            failed(m, choose(FeatureId.PICTURE_DV_SCREEN_SIZE, "85"));
            failed(m, choose(FeatureId.PICTURE_DV_SCREEN_GAIN, "4"));
        });
    }

    // ------------------------------------------------------------------ the switch of the mode, and the filter
    /** Left on by an old version it moved the next film to another mode, so it can always be turned off. */
    @Test public void theAutomaticModeIsOfferedForItsThreeFormats() {
        FeatureId row = FeatureId.PICTURE_AUTO_SWITCH;
        everyModelWith(row, m -> {
            assertWithMessage(m).that(read().hidden(row)).isTrue();
            refused(m, choose(row, "on"), "unavailable");
            for (int mode : new int[] {IMAX, VIVID, FILMMAKER}) {
                pictureMode(mode);
                assertWithMessage(m + mode).that(read().hidden(row)).isFalse();
                done(m + mode, choose(row, "on"), "toggleAutoMode 0,1");
                done(m + mode, choose(row, "off"), "toggleAutoMode 0,0");
            }
            FakeVendor.answers("getExtDecInfo 22", 1);
            pictureMode(SPORT);
            assertWithMessage(m + ", it is on").that(read().hidden(row)).isFalse();
            content(DOLBY);
            assertWithMessage(m + " Dolby Vision").that(read().hidden(row)).isTrue();
            done(m, choose(row, "off"), "toggleAutoMode 0,0");
        });
    }

    @Test public void aFilterOfTheStockCanOnlyBeTakenBack() {
        FeatureId row = FeatureId.PICTURE_STYLE_FILTER;
        everyModelWith(row, m -> {
            String original = "/mnt/vendor/xgimiconfig/" + code(m) + "/HDR/3dlut0.cube";
            for (String none : new String[] {"", original}) {
                FakeVendor.answers("getCustomized3DLut", none);
                assertWithMessage(m).that(read().hidden(row)).isTrue();
            }
            FakeVendor.answers("getCustomized3DLut", "/data/lens7.cube");
            assertWithMessage(m).that(shows(row)).isEqualTo("custom");
            refused(m, choose(row, "custom"), "unavailable");
            pictureMode(IMAX);
            refused(m, choose(row, "original"), "lumen_m_imax_no_filter");
            pictureMode(SPORT);
            assertWithMessage(m).that(choose(row, "original").kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(m).that(textOf(sent().get(0))).isEqualTo(original);
        });
    }

    /** The text that a call carries: its length, then two characters in a word. */
    private static String textOf(String call) {
        String[] w = call.split("[ ,]");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Integer.parseInt(w[1]); i++) b.append((char) (Integer.parseInt(w[2 + i / 2]) >>> (i % 2) * Character.SIZE));
        return b.toString();
    }

    // ------------------------------------------------------------------ the page
    @Test public void thePagesCloseWithThePictureSettings() {
        on("g0155");
        content(HDR10);
        for (int mode : new int[] {AI, PERFORMANCE}) {
            pictureMode(mode);
            String why = mode == AI ? PictureSettingsRule.NOTE_AI : PictureSettingsRule.NOTE_PERFORMANCE;
            for (FeatureId f : PAGE) refused(f + " in " + mode, choose(f, "40"), why);
            refused("the screen", choose(FeatureId.PICTURE_HDR_SCREEN_SIZE, "120"), why);
            refused("the automatic mode", choose(FeatureId.PICTURE_AUTO_SWITCH, "on"), why);
            for (FeatureId f : RESETS) refused(f + " in " + mode, run(f), why);
        }
        assertThat(shows(FeatureId.PICTURE_WB11_LEVEL)).isEqualTo("5");
        content(DOLBY);
        done("Dolby Vision in performance", choose(FeatureId.PICTURE_WB2_RED_GAIN, "41"), "setColorTempRedGain 0,41");
        pictureMode(SPORT);
        content(HDR10);
        input(HDMI_2);
        game(ON, 0);
        for (FeatureId f : PAGE) assertWithMessage(f + " in a game").that(choose(f, "40").kind).isEqualTo(ResultKind.DONE);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuTokens;

/** The picture settings of an MT9681 projector: what each row sends in the stock's order, and when the stock keeps the page closed. */
public final class PictureSettingsTest extends Mt9681Evening {
    /** Rows of the page with a value to choose, and what the vendor gets for it. */
    private static final Map<FeatureId, String[]> PAGE = Map.ofEntries(
            row(FeatureId.PQ_BRIGHTNESS, "40", "setBrightness 0,40"), row(FeatureId.PQ_CONTRAST, "61", "setContrast 0,61"),
            row(FeatureId.PQ_SATURATION, "0", "setSaturation 0,0"), row(FeatureId.PQ_SHARPNESS, "100", "setSharpness 0,100"),
            row(FeatureId.PICTURE_MEMC, "high", "toggleFDBoost 0,0", "setMemcLevel 0,3"), row(FeatureId.PICTURE_COLOR_TEMP, "movie", "setDlpLumensMode 16"),
            row(FeatureId.PICTURE_GAMUT, "p3", "switchDispColorSpace 2"), row(FeatureId.PICTURE_COLOR_OPT, "on", "setHsyPictureModeEnable 0,1"),
            row(FeatureId.PICTURE_GAMMA, "manual", "setTvGammaLevel 0,4"), row(FeatureId.PICTURE_LOCAL_CONTRAST, "high", "setUcdLevel 0,3"),
            row(FeatureId.PICTURE_DYNAMIC_CONTRAST, "on", "setTvDynamicContrastEnable 0,1"), row(FeatureId.PICTURE_AI_CONTRAST, "on", "toggleAIContrast 0,1"),
            row(FeatureId.PICTURE_NOISE, "auto", "set3DNR 0,4"), row(FeatureId.PICTURE_SUPER_RES, "on", "setAisrType 1"));
    /** These cost time on their way through the picture, so a game closes them. */
    private static final List<FeatureId> SLOW = List.of(FeatureId.PICTURE_MEMC, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES);
    /** The first picture mode that the user has made; the vendor gives them 51..60. */
    private static final int OWN = 51;

    private static Map.Entry<FeatureId, String[]> row(FeatureId f, String value, String... calls) {
        String[] all = new String[calls.length + 1];
        all[0] = value;
        System.arraycopy(calls, 0, all, 1, calls.length);
        return Map.entry(f, all);
    }

    private static String[] calls(FeatureId f) { return java.util.Arrays.copyOfRange(PAGE.get(f), 1, PAGE.get(f).length); }

    private boolean has(FeatureId f) { return org.lumen.menu.ProjectorFeatures.offers(menu.implemented(), f); }

    // ------------------------------------------------------------------ one row, its calls
    @Test public void everyRowSendsItsCallsAndShowsWhatTheVendorHas() {
        for (String m : MODELS) {
            on(m);
            int seen = 0;
            for (FeatureId f : PAGE.keySet()) {
                if (!has(f)) continue;
                String value = PAGE.get(f)[0];
                Result r = choose(f, value);
                done(m + " " + f, r, calls(f));
                assertWithMessage(m + " " + f).that(r.after.get(f)).isEqualTo(value);
                seen++;
            }
            assertWithMessage(m).that(seen).isGreaterThan(8);
        }
    }

    @Test public void aVendorThatKeepsTheOldValueIsBelieved() {
        on("g0111");
        for (FeatureId f : PAGE.keySet()) {
            String set = calls(f)[calls(f).length - 1];
            FakeVendor.stubborn(set.split(" ")[0], true);
            Result r = choose(f, PAGE.get(f)[0]);
            failed(f.id, r, calls(f));
            assertWithMessage(f.id).that(r.after.get(f)).isNotEqualTo(PAGE.get(f)[0]);
        }
    }

    @Test public void whatNoStockListHasIsNotSent() {
        on("g0155");
        for (FeatureId f : List.of(FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_SHARPNESS)) {
            for (String bad : new String[] {"101", "-1", "x"}) failed(f + bad, choose(f, bad));
        }
        for (FeatureId f : PAGE.keySet()) if (f != FeatureId.PICTURE_GAMMA) failed(f.id, choose(f, "nonsense"));
        failed("warm is of the RS30 Ultra", choose(FeatureId.PICTURE_COLOR_TEMP, "warm"));
        on("g0170");
        failed("balanced is not", choose(FeatureId.PICTURE_COLOR_TEMP, "balanced"));
        done("", choose(FeatureId.PICTURE_COLOR_TEMP, "warm"), "setDlpLumensMode 17");
        on("g0111");
        failed("Adobe is no gamut of the X50", choose(FeatureId.PICTURE_GAMUT, "adobe"));
        FakeVendor.answers("getDispColorSpace", 7);
        assertWithMessage("read, and no option: the list stays open").that(shows(FeatureId.PICTURE_GAMUT)).isEmpty();
        FakeVendor.loses("getDispColorSpace", true);
        assertWithMessage("not read").that(shows(FeatureId.PICTURE_GAMUT)).isNull();
    }

    /** A slider that is moved leaves the others where they were. */
    @Test public void theSharpnessStaysWhenTheBrightnessMoves() {
        for (String m : MODELS) {
            on(m);
            done(m, choose(FeatureId.PQ_SHARPNESS, "13"), "setSharpness 0,13");
            Result r = choose(FeatureId.PQ_BRIGHTNESS, "49");
            assertWithMessage(m).that(r.after.number(FeatureId.PQ_SHARPNESS)).isEqualTo(13);
            done(m, r, "setBrightness 0,49");
        }
    }

    // ------------------------------------------------------------------ when the page is closed
    @Test public void inAiAndPerformanceThePageIsClosed() {
        for (String m : List.of("g0111", "g0155", "h0062")) {
            on(m);
            for (int mode : new int[] {AI, PERFORMANCE}) {
                String why = mode == AI ? PictureSettingsRule.NOTE_AI : PictureSettingsRule.NOTE_PERFORMANCE;
                pictureMode(mode);
                content(SDR);
                MenuState now = read();
                for (FeatureId f : PAGE.keySet()) {
                    String what = m + " " + f + " in " + mode;
                    assertWithMessage(what).that(menu.locked(f, now).res).isEqualTo(why);
                    assertWithMessage(what).that(menu.blocked(f, null, now).toast).isTrue();
                    refused(what, choose(f, PAGE.get(f)[0]), why);
                }
                refused(m, run(FeatureId.PICTURE_RESET), why);
                for (FeatureId f : List.of(FeatureId.PICTURE_MODE, FeatureId.LAMP, FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT)) {
                    assertWithMessage(f + " is on another page").that(menu.locked(f, now)).isNull();
                }
                done(m, choose(FeatureId.PICTURE_ANTI_RBE, "on"), "setRainbowReductionStatus 1");
                choose(FeatureId.PICTURE_ANTI_RBE, "off");
                content(DOLBY);
                assertWithMessage("Dolby Vision has a picture of its own").that(menu.locked(FeatureId.PICTURE_MEMC, read())).isNull();
                sent();
                done(m, choose(FeatureId.PICTURE_MEMC, "low"), "toggleFDBoost 0,0", "setMemcLevel 0,1");
            }
        }
    }

    @Test public void beforeTheFirstReadNothingIsDrawnClosed() {
        on("g0155");
        menu = MenuHost.newFeatures(app);
        assertThat(menu.locked(FeatureId.PQ_BRIGHTNESS, null)).isNull();
        assertThat(menu.blocked(FeatureId.PICTURE_COLOR_TEMP, null, null)).isNull();
    }

    /** The game picture can be set while it runs, whichever mode the user had before; what costs time stays closed. */
    @Test public void aGameClosesOnlyWhatCostsTime() {
        for (String m : List.of("g0111", "g0155", "h0062")) {
            for (int before : new int[] {SPORT, AI, PERFORMANCE}) {
                on(m);
                input(HDMI_2);
                pictureMode(before);
                game(ON, 0);
                MenuState now = read();
                for (FeatureId f : PAGE.keySet()) {
                    String what = m + " " + f + " after " + before;
                    if (SLOW.contains(f)) {
                        assertWithMessage(what).that(menu.locked(f, now).res).isEqualTo(PictureSettingsRule.NOTE_GAME);
                        refused(what, choose(f, PAGE.get(f)[0]), PictureSettingsRule.NOTE_GAME);
                    } else {
                        assertWithMessage(what).that(menu.locked(f, now)).isNull();
                        done(what, choose(f, PAGE.get(f)[0]), calls(f));
                    }
                }
            }
        }
    }

    /** As the stock asks: the game mode first, the picture mode only without a game, the content only in the two closed modes. */
    @Test public void thePageAsksNoMoreThanItNeeds() {
        on("g0155");
        input(HDMI_2);
        game(ON, 0);
        pictureMode(AI);
        assertThat(beforeTheAnswer(FeatureId.PICTURE_MEMC, "low")).containsExactly("getGameModeProp", "getCurrentInputSource").inOrder();
        game(OFF, 0);
        assertThat(beforeTheAnswer(FeatureId.PICTURE_MEMC, "low")).containsExactly("getGameModeProp", "getPictureMode 0", "getHdrType").inOrder();
        pictureMode(SPORT);
        choose(FeatureId.PICTURE_MEMC, "low");
        assertThat(FakeVendor.asked().subList(0, 3)).containsExactly("getGameModeProp", "getPictureMode 0", "toggleFDBoost 0,0").inOrder();
    }

    /** What a refused choice asked the vendor before the menu read its values again. */
    private List<String> beforeTheAnswer(FeatureId f, String value) {
        read();
        List<String> all = FakeVendor.asked();
        assertThat(choose(f, value).kind).isEqualTo(ResultKind.REFUSED);
        List<String> asked = FakeVendor.asked();
        return asked.subList(0, asked.size() - all.size());
    }

    // ------------------------------------------------------------------ the rules of single rows
    @Test public void theGamutIsNoMatterOfTheOfficeModeAndOfTheBoost() {
        on("g0111");
        pictureMode(OFFICE);
        refused("office", choose(FeatureId.PICTURE_GAMUT, "p3"), MenuTokens.R_NOT_OFFICE);
        pictureMode(SPORT);
        FakeVendor.answers("getLensDispMode", 1);
        refused("Boost", choose(FeatureId.PICTURE_GAMUT, "p3"), MenuTokens.R_NOT_BOOST);
        on("g0155");
        FakeVendor.answers("getLensDispMode", 1);                                  // has no Boost, so this means nothing
        done("RS30", choose(FeatureId.PICTURE_GAMUT, "adobe"), "switchDispColorSpace 7");
    }

    @Test public void theGamutIsThatOfTheModeOnTheScreen() {
        on("g0111");
        for (int mode : new int[] {-1, 61, 255}) {
            pictureMode(mode);
            FakeVendor.asked();
            read();
            assertWithMessage("no picture mode " + mode).that(sentOf("getDispColorSpace")).isEmpty();
        }
        for (int mode : new int[] {29, OWN}) {
            pictureMode(mode);
            FakeVendor.asked();
            read();
            assertThat(sentOf("getDispColorSpace")).containsExactly("getDispColorSpace 0," + mode);
        }
    }

    /** The gamut changed there, and the menu said that it could not do that, because it did not ask the vendor for it. */
    @Test public void inAModeOfTheUserTheGamutIsShownAndChosenToo() {
        everyModelWith(FeatureId.PICTURE_GAMUT, m -> {
            pictureMode(OWN);
            FakeVendor.answers("getDispColorSpace", 3);
            assertWithMessage(m).that(shows(FeatureId.PICTURE_GAMUT)).isEqualTo("bt709");
            sent();
            Result r = choose(FeatureId.PICTURE_GAMUT, "p3");
            done(m, r, "switchDispColorSpace 2");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_GAMUT)).isEqualTo("p3");
            FakeVendor.stubborn("switchDispColorSpace", true);
            r = choose(FeatureId.PICTURE_GAMUT, "bt2020");
            failed(m + ", a vendor that keeps the old one", r, "switchDispColorSpace 1");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_GAMUT)).isEqualTo("p3");
        });
    }

    @Test public void theOfficeModesKeepTheirColourTemperature() {
        on("g0111");
        for (int office : new int[] {6, OFFICE}) {
            pictureMode(office);
            refused("" + office, choose(FeatureId.PICTURE_COLOR_TEMP, "movie"), MenuTokens.R_NOT_OFFICE);
            failed("one of another model is an error there too", choose(FeatureId.PICTURE_COLOR_TEMP, "balanced"));
        }
        on("g0155");
        pictureMode(40);
        done("the bright mode is no office", choose(FeatureId.PICTURE_COLOR_TEMP, "movie"), "setDlpLumensMode 16");
        done("again", choose(FeatureId.PICTURE_COLOR_TEMP, "movie"));
        FakeVendor.answers("getDlpLumensMode", 21);
        assertWithMessage("the light of the performance mode").that(shows(FeatureId.PICTURE_COLOR_TEMP)).isEmpty();
    }

    /** Each content has its curve and the manual one, and a value only the manual one. */
    @Test public void theGammaIsThatOfTheContent() {
        on("g0111");
        Object[][] curves = {{SDR, "bt1886", 10}, {HLG, "hlg", 12}, {HDR10, "st2084", 11}, {DOLBY, "st2084", 11}, {5, "st2084", 11}, {6, "st2084", 11}};
        for (Object[] c : curves) {
            content((int) c[0]);
            FakeVendor.answers("getTvGammaLevel", 4);
            assertThat(read().options(FeatureId.PICTURE_GAMMA)).containsExactly(c[1], "manual").inOrder();
            for (String other : new String[] {"bt1886", "hlg", "st2084"}) {
                if (!other.equals(c[1])) refused(other + " with " + c[0], choose(FeatureId.PICTURE_GAMMA, other), "unavailable");
            }
            done("" + c[1], choose(FeatureId.PICTURE_GAMMA, (String) c[1]), "setTvGammaLevel 0," + c[2]);
            refused("no value", choose(FeatureId.PICTURE_GAMMA_INDEX, "g2_4"), "lumen_m_gamma_refused");
        }
        content(-1);
        assertThat(read().options(FeatureId.PICTURE_GAMMA)).containsExactly("manual");
        FakeVendor.answers("getTvGammaLevel", 6);
        done("manual already", choose(FeatureId.PICTURE_GAMMA, "manual"));
        String[] values = {"g1_8", "g1_9", "g2_0", "g2_1", "g2_2", "g2_3", "g2_4", "g2_5", "g2_6"};
        for (int i = 0; i < values.length; i++) {
            FakeVendor.answers("getTvGammaLevel", i == 0 ? 1 : 0);
            done(values[i], choose(FeatureId.PICTURE_GAMMA_INDEX, values[i]), "setTvGammaLevel 0," + i);
        }
        for (int none : new int[] {9, 13}) {
            FakeVendor.answers("getTvGammaLevel", none);
            assertThat(shows(FeatureId.PICTURE_GAMMA)).isEmpty();
            assertWithMessage("only the manual curve has a value").that(read().hidden(FeatureId.PICTURE_GAMMA_INDEX)).isTrue();
        }
    }

    @Test public void theToneMappingIsOneOfHdr10OutsideOfImax() {
        everyModelWith(FeatureId.PICTURE_HDR_MAPPING, m -> {
            for (int hdr : new int[] {SDR, DOLBY, HLG}) {
                content(hdr);
                refused(m + hdr, choose(FeatureId.PICTURE_HDR_MAPPING, "on"), "lumen_m_hdr10_only");
            }
            content(HDR10);
            pictureMode(2);
            refused(m + " IMAX", choose(FeatureId.PICTURE_HDR_MAPPING, "on"), "lumen_m_hdr10_only");
            pictureMode(SPORT);
            done(m, choose(FeatureId.PICTURE_HDR_MAPPING, "on"), "ToggleHDRDyToneMapping 0,1");
        });
    }

    /** The stock hides them with HDR. The TITANs keep the AI contrast from 1.3.38 on. */
    @Test public void whatIsMeantForSdrIsGoneWithHdr() {
        Object[][] units = {{"h0063", FakeVendor.Stock.TITAN_V1344, true}, {"h0062", FakeVendor.Stock.X50_V1338, true}, {"h0061", FakeVendor.Stock.TITAN_V1299, false},
                {"g0111", FakeVendor.Stock.X50_V1338, false}, {"g0155", FakeVendor.Stock.RS30_FLAGSHIP, false}, {"g0104", newest("g0104"), false}};
        for (Object[] u : units) {
            on((String) u[0], (FakeVendor.Stock) u[1]);
            MenuState now = read();
            for (FeatureId f : List.of(FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_AI_CONTRAST)) assertThat(now.hidden(f)).isFalse();
            for (int hdr : new int[] {HDR10, DOLBY, HLG, 5, 6}) {
                content(hdr);
                FakeVendor.answers("getAIContrastStatus", 1);
                now = read();
                String what = u[0] + " " + u[1] + " HDR " + hdr;
                for (FeatureId f : List.of(FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_LOCAL_CONTRAST)) {
                    if (!has(f)) continue;
                    assertWithMessage(what + f).that(now.hidden(f)).isTrue();
                    refused(what + f, choose(f, PAGE.get(f)[0]), "unavailable");
                }
                assertWithMessage(what).that(now.hidden(FeatureId.PICTURE_NOISE)).isFalse();
                assertWithMessage(what).that(now.hidden(FeatureId.PICTURE_AI_CONTRAST)).isEqualTo(!(boolean) u[2]);
                if ((boolean) u[2]) done(what, choose(FeatureId.PICTURE_AI_CONTRAST, "off"), "toggleAIContrast 0,0");
                else refused(what, choose(FeatureId.PICTURE_AI_CONTRAST, "off"), "unavailable");
            }
        }
    }

    @Test public void theSuperResolutionIsOnForEveryAnswerButNoneAndMinusOne() {
        on("g0111");
        for (int kept : new int[] {-1, 0, 1, 2, 3}) {
            FakeVendor.answers("getAisrType", kept);
            assertWithMessage("" + kept).that(shows(FeatureId.PICTURE_SUPER_RES)).isEqualTo(kept > 0 ? "on" : "off");
        }
        FakeVendor.answers("getAIContrastStatus", 2);
        assertThat(shows(FeatureId.PICTURE_AI_CONTRAST)).isEqualTo("off");
        FakeVendor.answers("getRainbowReductionStatus", 2);
        assertThat(shows(FeatureId.PICTURE_ANTI_RBE)).isEqualTo("off");
    }

    // ------------------------------------------------------------------ the motion
    @Test public void theMotionIsFourLevelsAndTheOriginalFrame() {
        on("g0111");
        String[] levels = {"off", "low", "medium", "high"};
        for (int i = 0; i < levels.length; i++) {
            FakeVendor.answers("getMemcLevel", (i + 1) % levels.length);
            done(levels[i], choose(FeatureId.PICTURE_MEMC, levels[i]), "toggleFDBoost 0,0", "setMemcLevel 0," + i);
        }
        FakeVendor.answers("getMemcLevel", 4);
        assertThat(shows(FeatureId.PICTURE_MEMC)).isEmpty();
        FakeVendor.answers("getFDBoostStatus", 1);
        assertThat(shows(FeatureId.PICTURE_MEMC)).isEqualTo("original");
    }

    // ------------------------------------------------------------------ the rainbow reduction
    /** Its switch puts the colour temperature back to the standard; the stock has no word for that, the user keeps the own one. */
    @Test public void theRainbowReductionKeepsTheColourTemperature() {
        for (String m : List.of("g0111", "h0062", "g0170")) {
            on(m);
            java.util.function.Consumer<String> keeps = FakeVendor.effect;
            FakeVendor.effect = call -> {
                keeps.accept(call);
                if (call.startsWith("setRainbowReductionStatus")) FakeVendor.answers("getDlpLumensMode", 0);
            };
            choose(FeatureId.PICTURE_COLOR_TEMP, "movie");
            sent();
            Result r = choose(FeatureId.PICTURE_ANTI_RBE, "on");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_COLOR_TEMP)).isEqualTo("movie");
            done(m, r, "setRainbowReductionStatus 1", "setDlpLumensMode 16");
            FakeVendor.effect = keeps;
            done(m + ", nothing moved", choose(FeatureId.PICTURE_ANTI_RBE, "off"), "setRainbowReductionStatus 0");
            FakeVendor.effect = call -> {
                keeps.accept(call);
                if (call.startsWith("setRainbowReductionStatus")) FakeVendor.answers("getDlpLumensMode", 0);
            };
            for (int office : new int[] {6, OFFICE}) {
                pictureMode(office);
                FakeVendor.answers("getDlpLumensMode", 16);
                FakeVendor.answers("getRainbowReductionStatus", 0);
                done(m + ", the stock refuses a colour temperature here", choose(FeatureId.PICTURE_ANTI_RBE, "on"), "setRainbowReductionStatus 1");
            }
        }
    }

    @Test public void theModeOfTheRainbowReductionIsOneOfTheTitans() {
        FeatureId mode = FeatureId.PICTURE_ANTI_RBE_MODE;
        for (String m : MODELS) {
            on(m);
            read();
            if (!menu.implemented().contains(mode)) {
                assertWithMessage(m).that(sentOf("getRainbowReductionLevel")).isEmpty();
                refused(m, choose(mode, "enhanced"), "unavailable");
                continue;
            }
            assertWithMessage(m).that(m).startsWith("h006");
            assertThat(read().hidden(mode)).isTrue();
            assertThat(sentOf("getRainbowReductionLevel")).isEmpty();
            refused("off", choose(mode, "standard"), "unavailable");
            FakeVendor.answers("getRainbowReductionStatus", 1);
            FakeVendor.answers("getRainbowReductionLevel", 1);
            MenuState now = read();
            assertThat(now.get(mode)).isEqualTo("enhanced");
            assertThat(now.greyed(mode, "enhanced")).isFalse();
            done(m, choose(mode, "standard"), "setRainbowReductionLevel 0");
            done(m, choose(mode, "enhanced"), "setRainbowReductionLevel 1");
            FakeVendor.answers("getLensDispMode", 1);
            now = read();
            assertThat(now.greyed(mode, "enhanced")).isTrue();
            assertThat(now.greyed(mode, "standard")).isFalse();
            refused("Boost", choose(mode, "enhanced"), MenuTokens.R_NOT_BOOST);
            done(m, choose(mode, "standard"), "setRainbowReductionLevel 0");
            failed(m, choose(mode, "high"));
        }
    }

    // ------------------------------------------------------------------ senior colours and the resets
    @Test public void theSeniorColoursAreASwitchAndAStrength() {
        everyModelWith(FeatureId.EYE_ELDER_COLOR, m -> {
            done(m, choose(FeatureId.EYE_ELDER_COLOR, "medium"), "setElderColorTone 1", "setElderColorLevel 1");
            done(m, choose(FeatureId.EYE_ELDER_COLOR, "high"), "setElderColorLevel 2");
            done(m, choose(FeatureId.EYE_ELDER_COLOR, "off"), "setElderColorTone 0");
            done(m, choose(FeatureId.EYE_ELDER_COLOR, "off"));
            for (int mode : new int[] {6, OFFICE, PERFORMANCE, 29}) {
                pictureMode(mode);
                refused(m + mode, choose(FeatureId.EYE_ELDER_COLOR, "low"), mode == 6 || mode == OFFICE ? MenuTokens.R_NOT_OFFICE : "unavailable");
            }
        });
    }

    @Test public void theResetsAskAndTakeTheStocksTwoSteps() {
        for (String m : List.of("g0111", "g0155", "h0062")) {
            on(m);
            assertThat(menu.confirm(FeatureId.PICTURE_RESET, null, read())).isNotNull();
            assertThat(menu.confirm(FeatureId.PICTURE_RESET_ALL, null, read())).isNotNull();
            assertThat(menu.confirm(FeatureId.PICTURE_GAMMA_INDEX, "g2_0", read())).isNull();
            assertThat(run(FeatureId.PICTURE_RESET).kind).isEqualTo(ResultKind.DONE);
            assertThat(sent().subList(0, 2)).containsExactly("ResetPictureToDefault 0,0,1", "ResetPictureToDefault 0,0,2").inOrder();
            assertThat(run(FeatureId.PICTURE_RESET_ALL).kind).isEqualTo(ResultKind.DONE);
            assertThat(sent().get(0)).isEqualTo("ResetPictureToDefault 0,-8,0");
        }
    }
}

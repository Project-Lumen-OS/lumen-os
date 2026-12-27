// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.panel.MenuTokens;

/** The light of an MT9681 projector from its menu: the level, the Boost, the iris and the dynamic black, in the stock's order and with its refusals. */
public final class LightRowsTest extends Mt9681Evening {
    private static final int F2 = 20, DYNAMIC = 0, ODD = 22, PC = 6, HDR_VIVID = 26, BRIGHT = 40;

    private static void iris(int level) { FakeVendor.answers("GetIrisLevel", level); }

    private static void boost(boolean on) {
        FakeVendor.answers("getLensDispMode", on ? 1 : 0);
        FakeVendor.answers("getDlpLumensLevel", on ? 11 : 10);
    }

    // ------------------------------------------------------------------ the level
    @Test public void aLevelGoesOutOnceAndIsReadBack() {
        everyModelWith(FeatureId.LAMP, m -> {
            Result r = choose(FeatureId.LAMP, "5");
            assertWithMessage(m).that(r.after.get(FeatureId.LAMP)).isEqualTo("5");
            done(m, r, "setDlpLumensLevel 5");
            FakeVendor.stubborn("setDlpLumensLevel", true);
            r = choose(FeatureId.LAMP, "6");
            assertWithMessage(m).that(r.after.get(FeatureId.LAMP)).isEqualTo("5");
            failed(m, r, "setDlpLumensLevel 6");
        });
    }

    @Test public void onlyTheTenLevelsOfTheSliderGoOut() {
        on("g0111");
        for (String bad : new String[] {"0", "11", "-1", "x"}) failed(bad, choose(FeatureId.LAMP, bad));
        for (int unknown : new int[] {0, 11, -1}) {
            FakeVendor.answers("getDlpLumensLevel", unknown);
            assertWithMessage("" + unknown).that(shows(FeatureId.LAMP)).isNull();
        }
    }

    /** At these stops the vendor holds the light, so the slider says why and nothing moves. */
    @Test public void theIrisHoldsTheLightLevel() {
        everyModelWith(FeatureId.PICTURE_IRIS, m -> {
            for (String stop : StockLight.of(code(m)).irisTokens()) {
                iris(MenuTokens.IRIS.number(stop));
                Result r = choose(FeatureId.LAMP, "4");
                switch (stop) {
                    case "dynamic": refused(m + stop, r, "lumen_m_iris_lamp_dynamic"); break;
                    case "f5": case "f5_5": case "f7": refused(m + stop, r, "lumen_m_iris_lamp_held"); break;
                    default: done(m + stop, r, "setDlpLumensLevel 4");
                }
            }
            iris(ODD);
            done(m, choose(FeatureId.LAMP, "3"), "setDlpLumensLevel 3");
        });
    }

    // ------------------------------------------------------------------ the Boost
    @Test public void theBoostIsTheLensModeThenAfterAMomentTheLevelEleven() {
        everyModelWith(FeatureId.BOOST, m -> {
            boost(false);
            Result r = choose(FeatureId.BOOST, "on");
            assertWithMessage(m).that(FakeVendor.between("setLensDispMode 1", "setDlpLumensLevel 11")).isAtLeast(200L);
            done(m, r, "setLensDispMode 1", "setDlpLumensLevel 11");
            assertWithMessage(m).that(r.after.get(FeatureId.BOOST)).isEqualTo("on");
            assertWithMessage(m + ": a Boost is no level").that(r.after.get(FeatureId.LAMP)).isNull();
            refused(m, choose(FeatureId.LAMP, "6"), MenuTokens.R_BOOST);
            r = choose(FeatureId.BOOST, "off");
            assertWithMessage(m).that(FakeVendor.between("setLensDispMode 0", "setDlpLumensLevel 10")).isAtLeast(200L);
            done(m, r, "setLensDispMode 0", "setDlpLumensLevel 10");
            assertWithMessage(m).that(r.after.get(FeatureId.LAMP)).isEqualTo("10");
        });
    }

    @Test public void aBoostThatTheVendorDoesNotTakeIsAFailure() {
        on("g0111");
        FakeVendor.stubborn("setLensDispMode", true);
        Result r = choose(FeatureId.BOOST, "on");
        failed("", r, "setLensDispMode 1", "setDlpLumensLevel 11");
        assertThat(r.after.get(FeatureId.BOOST)).isEqualTo("off");
    }

    /** As the stock: 3D on both ways, an IMAX film only on the way on. */
    @Test public void theBoostWaitsForTheEndOf3dAndOfAnImaxFilm() {
        everyModelWith(FeatureId.BOOST, m -> {
            FakeVendor.answers("getCurrent3DFormat", 2);
            refused(m, choose(FeatureId.BOOST, "on"), MenuTokens.R_BOOST_3D);
            boost(true);
            refused(m, choose(FeatureId.BOOST, "off"), MenuTokens.R_BOOST_3D);
            FakeVendor.answers("getCurrent3DFormat", 1);
            FakeVendor.answers("isImaxVideoPlaying", 1);
            done(m, choose(FeatureId.BOOST, "off"), "setLensDispMode 0", "setDlpLumensLevel 10");
            refused(m, choose(FeatureId.BOOST, "on"), MenuTokens.R_BOOST_IMAX);
        });
    }

    /** The lens mode of these projectors means something else, so nothing asks for it. */
    @Test public void aProjectorWithoutTheBoostIsNotAskedForOne() {
        for (String m : MODELS) {
            on(m);
            if (menu.implemented().contains(FeatureId.BOOST)) continue;
            FakeVendor.answers("getLensDispMode", 1);
            choose(FeatureId.LAMP, "4");
            assertWithMessage(m).that(choose(FeatureId.BOOST, "on").kind).isEqualTo(ResultKind.REFUSED);
            read();
            assertWithMessage(m).that(sentOf("getLensDispMode", "setLensDispMode", "isImaxVideoPlaying")).isEmpty();
        }
    }

    // ------------------------------------------------------------------ the iris
    @Test public void everyStopOfTheIrisIsOneCall() {
        everyModelWith(FeatureId.PICTURE_IRIS, m -> {
            for (String stop : StockLight.of(code(m)).irisTokens()) {
                iris(stop.equals("f2") ? DYNAMIC : F2);
                Result r = choose(FeatureId.PICTURE_IRIS, stop);
                done(m + stop, r, "SetIrisLevel " + MenuTokens.IRIS.number(stop));
                assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_IRIS)).isEqualTo(stop);
            }
            iris(ODD);
            assertWithMessage(m + ": a stop that the stock does not name").that(shows(FeatureId.PICTURE_IRIS)).isEmpty();
        });
    }

    @Test public void theStopsAreThoseOfTheOwnIris() {
        int[] numbers = {0, 20, 30, 40, 55, 70, 35, 50};
        String[] stops = {"dynamic", "f2", "f3", "f4", "f5_5", "f7", "f3_5", "f5"};
        for (int i = 0; i < stops.length; i++) assertThat(MenuTokens.IRIS.number(stops[i])).isEqualTo(numbers[i]);
        on("g0111");
        failed("f5", choose(FeatureId.PICTURE_IRIS, "f5"));
        on("g0170");
        for (String other : new String[] {"f3", "f4", "f5_5", "f7"}) failed(other, choose(FeatureId.PICTURE_IRIS, other));
    }

    @Test public void anIrisThatDidNotMoveShowsWhereItStands() {
        on("g0111");
        iris(30);
        FakeVendor.stubborn("SetIrisLevel", true);
        Result r = choose(FeatureId.PICTURE_IRIS, "f7");
        failed("", r, "SetIrisLevel 70");
        assertThat(r.after.get(FeatureId.PICTURE_IRIS)).isEqualTo("f3");
    }

    /** The slider is drawn closed, a press says why, and another way in is refused with the same words. The light level stays open. */
    @Test public void inTheseModesThePictureKeepsTheIris() {
        everyModelWith(FeatureId.PICTURE_IRIS, m -> {
            boolean rs30 = StockLight.of(code(m)).irisOnlyF2(BRIGHT);
            // the S9 Ultra Max has no dynamic iris
            boolean dynamic = StockLight.of(code(m)).irisTokens().contains("dynamic");
            String other = dynamic ? "dynamic" : "f3";
            for (int mode : new int[] {OFFICE, PC, PERFORMANCE, BRIGHT, AI, SPORT, 1, 2, 24, 27, 29, 35, 38, 39}) {
                pictureMode(mode);
                String why = mode == OFFICE || mode == PC ? MenuTokens.R_IRIS_OFFICE : mode == PERFORMANCE ? MenuTokens.R_IRIS_PERFORMANCE
                        : mode == BRIGHT && rs30 ? MenuTokens.R_IRIS_PICTURE_MODE : null;
                MenuState now = read();
                String what = m + " mode " + mode;
                assertWithMessage(what).that(menu.locked(FeatureId.LAMP, now)).isNull();
                if (why == null) {
                    assertWithMessage(what).that(menu.locked(FeatureId.PICTURE_IRIS, now)).isNull();
                    done(what, choose(FeatureId.PICTURE_IRIS, other), dynamic ? "SetIrisLevel 0" : "SetIrisLevel 30");
                    iris(F2);
                    continue;
                }
                assertWithMessage(what).that(menu.locked(FeatureId.PICTURE_IRIS, now).res).isEqualTo(why);
                assertWithMessage(what).that(menu.blocked(FeatureId.PICTURE_IRIS, null, now).toast).isTrue();
                refused(what, choose(FeatureId.PICTURE_IRIS, other), why);
                iris(DYNAMIC);
                if (mode == BRIGHT) done(what, choose(FeatureId.PICTURE_IRIS, "f2"), "SetIrisLevel 20");        // the one stop that its vendor takes
                else refused(what, choose(FeatureId.PICTURE_IRIS, "f2"), why);
                iris(F2);
            }
        });
    }

    // ------------------------------------------------------------------ the dynamic black
    @Test public void theDynamicBlackIsOneCallAndReadBack() {
        everyModelWith(FeatureId.PICTURE_DYNAMIC_BLACK, m -> {
            FakeVendor.answers("getDynamicBlackLevel", 2);
            done(m, choose(FeatureId.PICTURE_DYNAMIC_BLACK, "on"), "setDynamicBlackType 1");
            FakeVendor.stubborn("setDynamicBlackType", true);
            Result r = choose(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
            failed(m, r, "setDynamicBlackType 0");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_DYNAMIC_BLACK)).isEqualTo("on");
            failed(m, choose(FeatureId.PICTURE_DYNAMIC_BLACK, "1"));
            FakeVendor.answers("getDynamicBlackType", 2);
            assertWithMessage(m).that(shows(FeatureId.PICTURE_DYNAMIC_BLACK)).isEqualTo("off");
        });
    }

    /** The stock of the AURA 3 Max has one row of four steps: its Off is the switch, the level goes out before it. */
    @Test public void theAuraHasThreeLevelsOfTheDynamicBlack() {
        FeatureId row = FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL;
        on("g0104");
        assertThat(read().hidden(row)).isTrue();
        done("from the Off of the stock", choose(FeatureId.PICTURE_DYNAMIC_BLACK, "on"), "setDynamicBlackLevel 1", "setDynamicBlackType 1");
        String[] steps = {"low", "medium", "high"};
        for (int i = 0; i < steps.length; i++) {
            Result r = choose(row, steps[i]);
            assertThat(r.after.get(row)).isEqualTo(steps[i]);
            done(steps[i], r, "setDynamicBlackLevel " + (i + 1), "setDynamicBlackType 1");
        }
        done("the level stays", choose(FeatureId.PICTURE_DYNAMIC_BLACK, "off"), "setDynamicBlackType 0");
        done("the level stays", choose(FeatureId.PICTURE_DYNAMIC_BLACK, "on"), "setDynamicBlackType 1");
        assertThat(shows(row)).isEqualTo("high");
        failed("x", choose(row, "x"));
        pictureMode(OFFICE);
        refused("office", choose(row, "low"), "black_not_office");
        for (String other : new String[] {"g0109", "g0155"}) {
            on(other);
            refused(other, choose(row, "low"), "unavailable");
        }
    }

    @Test public void thePcOfficeAndVividModesHaveNoDynamicBlack() {
        on("g0111", FakeVendor.Stock.X50_V1264);
        for (int mode : new int[] {PC, OFFICE, HDR_VIVID}) {
            pictureMode(mode);
            refused("mode " + mode, choose(FeatureId.PICTURE_DYNAMIC_BLACK, "on"), mode == HDR_VIVID ? "unavailable" : "black_not_office");
        }
    }

    @Test public void theBlackTuningIsAShareOfTwoThousandUnderTheDynamicBlack() {
        everyModelWith(FeatureId.PICTURE_BLACK_TUNING, m -> {
            FakeVendor.answers("getDynamicBlackType", 1);
            FakeVendor.answersDouble("getVibrantHDRXCoeff", 0.01);
            assertWithMessage(m).that(read().number(FeatureId.PICTURE_BLACK_TUNING)).isEqualTo(20);
            for (int step : new int[] {-40, -12, 0, 7, 40}) {
                Result r = choose(FeatureId.PICTURE_BLACK_TUNING, "" + step);
                assertWithMessage(m).that(r.after.number(FeatureId.PICTURE_BLACK_TUNING)).isEqualTo(step);
                long bits = Double.doubleToRawLongBits(step / 2000.0);
                done(m, r, "setVibrantHDRXCoeff " + (int) bits + "," + (int) (bits >>> 32));
            }
            for (String bad : new String[] {"41", "-41", "x"}) failed(m + bad, choose(FeatureId.PICTURE_BLACK_TUNING, bad));
            FakeVendor.answers("getDynamicBlackType", 0);
            FakeVendor.asked();
            assertWithMessage(m).that(read().hidden(FeatureId.PICTURE_BLACK_TUNING)).isTrue();
            assertWithMessage(m).that(sentOf("getVibrantHDRXCoeff")).isEmpty();
            assertWithMessage(m).that(choose(FeatureId.PICTURE_BLACK_TUNING, "3").kind).isEqualTo(ResultKind.REFUSED);
            assertWithMessage(m).that(sent()).isEmpty();
        });
    }

    @Test public void aTuningOutsideTheSliderIsNoValue() {
        on("g0111");
        FakeVendor.answers("getDynamicBlackType", 1);
        double[] kept = {-0.006, 0.006999, -0.020249, 0.03, -0.0203, Double.NaN, Double.POSITIVE_INFINITY};
        Integer[] shown = {-12, 14, -40, null, null, null, null};
        for (int i = 0; i < kept.length; i++) {
            FakeVendor.answersDouble("getVibrantHDRXCoeff", kept[i]);
            assertWithMessage("" + kept[i]).that(read().number(FeatureId.PICTURE_BLACK_TUNING)).isEqualTo(shown[i]);
        }
    }

    /** A new model until its own stock is read: its tables have no row of the light. */
    @Test public void aModelWithoutLightRowsIsNeitherAskedNorTold() {
        on("g0153");
        ModelMenu.use(ModelMenu.parse("G0153\ttraits\tdolby_modes\n", PictureModes.parse("picture.mode\tai\t10\n")));
        opens();
        read();
        for (FeatureId row : List.of(FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING)) {
            assertThat(menu.implemented()).doesNotContain(row);
            assertWithMessage(row.id).that(choose(row, "1").kind).isEqualTo(ResultKind.REFUSED);
        }
        assertThat(sentOf("getDlpLumensLevel", "setDlpLumensLevel", "getLensDispMode", "setLensDispMode", "GetIrisLevel", "SetIrisLevel", "getDynamicBlackType",
                "setDynamicBlackType", "getVibrantHDRXCoeff", "setVibrantHDRXCoeff")).isEmpty();
    }

    @Test public void theDynamicContrastIsJudgedByWhatTheVendorKeeps() {
        everyModelWith(FeatureId.PICTURE_DYNAMIC_CONTRAST, m -> {
            done(m, choose(FeatureId.PICTURE_DYNAMIC_CONTRAST, "on"), "setTvDynamicContrastEnable 0,1");
            FakeVendor.stubborn("setTvDynamicContrastEnable", true);
            Result r = choose(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
            failed(m, r, "setTvDynamicContrastEnable 0,0");
            assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_DYNAMIC_CONTRAST)).isEqualTo("on");
        });
    }
}

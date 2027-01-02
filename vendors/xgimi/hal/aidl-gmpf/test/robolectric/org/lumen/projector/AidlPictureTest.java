// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.provider.Settings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.panel.AidlRows;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.GmpfTables;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The picture mode and the colour temperature of the AIDL gmpf projectors: what the menu says for an answer of the vendor,
 * and what the vendor is sent for a choice. Three models with three stock trees: the G0130, the G0147 and the G0113. And the professional
 * settings: what a step of a slider costs, and when the colour space is refused.
 */
@Config(shadows = FakeServices.class)
public final class AidlPictureTest extends GmpfSession {
    /** The vendor's calls as {@link FakeServices} names them. */
    private static final String SET_MODE = "GmTv 33", MODE = "GmTv 34", NEW_USER_MODE = "GmTv 195", SET_LUMENS_MODE = "Display 4",
            LUMENS_MODE = "Display 5";

    private GmpfFeatures menu;

    @Before public void process() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "");
    }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    /** The app on a unit of {@code model}, its tables read as at the app's start. */
    private void on(String model) throws Exception {
        Path data = Path.of(System.getProperty("lumen.root"), "devices", model.toLowerCase(java.util.Locale.ROOT), "hal");
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, Files.readString(data.resolve("model_features.tsv"))));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, model), ClassParameter.from(String.class, "<features/>"));
        PictureModes.load(() -> Files.newInputStream(data.resolve("picture_modes.tsv")));
        boot();
        Vendor.ANSWERS.put(SET_MODE, 1);
        menu = AidlRows.menu(app);
    }

    private MenuState read() {
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settled();
        return out[0];
    }

    private String shown(FeatureId f, String getter, int answer) {
        Vendor.ANSWERS.put(getter, answer);
        return read().get(f);
    }

    private Result set(FeatureId f, String value) {
        Result[] out = new Result[1];
        Vendor.calls();
        menu.set(f, value, r -> out[0] = r);
        settled();
        return out[0];
    }

    private void settled() {
        settle();
        ShadowLooper.idleMainLooper();
        settle();
    }

    private static boolean sent(String call) { return order().contains(call); }

    @Test public void eachModelNamesTheModesOfItsOwnTree() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("standard");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 16)).isEqualTo("ai");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 28)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("standard");
        on("G0147");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("movie");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 28)).isEqualTo("bright");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 17)).isEqualTo("balanced");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isNull();
        on("G0113");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("standard");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 9)).isEqualTo("soft");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 24)).isEqualTo("d65");
        // 15 is what the picture database of its vendor has for Performance, 17 what the settings file that it shares with the G0147 has for every mode: no choices of its tree
        for (int other : new int[] {15, 17}) assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, other)).isNull();
    }

    @Test public void dynamicsAndBalanceReachTheVendorAsThemselves() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 9);
        assertThat(set(FeatureId.PICTURE_MODE, "bright").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 28)")).isTrue();
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "balanced").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_LUMENS_MODE + "(17)")).isTrue();
    }

    @Test public void aModeOfAnotherTreeIsNeverSent() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 9);
        for (String token : new String[] {"standard", "color_accuracy", "office", "game", "other"}) {
            assertThat(set(FeatureId.PICTURE_MODE, token).kind).isEqualTo(ResultKind.FAILED);
            assertThat(order().stream().noneMatch(c -> c.startsWith(SET_MODE + "("))).isTrue();
        }
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "standard").kind).isEqualTo(ResultKind.FAILED);
        assertThat(order().stream().noneMatch(c -> c.startsWith(SET_LUMENS_MODE + "("))).isTrue();
    }

    @Test public void theModeInUseIsNotSentAgain() throws Exception {
        on("G0147");
        Vendor.ANSWERS.put(MODE, 28);
        assertThat(set(FeatureId.PICTURE_MODE, "bright").kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 28)")).isFalse();
        // a mode of the user in use, and a stock mode picked: it goes out
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        Vendor.ANSWERS.put(MODE, 51);
        set(FeatureId.PICTURE_MODE, "bright");
        assertThat(sent(SET_MODE + "(0, 28)")).isTrue();
    }

    @Test public void theGamePictureIsNamedAndLocked() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 4)).isEqualTo("game");
        Result r = set(FeatureId.PICTURE_MODE, "sport");
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo("blocked_game");
        assertThat(sent(SET_MODE + "(0, 9)")).isFalse();
    }

    @Test public void aModeOfTheUserIsOneThatTheStockListNames() throws Exception {
        on("G0130");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 51)).isEqualTo("other");
        assertThat(set(FeatureId.PICTURE_MODE, "custom_51").kind).isEqualTo(ResultKind.FAILED);
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 51)).isEqualTo("custom_51");
    }

    @Test public void aNewModeIsTheUsersBeforeItHasItsName() throws Exception {
        on("G0130");
        Vendor.ANSWERS.put(NEW_USER_MODE, 52);
        Vendor.ANSWERS.put(MODE, 52);
        Result[] out = new Result[1];
        menu.run(FeatureId.PICTURE_CUSTOM_NEW, r -> out[0] = r);
        settled();
        assertThat(out[0].kind).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_MODE + "(0, 52)")).isTrue();
        assertThat(out[0].after.get(FeatureId.PICTURE_MODE)).isEqualTo("custom_52");
    }

    @Test public void theSignalCardSaysWhatTheMenuSays() throws Exception {
        on("G0147");
        assertThat(AidlRows.pictureNow(app, 28).token).isEqualTo("bright");
        assertThat(AidlRows.pictureNow(app, 4).token).isEqualTo("game");
        assertThat(GmpfTables.memcToken(2)).isEqualTo("medium");
        assertThat(GmpfTables.memcToken(9)).isNull();
    }

    // ------------------------------------------------------------------ the professional settings

    /** The Z9X HB in Standard with SDR, everything read once. */
    private void professional() throws Exception {
        on("G0130");
        Vendor.otherwise = 1;
        for (String zero : new String[] {"GmTv 78", "Display 152", "Display 174"}) Vendor.ANSWERS.put(zero, 0);
        Vendor.ANSWERS.put(MODE, 1);
        read();
    }

    /** What Lumen Core gets on its own thread. */
    private static <T> T core(Callable<T> what) throws Exception {
        FutureTask<T> t = new FutureTask<>(what);
        new Thread(t, "core").start();
        return t.get(60, TimeUnit.SECONDS);
    }

    /** The picture flickered when a slider moved fast, because everything was read again after every step (2026-11-10). */
    @Test public void aStepOfASliderReadsNothingButItsOwnValue() throws Exception {
        professional();
        for (int v = 50; v < 55; v++) {
            assertThat(set(FeatureId.PICTURE_WB2_GREEN_GAIN, String.valueOf(v)).kind).isEqualTo(ResultKind.DONE);
            assertThat(order()).containsExactly("GmTv 19(0, " + v + ")", "GmTv 20(0)").inOrder();
        }
        run(6_000);
        set(FeatureId.PICTURE_WB2_GREEN_GAIN, "55");
        assertThat(order()).containsAtLeast("GmTv 19(0, 55)", MODE + "(0)", "GmTv 20(0)").inOrder();
    }

    @Test public void theColourSpaceIsRefusedInBoostAndInAi() throws Exception {
        professional();
        FamilyColorSpace core = new FamilyColorSpace();
        assertThat(core(() -> core.write("p3"))).isNull();
        assertThat(sent("Display 102(2)")).isTrue();
        Vendor.ANSWERS.put("Display 152", 1);
        assertThat(core(() -> core.write("p3"))).isEqualTo("rules_not_boost");
        assertThat(set(FeatureId.PICTURE_GAMUT, "p3").reason).isEqualTo("boost_blocks_change");
        Vendor.ANSWERS.put(MODE, 16);
        assertThat(core(() -> core.write("p3"))).isEqualTo("rules_ai_mode");
        assertThat(read().hidden(FeatureId.PICTURE_GAMUT)).isTrue();
        assertThat(set(FeatureId.PICTURE_GAMUT, "p3").kind).isEqualTo(ResultKind.REFUSED);
        assertThat(order().stream().noneMatch(c -> c.startsWith("Display 102("))).isTrue();
    }

    /** The vendor keeps a colour space for a mode that the user has made too (51..60). The row was gone there, and Lumen Core heard of none. */
    @Test public void aModeOfTheUserHasItsColourSpace() throws Exception {
        professional();
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        Vendor.keeps("Display 102", "Display 103");
        Vendor.ANSWERS.put(MODE, 51);
        Vendor.ANSWERS.put("Display 103", 3);
        Vendor.calls();
        MenuState now = read();
        assertThat(now.get(FeatureId.PICTURE_GAMUT)).isEqualTo("bt709");
        assertThat(now.hidden(FeatureId.PICTURE_GAMUT)).isFalse();
        assertThat(order()).contains("Display 103(1, 51)");
        Result r = set(FeatureId.PICTURE_GAMUT, "p3");
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.after.get(FeatureId.PICTURE_GAMUT)).isEqualTo("p3");
        assertThat(order()).containsAtLeast("Display 102(2)", "Display 103(1, 51)").inOrder();
        FamilyColorSpace core = new FamilyColorSpace();
        assertThat(core(core::state)).isEqualTo(new String[] {"p3", "pm51"});
        for (int none : new int[] {-1, 61}) {
            Vendor.ANSWERS.put(MODE, none);
            Vendor.calls();
            read();
            assertThat(core(core::state)).isEqualTo(new String[] {null, "pm" + none});
            assertWithMessage("" + none).that(order().stream().noneMatch(c -> c.startsWith("Display 103("))).isTrue();
        }
    }

    /** The G0113 has no such row in its stock. A module that set one over Lumen Core would leave it in the store of the vendor, where the stock menu cannot change it back. */
    @Test public void whereTheStockHasNoColorSpaceTheModulesAreOfferedNone() throws Exception {
        Class<?> offered = Class.forName("org.lumen.core.android.ColorSpaceCaps");
        for (String model : new String[] {"G0130", "G0147", "G0113"}) {
            on(model);
            ReflectionHelpers.setStaticField(offered, "sFamily", null);
            FamilyColorSpace.install();
            assertWithMessage(model).that(ReflectionHelpers.<Object>getStaticField(offered, "sFamily") != null).isEqualTo(!model.equals("G0113"));
        }
        ReflectionHelpers.setStaticField(offered, "sFamily", null);
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put(MODE, 1);
        Vendor.calls();
        assertThat(read().get(FeatureId.PICTURE_GAMUT)).isNull();
        assertThat(order().stream().noneMatch(c -> c.startsWith("Display 103("))).isTrue();
        set(FeatureId.PICTURE_GAMUT, "p3");
        assertThat(order().stream().noneMatch(c -> c.startsWith("Display 102("))).isTrue();
    }

    @Test public void underHdrTheStockSaysThatTheColourSpaceStays() throws Exception {
        professional();
        assertThat(set(FeatureId.PICTURE_GAMUT, "native").note).isNull();
        Vendor.ANSWERS.put("GmTv 78", 1);
        Vendor.ANSWERS.put("Display 103", 1);
        Result r = set(FeatureId.PICTURE_GAMUT, "native");
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.note.res).isEqualTo("pro_cs_hdr_hb");
    }

    // ------------------------------------------------------------------ the option Same contrast and DBLE everywhere
    private static final String BLACK = "Display 174", BLACK_ON = "Display 172(1)";

    /** The option is on, and the user has the dynamic black on. */
    private void sameContrast() throws Exception {
        professional();
        Vendor.ANSWERS.put(BLACK, 1);
        ContrastHold.install(app);
        assertThat(ContrastHold.option(true)).isTrue();
        settle();
        order();
    }

    /** A new signal, a wake or another picture mode: the option looks whether the vendor has put another value in. */
    private List<String> looksAgain() {
        order();
        ContrastHold.trigger();
        run(2_000);
        return order();
    }

    @Test public void aDynamicBlackThatTheVendorDropsByItselfComesBack() throws Exception {
        sameContrast();
        assertThat(looksAgain()).doesNotContain(BLACK_ON);
        Vendor.ANSWERS.put(BLACK, 0);
        assertThat(looksAgain()).contains(BLACK_ON);
    }

    /** The vendor drops it for each of these, and the stock says so. Put back, it would lift the light to its maximum. */
    @Test public void whatTheUserChangesOverTheDynamicBlackKeepsItOff() throws Exception {
        String[][] rows = {{"lamp", "5", "Display 6(5)"}, {"picture.color_temp", "movie", "Display 4(16)"}, {"boost", "on", "Display 151(1)"}, {"picture.gamut", "p3", "Display 102(2)"}};
        for (String[] r : rows) {
            sameContrast();
            Vendor.during(r[2], () -> {
                Vendor.ANSWERS.put(BLACK, 0);
                if (r[0].equals("boost")) Vendor.ANSWERS.put("Display 152", 1);
            });
            Result done = set(FeatureId.known(r[0]), r[1]);
            assertWithMessage(r[0]).that(order()).contains(r[2]);
            assertWithMessage(r[0]).that(done.note == null ? null : done.note.res).isEqualTo("pro_dynamic_black_off_hb");
            assertWithMessage(r[0]).that(looksAgain()).doesNotContain(BLACK_ON);
        }
    }

    // ------------------------------------------------------------------ a light level in the user's Boost, which only comes from outside of the menu
    private static final String BOOST = "Display 152", BOOST_OFF = "Display 151(0)", LIGHT = "Display 6(3)";

    /** A light level while the user's Boost and the dynamic black are on; {@code atTheEnd}: what the vendor does when Boost ends. */
    private Result lightInBoost(Runnable atTheEnd) throws Exception {
        professional();
        Vendor.ANSWERS.put(BOOST, 1);
        Vendor.ANSWERS.put(BLACK, 1);
        Vendor.during(BOOST_OFF, atTheEnd);
        return set(FeatureId.LAMP, "3");
    }

    @Test public void aLightLevelEndsTheBoostAndGoesOut() throws Exception {
        Result r = lightInBoost(() -> Vendor.ANSWERS.put(BOOST, 0));
        assertThat(order()).containsAtLeast(BOOST_OFF, LIGHT).inOrder();
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.note).isNull();
    }

    @Test public void aLightLevelGoesOutTooWhenTheDynamicBlackFallsWithTheBoost() throws Exception {
        Result r = lightInBoost(() -> {
            Vendor.ANSWERS.put(BOOST, 0);
            Vendor.ANSWERS.put(BLACK, 0);
        });
        assertThat(order()).containsAtLeast(BOOST_OFF, LIGHT).inOrder();
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(r.note.res).isEqualTo("pro_dynamic_black_off_hb");
    }

    @Test public void aLightLevelStaysInWhenTheBoostDoesNotEnd() throws Exception {
        Result r = lightInBoost(() -> { });
        assertThat(sent(LIGHT)).isFalse();
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
    }

    // ------------------------------------------------------------------ the user's own values in the game picture

    /** A game runs on HDMI 1, and nothing in its picture is the user's yet. */
    private void game(int hdr) throws Exception {
        professional();
        Vendor.STRUCTS.put("Display 148", new int[] {0, 0, 1});
        Vendor.ANSWERS.put("GmTv 4", 1);
        Vendor.ANSWERS.put("GmTv 78", hdr);
        Map<String, Integer> kept = new HashMap<>();
        GamePicture.installOwn(new GamePicture.Store() {
            @Override public int get(String key) { return kept.getOrDefault(key, GamePicture.NONE); }

            @Override public void put(String key, int value) { kept.put(key, value); }

            @Override public Set<String> keys() { return kept.keySet(); }
        });
    }

    /** Else the style of the game picture would go out over the colour temperature that the user has just chosen. */
    @Test public void aColourTemperatureIsTheUsersInAGameAlsoWhenItTakesTheDynamicBlackAlong() throws Exception {
        for (boolean falls : new boolean[] {false, true}) {
            game(0);
            Vendor.ANSWERS.put(BLACK, 1);
            Vendor.during("Display 4(16)", () -> Vendor.ANSWERS.put(BLACK, falls ? 0 : 1));
            Result r = set(FeatureId.PICTURE_COLOR_TEMP, "movie");
            assertThat(r.kind).isEqualTo(ResultKind.DONE);
            assertWithMessage("a note").that(r.note != null).isEqualTo(falls);
            assertWithMessage("the style may go out, dynamic black falls: " + falls).that(GamePicture.styleMay(1, () -> 0)).isFalse();
        }
    }

    @Test public void aColourSpaceThatHdrKeepsAwayIsNotTheUsersInAGame() throws Exception {
        game(1);
        Vendor.ANSWERS.put("Display 103", 1);
        assertThat(set(FeatureId.PICTURE_GAMUT, "native").note.res).isEqualTo("pro_cs_hdr_hb");
        assertThat(GamePicture.styleMay(1, () -> 1)).isTrue();
    }

    @After public void nothingIsHeld() {
        ContrastHold.install(null);
        GamePicture.installOwn(null);
    }
}

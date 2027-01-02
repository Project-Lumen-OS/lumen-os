// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;
import static org.lumen.projector.hal.AidlFeatures.F.ANTI_RBE;
import static org.lumen.projector.hal.AidlFeatures.F.AUTO_KEYSTONE;
import static org.lumen.projector.hal.AidlFeatures.F.BOOST;
import static org.lumen.projector.hal.AidlFeatures.F.COLOR_TEMP;
import static org.lumen.projector.hal.AidlFeatures.F.CURTAIN_FIT;
import static org.lumen.projector.hal.AidlFeatures.F.CUSTOM_PICTURE_MODE;
import static org.lumen.projector.hal.AidlFeatures.F.DYNAMIC_BLACK;
import static org.lumen.projector.hal.AidlFeatures.F.EYE_PROTECTION;
import static org.lumen.projector.hal.AidlFeatures.F.GAME_MODE;
import static org.lumen.projector.hal.AidlFeatures.F.KEYSTONE_RESET;
import static org.lumen.projector.hal.AidlFeatures.F.MANUAL_FOCUS;
import static org.lumen.projector.hal.AidlFeatures.F.MANUAL_KEYSTONE;
import static org.lumen.projector.hal.AidlFeatures.F.MOTION;
import static org.lumen.projector.hal.AidlFeatures.F.MOVE_AK;
import static org.lumen.projector.hal.AidlFeatures.F.OBSTACLE_AVOID;
import static org.lumen.projector.hal.AidlFeatures.F.OPTICAL_ZOOM;
import static org.lumen.projector.hal.AidlFeatures.F.PICTURE;
import static org.lumen.projector.hal.AidlFeatures.F.ROTATION;
import static org.lumen.projector.hal.AidlFeatures.F.THREE_D;
import static org.lumen.projector.hal.AidlFeatures.F.WIRED_HEADPHONE;
import static org.lumen.projector.hal.AidlFeatures.F.ZOOM_SHIFT;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.GmpfHash;
import org.lumen.projector.Family;
import org.lumen.projector.hal.AidlFeatures.F;
import org.lumen.projector.hal.AidlFeatures.State;
import org.robolectric.RobolectricTestRunner;

/** What each model of the Z9X HB line has, from Lumen's own table, the row of the model and the feature list of the unit: one that says no is enough. */
@RunWith(RobolectricTestRunner.class)
public final class AidlFeaturesTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root")), LISTS = TREE.resolve("vendors/xgimi/hal/aidl-gmpf/test/features");
    /** The models of the line, in the tables of the Z9X HB and of the two Z6X. */
    private static final List<String> MODELS = List.of("G0113", "G0118", "G0130", "G0147", "G0148");

    private String g0130, g0148;

    @Before public void theTablesOfTheLine() throws Exception {
        g0130 = Files.readString(LISTS.resolve("feature_g0130.xml"));
        g0148 = Files.readString(LISTS.resolve("feature_g0148.xml"));
        StringBuilder rows = new StringBuilder();
        for (String m : new String[] {"g0113", "g0130", "g0147"}) rows.append(Files.readString(TREE.resolve("devices/" + m + "/hal/model_features.tsv"))).append('\n');
        AidlFeatures.rows(rows.toString());
        fresh();
    }

    @After public void over() { fresh(); }

    private static void fresh() {
        for (F f : F.values()) {
            f.offByFile = false;
            f.offByModel = false;
        }
        AidlFeatures.asksForCeiling = true;
        AidlFeatures.correctsIn3d = false;
    }

    private static Map<F, State> states() {
        Map<F, State> s = new EnumMap<>(F.class);
        for (F f : F.values()) s.put(f, AidlFeatures.state(f));
        return s;
    }

    /** The states of a unit after the start of the app. */
    private static Map<F, State> unit(String model, String list) {
        fresh();
        AidlFeatures.init(model, list);
        return states();
    }

    private static Map<F, State> without(Map<F, State> s, F... off) {
        Map<F, State> out = new EnumMap<>(s);
        for (F f : off) out.put(f, State.OFF);
        return out;
    }

    @Test public void theRowOfEachModel() {
        assertThat(AidlFeatures.modelOff("G0130")).asList().containsExactly(ANTI_RBE);
        assertThat(AidlFeatures.modelOff("G0148")).asList().containsExactly(BOOST, CUSTOM_PICTURE_MODE, COLOR_TEMP);
        assertThat(AidlFeatures.modelOff("G0118")).isEqualTo(AidlFeatures.modelOff("G0148"));
        for (String m : MODELS) assertWithMessage(m).that(AidlFeatures.modelOff(m)).isNotSameInstanceAs(AidlFeatures.MODEL_SENSITIVE);
        assertThat(AidlFeatures.modelOff("G0147")).asList().containsExactly(BOOST, ANTI_RBE, DYNAMIC_BLACK, F.KEYSTONE_4K, OPTICAL_ZOOM, F.GAME_HFR, F.GAME_VRR, F.GAME_FPS);
        assertThat(AidlFeatures.modelOff("G0113")).asList().containsExactly(BOOST, ANTI_RBE, DYNAMIC_BLACK, F.KEYSTONE_4K, OPTICAL_ZOOM, F.GAME_HFR, F.GAME_VRR, F.GAME_DARK_BOOST, F.LIGHT_LEVEL, F.COLOR_SPACE);
        assertThat(AidlFeatures.modelOff("G0119")).isSameInstanceAs(AidlFeatures.MODEL_SENSITIVE);
    }

    /** An app that does not know the answer of a firmware sends it nothing, and its eye protection keeps the picture off. */
    @Test public void theInterfaceOfEachZ6xIsOneThatTheAppTakesOnItsOwnFirmware() throws Exception {
        assertThat(GmpfHash.HB_RULE.accepted(answer("g0147/stock/v3.2.1.tsv"), "v3.2.1")).isTrue();
        String g0113 = answer("g0113/stock/v1.1.1.tsv");
        assertThat(GmpfHash.HB_RULE.accepted(g0113, "v1.1.1")).isTrue();
        assertWithMessage("a firmware that nobody has read").that(GmpfHash.HB_RULE.accepted(g0113, "v1.1.2")).isFalse();
    }

    /** What the vendor of a model answers for its interface, by the facts of its stock. */
    private static String answer(String facts) throws Exception {
        return Files.readAllLines(TREE.resolve("devices/" + facts)).stream().map(l -> l.split("\t")).filter(c -> c.length > 2 && c[1].equals("interface_hash")).findFirst().orElseThrow()[2];
    }

    @Test public void theZ9xHbHasWhatItsListSays() {
        Map<F, State> table = states();
        assertThat(unit("G0130", g0130)).isEqualTo(without(table, ANTI_RBE));
        for (F f : new F[] {AUTO_KEYSTONE, MOVE_AK, MANUAL_FOCUS, PICTURE, BOOST, COLOR_TEMP, CURTAIN_FIT, OBSTACLE_AVOID, MANUAL_KEYSTONE, GAME_MODE, EYE_PROTECTION,
                OPTICAL_ZOOM, KEYSTONE_RESET, ROTATION, WIRED_HEADPHONE}) assertWithMessage("" + f).that(AidlFeatures.on(f)).isTrue();
        for (F f : new F[] {ZOOM_SHIFT, MOTION}) assertWithMessage("" + f).that(AidlFeatures.state(f)).isEqualTo(State.PENDING);
        assertThat(AidlFeatures.state(THREE_D)).isEqualTo(State.OFF);
    }

    /** Its list says that it has no Boost, and its row the rest. The G0118 has the same list. */
    @Test public void theG0148AndTheG0118AreAlike() {
        Map<F, State> table = states(), now = unit("G0148", g0148);
        assertThat(BOOST.offByFile).isTrue();
        assertThat(now).isEqualTo(without(table, BOOST, CUSTOM_PICTURE_MODE, COLOR_TEMP));
        assertThat(AidlFeatures.on(ANTI_RBE)).isTrue();
        assertThat(unit("G0118", g0148)).isEqualTo(now);
    }

    @Test public void theRowAndTheListEachSwitchOffAlone() {
        unit("G0148", g0130);
        assertThat(AidlFeatures.on(BOOST) || AidlFeatures.on(COLOR_TEMP)).isFalse();
        unit("G0130", g0148);
        assertThat(AidlFeatures.on(BOOST)).isFalse();
        assertThat(AidlFeatures.on(COLOR_TEMP)).isTrue();
    }

    /** Only what differs between the models is hidden; the rest is the same on every one of them. */
    @Test public void aModelThatNobodyKnowsAndAListThatCannotBeReadHideWhatDiffers() {
        for (String m : new String[] {"G0119", "", "G0130"}) {
            unit(m, m.equals("G0130") ? null : g0130);
            for (F f : AidlFeatures.MODEL_SENSITIVE) assertWithMessage("%s on '%s'", f, m).that(AidlFeatures.on(f)).isFalse();
            for (F f : new F[] {AUTO_KEYSTONE, PICTURE, MANUAL_FOCUS}) assertWithMessage("%s on '%s'", f, m).that(AidlFeatures.on(f)).isTrue();
            // What the hardware is not is said by the row of a model alone.
            for (F f : AidlFeatures.MODEL_HARDWARE) assertWithMessage("%s on '%s'", f, m).that(AidlFeatures.on(f)).isTrue();
        }
    }

    @Test public void aCallOfWhatIsNotOnIsRefused() throws Exception {
        for (String m : new String[] {"G0130", "G0148"}) {
            unit(m, m.equals("G0130") ? g0130 : g0148);
            for (F f : F.values()) {
                if (AidlFeatures.on(f)) AidlFeatures.require(f, "a call");
                else assertThrows(m + " " + f, NotOnHbException.class, () -> AidlFeatures.require(f, "a call"));
            }
        }
    }

    // ------------------------------------------------------------------ the keys of the list
    /** The states with one key of the list of the Z9X HB changed. */
    private Map<F, State> with(String key, String is, String becomes) {
        String was = key + "\" value=\"" + is + "\"";
        assertThat(g0130).contains(was);
        fresh();
        AidlFeatures.apply(g0130.replace(was, key + "\" value=\"" + becomes + "\""));
        return states();
    }

    @Test public void eachKeySwitchesItsOwnFeatureOff() {
        AidlFeatures.apply(g0130);
        Map<F, State> stock = states();
        assertThat(with("support_kst_adjust_type", "2", "0")).isEqualTo(without(stock, AUTO_KEYSTONE, MOVE_AK));
        assertThat(with("support_optical_zoom", "true", "false")).isEqualTo(without(stock, OPTICAL_ZOOM));
        assertThat(with("support_screen_zoom", "0", "1")).isEqualTo(without(stock, F.DIGITAL_ZOOM, ZOOM_SHIFT));
        Map<F, State> noGame = with("display_gamemode_version", "3", "0");
        for (F f : F.values()) {
            if (f == GAME_MODE || f == F.GAME_BAR) assertWithMessage("" + f).that(noGame.get(f)).isEqualTo(State.OFF);
            else if (!f.name().startsWith("GAME_")) assertWithMessage("" + f).that(noGame.get(f)).isEqualTo(stock.get(f));
        }
        assertThat(with("support_Adaptived_AK", "5", "0")).isEqualTo(without(stock, CURTAIN_FIT, OBSTACLE_AVOID));
        fresh();
        AidlFeatures.apply(g0130.replace("<feature key=\"support_brightness_boost\"", "<feature key=\"support_wired_headphone\" value=\"false\"/><feature key=\"support_brightness_boost\""));
        assertThat(states()).isEqualTo(without(stock, WIRED_HEADPHONE));
        fresh();
        AidlFeatures.apply(g0130.replace("<feature key=\"support_brightness_boost\"", "<feature key=\"support_hfr\" value=\"false\"/><feature key=\"support_brightness_boost\""));
        assertThat(states()).isEqualTo(without(stock, F.GAME_HFR));
    }

    @Test public void aListWithoutTheKeysChangesNothing() {
        Map<F, State> table = states();
        AidlFeatures.apply("<features/>");
        assertThat(states()).isEqualTo(table);
    }

    /** The keystone of the Z6X Pro was once out of everything because its base did not bend the picture. */
    @Test public void theFirstSetupTheVoiceAndTheRemoteHaveTheKeystoneOnEveryModel() {
        for (String model : new String[] {"G0147", "G0130", "G0113"}) {
            unit(model, g0130);
            for (String what : new String[] {"kst_auto", "kst_manual", "MOVE_AK"}) assertWithMessage(model + " " + what).that(Family.setupHas(what)).isTrue();
        }
    }

    /** The stock asks before the ceiling where its list has a function that does not work there. */
    @Test public void theQuestionBeforeTheCeilingIsThatOfTheUnitsOwnList() {
        String key = "unsupported_inversion_functions";
        unit("G0130", null);
        assertWithMessage("no list to be read").that(AidlFeatures.asksForCeiling()).isTrue();
        unit("G0130", g0130);
        assertWithMessage("the G0130").that(AidlFeatures.asksForCeiling()).isTrue();
        for (String all : new String[] {"1_1_1_1_1_1", "1", "10_1", ""}) {
            with(key, "1_1_1_0_1_1", all);
            assertWithMessage("'%s'", all).that(AidlFeatures.asksForCeiling()).isFalse();
        }
        with(key, "1_1_1_0_1_1", "0_1");
        assertThat(AidlFeatures.asksForCeiling()).isTrue();
        unit("G0147", "<features/>");
        assertWithMessage("a list without the key").that(AidlFeatures.asksForCeiling()).isFalse();
    }

    @Test public void onlyAListThatSaysSoCorrectsA3dPicture() {
        for (String m : MODELS) {
            unit(m, g0130);
            assertWithMessage(m).that(AidlFeatures.correctsIn3d()).isFalse();
        }
        for (String v : new String[] {"0", "1", "2", "3"}) {
            unit("G0130", g0130.replace("<feature key=\"support_3D\"", "<feature key=\"support_Trapezoid_3D\" value=\"" + v + "\"/><feature key=\"support_3D\""));
            assertWithMessage(v).that(AidlFeatures.correctsIn3d()).isEqualTo(v.equals("2") || v.equals("3"));
        }
    }
}

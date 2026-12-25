// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The lens iris and the light level (IrisRule, stock DisplayMutexManager.setDlpLumenLevel): the dynamic iris and the narrow stops hold the
 * light, the light rows say so and show no level, and the option of Lumen gives the level back at f/5.5 and f/7.0 as far as the device allows.
 */
final class IrisRuleTest {
    private static final String TEN = "\"lamp\": {\"min\": 1, \"max\": 10}", SIX = "\"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}",
            MODE = "\"picture.mode\": {\"options\": [\"ai\", \"soft\"]}";
    /** The iris of the X50 with the light level, the single iris of the RS30 Ultra, the light alone, and the option of Lumen. */
    private static final MenuProfile both = Model.made(TEN + ", " + SIX), single = Model.made(TEN + ", \"picture.iris\": {\"options\": [\"f2\", \"f3_5\", \"f5\", \"dynamic\"]}"),
            lampOnly = Model.made(TEN), opt = Model.made(TEN + ", " + SIX + ", \"picture.iris_light\": {}");

    @Test void theProfilesOfThisTestAreSound() {
        for (MenuProfile p : new MenuProfile[] {both, single, lampOnly, opt}) assertWithMessage("" + p.problems()).that(p.ok()).isTrue();
    }

    private static MenuState iris(String v) { return MenuState.builder().put(FeatureId.PICTURE_IRIS, v).build(); }

    private static String note(MenuProfile p, FeatureId f, MenuState s) {
        ProjectorFeatures.Note n = IrisRule.blocked(p, f, s);
        return n == null ? null : n.res;
    }

    @Test void aNarrowOrDynamicIrisHoldsTheLight() {
        // ---- the rule
        assertWithMessage("dynamic iris holds the light level").that(note(both, FeatureId.LAMP, iris("dynamic"))).isEqualTo("lumen_m_iris_lamp_dynamic");
        assertWithMessage("f/5.5 holds the light level").that(note(both, FeatureId.LAMP, iris("f5_5"))).isEqualTo("lumen_m_iris_lamp_held");
        assertWithMessage("f/7.0 holds the light level").that(note(both, FeatureId.LAMP, iris("f7"))).isEqualTo("lumen_m_iris_lamp_held");
        for (String free : new String[] {"f2", "f3", "f4"}) {
            assertWithMessage("the light level moves at " + free).that(note(both, FeatureId.LAMP, iris(free))).isNull();
        }
        assertWithMessage("iris not read: the slider moves (nothing invented)").that(note(both, FeatureId.LAMP, MenuState.builder().build())).isNull();
        assertWithMessage("an unknown iris value holds nothing").that(note(both, FeatureId.LAMP, iris("f9"))).isNull();
        // the single iris (RS30 Ultra G0170, stock picture_iris_ring_adjustment_athena3: 20, 35, 50, 0): f/5.0 holds the
        // light level as f/5.5 and f/7.0 do (stock setDlpLumenLevel refuses 50 and 51), f/3.5 leaves it free
        assertWithMessage("f/5.0 holds the light level").that(note(single, FeatureId.LAMP, iris("f5"))).isEqualTo("lumen_m_iris_lamp_held");
        assertWithMessage("the light level moves at f/2.0 and f/3.5")
                .that(note(single, FeatureId.LAMP, iris("f3_5")) == null && note(single, FeatureId.LAMP, iris("f2")) == null).isTrue();
        assertWithMessage("single iris: dynamic holds it").that(note(single, FeatureId.LAMP, iris("dynamic"))).isEqualTo("lumen_m_iris_lamp_dynamic");
        MenuProfile g0170 = Model.of("g0170").menu;
        assertWithMessage("g0170 iris options = the stock picture_iris_ring_adjustment_athena3 map order")
                .that(g0170.options(FeatureId.PICTURE_IRIS)).isEqualTo(Arrays.asList("f2", "f3_5", "f5", "dynamic"));
        assertWithMessage("no state yet: allowed").that(note(both, FeatureId.LAMP, null)).isNull();
        assertWithMessage("the picture brightness slider is not the light level").that(note(both, FeatureId.PQ_BRIGHTNESS, iris("dynamic"))).isNull();
        assertWithMessage("the iris row itself is never refused by the rule").that(note(both, FeatureId.PICTURE_IRIS, iris("dynamic"))).isNull();
        assertWithMessage("a model without the iris row: no iris refusal").that(note(lampOnly, FeatureId.LAMP, iris("dynamic"))).isNull();
        assertWithMessage("no profile: allowed").that(note(null, FeatureId.LAMP, iris("dynamic"))).isNull();
        assertWithMessage("heldNote for the adapters")
                .that("lumen_m_iris_lamp_dynamic".equals(IrisRule.heldNote("dynamic")) && IrisRule.heldNote("f2") == null
                        && IrisRule.heldNote(null) == null).isTrue();
    }

    @Test void noLevelIsShownWhileTheIrisHoldsTheLight() {
        // ---- the level the light rows show (TITAN tester 2026-11-30: the last level stayed on the slider under the
        // dynamic iris): none while the iris holds the light, as stock BrightFactory clears the brightness row's value
        MenuState held7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").number(FeatureId.LAMP, 7).build();
        MenuState free7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").number(FeatureId.LAMP, 7).build();
        assertWithMessage("dynamic iris: no level shown").that(IrisRule.holdsLight(both, held7) && IrisRule.shownLevel(both, held7) == null).isTrue();
        for (String h : new String[] {"f5_5", "f7"}) {
            MenuState s = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).number(FeatureId.LAMP, 4).build();
            assertWithMessage(h + ": no level shown").that(IrisRule.holdsLight(both, s) && IrisRule.shownLevel(both, s) == null).isTrue();
        }
        MenuState single5 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f5").number(FeatureId.LAMP, 3).build();
        assertWithMessage("single iris f/5.0: no level shown").that(IrisRule.shownLevel(single, single5)).isNull();
        assertWithMessage("f/2.0: the level read is shown")
                .that(!IrisRule.holdsLight(both, free7) && Integer.valueOf(7).equals(IrisRule.shownLevel(both, free7))).isTrue();
        MenuState lamp7 = MenuState.builder().number(FeatureId.LAMP, 7).build();
        assertWithMessage("iris not read: the level read is shown").that(Integer.valueOf(7)).isEqualTo(IrisRule.shownLevel(both, lamp7));
        assertWithMessage("a model without the iris row shows its level")
                .that(Integer.valueOf(7).equals(IrisRule.shownLevel(lampOnly, held7)) && !IrisRule.holdsLight(lampOnly, held7)).isTrue();
        assertWithMessage("nothing read: no level, open").that(IrisRule.shownLevel(both, null) == null && !IrisRule.holdsLight(both, null)).isTrue();
        assertWithMessage("level not read: none shown").that(IrisRule.shownLevel(both, MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").build())).isNull();
    }

    @Test void onlyTheLightRowsLookClosed() {
        // the closed look: the light rows under a holding iris, nothing else (the device's own locks stay its own)
        MenuState held7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").number(FeatureId.LAMP, 7).build();
        MenuState free7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").number(FeatureId.LAMP, 7).build();
        assertWithMessage("light row closed under the dynamic iris").that(LockedRow.locked(null, both, FeatureId.LAMP, held7)).isTrue();
        assertWithMessage("light row open at f/2.0").that(LockedRow.locked(null, both, FeatureId.LAMP, free7)).isFalse();
        assertWithMessage("the iris row and the picture brightness stay open")
                .that(!LockedRow.locked(null, both, FeatureId.PICTURE_IRIS, held7) && !LockedRow.locked(null, both, FeatureId.PQ_BRIGHTNESS, held7)).isTrue();
        assertWithMessage("no iris row: the light row stays open").that(LockedRow.locked(null, lampOnly, FeatureId.LAMP, held7)).isFalse();
    }

    @Test void theOptionOfLumenFreesTheNarrowStopsUpToTheTopOfTheDevice() {
        // ---- the option "Allow lowering brightness at F5.5 and F7" (picture.iris_light, off = stock)
        // frees the light level at f/5.5 and f/7 only, up to the device's top there; the dynamic iris and the single
        // iris' f/5.0 keep holding it
        for (String h : new String[] {"f5_5", "f7"}) {
            MenuState on = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, true)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            MenuState noTop = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, true)
                    .number(FeatureId.LAMP, 6).build();
            MenuState off = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, false)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            MenuState unread = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).number(FeatureId.LAMP, 6).build();
            assertWithMessage(h + ", option on: the light row open with its level")
                    .that(note(opt, FeatureId.LAMP, on) == null && !IrisRule.holdsLight(opt, on)
                            && Integer.valueOf(6).equals(IrisRule.shownLevel(opt, on)) && !LockedRow.locked(null, opt, FeatureId.LAMP, on)
                            && IrisRule.narrowFree(opt, on, h)).isTrue();
            assertWithMessage(h + ", option off: held as stock")
                    .that("lumen_m_iris_lamp_held".equals(note(opt, FeatureId.LAMP, off)) && IrisRule.shownLevel(opt, off) == null
                            && LockedRow.locked(null, opt, FeatureId.LAMP, off)).isTrue();
            assertWithMessage(h + ", option not read: held").that(note(opt, FeatureId.LAMP, unread)).isEqualTo("lumen_m_iris_lamp_held");
            assertWithMessage(h + ", option on but no top from the device (no laser table for this picture mode): held as stock")
                    .that("lumen_m_iris_lamp_held".equals(note(opt, FeatureId.LAMP, noTop)) && !IrisRule.narrowFree(opt, noTop, h)).isTrue();
            assertWithMessage(h + ": a profile without the option row holds it").that(note(both, FeatureId.LAMP, on)).isEqualTo("lumen_m_iris_lamp_held");
        }
    }

    @Test void theOptionFreesNeitherTheDynamicNorTheSingleIris() {
        MenuState dynOn = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .top(FeatureId.LAMP, 7).build();
        assertWithMessage("the dynamic iris holds the light with the option on")
                .that("lumen_m_iris_lamp_dynamic".equals(note(opt, FeatureId.LAMP, dynOn)) && !IrisRule.narrowFree(opt, dynOn, "dynamic")).isTrue();
        MenuProfile singleOpt = Model.made(TEN + ", \"picture.iris\": {\"options\": [\"f2\", \"f3_5\", \"f5\", \"dynamic\"]}, \"picture.iris_light\": {}");
        MenuState f5On = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f5").on(FeatureId.PICTURE_IRIS_LIGHT, true).build();
        assertWithMessage("the single iris' f/5.0 stays held").that(note(singleOpt, FeatureId.LAMP, f5On)).isEqualTo("lumen_m_iris_lamp_held");
        assertWithMessage("no profile or state: not free").that(!IrisRule.narrowFree(null, f5On, "f5_5") && !IrisRule.narrowFree(opt, null, "f5_5")).isTrue();
    }

    @Test void theSliderEndsAtTheTopOfTheDevice() {
        // the top level a slider takes: the device's top (never above the stock light), else the profile's max
        MenuState f5On = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f5").on(FeatureId.PICTURE_IRIS_LIGHT, true).build();
        MenuState top7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f7").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
        assertWithMessage("the device's top: 7").that(IrisRule.lampTop(top7, 1, 10) == 7 && Integer.valueOf(7).equals(top7.top(FeatureId.LAMP))).isTrue();
        assertWithMessage("no top: the profile's max").that(IrisRule.lampTop(f5On, 1, 10) == 10 && IrisRule.lampTop(null, 1, 10) == 10).isTrue();
        assertWithMessage("a top within min..max")
                .that(IrisRule.lampTop(MenuState.builder().top(FeatureId.LAMP, 12).build(), 1, 10) == 10
                        && IrisRule.lampTop(MenuState.builder().top(FeatureId.LAMP, 0).build(), 1, 10) == 1).isTrue();
        assertWithMessage("Boost past the end only where the end is the profile's top, never past the device's 7")
                .that(!IrisRule.boostPastEnd(top7, 1, 10) && IrisRule.boostPastEnd(f5On, 1, 10) && IrisRule.boostPastEnd(null, 1, 10)
                        && IrisRule.boostPastEnd(MenuState.builder().top(FeatureId.LAMP, 10).build(), 1, 10)).isTrue();
        MenuState kept = top7.with(MenuState.builder().put(FeatureId.PICTURE_IRIS_LIGHT, "on").build());
        MenuState opened = top7.with(MenuState.builder().put(FeatureId.PICTURE_IRIS, "f4").number(FeatureId.LAMP, 4).build());
        MenuState narrowed = opened.with(MenuState.builder().number(FeatureId.LAMP, 5).top(FeatureId.LAMP, 8).build());
        assertWithMessage("a live part keeps the top, a new light level brings its own top (none = the max) " + opened)
                .that(Integer.valueOf(7).equals(kept.top(FeatureId.LAMP)) && opened.top(FeatureId.LAMP) == null
                        && Integer.valueOf(8).equals(narrowed.top(FeatureId.LAMP))).isTrue();
    }

    @Test void theIrisStandsBeforeThePictureMode() {
        // ---- the place: first row of the picture page, before the picture mode (stock image page)
        MenuProfile pic = Model.made(TEN + ", " + MODE + ", " + SIX);
        List<FeatureId> rows = MenuSpec.of(pic).rowsOf(MenuSpec.PICTURE);
        assertWithMessage("the iris is the first picture row, the mode follows " + rows)
                .that(rows.size() > 1 && rows.get(0) == FeatureId.PICTURE_IRIS && rows.get(1) == FeatureId.PICTURE_MODE).isTrue();
        MenuSpec ps = MenuSpec.of(pic);
        boolean inTileRows = false;
        for (List<MenuSpec.Tile> r : ps.rows) for (MenuSpec.Tile t : r) inTileRows |= t.id.equals(FeatureId.PICTURE_IRIS.id);
        assertWithMessage("the iris has no tile in the tile rows, its slider tile sits right under the brightness slider (x50-iris-quick)")
                .that(!inTileRows && ps.sliders.size() == 2 && ps.sliders.get(0).feature == FeatureId.LAMP
                        && ps.sliders.get(1).feature == FeatureId.PICTURE_IRIS && MenuSpec.SLIDER.equals(ps.sliders.get(1).size)).isTrue();
    }

    @Test void theIrisOfTheX50Ultra() {
        // ---- the X50 Ultra profile: the stock tree map, in its order
        MenuProfile u = Model.of("g0111").menu;
        assertWithMessage("g0111 iris options = the stock picture_iris_ring_adjustment_diana map order")
                .that(u.options(FeatureId.PICTURE_IRIS)).isEqualTo(Arrays.asList("dynamic", "f2", "f3", "f4", "f5_5", "f7"));
        // its stock image page (sections.picture): the light level, the iris right under it, then the mode
        List<FeatureId> ur = MenuSpec.of(u).rowsOf(MenuSpec.PICTURE);
        assertWithMessage("g0111: the light level, then the iris, the option under it, then the mode " + ur)
                .that(ur.size() > 3 && ur.get(0) == FeatureId.LAMP && ur.get(1) == FeatureId.PICTURE_IRIS && ur.get(2) == FeatureId.PICTURE_IRIS_LIGHT
                        && ur.get(3) == FeatureId.PICTURE_MODE).isTrue();
        MenuProfile pico = Model.made(TEN + ", " + MODE + ", " + SIX + ", \"picture.iris_light\": {}");
        List<FeatureId> ro = MenuSpec.of(pico).rowsOf(MenuSpec.PICTURE);
        assertWithMessage("the option sits right under the iris " + ro)
                .that(ro.size() > 2 && ro.get(0) == FeatureId.PICTURE_IRIS && ro.get(1) == FeatureId.PICTURE_IRIS_LIGHT
                        && ro.get(2) == FeatureId.PICTURE_MODE).isTrue();
    }

    @Test void everyStopHasItsNumber() {
        Map<String, String> texts = Strings.of("values");
        String[][] stops = {{"f2", "f/2.0"}, {"f3", "f/3.0"}, {"f4", "f/4.0"}, {"f5_5", "f/5.5"}, {"f7", "f/7.0"}, {"f3_5", "f/3.5"}, {"f5", "f/5.0"}};
        for (String[] f : stops) assertWithMessage("the name of " + f[0]).that(f[1]).isEqualTo(texts.get("lumen_m_iris_" + f[0]));
    }
}

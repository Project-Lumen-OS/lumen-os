// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * How a profile becomes a menu (MenuProfile, MenuSpec), with made-up profiles: a broken one gives no menu at all, and the order of the stock
 * moves rows and nothing else. The menus of the models: MenuOfModelsTest.
 */
final class MenuSpecTest {
    /** Broken in one way each: a file that cannot be right shows nothing, so that no row does something else than it says. */
    @Test void aBrokenProfileShowsNoMenu() {
        String[] bad = {
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"lamp\": {\"min\": 1, \"max\": 10}, \"eye\": {\"options\": [\"off\",\"on\"]}, \"lens.warp\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}}, \"hints\": {\"picture.mode\": \"picture_mode\"}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"boost\": {\"level\": 11}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"picture.mode\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"on\",\"off\"]}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"game_menu\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"vrr\", \"lat\"], \"themes\": [], \"cec_detect\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"picture.mode\": {\"options\": []}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "{\"schema\": 2}",
                // a later row of a page without its page (MenuSpec.pageOf reads every row of a group)
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, \"picture.cc.lightness\": {\"min\": 0, \"max\": 100}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                // a row of a page without its page (picture.wb2.red_gain needs picture.wb2, which needs picture.wb)
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, \"picture.wb2\": {}, \"picture.wb2.red_gain\": {\"min\": 0, \"max\": 100}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}",
                "not json",
                // game_menu.sound: a prefix of off surround story clarity balanced, at least three, only with snd
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\", \"snd\"], \"sound\": [\"off\", \"story\", \"surround\"], \"themes\": [], \"cec_detect\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\", \"snd\"], \"sound\": [\"off\", \"surround\"], \"themes\": [], \"cec_detect\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\"], \"sound\": [\"off\", \"surround\", \"story\"], \"themes\": [], \"cec_detect\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\", \"snd\"], \"sound\": [\"off\", \"surround\", \"story\", \"balanced\"], \"themes\": [], \"cec_detect\": false}}",
                "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\", \"snd\"], \"sound\": [\"off\", \"surround\", \"story\", \"clarity\", \"balanced\", \"loud\"], \"themes\": [], \"cec_detect\": false}}",
        };
        for (String b : bad) {
            MenuProfile p = MenuProfile.parse(b);
            assertWithMessage("broken profile accepted: " + b).that(p.ok()).isFalse();
            assertWithMessage("broken profile still has features: " + b).that(!p.has(FeatureId.EYE) && p.features().isEmpty() && !p.game().on).isTrue();
            assertWithMessage("broken profile still has a hint picture: " + b)
                    .that(p.hint(FeatureId.PICTURE_MODE) == null && p.hint(FeatureId.EYE) == null && p.hints().isEmpty()).isTrue();
            assertWithMessage("broken profile still gives parameters: " + b)
                    .that(p.number(FeatureId.LAMP, "max", -7) == -7 && p.options(FeatureId.EYE).isEmpty()).isTrue();
            MenuSpec m = MenuSpec.of(p);
            assertWithMessage("broken profile has a menu: " + b).that(m.sections.isEmpty() && m.rows.isEmpty()).isTrue();
        }
    }

    /** The sharpness of some stocks ends earlier than the three other sliders of its row. */
    @Test void theSharpnessMayHaveAnEndOfItsOwn() {
        String row = "\"picture.pq\": {\"items\": [\"contrast\", \"sharpness\"], \"min\": 0, \"max\": 100%s}";
        MenuProfile own = Model.made(String.format(row, ", \"sharpness_max\": 20")), one = Model.made(String.format(row, ""));
        assertThat(own.problems()).isEmpty();
        assertThat(own.max(FeatureId.PQ_SHARPNESS, 7)).isEqualTo(20);
        assertThat(own.max(FeatureId.PQ_CONTRAST, 7)).isEqualTo(100);
        assertThat(one.max(FeatureId.PQ_SHARPNESS, 7)).isEqualTo(100);
        assertThat(one.max(FeatureId.LAMP, 7)).isEqualTo(7);
        for (String wrong : new String[] {"0", "100", "\"20\""}) assertWithMessage(wrong).that(Model.made(String.format(row, ", \"sharpness_max\": " + wrong)).ok()).isFalse();
        assertThat(Model.made("\"picture.cc\": {}, \"picture.cc.hue\": {\"min\": 0, \"max\": 100, \"sharpness_max\": 20}").ok()).isFalse();
    }

    /** The line under Same contrast and DBLE everywhere, which some vendors let hold DBLE in more than SDR and HDR10. */
    @Test void theOptionSaysWhereItHoldsDble() {
        String row = "\"picture.keep_contrast\": {%s}";
        assertThat(Model.made(String.format(row, "\"dble\": \"every_format\"")).dbleInEveryFormat()).isTrue();
        assertThat(Model.made(String.format(row, "")).problems()).isEmpty();
        assertThat(Model.made(String.format(row, "")).dbleInEveryFormat()).isFalse();
        for (String wrong : new String[] {"\"sdr\"", "true"}) assertWithMessage(wrong).that(Model.made(String.format(row, "\"dble\": " + wrong)).ok()).isFalse();
        assertThat(Model.made("\"picture.dynamic_black\": {\"dble\": \"every_format\"}").ok()).isFalse();
    }

    @Test void theGameSoundIsNamedByTheModelOrTheUsualThree() {
        String gs = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": true, \"items\": [\"lat\", \"snd\"], %s\"themes\": [], \"cec_detect\": false}}";
        MenuProfile g3 = MenuProfile.parse(String.format(gs, ""));
        assertWithMessage("game sound default: off surround story")
                .that(g3.ok() && g3.game().sounds.equals(Arrays.asList("off", "surround", "story")) && !g3.game().soundsNamed).isTrue();
        MenuProfile g5 = MenuProfile.parse(String.format(gs, "\"sound\": [\"off\", \"surround\", \"story\", \"clarity\", \"balanced\"], "));
        assertWithMessage("game sound: five named values").that(g5.ok() && g5.game().sounds.size() == 5 && g5.game().soundsNamed).isTrue();
    }

    @Test void vrrOnlyAtTheTopSpeedNeedsBothRows() {
        // game_menu.vrr_top_speed (the RS30's support_vrr_only_at_top_speed): a boolean, only with the vrr and lat items
        String gv = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": %s, \"items\": [%s], \"themes\": [], \"cec_detect\": false%s}}";
        MenuProfile v0 = MenuProfile.parse(String.format(gv, "true", "\"lat\", \"vrr\"", ""));
        assertWithMessage("vrr_top_speed: off without the key").that(v0.ok() && !v0.game().vrrTopSpeed).isTrue();
        MenuProfile v1 = MenuProfile.parse(String.format(gv, "true", "\"lat\", \"vrr\"", ", \"vrr_top_speed\": true"));
        assertWithMessage("vrr_top_speed: true read").that(v1.ok() && v1.game().vrrTopSpeed).isTrue();
        MenuProfile v2 = MenuProfile.parse(String.format(gv, "true", "\"lat\", \"vrr\"", ", \"vrr_top_speed\": false"));
        assertWithMessage("vrr_top_speed: false read").that(v2.ok() && !v2.game().vrrTopSpeed).isTrue();
        MenuProfile v3 = MenuProfile.parse(String.format(gv, "true", "\"lat\", \"vrr\"", ", \"vrr_top_speed\": true")
                .replace("\"features\": {}", "\"features\": {\"no.such\": {}}"));
        assertWithMessage("vrr_top_speed: none on a broken profile").that(!v3.ok() && !v3.game().vrrTopSpeed).isTrue();
        for (String[] b : new String[][] {{"\"lat\", \"vrr\"", ", \"vrr_top_speed\": 1"}, {"\"lat\", \"vrr\"", ", \"vrr_top_speed\": \"true\""},
                {"\"lat\"", ", \"vrr_top_speed\": true"}, {"\"vrr\"", ", \"vrr_top_speed\": true"}}) {
            MenuProfile vb = MenuProfile.parse(String.format(gv, "true", b[0], b[1]));
            assertWithMessage("vrr_top_speed refused: " + b[0] + b[1]).that(!vb.ok() && !vb.game().vrrTopSpeed).isTrue();
        }
    }

    @Test void anEmptyProfileHasNoTileAndNoPage() {
        // an empty but valid profile: only the gear (All settings with nothing but itself)
        MenuProfile empty = MenuProfile.parse("{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        assertWithMessage("empty profile invalid " + empty.problems()).that(empty.ok()).isTrue();
        MenuSpec me = MenuSpec.of(empty);
        assertWithMessage("empty profile shows more than the gear").that(me.rows.isEmpty() && me.sliders.isEmpty() && me.sections.isEmpty()).isTrue();
        assertWithMessage("Boost without the feature").that(me.boostLevel() == -1).isTrue();
    }

    @Test void aRowHasATileOrStandsInThePopup() {
        // a section whose rows all have tiles of their own: no section tile (an empty popup), All settings keeps it
        MenuSpec tiled = MenuSpec.of(MenuProfile.parse("{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"keystone.ak_now\": {}, \"zoom\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"));
        assertWithMessage("tiled-only section: tile or All settings wrong " + MenuOfModelsTest.cardIds(tiled) + " " + tiled.allSettings)
                .that(tiled.hasSection("keystone") && !tiled.popups.containsKey("keystone") && !tiled.hasTile("keystone")
                        && tiled.hasTile("keystone.ak_now") && tiled.hasTile("zoom") && tiled.allSettings.contains("keystone")).isTrue();
        // both zoom candidates: the slot shows the first, so the second stays a popup row (reached once)
        MenuSpec both = MenuSpec.of(MenuProfile.parse("{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"keystone.manual\": {}, \"zoom\": {}, \"zoom.digital\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}"));
        assertWithMessage("both zoom candidates: popup " + both.popupRowsOf("keystone"))
                .that(both.popupRowsOf("keystone")).isEqualTo(Arrays.asList(FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM_DIGITAL));
        reachedOnce("both zoom candidates", both);
    }

    @Test void aPageWithoutRowsIsNoPage() {
        // a page whose rows the profile lacks is no page, and its row is gone from its section or page
        MenuProfile bare = MenuProfile.parse("{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, \"picture.wb\": {}, \"picture.wb2\": {}, \"picture.cc\": {}, \"picture.cc.hue\": {\"min\": 0, \"max\": 100}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        MenuSpec bs = MenuSpec.of(bare);
        assertWithMessage("a page without rows: no page, no row for it")
                .that(bare.ok() && !bs.pages.containsKey(FeatureId.PICTURE_WB2) && !bs.pages.containsKey(FeatureId.PICTURE_WB)
                        && !bs.rowsOf(MenuSpec.PICTURE).contains(FeatureId.PICTURE_WB) && bs.rowsOf(MenuSpec.PICTURE).contains(FeatureId.PICTURE_CC)
                        && bs.pageRowsOf(FeatureId.PICTURE_CC).equals(Collections.singletonList(FeatureId.PICTURE_CC_HUE))).isTrue();
    }

    @Test void theIrisStepsInTheOrderOfTheStock() {
        // x50-iris-quick: the stock iris orders (X50 and TITAN dynamic first, RS30 dynamic last) give each option its
        // own step, a choice of one option is no slider tile, a profile without the iris has the brightness slider only
        String irisHead = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"lamp\": {\"min\": 1, \"max\": 10}";
        String irisTail = "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        MenuSpec diana = MenuSpec.of(MenuProfile.parse(irisHead + ", \"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}" + irisTail));
        MenuSpec athena = MenuSpec.of(MenuProfile.parse(irisHead + ", \"picture.iris\": {\"options\": [\"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\", \"dynamic\"]}" + irisTail));
        MenuSpec noIris = MenuSpec.of(MenuProfile.parse(irisHead + irisTail));
        List<String> dOpts = diana.profile.options(FeatureId.PICTURE_IRIS), aOpts = athena.profile.options(FeatureId.PICTURE_IRIS);
        assertWithMessage("iris slider: right under the brightness slider " + diana.sliders)
                .that(diana.sliders.size() == 2 && diana.sliders.get(0).feature == FeatureId.LAMP
                        && diana.sliders.get(1).feature == FeatureId.PICTURE_IRIS).isTrue();
        assertWithMessage("iris slider: the steps follow each stock order")
                .that(Integer.valueOf(0).equals(MenuSpec.sliderStep(dOpts, "dynamic")) && Integer.valueOf(5).equals(MenuSpec.sliderStep(dOpts, "f7"))
                        && Integer.valueOf(5).equals(MenuSpec.sliderStep(aOpts, "dynamic")) && Integer.valueOf(0).equals(MenuSpec.sliderStep(aOpts, "f2"))
                        && "f5_5".equals(MenuSpec.sliderToken(dOpts, 4)) && "f7".equals(MenuSpec.sliderToken(aOpts, 4))).isTrue();
        assertWithMessage("iris slider: six stock steps").that(diana.sliderRange(FeatureId.PICTURE_IRIS)).isEqualTo(new int[]{0, 5});
        assertWithMessage("no iris in the profile: the brightness slider only")
                .that(noIris.sliders.size() == 1 && noIris.sliders.get(0).feature == FeatureId.LAMP && !noIris.hasTile("picture.iris")).isTrue();
        assertWithMessage("only the registered features are slider tiles")
                .that(!MenuSpec.isSliderTile("picture.mode") && !MenuSpec.isSliderTile("picture") && MenuSpec.isSliderTile("lamp")).isTrue();
    }

    @Test void theOrderAndTheFactoryValueOfAChoice() {
        // the key itself
        String head = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {";
        String tail = "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        MenuProfile on = MenuProfile.parse(head + "\"picture.memc\": {\"options\": [\"off\", \"low\"], \"ordered\": true}, "
                + "\"picture.gamut\": {\"options\": [\"native\", \"p3\"]}" + tail);
        assertWithMessage("ordered: read " + on.problems())
                .that(on.ok() && on.ordered(FeatureId.PICTURE_MEMC) && !on.wraps(FeatureId.PICTURE_MEMC) && !on.ordered(FeatureId.PICTURE_GAMUT)
                        && on.wraps(FeatureId.PICTURE_GAMUT)).isTrue();
        assertWithMessage("ordered: a choice the model lacks neither stops nor goes round")
                .that(!on.wraps(FeatureId.PICTURE_MODE) && !on.ordered(FeatureId.PICTURE_MODE)).isTrue();
        // the factory option of a choice (menu.json "stock", MenuProfile.stockOption: the RS30 eye mode its stock keeps
        // without a row, 2026-12-04)
        MenuProfile fac = MenuProfile.parse(head + "\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"], \"ordered\": true, \"stock\": \"rest\"}, "
                + "\"picture.memc\": {\"options\": [\"off\", \"low\"]}" + tail);
        assertWithMessage("stock: read " + fac.problems())
                .that(fac.ok() && "rest".equals(fac.stockOption(FeatureId.EYE)) && fac.stockOption(FeatureId.PICTURE_MEMC) == null
                        && fac.stockOption(FeatureId.PICTURE_MODE) == null).isTrue();
        for (String bad : new String[]{"\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"], \"stock\": \"full\"}",
                "\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"], \"stock\": 1}",
                "\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"], \"stock\": [\"rest\"]}",
                "\"lamp\": {\"min\": 1, \"max\": 10, \"stock\": \"1\"}"}) {
            MenuProfile b = MenuProfile.parse(head + bad + tail);
            assertWithMessage("stock: refused " + bad).that(!b.ok() && b.stockOption(FeatureId.EYE) == null && b.stockOption(FeatureId.LAMP) == null).isTrue();
        }
        for (String bad : new String[]{"\"picture.memc\": {\"options\": [\"off\", \"low\"], \"ordered\": false}",
                "\"picture.memc\": {\"options\": [\"off\", \"low\"], \"ordered\": \"true\"}",
                "\"picture.memc\": {\"options\": [\"off\", \"low\"], \"ordered\": 1}",
                "\"lamp\": {\"min\": 1, \"max\": 10, \"ordered\": true}"}) {
            MenuProfile b = MenuProfile.parse(head + bad + tail);
            assertWithMessage("ordered: refused " + bad).that(!b.ok() && !b.ordered(FeatureId.PICTURE_MEMC)).isTrue();
        }
    }

    @Test void theHotspotRowsComeTogetherOrNotAtAll() {
        String head = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, ";
        String rows = "\"network.wifi\": {}, \"network.hotspot\": {\"name\": \"Lumen X\", \"iface\": \"ap0\"}, \"network.hotspot_name\": {}, "
                + "\"network.hotspot_password\": {}, \"network.hotspot_reset\": {}";
        String tail = "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        MenuProfile good = MenuProfile.parse(head + "\"network\": {}, " + rows + tail);
        assertWithMessage("hotspot: its rows with the connection and the tile are a profile " + good.problems())
                .that(good.ok() && MenuSpec.of(good).hasSection(MenuSpec.NETWORK)).isTrue();
        assertWithMessage("hotspot: the rows without the network tile are refused").that(MenuProfile.parse(head + rows + tail).ok()).isFalse();
        MenuProfile alone = MenuProfile.parse(head + "\"network\": {}, \"network.wifi\": {}" + tail);
        assertWithMessage("hotspot: the connection alone is a page of All settings " + alone.problems())
                .that(alone.ok() && MenuSpec.of(alone).allSettings.contains(MenuSpec.NETWORK)).isTrue();
        assertWithMessage("hotspot: the rows without the connection above them are refused")
                .that(MenuProfile.parse(head + "\"network\": {}, " + rows.replace("\"network.wifi\": {}, ", "") + tail).ok()).isFalse();
        assertWithMessage("hotspot: three of its four rows are refused")
                .that(MenuProfile.parse(head + "\"network\": {}, " + rows.replace(", \"network.hotspot_reset\": {}", "") + tail).ok()).isFalse();
        assertWithMessage("hotspot: an iface without its number is refused")
                .that(MenuProfile.parse(head + "\"network\": {}, " + rows.replace("\"iface\": \"ap0\"", "\"iface\": \"ap\"") + tail).ok()).isFalse();
        assertWithMessage("hotspot: no default name is refused")
                .that(MenuProfile.parse(head + "\"network\": {}, " + rows.replace("\"name\": \"Lumen X\", ", "") + tail).ok()).isFalse();
        assertWithMessage("hotspot: a default name over 32 bytes is refused")
                .that(MenuProfile.parse(head + "\"network\": {}, " + rows.replace("Lumen X", "x".repeat(33)) + tail).ok()).isFalse();
        assertWithMessage("hotspot: a name on another feature is refused")
                .that(MenuProfile.parse(head + "\"network\": {\"name\": \"x\"}, " + rows + tail).ok()).isFalse();
    }

    /**
     * (6) sections: a section in its model's stock order. Broken orders give no menu (fail closed), a row the profile
     * lacks is skipped, a line never opens a page or popup, and the order changes nothing but the order.
     */
    @Test void theOrderOfTheStockMovesRowsAndNothingElse() {
        String base = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, "
                + "\"keystone.ak_now\": {}, \"keystone.manual\": {}, \"keystone.on_power\": {}, \"keystone.restore\": {}}, "
                + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}%s}";
        String ok = ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.on_power\", \"keystone.ak_now\"]}, "
                + "{\"header\": \"line\", \"rows\": [\"keystone.rotation\", \"keystone.manual\"]}, {\"header\": \"more\", \"rows\": [\"keystone.restore\"]}]}}";
        MenuProfile p = MenuProfile.parse(String.format(base, ok));
        assertWithMessage("stock order: a valid order refused " + p.problems()).that(p.ok()).isTrue();
        MenuSpec m = MenuSpec.of(p);
        assertWithMessage("stock order: rows in the profile's order, absent rotation skipped " + m.rowsOf(MenuSpec.KEYSTONE))
                .that(m.rowsOf(MenuSpec.KEYSTONE)).isEqualTo(Arrays.asList(FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.KEYSTONE_RESTORE));
        List<MenuSpec.Group> gs = m.sections.get(MenuSpec.KEYSTONE);
        assertWithMessage("stock order: the groups and headers of the profile")
                .that(gs.size() == 3 && gs.get(0).header == null && MenuSpec.LINE.equals(gs.get(1).header) && "more".equals(gs.get(2).header)).isTrue();
        assertWithMessage("stock order: its source").that("t".equals(p.orderSource(MenuSpec.KEYSTONE)) && p.orderSource(MenuSpec.PICTURE) == null).isTrue();
        // the popup leaves out Auto keystone now (its tile): the line stays between power-on and manual
        assertWithMessage("stock order: the popup keeps the line between two groups").that(m.popups.get(MenuSpec.KEYSTONE).get(1).header).isNotNull();
        // a first group of tile rows only: in the popup the line would open it, so it is no line there
        String tileFirst = ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\"]}, "
                + "{\"header\": \"line\", \"rows\": [\"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}";
        MenuSpec tf = MenuSpec.of(MenuProfile.parse(String.format(base, tileFirst)));
        assertWithMessage("stock order: a line never opens the popup")
                .that(MenuSpec.LINE.equals(tf.sections.get(MenuSpec.KEYSTONE).get(1).header) && tf.popups.get(MenuSpec.KEYSTONE).size() == 1
                        && tf.popups.get(MenuSpec.KEYSTONE).get(0).header == null).isTrue();
        // without an order: the table's own (rows in table order, the table's headers)
        MenuSpec plain = MenuSpec.of(MenuProfile.parse(String.format(base, "")));
        assertWithMessage("stock order: none = the table's order")
                .that(plain.rowsOf(MenuSpec.KEYSTONE)).isEqualTo(Arrays.asList(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_RESTORE));
        assertWithMessage("stock order: the order moves rows only (same rows, same card)")
                .that(new HashSet<>(plain.rowsOf(MenuSpec.KEYSTONE)).equals(new HashSet<>(m.rowsOf(MenuSpec.KEYSTONE)))
                        && plain.cardRows(s -> true).toString().equals(m.cardRows(s -> true).toString())).isTrue();
        // the table's groups where a profile gives none: obstacle before curtain, the angles under More
        String wide = base.replace("\"keystone.restore\": {}}", "\"keystone.restore\": {}, \"keystone.obstacle\": {}, "
                + "\"keystone.curtain\": {}, \"zoom.memory\": {}, \"keystone.angle_h\": {}}");
        MenuProfile wp = MenuProfile.parse(String.format(wide, ""));
        assertWithMessage("stock order: none = the table's groups " + wp.problems() + " " + MenuSpec.of(wp).rowsOf(MenuSpec.KEYSTONE))
                .that(wp.ok()
                        && MenuSpec.of(wp).rowsOf(MenuSpec.KEYSTONE).equals(Arrays.asList(FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM_MEMORY, FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_OBSTACLE, FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_RESTORE, FeatureId.KEYSTONE_ANGLE_H))).isTrue();
        String[] broken = {
                ", \"sections\": {\"lens\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.manual\"]}]}}",                       // no such section
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\"]}]}}", // restore has no place
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\", \"eye\"]}]}}", // an Eye protection row (focus rows may stand here: MenuSpec.MOVABLE)
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\", \"keystone.ak_now\"]}]}}", // twice
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"header\": \"line\", \"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}", // a line opens it
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"header\": \"lens\", \"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}", // unknown header
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}, {\"header\": \"more\", \"rows\": []}]}}", // empty group
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\", \"keystone.warp\"]}]}}", // unknown row
                ", \"sections\": {\"keystone\": {\"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}", // no stock source
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": []}}",                                                     // no groups
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"order\": [], \"groups\": [{\"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}", // unknown key
                ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"title\": \"more\", \"rows\": [\"keystone.ak_now\", \"keystone.manual\", \"keystone.on_power\", \"keystone.restore\"]}]}}", // unknown group key
                ", \"sections\": [\"keystone\"]",                                                                                            // not an object
        };
        for (String b : broken) {
            MenuProfile bp = MenuProfile.parse(String.format(base, b));
            assertWithMessage("stock order: broken order accepted " + b).that(!bp.ok() && MenuSpec.of(bp).sections.isEmpty()).isTrue();
        }
    }

    /**
     * x50-picture-stock: a section order may hold the model's own stock sub page ({"page": id, "groups": [...]}, the
     * picture settings page) and the light level on the Picture page (MenuSpec.alsoIn); the page row stands in the
     * section, its rows open behind it with their headers, and every malformed page is refused (fail closed).
     */
    @Test void aSectionMayHoldThePageOfTheStock() {
        String base = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"eye\": {\"options\": [\"off\",\"on\"]}, "
                + "\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.mode\": {\"options\": [\"ai\", \"sport\"]}, \"picture.settings\": {}, "
                + "\"picture.dynamic_black\": {}, \"picture.black_tuning\": {\"min\": -40, \"max\": 40}, \"picture.reset\": {}%s}, "
                + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}%s}";
        String page = "{\"page\": \"picture.settings\", \"groups\": [{\"header\": \"contrast\", \"rows\": [\"picture.dynamic_black\", "
                + "\"picture.black_tuning\"]}, {\"header\": \"image_more\", \"rows\": [\"picture.reset\"]}]}";
        String ok = ", \"sections\": {\"picture\": {\"stock\": \"t\", \"groups\": [{\"header\": \"projector_brightness\", \"rows\": [\"lamp\"]}, "
                + "{\"header\": \"image\", \"rows\": [\"picture.mode\", " + page + "]}]}}";
        MenuProfile p = MenuProfile.parse(String.format(base, "", ok));
        assertWithMessage("stock page: a valid page refused " + p.problems()).that(p.ok()).isTrue();
        MenuSpec m = MenuSpec.of(p);
        assertWithMessage("stock page: the light level, the mode, the page row " + m.rowsOf(MenuSpec.PICTURE))
                .that(m.rowsOf(MenuSpec.PICTURE)).isEqualTo(Arrays.asList(FeatureId.LAMP, FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS));
        List<MenuSpec.Group> pg = m.pages.get(FeatureId.PICTURE_SETTINGS);
        assertWithMessage("stock page: its groups and headers " + pg)
                .that(pg != null && pg.size() == 2 && "contrast".equals(pg.get(0).header) && "image_more".equals(pg.get(1).header)
                        && pg.get(0).rows.equals(Arrays.asList(FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING))
                        && pg.get(1).rows.equals(Collections.singletonList(FeatureId.PICTURE_RESET))).isTrue();
        assertWithMessage("stock page: the light bar keeps its slider").that(m.rowsOf(MenuSpec.LAMP).contains(FeatureId.LAMP)).isTrue();
        assertWithMessage("stock page: only the light level may stand on the Picture page too")
                .that(MenuSpec.alsoIn(MenuSpec.PICTURE, FeatureId.LAMP) && !MenuSpec.alsoIn(MenuSpec.KEYSTONE, FeatureId.LAMP)
                        && !MenuSpec.alsoIn(MenuSpec.PICTURE, FeatureId.BOOST) && !MenuSpec.alsoIn(MenuSpec.PICTURE, FeatureId.EYE)).isTrue();
        assertWithMessage("stock page: table pages").that(!MenuSpec.isTablePage(FeatureId.PICTURE_SETTINGS) && MenuSpec.isTablePage(FeatureId.PICTURE_WB)).isTrue();
        // without its page row the page has no place: the profile says so
        MenuProfile none = MenuProfile.parse(String.format(base, "", ""));
        assertWithMessage("stock page: a profile page without its rows in sections accepted").that(none.ok()).isFalse();
        String[] broken = {
                ok.replace(page, page.replace("\"picture.reset\"]}]}", "\"picture.reset\", {\"page\": \"picture.settings\", \"groups\": []}]}]}")), // nested: the only profile page twice
                ok.replace("\"page\": \"picture.settings\"", "\"page\": \"picture.wb\""),                  // a fixed page of the table
                ok.replace("\"page\": \"picture.settings\"", "\"page\": \"picture.mode\""),                // not a page
                ok.replace("\"page\": \"picture.settings\"", "\"page\": \"picture.nothing\""),             // unknown
                ok.replace("{\"page\": \"picture.settings\", ", "{\"page\": \"picture.settings\", \"title\": 1, "), // unknown page key
                ok.replace(", \"groups\": [{\"header\": \"contrast\"", ", \"groups\": [{\"header\": \"keystone\""), // unknown header
                ok.replace("\"rows\": [\"lamp\"]", "\"rows\": [\"lamp\", \"eye\"]"),                     // a row of another section
                ok.replace("\"picture.black_tuning\"]}", "\"picture.black_tuning\", \"picture.mode\"]}"),  // a row twice
        };
        for (String b : broken) {
            MenuProfile bp = MenuProfile.parse(String.format(base, "", b));
            assertWithMessage("stock page: broken page accepted " + b).that(!bp.ok() && MenuSpec.of(bp).sections.isEmpty()).isTrue();
        }
        // a fixed page of the table or a plain row as the profile's page, with no other fault in the profile
        String tablePage = String.format(base, ", \"picture.wb\": {}", ok.replace("\"page\": \"picture.settings\"", "\"page\": \"picture.wb\""));
        assertWithMessage("stock page: a fixed table page as a profile page accepted")
                .that(MenuProfile.parse(tablePage.replace("\"picture.settings\": {}, ", "")).ok()).isFalse();
        String rowPage = String.format(base, "", ok.replace("\"rows\": [\"picture.mode\", {\"page\": \"picture.settings\"", "\"rows\": [{\"page\": \"picture.mode\""));
        assertWithMessage("stock page: a plain row as a profile page accepted")
                .that(MenuProfile.parse(rowPage.replace("\"picture.settings\": {}, ", "")).ok()).isFalse();
        // the page named in sections but not a feature of the profile: its rows would vanish
        MenuProfile gone = MenuProfile.parse(String.format(base, "", ok).replace("\"picture.settings\": {}, ", ""));
        assertWithMessage("stock page: a page row without its feature accepted").that(gone.ok()).isFalse();
        // nor any of its rows: a wider layer names the page, and this projector has nothing for it
        MenuProfile nothing = MenuProfile.parse(String.format(base, "", ok).replace("\"picture.settings\": {}, ", "")
                .replace("\"picture.dynamic_black\": {}, \"picture.black_tuning\": {\"min\": -40, \"max\": 40}, \"picture.reset\": {}", "\"lamp.off\": {}"));
        assertWithMessage("stock page: a page that this projector has nothing for refused " + nothing.problems()).that(nothing.ok()).isTrue();
        assertWithMessage("stock page: what is left of the page").that(MenuSpec.of(nothing).rowsOf(MenuSpec.PICTURE)).containsExactly(FeatureId.LAMP, FeatureId.PICTURE_MODE).inOrder();
        // the light level of another section than Picture
        String keystoneLamp = ", \"sections\": {\"keystone\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"lamp\"]}]}, "
                + ok.substring(", \"sections\": {".length());
        assertWithMessage("stock page: the light level in another section accepted").that(MenuProfile.parse(String.format(base, "", keystoneLamp)).ok()).isFalse();
    }

    /** (5) every row of a section tile is reached from the card once: its own tile or the popup, never both. */
    static void reachedOnce(String dev, MenuSpec m) {
        List<FeatureId> tiles = new ArrayList<>();
        List<String> sectionTiles = new ArrayList<>();
        if (m.hasSection(MenuSpec.GENERAL)) sectionTiles.add(MenuSpec.GENERAL);        // the gear
        for (List<MenuSpec.Tile> row : m.rows) {
            for (MenuSpec.Tile t : row) {
                if (t.feature != null) tiles.add(t.feature);
                else sectionTiles.add(t.id);
            }
        }
        for (String sec : sectionTiles) {
            List<FeatureId> popup = m.popupRowsOf(sec), want = new ArrayList<>(m.rowsOf(sec));
            want.removeAll(tiles);
            want.removeIf(f -> m.moved.containsKey(f) && !sec.equals(m.moved.get(f)));   // reached through its own section's tile
            assertWithMessage(dev + ": tile " + sec + " opens an empty popup").that(popup.isEmpty()).isFalse();
            assertWithMessage(dev + ": popup " + sec + " " + popup + ", want the section without the card tiles " + want).that(popup).isEqualTo(want);
            for (FeatureId f : m.rowsOf(sec)) {
                if (m.moved.containsKey(f) && !sec.equals(m.moved.get(f))) continue;
                int n = (tiles.contains(f) ? 1 : 0) + (popup.contains(f) ? 1 : 0);
                assertWithMessage(dev + ": " + f + " reached " + n + " times from the card").that(n == 1).isTrue();
            }
        }
        for (String sec : m.popups.keySet()) {
            assertWithMessage(dev + ": popup " + sec + " without its section").that(m.sections.containsKey(sec)).isTrue();
            for (MenuSpec.Group g : m.popups.get(sec)) assertWithMessage(dev + ": popup " + sec + " keeps an empty group").that(g.rows.isEmpty()).isFalse();
        }
    }
}

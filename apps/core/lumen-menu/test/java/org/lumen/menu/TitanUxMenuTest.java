// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.ui.theme.Theme;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What the testers of the TITAN asked for in the shared menu: its side and size (MenuLook), a menu that stays when the input starts its own
 * screen again (Rehost), the picture settings in the game mode (PictureSettingsRule), the focus rows on the page of the image correction with
 * their page for the smart focus, and the angles under size and position.
 */
final class TitanUxMenuTest {
    @Test void theSideAndTheSizeOfTheMenu() {
        assertWithMessage("side: nothing stored = left, the place so far").that(MenuLook.LEFT.equals(MenuLook.side(null)) && !MenuLook.right(null)).isTrue();
        assertWithMessage("side: right stored = right").that(MenuLook.right("right") && MenuLook.RIGHT.equals(MenuLook.side("right"))).isTrue();
        assertWithMessage("side: junk = left").that(MenuLook.side("middle")).isEqualTo(MenuLook.LEFT);
        assertWithMessage("side: nothing stored in a right-to-left language = right").that(MenuLook.side(null, true)).isEqualTo(MenuLook.RIGHT);
        assertWithMessage("side: left stored stays left in a right-to-left language").that(MenuLook.side("left", true)).isEqualTo(MenuLook.LEFT);
        assertWithMessage("side: junk in a right-to-left language = right").that(MenuLook.side("middle", true)).isEqualTo(MenuLook.RIGHT);
        assertWithMessage("size: nothing stored = normal at scale 1").that(MenuLook.NORMAL.equals(MenuLook.density(null)) && MenuLook.scale(null) == 1f).isTrue();
        assertWithMessage("size: compact draws smaller (more rows fit)")
                .that(MenuLook.scale("compact") == MenuLook.COMPACT_SCALE && MenuLook.COMPACT_SCALE < 1f && MenuLook.COMPACT_SCALE >= 0.8f).isTrue();
        assertWithMessage("size: the scale of the theme").that(MenuLook.COMPACT_SCALE).isEqualTo(Theme.Focus.COMPACT);
        assertWithMessage("arrows: nothing stored and junk = at once, as before")
                .that(MenuLook.AT_ONCE.equals(MenuLook.arrows(null)) && MenuLook.AT_ONCE.equals(MenuLook.arrows("left"))).isTrue();
        assertWithMessage("arrows: after OK stored = after OK").that(MenuLook.arrows("after_ok")).isEqualTo(MenuLook.AFTER_OK);
        assertWithMessage("valid: only the options of each setting")
                .that(FeatureId.SETTINGS_MENU_SIDE.choices.has("right") && !FeatureId.SETTINGS_MENU_SIDE.choices.has("compact")
                        && FeatureId.SETTINGS_MENU_DENSITY.choices.has("compact") && !FeatureId.SETTINGS_MENU_DENSITY.choices.has("left")
                        && !FeatureId.LAMP.choices.has("left")).isTrue();
        MenuProfile p = Model.of("g0111").menu;
        assertWithMessage("the default comes first in each option list")
                .that(p.options(FeatureId.SETTINGS_MENU_SIDE).get(0).equals(MenuLook.LEFT) && p.options(FeatureId.SETTINGS_MENU_DENSITY).get(0).equals(MenuLook.NORMAL)).isTrue();
        assertWithMessage("the arrows: at once first").that(p.options(FeatureId.SETTINGS_MENU_ARROWS)).containsExactly(MenuLook.AT_ONCE, MenuLook.AFTER_OK).inOrder();
        assertWithMessage("both are module settings (no device call)")
                .that(FeatureId.SETTINGS_MENU_SIDE.is(Trait.OWN) && FeatureId.SETTINGS_MENU_DENSITY.is(Trait.OWN)).isTrue();
    }

    @Test void theMenuStaysWhileTheInputStartsItsScreenAgain() {
        String tv = "org.lumen.tvinput", own = "org.lumen.x50.projector", home = "org.lumen.home";
        assertWithMessage("the input restarting its screen, screen on = kept").that(Rehost.keep(true, tv, tv, own, home)).isTrue();
        assertWithMessage("screen off (power off) = never kept").that(Rehost.keep(false, tv, tv, own, home)).isFalse();
        assertWithMessage("HOME or another app in front = closed").that(Rehost.keep(true, tv, home, own, home)).isFalse();
        assertWithMessage("unknown front = closed")
                .that(!Rehost.keep(true, null, null, own, home) && !Rehost.keep(true, tv, null, own, home) && !Rehost.keep(true, "", "", own, home)).isTrue();
        assertWithMessage("the menu's own app in front at the show = closed").that(Rehost.keep(true, own, own, own, home)).isFalse();
        // G0171 live a user report: the quick menu opened over Lumen Home came back after every HOME press
        assertWithMessage("opened over the home screen: HOME there keeps the launcher in front = closed").that(Rehost.keep(true, home, home, own, home)).isFalse();
        assertWithMessage("an unknown home screen leaves the input rule as it was").that(Rehost.keep(true, tv, tv, own, null)).isTrue();
        assertWithMessage("a lost focus waits only while kept")
                .that(Rehost.waitFocus(true, 1000, 1000 + Rehost.FOCUS_GRACE_MS - 1) && !Rehost.waitFocus(true, 1000, 1000 + Rehost.FOCUS_GRACE_MS)
                        && !Rehost.waitFocus(false, 1000, 1001)).isTrue();
    }

    @Test void onlyTheRowsWithDelayAreClosedInTheGameMode() {
        PictureSettingsRule.Layout one = PictureSettingsRule.ONE_PAGE;
        String g = PictureSettingsRule.NOTE_GAME;
        assertWithMessage("game on: brightness opens").that(PictureSettingsRule.why(one, FeatureId.PQ_BRIGHTNESS, true, 1, 0)).isNull();
        assertWithMessage("game on: colour temperature, gamma, tone mapping open")
                .that(PictureSettingsRule.why(one, FeatureId.PICTURE_COLOR_TEMP, true, 1, 0) == null
                        && PictureSettingsRule.why(one, FeatureId.PICTURE_GAMMA, true, 1, 0) == null
                        && PictureSettingsRule.why(one, FeatureId.PICTURE_HDR_MAPPING, true, 1, 1) == null).isTrue();
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_MEMC, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES}) {
            assertWithMessage("game on: " + f + " stays closed (adds delay)").that(g).isEqualTo(PictureSettingsRule.why(one, f, true, 1, 0));
            assertWithMessage("game off: " + f + " opens").that(PictureSettingsRule.why(one, f, false, 1, 0)).isNull();
        }
        assertWithMessage("Ultra 120 stays closed in game mode")
                .that(g).isEqualTo(PictureSettingsRule.why(PictureSettingsRule.BASIC_AND_PRO, FeatureId.PICTURE_ULTRA120, true, 1, 0));
        assertWithMessage("game on in AI: the AI note (the picture mode is read in game mode now)")
                .that(PictureSettingsRule.why(one, FeatureId.PQ_BRIGHTNESS, true, 10, 0)).isEqualTo(PictureSettingsRule.NOTE_AI);
        int[] reads = {0};
        PictureSettingsRule.Reads r = PictureSettingsRule.Reads.read(() -> { reads[0]++; return true; },
                () -> { reads[0]++; return 1; }, () -> { reads[0]++; return 0; });
        assertWithMessage("reads in game mode: game state, picture mode, no content outside AI and Performance")
                .that(reads[0] == 2 && Boolean.TRUE.equals(r.gameOn) && Integer.valueOf(1).equals(r.pictureMode)).isTrue();
    }

    private static boolean in(List<MenuSpec.Group> gs, FeatureId f) {
        if (gs == null) return false;
        for (MenuSpec.Group g : gs) if (g.rows.contains(f)) return true;
        return false;
    }

    private static List<FeatureId> rows(List<MenuSpec.Group> gs) {
        List<FeatureId> out = new ArrayList<>();
        if (gs != null) for (MenuSpec.Group g : gs) out.addAll(g.rows);
        return out;
    }

    static Collection<Model> withFocus() { return Model.all().stream().filter(m -> m.menu.has(FeatureId.FOCUS_AF_NOW) || m.menu.has(FeatureId.FOCUS_MANUAL)).collect(Collectors.toList()); }

    @ParameterizedTest @MethodSource("withFocus")
    void theFocusStandsOnThePageOfTheImageCorrection(Model model) {
        String dev = model.code;
        MenuProfile p = model.menu;
        MenuSpec s = model.spec;
        List<MenuSpec.Group> ks = s.sections.get(MenuSpec.KEYSTONE), kp = s.popups.get(MenuSpec.KEYSTONE);
        assertWithMessage(dev + ": auto and manual focus on the Image correction page")
                .that(in(ks, FeatureId.FOCUS_AF_NOW) && in(ks, FeatureId.FOCUS_MANUAL)).isTrue();
        int manual = rows(ks).indexOf(FeatureId.KEYSTONE_MANUAL), af = rows(ks).indexOf(FeatureId.FOCUS_AF_NOW);
        assertWithMessage(dev + ": right after manual keystone")
                .that(p.has(FeatureId.KEYSTONE_MANUAL) ? manual >= 0 && af == manual + 1 : manual < 0 && af >= 0).isTrue();   // a HAL without the manual keystone (RS 20 v1.6.52): the row is off
        // a stock focus page with neither smart focus nor the remote picture (the T10 tree) has no sub page to show
        boolean sub = p.has(FeatureId.FOCUS_SMART) || p.has(FeatureId.FOCUS_GUIDE);
        assertWithMessage(dev + ": smart focus on the focus.settings sub page of that page (where its stock has it)")
                .that((sub ? in(ks, FeatureId.FOCUS_SETTINGS) && in(s.pages.get(FeatureId.FOCUS_SETTINGS), FeatureId.FOCUS_SMART) == p.has(FeatureId.FOCUS_SMART) : !in(ks, FeatureId.FOCUS_SETTINGS) && !p.has(FeatureId.FOCUS_SETTINGS))
                        && !in(ks, FeatureId.FOCUS_SMART)).isTrue();
        assertWithMessage(dev + ": All settings has no own Focus category any more")
                .that(!s.allSettings.contains(MenuSpec.FOCUS) && s.allSettings.contains(MenuSpec.KEYSTONE)).isTrue();
        assertWithMessage(dev + ": the keystone popup leaves the focus rows to the Focus tile (each row once on the card)")
                .that(!in(kp, FeatureId.FOCUS_AF_NOW) && !in(kp, FeatureId.FOCUS_MANUAL) && !in(kp, FeatureId.FOCUS_SETTINGS)).isTrue();
        List<MenuSpec.Group> fp = s.popups.get(MenuSpec.FOCUS);
        assertWithMessage(dev + ": the Focus tile popup keeps every focus row")
                .that(in(fp, FeatureId.FOCUS_AF_NOW) && in(fp, FeatureId.FOCUS_MANUAL) && in(fp, FeatureId.FOCUS_SMART) == p.has(FeatureId.FOCUS_SMART)).isTrue();
        List<MenuSpec.Group> gen = s.sections.get(MenuSpec.GENERAL);
        boolean menuGroup = false;
        if (gen != null) for (MenuSpec.Group g : gen) {
            if (MenuSpec.DISPLAY_MENU.equals(g.header) && g.rows.contains(FeatureId.SETTINGS_MENU_SIDE)
                    && g.rows.contains(FeatureId.SETTINGS_MENU_DENSITY)) menuGroup = true;
        }
        assertWithMessage(dev + ": General has the menu's side and size in Display and menu").that(menuGroup).isTrue();
        if (p.has(FeatureId.KEYSTONE_ANGLE_H) && ks.stream().anyMatch(g -> "size_position".equals(g.header))) {      // the page of the T10 has no such title
            boolean sized = false;
            for (MenuSpec.Group g : ks) {
                if ("size_position".equals(g.header) && g.rows.contains(FeatureId.KEYSTONE_ANGLE_H) && g.rows.contains(FeatureId.KEYSTONE_ANGLE_V)) sized = true;
            }
            assertWithMessage(dev + ": the level angles under Size and position").that(sized).isTrue();
        }
    }
}

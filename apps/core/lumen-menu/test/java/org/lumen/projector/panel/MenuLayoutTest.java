// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.menu.quick.QuickPacker;
import org.lumen.ui.Palette;

/** MenuLayout: where the focus goes on the card and in the lists, what a title does that is too long, where a popup stands, and how the light slider fills. */
final class MenuLayoutTest {
    private static String span(float[] s) { return s[0] + ".." + s[1]; }

    // the disabled grey (MenuLayout.disabled): WCAG relative luminance and contrast of opaque colours
    private static double lin(int c8) {
        double c = c8 / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static double lum(int rgb) {
        return 0.2126 * lin(rgb >> 16 & 255) + 0.7152 * lin(rgb >> 8 & 255) + 0.0722 * lin(rgb & 255);
    }

    private static double contrast(int a, int b) {
        double x = lum(a), y = lum(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** {@code argb} drawn over the opaque {@code under}. */
    private static int over(int argb, int under) {
        double a = (argb >>> 24) / 255.0;
        int out = 0xFF000000;
        for (int sh = 0; sh <= 16; sh += 8) {
            out |= (int) Math.round((argb >> sh & 255) * a + (under >> sh & 255) * (1 - a)) << sh;
        }
        return out;
    }

    /**
     * A disabled row is an obvious grey on both menus (2026-11-26: picture modes the content does not allow stay
     * listed, clearly grey): opaque and neutral, readable on the card over dark and bright video, and far from both
     * the enabled title (ink) and the enabled value line (MUTE): the quick menu colours of the theme's Palette
     * (MenuStyle takes them; light: card = panel .97, ink = ptext1, MUTE = ink .68).
     */
    @Test void aDisabledRowIsAnObviousGreyOnBothMenus() {
        Palette dp = Palette.of(true), lp = Palette.of(false);
        assertWithMessage("disabled: the light menu is made from the Sand palette (card = panel .97, MUTE = ink .68)")
                .that(lp.menuPanel == Palette.alpha(lp.panel, 0.97f) && lp.menuInk == lp.ptext1 && lp.menuMute == Palette.alpha(lp.ptext1, 0.68f)).isTrue();
        int[][] themes = {
                {dp.menuPanel, dp.menuInk, dp.menuMute, MenuLayout.disabled(false)},
                {lp.menuPanel, lp.menuInk, lp.menuMute, MenuLayout.disabled(true)}};
        String[] names = {"dark", "light"};
        assertWithMessage("disabled: the two menus have their own grey").that(MenuLayout.disabled(false) != MenuLayout.disabled(true)).isTrue();
        for (int t = 0; t < 2; t++) {
            int panel = themes[t][0], ink = themes[t][1], mute = themes[t][2], grey = themes[t][3];
            String n = names[t] + " disabled: ";
            assertWithMessage(n + "opaque (no video or card tint through it)").that(grey >>> 24 == 255).isTrue();
            int r = grey >> 16 & 255, g = grey >> 8 & 255, b = grey & 255;
            assertWithMessage(n + "a neutral grey").that(Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 4).isTrue();
            for (int video : new int[] {0xFF000000, 0xFFFFFFFF}) {
                int card = over(panel, video);
                double onCard = contrast(grey, card), toInk = contrast(over(ink, card), grey), toMute = contrast(over(mute, card), grey);
                String v = video == 0xFF000000 ? " (dark video)" : " (bright video)";
                assertWithMessage(n + "readable on the card" + v).that(onCard >= 2.2).isTrue();
                assertWithMessage(n + "far from an enabled title" + v).that(toInk >= 4.3).isTrue();
                assertWithMessage(n + "never mistaken for an enabled value line" + v).that(toMute >= 1.5).isTrue();
            }
        }
    }

    private static String at(List<List<String>> rows, int[] rc) {
        return rc == null ? "STAY" : (rc[2] == MenuLayout.OPEN ? "OPEN:" : "") + rows.get(rc[0]).get(rc[1]);
    }

    /**
     * The Z9X grid (MenuSpec.cardRows, 2026-11-13): header theme button + gear, four rows of one wide and two
     * small tiles, the slider; {@code mirroring}: the receiver is installed and takes projection's place.
     */
    private static List<List<String>> z9x(boolean mirroring) {
        return grid(Arrays.asList("theme", "general"), mirroring ? "mirroring" : "projection_mode");
    }

    /** The grid with {@code header} buttons and {@code beforeEye} in the middle of the last row. */
    private static List<List<String>> grid(List<String> header, String beforeEye) {
        List<String> smalls = new ArrayList<>(
                Arrays.asList("keystone", "zoom", "sound", "focus", "bluetooth", "network", beforeEye, "eye"));
        return MenuLayout.rows(header, Arrays.asList("autocorrect", "picture", "input", "hdmi"), smalls, true);
    }

    private static final Set<String> POPUPS = new HashSet<>(Arrays.asList(
            "general", "keystone", "picture", "sound", "focus", "hdmi", "projection_mode", "mirroring"));

    private static final List<List<String>> g = z9x(false);

    private static String mv(List<List<String>> rows, String from, int dir) {
        for (int r = 0; r < rows.size(); r++) {
            int c = rows.get(r).indexOf(from);
            if (c >= 0) return at(rows, MenuLayout.move(rows, r, c, dir, POPUPS::contains));
        }
        return "NOT FOUND " + from;
    }

    /** The same move on a menu placed on the right side (MenuLook). */
    private static String mvRight(List<List<String>> rows, String from, int dir) {
        for (int r = 0; r < rows.size(); r++) {
            int c = rows.get(r).indexOf(from);
            if (c >= 0) return at(rows, MenuLayout.move(rows, r, c, dir, POPUPS::contains, MenuLayout.SLIDER::equals, true));
        }
        return "NOT FOUND " + from;
    }

    private static List<Integer> box(int[] m) {
        return m == null ? null : Arrays.asList(m[0], m[1], m[2]);
    }

    /** The move with the cells' places on the card ({left, right} design px). */
    private static String mvSpan(List<List<String>> rows, Map<String, int[]> at, String from, int dir) {
        for (int r = 0; r < rows.size(); r++) {
            int c = rows.get(r).indexOf(from);
            if (c >= 0) return at(rows, MenuLayout.move(rows, r, c, dir, POPUPS::contains, MenuLayout.SLIDER::equals, false, at::get));
        }
        return "NOT FOUND " + from;
    }

    private static void put(Map<String, int[]> m, String k, int l, int r) { m.put(k, new int[]{l, r}); }

    /**
     * Two wide tiles side by side (TITAN user 2026-12-01): UP / DOWN between tile rows go to the tile under the middle
     * of the focused one (QuickPacker.under), the header keeps its own rule, and on the default card (a wide tile and
     * two small ones in every row) that is the move by column it always was.
     */
    @Test void upAndDownGoToTheTileUnderTheMiddle() {
        List<List<String>> g = Arrays.asList(Arrays.asList("theme", "edit", "general"), Arrays.asList("picture", "input"),
                Arrays.asList("sound", "focus", "bluetooth", "eye"), Arrays.asList("game", "keystone", "zoom"), Arrays.asList("lamp"));
        Map<String, int[]> at = new HashMap<>();
        put(at, "picture", 0, 264); put(at, "input", 280, 544);
        put(at, "sound", 0, 124); put(at, "focus", 140, 264); put(at, "bluetooth", 280, 404); put(at, "eye", 420, 544);
        put(at, "game", 0, 272); put(at, "keystone", 288, 408); put(at, "zoom", 424, 544); put(at, "lamp", 0, 544);
        put(at, "theme", 300, 360); put(at, "edit", 372, 432); put(at, "general", 444, 504);   // the circles, right
        assertWithMessage("two wide: DOWN from the right wide tile to the first tile under it").that(mvSpan(g, at, "input", MenuLayout.DOWN)).isEqualTo("bluetooth");
        assertWithMessage("two wide: DOWN from the left wide tile").that(mvSpan(g, at, "picture", MenuLayout.DOWN)).isEqualTo("sound");
        assertWithMessage("two wide: UP from the second square to the left wide tile").that(mvSpan(g, at, "focus", MenuLayout.UP)).isEqualTo("picture");
        assertWithMessage("two wide: UP from the third square to the right wide tile").that(mvSpan(g, at, "bluetooth", MenuLayout.UP)).isEqualTo("input");
        assertWithMessage("two wide: UP from the fourth square to the right wide tile").that(mvSpan(g, at, "eye", MenuLayout.UP)).isEqualTo("input");
        assertWithMessage("two wide: DOWN from the third square to the small tile under it").that(mvSpan(g, at, "bluetooth", MenuLayout.DOWN)).isEqualTo("keystone");
        assertWithMessage("two wide: UP from that small tile back").that(mvSpan(g, at, "keystone", MenuLayout.UP)).isEqualTo("bluetooth");
        assertWithMessage("two wide: UP from the last small tile to the fourth square").that(mvSpan(g, at, "zoom", MenuLayout.UP)).isEqualTo("eye");
        assertWithMessage("two wide: DOWN to the slider").that(mvSpan(g, at, "zoom", MenuLayout.DOWN)).isEqualTo("lamp");
        assertWithMessage("two wide: UP from the slider to the tile over most of it, as before").that(mvSpan(g, at, "lamp", MenuLayout.UP)).isEqualTo("game");
        assertWithMessage("two wide: UP into the header keeps its rule").that(mvSpan(g, at, "input", MenuLayout.UP)).isEqualTo("edit");
        assertWithMessage("two wide: DOWN from the header keeps its rule").that(mvSpan(g, at, "edit", MenuLayout.DOWN)).isEqualTo("input");
        assertWithMessage("two wide: DOWN from the first circle to the first tile, as before").that(mvSpan(g, at, "theme", MenuLayout.DOWN)).isEqualTo("picture");
        assertWithMessage("two wide: LEFT / RIGHT stay in the row").that(mvSpan(g, at, "input", MenuLayout.LEFT)).isEqualTo("picture");
        assertWithMessage("two wide: without places the move by column").that(at(g, MenuLayout.move(g, 1, 1, MenuLayout.DOWN, POPUPS::contains))).isEqualTo("focus");
        assertWithMessage("two wide: a cell without a place moves by column")
                .that(at(g, MenuLayout.move(g, 1, 1, MenuLayout.DOWN, POPUPS::contains, MenuLayout.SLIDER::equals, false, k -> null))).isEqualTo("focus");
        // the default card: every UP / DOWN with places equals the move by column
        List<List<String>> d = z9x(false);
        Map<String, int[]> dp = new HashMap<>();
        for (int r = 1; r < d.size(); r++) {
            List<String> row = d.get(r);
            for (int c = 0; c < row.size(); c++) {
                if (row.size() == 1) put(dp, row.get(c), 0, 544);
                else if (c == 0) put(dp, row.get(c), 0, 272);
                else put(dp, row.get(c), 288 + (c - 1) * 136, 408 + (c - 1) * 136);
            }
        }
        for (int r = 0; r < d.size(); r++) {
            for (int c = 0; c < d.get(r).size(); c++) {
                for (int dir : new int[]{MenuLayout.UP, MenuLayout.DOWN}) {
                    assertWithMessage("default card: " + d.get(r).get(c) + " " + dir + " as by column")
                            .that(mvSpan(d, dp, d.get(r).get(c), dir)).isEqualTo(at(d, MenuLayout.move(d, r, c, dir, POPUPS::contains)));
                }
            }
        }
    }

    @Test void theRowsOfTheCard() {
        // rows: the requested order, no hole
        assertWithMessage("rows count").that(g.size()).isEqualTo(6);
        assertWithMessage("row0").that(g.get(0)).isEqualTo(Arrays.asList("theme", "general"));
        assertWithMessage("row1").that(g.get(1)).isEqualTo(Arrays.asList("autocorrect", "keystone", "zoom"));
        assertWithMessage("row2").that(g.get(2)).isEqualTo(Arrays.asList("picture", "sound", "focus"));
        assertWithMessage("row3").that(g.get(3)).isEqualTo(Arrays.asList("input", "bluetooth", "network"));
        assertWithMessage("row4").that(g.get(4)).isEqualTo(Arrays.asList("hdmi", "projection_mode", "eye"));
        assertWithMessage("row5").that(g.get(5)).isEqualTo(Arrays.asList("lamp"));
        assertWithMessage("slider row").that(MenuLayout.isSliderRow(g)).isTrue();
        assertWithMessage("no USB tile anywhere").that(g.stream().noneMatch(r -> r.contains("usb"))).isTrue();
    }

    @Test void screenMirroringTakesThePlaceOfTheProjection() {
        // screen mirroring in projection's place, eye protection stays the last tile
        List<List<String>> gm = z9x(true);
        assertWithMessage("mirroring: row4").that(gm.get(4)).isEqualTo(Arrays.asList("hdmi", "mirroring", "eye"));
        assertWithMessage("mirroring: right goes on to eye protection").that(mv(gm, "mirroring", MenuLayout.RIGHT)).isEqualTo("eye");
        assertWithMessage("mirroring: left goes to the game tile").that(mv(gm, "mirroring", MenuLayout.LEFT)).isEqualTo("hdmi");
        assertWithMessage("mirroring: up goes to bluetooth").that(mv(gm, "mirroring", MenuLayout.UP)).isEqualTo("bluetooth");
        assertWithMessage("mirroring: down to the slider").that(mv(gm, "mirroring", MenuLayout.DOWN)).isEqualTo("lamp");
    }

    @Test void aFailedReadKeepsTheOldValue() {
        assertWithMessage("settled: the read back wins").that(MenuLayout.settled(Boolean.TRUE, Boolean.FALSE)).isEqualTo(Boolean.TRUE);
        assertWithMessage("settled: a read back off wins").that(MenuLayout.settled(Boolean.FALSE, Boolean.TRUE)).isEqualTo(Boolean.FALSE);
        assertWithMessage("settled: no answer keeps the old value").that(MenuLayout.settled(null, Boolean.FALSE)).isEqualTo(Boolean.FALSE);
        assertWithMessage("settled: no answer, nothing known").that(MenuLayout.settled(null, null)).isNull();
    }

    @Test void theScrimEndsWithoutAnEdge() {
        // the scrim behind the card: from 0.5 at the menu's side to nothing at its end, eased, no step, no bend at the end
        assertWithMessage("scrim starts at 0.5").that(Math.abs(MenuLayout.scrimAlpha(0f) - 0.5f) < 1e-6).isTrue();
        assertWithMessage("scrim ends at nothing").that(MenuLayout.scrimAlpha(1f) == 0f && MenuLayout.scrimAlpha(1.3f) == 0f).isTrue();
        float prev = 1f, maxStep = 0f;
        for (int i = 0; i <= 1000; i++) {
            float sa = MenuLayout.scrimAlpha(i / 1000f);
            assertWithMessage("scrim never gets darker away from the menu (" + i + ")").that(sa <= prev + 1e-6).isTrue();
            maxStep = Math.max(maxStep, prev == 1f ? 0f : prev - sa);
            prev = sa;
        }
        assertWithMessage("scrim has no step (max " + maxStep + " per 0.1 % of its width)").that(maxStep < 0.001f).isTrue();
        assertWithMessage("scrim is flat where it ends (the eye sees a bend there as a line)")
                .that(MenuLayout.scrimAlpha(0.95f) < 0.004f && MenuLayout.scrimAlpha(0.9f) < 0.015f).isTrue();
        int[] sc = MenuLayout.scrimColors();
        float[] ss = MenuLayout.scrimStops();
        assertWithMessage("scrim stops: as many colours as positions, 0 to 1")
                .that(sc.length == ss.length && ss[0] == 0f && ss[ss.length - 1] == 1f && sc[0] >>> 24 == 128 && sc[sc.length - 1] == 0
                        && (sc[0] & 0xFFFFFF) == 0).isTrue();
    }

    @Test void theTileOfTheEyeProtectionSwitchesTheModeUsedLast() {
        // eye protection tile: OK switches, the mode used last comes back, RIGHT / held OK only with modes
        List<String> sw = Arrays.asList("off", "on"), modes = Arrays.asList("off", "follow", "rest");
        assertWithMessage("switch on -> off").that(MenuLayout.eyeToggle("on", sw, null, null)).isEqualTo("off");
        assertWithMessage("switch off -> on").that(MenuLayout.eyeToggle("off", sw, null, null)).isEqualTo("on");
        assertWithMessage("switch off -> on, a stale mode ignored").that(MenuLayout.eyeToggle("off", sw, "rest", null)).isEqualTo("on");
        assertWithMessage("modes: follow -> off").that(MenuLayout.eyeToggle("follow", modes, null, null)).isEqualTo("off");
        assertWithMessage("modes: rest -> off").that(MenuLayout.eyeToggle("rest", modes, "follow", null)).isEqualTo("off");
        assertWithMessage("modes: off -> the mode used last").that(MenuLayout.eyeToggle("off", modes, "rest", null)).isEqualTo("rest");
        assertWithMessage("modes: off, nothing used yet -> the first mode").that(MenuLayout.eyeToggle("off", modes, null, null)).isEqualTo("follow");
        assertWithMessage("modes: off, last mode off -> the first mode").that(MenuLayout.eyeToggle("off", modes, "off", null)).isEqualTo("follow");
        assertWithMessage("modes with a factory mode: off, nothing used yet -> the factory mode")
                .that(MenuLayout.eyeToggle("off", modes, null, "rest")).isEqualTo("rest");
        assertWithMessage("modes with a factory mode: off -> the mode used last first")
                .that(MenuLayout.eyeToggle("off", modes, "follow", "rest")).isEqualTo("follow");
        assertWithMessage("modes with a factory mode: last mode off -> the factory mode").that(MenuLayout.eyeToggle("off", modes, "off", "rest")).isEqualTo("rest");
        assertWithMessage("a factory mode the model lacks -> the first mode").that(MenuLayout.eyeToggle("off", modes, null, "full")).isEqualTo("follow");
        assertWithMessage("a factory value off -> the first mode").that(MenuLayout.eyeToggle("off", modes, null, "off")).isEqualTo("follow");
        assertWithMessage("modes with a factory mode: rest -> off").that(MenuLayout.eyeToggle("rest", modes, null, "rest")).isEqualTo("off");
        assertWithMessage("unknown value: nothing sent").that(MenuLayout.eyeToggle(null, sw, null, null)).isNull();
        assertWithMessage("a value outside the options: nothing sent").that(MenuLayout.eyeToggle("2", sw, null, null)).isNull();
        assertWithMessage("no options: nothing sent").that(MenuLayout.eyeToggle("on", Collections.emptyList(), null, null)).isNull();
        Set<String> withEye = new HashSet<>(POPUPS);
        withEye.add("eye");
        assertWithMessage("eye: right without modes stays").that(mv(g, "eye", MenuLayout.RIGHT)).isEqualTo("STAY");
        int[] eyeCell = {4, 2};
        assertWithMessage("eye: right with modes opens its popup")
                .that(at(g, MenuLayout.move(g, eyeCell[0], eyeCell[1], MenuLayout.RIGHT, withEye::contains))).isEqualTo("OPEN:eye");
    }

    @Test void aHeaderWithTheGearAlone() {
        // header with the gear only (no recogniser on the image): every column goes up to it
        List<List<String>> ng = grid(Arrays.asList("general"), "projection_mode");
        assertWithMessage("no theme: up from the wide tile -> gear").that(mv(ng, "autocorrect", MenuLayout.UP)).isEqualTo("general");
        assertWithMessage("no theme: up from a small tile -> gear").that(mv(ng, "zoom", MenuLayout.UP)).isEqualTo("general");
        assertWithMessage("no theme: down from the gear -> col 0").that(mv(ng, "general", MenuLayout.DOWN)).isEqualTo("autocorrect");
    }

    @Test void theArrowsOnTheCard() {
        // focus map (prototype keydown handler)
        assertWithMessage("down from theme -> wide").that(mv(g, "theme", MenuLayout.DOWN)).isEqualTo("autocorrect");
        assertWithMessage("down from gear -> col 1").that(mv(g, "general", MenuLayout.DOWN)).isEqualTo("keystone");
        assertWithMessage("up from wide -> theme").that(mv(g, "autocorrect", MenuLayout.UP)).isEqualTo("theme");
        assertWithMessage("up from small col1 -> gear").that(mv(g, "keystone", MenuLayout.UP)).isEqualTo("general");
        assertWithMessage("up from small col2 -> gear").that(mv(g, "zoom", MenuLayout.UP)).isEqualTo("general");
        assertWithMessage("up from header stays").that(mv(g, "theme", MenuLayout.UP)).isEqualTo("STAY");
        assertWithMessage("down in column").that(mv(g, "zoom", MenuLayout.DOWN)).isEqualTo("focus");
        assertWithMessage("down to slider").that(mv(g, "eye", MenuLayout.DOWN)).isEqualTo("lamp");
        assertWithMessage("down from wide to slider").that(mv(g, "hdmi", MenuLayout.DOWN)).isEqualTo("lamp");
        assertWithMessage("up from slider -> wide of the last row").that(mv(g, "lamp", MenuLayout.UP)).isEqualTo("hdmi");
        assertWithMessage("down from slider stays").that(mv(g, "lamp", MenuLayout.DOWN)).isEqualTo("STAY");
        assertWithMessage("left/right on slider: the slider steps").that(mv(g, "lamp", MenuLayout.LEFT)).isEqualTo("STAY");
        assertWithMessage("right on slider stays").that(mv(g, "lamp", MenuLayout.RIGHT)).isEqualTo("STAY");
        assertWithMessage("right on slider stays even if every cell had a popup").that(MenuLayout.move(g, g.size() - 1, 0, MenuLayout.RIGHT, k -> true)).isNull();
        assertWithMessage("left on slider stays even if every cell had a popup").that(MenuLayout.move(g, g.size() - 1, 0, MenuLayout.LEFT, k -> true)).isNull();
        assertWithMessage("right in row").that(mv(g, "autocorrect", MenuLayout.RIGHT)).isEqualTo("keystone");
        assertWithMessage("left in row").that(mv(g, "sound", MenuLayout.LEFT)).isEqualTo("picture");
        assertWithMessage("left at row start stays").that(mv(g, "picture", MenuLayout.LEFT)).isEqualTo("STAY");
        assertWithMessage("right on last cell with popup opens it").that(mv(g, "focus", MenuLayout.RIGHT)).isEqualTo("OPEN:focus");
        assertWithMessage("right on last cell without popup stays").that(mv(g, "zoom", MenuLayout.RIGHT)).isEqualTo("STAY");
        assertWithMessage("right on gear opens all settings").that(mv(g, "general", MenuLayout.RIGHT)).isEqualTo("OPEN:general");
        assertWithMessage("right on theme -> gear").that(mv(g, "theme", MenuLayout.RIGHT)).isEqualTo("general");
    }

    @Test void aMenuOnTheRightOpensToTheLeft() {
        // a menu on the right side (MenuLook): the tiles keep their order, the popup opens towards the screen middle
        assertWithMessage("right side: right in row").that(mvRight(g, "autocorrect", MenuLayout.RIGHT)).isEqualTo("keystone");
        assertWithMessage("right side: left in row").that(mvRight(g, "sound", MenuLayout.LEFT)).isEqualTo("picture");
        assertWithMessage("right side: left on the first cell with a popup opens it").that(mvRight(g, "picture", MenuLayout.LEFT)).isEqualTo("OPEN:picture");
        assertWithMessage("right side: left on the first cell without a popup stays").that(mvRight(g, "autocorrect", MenuLayout.LEFT)).isEqualTo("STAY");
        assertWithMessage("right side: right on the last cell with a popup stays").that(mvRight(g, "focus", MenuLayout.RIGHT)).isEqualTo("STAY");
        assertWithMessage("right side: left on the theme button opens nothing").that(mvRight(g, "theme", MenuLayout.LEFT)).isEqualTo("STAY");
        assertWithMessage("right side: left on the slider steps it").that(mvRight(g, "lamp", MenuLayout.LEFT)).isEqualTo("STAY");
        assertWithMessage("right side: up and down as on the left").that(mvRight(g, "picture", MenuLayout.DOWN)).isEqualTo(mv(g, "picture", MenuLayout.DOWN));
        assertWithMessage("right side: the open cell is the cell itself")
                .that(box(MenuLayout.move(g, 2, 0, MenuLayout.LEFT, POPUPS::contains, MenuLayout.SLIDER::equals, true))).isEqualTo(Arrays.asList(2, 0, MenuLayout.OPEN));
        assertWithMessage("left side: the open cell is the cell itself")
                .that(box(MenuLayout.move(g, 2, 2, MenuLayout.RIGHT, POPUPS::contains, MenuLayout.SLIDER::equals, false))).isEqualTo(Arrays.asList(2, 2, MenuLayout.OPEN));
        assertWithMessage("pane keys on the left: LEFT").that(MenuLayout.toward(MenuLayout.LEFT, false)).isEqualTo(MenuLayout.LEFT);
        assertWithMessage("pane keys on the left: RIGHT").that(MenuLayout.toward(MenuLayout.RIGHT, false)).isEqualTo(MenuLayout.RIGHT);
        assertWithMessage("pane keys on the right: LEFT is RIGHT").that(MenuLayout.toward(MenuLayout.LEFT, true)).isEqualTo(MenuLayout.RIGHT);
        assertWithMessage("pane keys on the right: RIGHT is LEFT").that(MenuLayout.toward(MenuLayout.RIGHT, true)).isEqualTo(MenuLayout.LEFT);
        assertWithMessage("pane keys on the right: UP stays").that(MenuLayout.toward(MenuLayout.UP, true)).isEqualTo(MenuLayout.UP);
        assertWithMessage("pane keys on the right: DOWN stays").that(MenuLayout.toward(MenuLayout.DOWN, true)).isEqualTo(MenuLayout.DOWN);
    }

    @Test void theClockFitsItsBox() {
        // the card clock fits its box (a 12 hour time next to four round buttons): it shrinks, never grows
        assertWithMessage("clock: a time that fits keeps its size").that(MenuLayout.clockFit(200f, 252f)).isEqualTo(1f);
        assertWithMessage("clock: a time as wide as the box keeps its size").that(MenuLayout.clockFit(252f, 252f)).isEqualTo(1f);
        assertWithMessage("clock: a wide time shrinks to the box").that(MenuLayout.clockFit(280f, 252f)).isEqualTo(0.9f);
        assertWithMessage("clock: no box yet draws at the design size").that(MenuLayout.clockFit(280f, 0f)).isEqualTo(1f);
    }

    @Test void aShortRowAndCellsThatAreNot() {
        List<List<String>> nu = MenuLayout.rows(Arrays.asList("general"), Arrays.asList("autocorrect", "hdmi"),
                Arrays.asList("keystone", "zoom", "projection_mode"), true);
        assertWithMessage("short last row: down from zoom keeps the column in range").that(mv(nu, "zoom", MenuLayout.DOWN)).isEqualTo("projection_mode");
        assertWithMessage("short last row: right on projection opens").that(mv(nu, "projection_mode", MenuLayout.RIGHT)).isEqualTo("OPEN:projection_mode");
        assertWithMessage("bad row stays").that(MenuLayout.move(g, 9, 0, MenuLayout.UP, null)).isNull();
        assertWithMessage("bad col stays").that(MenuLayout.move(g, 1, 7, MenuLayout.UP, null)).isNull();
        // every cell can reach the slider and back to the header with UP / DOWN only
        for (int r = 0; r < g.size(); r++) {
            for (int c = 0; c < g.get(r).size(); c++) {
                int[] p = {r, c, 0};
                int steps = 0;
                while (p != null && !"lamp".equals(g.get(p[0]).get(p[1])) && steps++ < 10)
                    p = MenuLayout.move(g, p[0], p[1], MenuLayout.DOWN, null);
                assertWithMessage("reach slider from " + g.get(r).get(c)).that(p != null && "lamp".equals(g.get(p[0]).get(p[1]))).isTrue();
            }
        }
    }

    @Test void aTitleRunsOnlyWhenItIsTooLong() {
        // marquee decision
        assertWithMessage("fits: no marquee").that(MenuLayout.needsMarquee(100f, 100f)).isFalse();
        assertWithMessage("2 px over: still no marquee").that(MenuLayout.needsMarquee(102f, 100f)).isFalse();
        assertWithMessage("3 px over: marquee").that(MenuLayout.needsMarquee(103f, 100f)).isTrue();
    }

    @Test void rightToLeftTheTextStartsAtTheOtherEdge() {
        // right to left rows: a box keeps its distance from the start edge, which is the right edge
        assertWithMessage("ltr: a box sits at its start offset").that(MenuLayout.atStart(false, 600f, 20f, 40f)).isEqualTo(20f);
        assertWithMessage("rtl: the same box sits as far from the right edge").that(MenuLayout.atStart(true, 600f, 20f, 40f)).isEqualTo(540f);
        assertWithMessage("rtl: a full width box stays").that(MenuLayout.atStart(true, 600f, 0f, 600f)).isEqualTo(0f);
        assertWithMessage("ltr: a text starts at the box's left edge").that(MenuLayout.startDx(false, 80f, 100f, 0f)).isEqualTo(0f);
        assertWithMessage("rtl: a short text ends at the box's right edge").that(MenuLayout.startDx(true, 80f, 100f, 0f)).isEqualTo(20f);
        assertWithMessage("rtl: a long text shows its start (right), its end is cut at the left").that(MenuLayout.startDx(true, 130f, 100f, 0f)).isEqualTo(-30f);
        assertWithMessage("rtl: a running text runs back to its end").that(MenuLayout.startDx(true, 130f, 100f, MenuLayout.marqueeShift(130f, 100f))).isEqualTo(4f);
        assertWithMessage("ltr: a running text keeps the marquee shift")
                .that(MenuLayout.startDx(false, 130f, 100f, MenuLayout.marqueeShift(130f, 100f))).isEqualTo(-34f);
    }

    @Test void howATitleRuns() {
        assertWithMessage("shift = over + 4, to the left").that(MenuLayout.marqueeShift(130f, 100f)).isEqualTo(-34f);
        assertWithMessage("no shift when it fits").that(MenuLayout.marqueeShift(90f, 100f)).isEqualTo(0f);
        assertWithMessage("duration 1.6 s + 25 ms per design px").that(MenuLayout.marqueeMs(130f, 100f, 1f)).isEqualTo(1600L + 750L);
        assertWithMessage("duration in design px on a 4K UI").that(MenuLayout.marqueeMs(160f, 100f, 2f)).isEqualTo(1600L + 750L);
        assertWithMessage("rest before it runs").that(MenuLayout.marqueePhase(500, 2000)).isEqualTo(0f);
        assertWithMessage("hold at the start (12 %)").that(MenuLayout.marqueePhase(600 + 200, 2000)).isEqualTo(0f);
        assertWithMessage("at the end").that(MenuLayout.marqueePhase(600 + 1900, 2000)).isEqualTo(1f);
        assertWithMessage("half way").that(Math.abs(MenuLayout.marqueePhase(600 + 1000, 2000) - 0.5f) < 0.01f).isTrue();
        assertWithMessage("comes back (alternate)").that(Math.abs(MenuLayout.marqueePhase(600 + 3000, 2000) - 0.5f) < 0.01f).isTrue();
        assertWithMessage("back at the start").that(MenuLayout.marqueePhase(600 + 3950, 2000)).isEqualTo(0f);
    }

    @Test void theLabelOfASmallTileShrinksOrRuns() {
        // small tile label: 15 px, smaller down to 11 px where that fits, else full size and it runs (no ellipsis)
        assertWithMessage("label that fits: full size").that(MenuLayout.labelScale(100f, 108f)).isEqualTo(1f);
        assertWithMessage("label that fits does not run").that(MenuLayout.labelRuns(108f, 108f)).isFalse();
        assertWithMessage("a little too long: smaller to fit").that(MenuLayout.labelScale(120f, 108f)).isEqualTo(108f / 120f);
        assertWithMessage("a little too long: does not run").that(MenuLayout.labelRuns(120f, 108f)).isFalse();
        float edge = 108f * MenuLayout.LABEL / MenuLayout.LABEL_MIN;      // fits exactly at 11 px
        assertWithMessage("fits at 11 px: shrunk to 11, not running")
                .that(Math.abs(MenuLayout.labelScale(edge, 108f) * MenuLayout.LABEL - 11f) < 0.01f && !MenuLayout.labelRuns(edge, 108f)).isTrue();
        assertWithMessage("too long even at 11 px: full size").that(MenuLayout.labelScale(edge + 1f, 108f)).isEqualTo(1f);
        assertWithMessage("too long even at 11 px: it runs").that(MenuLayout.labelRuns(edge + 1f, 108f)).isTrue();
        assertWithMessage("never below 11 px").that(MenuLayout.labelScale(edge * 0.999f, 108f) * MenuLayout.LABEL >= MenuLayout.LABEL_MIN - 0.001f).isTrue();
        // English "3D to 2D (Top and Bottom)" (about 196 px at 15 px in a 108 px label box) runs instead of an ellipsis
        assertWithMessage("the long English 3D mode runs, at full size").that(MenuLayout.labelRuns(196f, 108f) && MenuLayout.labelScale(196f, 108f) == 1f).isTrue();
        assertWithMessage("a running label really overflows its box (the marquee moves it)").that(MenuLayout.marqueeShift(196f, 108f) < 0f).isTrue();
    }

    @Test void aPopupStartsOnTheCheckedRow() {
        // popup focus: radio lists land on the checked row, also when it is read after the open
        assertWithMessage("untouched popup: the checked row").that(MenuLayout.popupFocus(true, 3, 0)).isEqualTo(3);
        assertWithMessage("untouched popup, nothing checked yet: where it is").that(MenuLayout.popupFocus(true, -1, 0)).isEqualTo(0);
        assertWithMessage("after a key: where the user put it").that(MenuLayout.popupFocus(false, 3, 0)).isEqualTo(0);
        assertWithMessage("after a key, focus unknown: where it is").that(MenuLayout.popupFocus(false, 3, -1)).isEqualTo(-1);
    }

    @Test void aPopupStaysOnTheScreen() {
        // popup placement (design px, screen 1080, margin 40)
        assertWithMessage("beside the tile, 20 px above").that(MenuLayout.popupTop(300, 400)).isEqualTo(280);
        assertWithMessage("never above the margin").that(MenuLayout.popupTop(30, 400)).isEqualTo(40);
        assertWithMessage("pushed up to stay on screen").that(MenuLayout.popupTop(900, 500)).isEqualTo(1080 - 40 - 500);
        assertWithMessage("taller than the screen starts at the margin").that(MenuLayout.popupTop(600, 1200)).isEqualTo(40);
        assertWithMessage("max height").that(MenuLayout.popupMaxH()).isEqualTo(1000);
        assertWithMessage("popup right of the card with a gap").that(MenuLayout.POP_X > MenuLayout.CARD_X + MenuLayout.CARD_W).isTrue();
        assertWithMessage("grid fills the card").that(QuickPacker.INNER).isEqualTo(MenuLayout.CARD_W - 2 * MenuLayout.CARD_PAD);
        assertWithMessage("a wide tile and two small ones fill a line").that(272 + 2 * QuickPacker.TILE + 2 * QuickPacker.GAP).isEqualTo(QuickPacker.INNER);
        assertWithMessage("two wide tiles fill a line").that(2 * QuickPacker.WIDE_PAIR + QuickPacker.GAP).isEqualTo(QuickPacker.INNER);
        assertWithMessage("window holds card and popup").that(MenuLayout.WINDOW_W >= MenuLayout.POP_X + MenuLayout.POP_W).isTrue();
    }

    @Test void aPopupIsAsWideAsItsRows() {
        // popup width: the prototype's 440, wider up to 520 for a long row, never narrower, never wider
        assertWithMessage("short rows keep 440").that(MenuLayout.popupWidth(300f)).isEqualTo(440);
        assertWithMessage("a row of 420 needs 452").that(MenuLayout.popupWidth(420f)).isEqualTo(452);
        assertWithMessage("never above 520").that(MenuLayout.popupWidth(900f)).isEqualTo(520);
        assertWithMessage("no rows").that(MenuLayout.popupWidth(0f)).isEqualTo(440);
        assertWithMessage("popup still right of the card at its widest").that(MenuLayout.POP_X + MenuLayout.POP_W_MAX <= MenuLayout.WINDOW_W).isTrue();
    }

    @Test void aPopupGrowsOutOfItsTile() {
        // popup grows out of its tile: pivot on the tile's centre, kept inside the popup
        assertWithMessage("pivot on the tile centre").that(MenuLayout.popupPivotY(400f, 280f, 600f, true)).isEqualTo(120f);
        assertWithMessage("pivot clamped to the popup top").that(MenuLayout.popupPivotY(100f, 280f, 600f, true)).isEqualTo(0f);
        assertWithMessage("pivot clamped to the popup bottom").that(MenuLayout.popupPivotY(1000f, 280f, 600f, true)).isEqualTo(600f);
        assertWithMessage("no tile: the middle").that(MenuLayout.popupPivotY(400f, 280f, 600f, false)).isEqualTo(300f);
    }

    @Test void theTitleOfARow() {
        // row titles: one line, two lines, or a running line on focus; never cut
        assertWithMessage("fits: one line").that(MenuLayout.titleMode(200f, 300f, 1)).isEqualTo(1);
        assertWithMessage("too long: two lines").that(MenuLayout.titleMode(400f, 300f, 2)).isEqualTo(2);
        assertWithMessage("longer than two lines: runs").that(MenuLayout.titleMode(900f, 300f, 3)).isEqualTo(0);
    }

    @Test void theTitleOfAWideTile() {
        // wide tile titles (the card): one line, two lines when they and the value fit the 120 px tile, else run
        assertWithMessage("wide: fits on one line").that(MenuLayout.wideTitleMode(176f, 176f, 1, false, 29f, 120f, 14f)).isEqualTo(1);
        assertWithMessage("wide: 2 px over still one line").that(MenuLayout.wideTitleMode(178f, 176f, 2, false, 58f, 120f, 14f)).isEqualTo(1);
        assertWithMessage("wide: «Игровой режим» on two lines").that(MenuLayout.wideTitleMode(186f, 176f, 2, false, 58f, 120f, 14f)).isEqualTo(2);
        assertWithMessage("wide: two lines and the value").that(MenuLayout.wideTitleMode(300f, 176f, 2, false, 86f, 120f, 14f)).isEqualTo(2);
        assertWithMessage("wide: no room for the value: runs").that(MenuLayout.wideTitleMode(300f, 176f, 2, false, 93f, 120f, 14f)).isEqualTo(0);
        assertWithMessage("wide: a cut word: runs").that(MenuLayout.wideTitleMode(240f, 176f, 2, true, 58f, 120f, 14f)).isEqualTo(0);
        assertWithMessage("wide: three lines: runs").that(MenuLayout.wideTitleMode(500f, 176f, 3, false, 87f, 120f, 14f)).isEqualTo(0);
        assertWithMessage("cut: a line after a space").that(MenuLayout.cutsWord("Игровой режим", 8)).isFalse();
        assertWithMessage("cut: in the middle of a word").that(MenuLayout.cutsWord("Trapezkorrektur", 9)).isTrue();
        assertWithMessage("cut: after a hyphen").that(MenuLayout.cutsWord("3D-Modus an", 3)).isFalse();
        assertWithMessage("cut: after a soft hyphen").that(MenuLayout.cutsWord("Trapez\u00ADkorrektur", 7)).isFalse();
        assertWithMessage("cut: between two CJK characters").that(MenuLayout.cutsWord("游戏模式", 2)).isFalse();
        assertWithMessage("cut: the text's end").that(MenuLayout.cutsWord("Spielmodus", 10)).isFalse();
    }

    @Test void aValueShrinksToItsBoxAndARowGrows() {
        // a value that fits its box keeps its size, else smaller in proportion down to the smaller role
        assertWithMessage("fit: fits").that(MenuLayout.fitSize(70f, 74f, 19f, 15f)).isEqualTo(19f);
        assertWithMessage("fit: «Настроить» 84 px in 74").that(MenuLayout.fitSize(84f, 74f, 19f, 15f)).isEqualTo(19f * 74f / 84f);
        assertWithMessage("fit: never below the smaller role").that(MenuLayout.fitSize(140f, 74f, 19f, 15f)).isEqualTo(15f);
        assertWithMessage("row min height").that(MenuLayout.rowHeight(29f, 72f, 14f)).isEqualTo(72f);
        assertWithMessage("two-line row grows").that(MenuLayout.rowHeight(58f, 72f, 14f)).isEqualTo(86f);
    }

    @Test void theRailOfAllSettings() {
        // All settings: the rail fits the window, UP / DOWN without wrapping
        assertWithMessage("all settings right edge")
                .that(MenuLayout.ALL_X + MenuLayout.RAIL_W + MenuLayout.ALL_GAP + MenuLayout.LIST_W + MenuLayout.ALL_GAP + MenuLayout.TIP_W).isEqualTo(40 + 360 + 16 + 620 + 16 + 420);
        assertWithMessage("window holds all settings")
                .that(MenuLayout.WINDOW_W >= MenuLayout.ALL_X + MenuLayout.RAIL_W + MenuLayout.LIST_W + MenuLayout.TIP_W + 2 * MenuLayout.ALL_GAP).isTrue();
        assertWithMessage("seven categories fit the rail")
                .that(MenuLayout.RAIL_PAD * 2 + 7 * (MenuLayout.ITEM_H + MenuLayout.ITEM_GAP) <= MenuLayout.SCREEN_H - 2 * MenuLayout.ALL_Y).isTrue();
        assertWithMessage("rail down").that(MenuLayout.railMove(2, 7, MenuLayout.DOWN)).isEqualTo(3);
        assertWithMessage("rail up").that(MenuLayout.railMove(2, 7, MenuLayout.UP)).isEqualTo(1);
        assertWithMessage("rail top stays").that(MenuLayout.railMove(0, 7, MenuLayout.UP)).isEqualTo(-1);
        assertWithMessage("rail bottom stays").that(MenuLayout.railMove(6, 7, MenuLayout.DOWN)).isEqualTo(-1);
        assertWithMessage("rail empty").that(MenuLayout.railMove(0, 0, MenuLayout.DOWN)).isEqualTo(-1);
        assertWithMessage("rail left is not a move").that(MenuLayout.railMove(2, 7, MenuLayout.LEFT)).isEqualTo(-1);
    }

    @Test void backGoesOneLevel() {
        // All settings BACK: one level (TITAN tester 2026-11-30: BACK left All settings from a page it opened)
        assertWithMessage("BACK on a page the list opened, focus in its list: that page closes").that(MenuLayout.backStep(3, true)).isEqualTo(MenuLayout.BACK_POP);
        assertWithMessage("BACK on a page the list opened, nothing to focus (focus on the rail): still only that page")
                .that(MenuLayout.backStep(3, false)).isEqualTo(MenuLayout.BACK_POP);
        assertWithMessage("BACK two pages deep: one page").that(MenuLayout.backStep(4, false)).isEqualTo(MenuLayout.BACK_POP);
        assertWithMessage("BACK in a category list: to the rail").that(MenuLayout.backStep(2, true)).isEqualTo(MenuLayout.BACK_RAIL);
        assertWithMessage("BACK on the rail: All settings closes to the card").that(MenuLayout.backStep(2, false)).isEqualTo(MenuLayout.BACK_CLOSE);
    }

    @Test void theListSkipsGreyRowsAndShowsItsEnds() {
        // All settings list: greyed rows never take focus, the list shows its end at the last usable row
        boolean[] hb = {false, true, true, true, false, false, false, false};   // note, 3 rows, header, 3 greyed rows
        assertWithMessage("list down to the next usable row").that(MenuLayout.listTarget(hb, 1, true)).isEqualTo(2);
        assertWithMessage("list down at the last usable row stays").that(MenuLayout.listTarget(hb, 3, true)).isEqualTo(3);
        assertWithMessage("list up at the first usable row stays").that(MenuLayout.listTarget(hb, 1, false)).isEqualTo(1);
        assertWithMessage("list skips greyed rows").that(MenuLayout.listTarget(new boolean[]{true, false, false, false, true}, 0, true)).isEqualTo(4);
        assertWithMessage("the last usable row shows the end below it").that(MenuLayout.listEnd(hb, 3, true)).isTrue();
        assertWithMessage("a middle row does not jump to the end").that(MenuLayout.listEnd(hb, 2, true)).isFalse();
        assertWithMessage("the first usable row shows the top above it").that(MenuLayout.listEnd(hb, 1, false)).isTrue();
        assertWithMessage("a middle row does not jump to the top").that(MenuLayout.listEnd(hb, 2, false)).isFalse();
    }

    @Test void theTrackSpansTheRangeOfTheModel() {
        // brightness slider and Boost: the track spans the model's own range (min on the left edge, max on the
        // right edge), Boost is full
        assertWithMessage("level 1 of 1..10 = left edge").that(MenuLayout.fill(1, 1, 10)).isEqualTo(0f);
        assertWithMessage("level 10 of 1..10 = right edge").that(MenuLayout.fill(10, 1, 10)).isEqualTo(1f);
        assertWithMessage("level 4 of 1..10 = a third").that(MenuLayout.fill(4, 1, 10)).isEqualTo(1f / 3f);
        assertWithMessage("Boost (the top of the range while on) = full").that(MenuLayout.fill(11, 1, 11)).isEqualTo(1f);
        assertWithMessage("unknown = empty").that(MenuLayout.fill(null, 1, 10)).isEqualTo(0f);
        assertWithMessage("below the range clamps to the left edge").that(MenuLayout.fill(0, 1, 10)).isEqualTo(0f);
        assertWithMessage("above the range stays full").that(MenuLayout.fill(12, 1, 10)).isEqualTo(1f);
        assertWithMessage("an empty range draws nothing").that(MenuLayout.fill(5, 5, 5)).isEqualTo(0f);
        assertWithMessage("level 0 of 0..5 = left edge").that(MenuLayout.fill(0, 0, 5)).isEqualTo(0f);
    }

    @Test void aSliderWithTwoWaysFillsFromTheMiddle() {
        // x50-picture-stock: a two-way slider (dynamic black level tuning -40..40, stock TwoTowardProgressComponent)
        // fills from 0 towards the knob, a one-way slider from the left edge
        assertWithMessage("one-way: from the left edge").that(span(MenuLayout.fillSpan(4, 1, 10))).isEqualTo("0.0..0.33333334");
        assertWithMessage("one-way 0..5: from the left edge").that(span(MenuLayout.fillSpan(2, 0, 5))).isEqualTo("0.0..0.4");
        assertWithMessage("two-way 0: nothing filled").that(span(MenuLayout.fillSpan(0, -40, 40))).isEqualTo("0.5..0.5");
        assertWithMessage("two-way -20: from the knob to 0").that(span(MenuLayout.fillSpan(-20, -40, 40))).isEqualTo("0.25..0.5");
        assertWithMessage("two-way +20: from 0 to the knob").that(span(MenuLayout.fillSpan(20, -40, 40))).isEqualTo("0.5..0.75");
        assertWithMessage("two-way -40: from the left edge to 0").that(span(MenuLayout.fillSpan(-40, -40, 40))).isEqualTo("0.0..0.5");
        assertWithMessage("two-way +40: from 0 to the right edge").that(span(MenuLayout.fillSpan(40, -40, 40))).isEqualTo("0.5..1.0");
        assertWithMessage("two-way out of range clamps").that(span(MenuLayout.fillSpan(99, -40, 40))).isEqualTo("0.5..1.0");
        assertWithMessage("all below 0 is one-way").that(span(MenuLayout.fillSpan(-5, -10, 0))).isEqualTo("0.0..0.5");
        assertWithMessage("two-way unknown: nothing filled").that(span(MenuLayout.fillSpan(null, -40, 40))).isEqualTo("0.0..0.0");
    }

    @Test void theLevelInWords() {
        assertWithMessage("label level").that(MenuLayout.label(7, 1, 10, 11, "Boost")).isEqualTo("7");
        assertWithMessage("label 10").that(MenuLayout.label(10, 1, 10, 11, "Boost")).isEqualTo("10");
        assertWithMessage("label below the range").that(MenuLayout.label(0, 1, 10, 11, "Boost")).isEqualTo("1");
        assertWithMessage("label Boost").that(MenuLayout.label(11, 1, 11, 11, "Boost")).isEqualTo("Boost");
        assertWithMessage("label without Boost").that(MenuLayout.label(11, 1, 10, -1, "Boost")).isEqualTo("10");
        assertWithMessage("label unknown").that(MenuLayout.label(null, 1, 10, 11, "Boost")).isEqualTo("");
        assertWithMessage("10 is not Boost").that(MenuLayout.isBoost(10, 11)).isFalse();
        assertWithMessage("11 is Boost").that(MenuLayout.isBoost(11, 11)).isTrue();
        assertWithMessage("no Boost on a model without it").that(MenuLayout.isBoost(11, -1)).isFalse();
    }

    @Test void theSliderOfEveryModel() {
        for (Model x : Model.all()) {
            if (!x.menu.has(FeatureId.LAMP)) continue;
            int min = x.menu.number(FeatureId.LAMP, "min", -1), max = x.menu.number(FeatureId.LAMP, "max", -1), boost = x.spec.boostLevel();
            assertWithMessage(x + ": min " + min + " on the left edge").that(MenuLayout.fill(min, min, max)).isEqualTo(0f);
            assertWithMessage(x + ": max " + max + " on the right edge").that(MenuLayout.fill(max, min, max)).isEqualTo(1f);
            assertWithMessage(x + ": min + 1 moves the knob").that(MenuLayout.fill(min + 1, min, max) > 0f).isTrue();
            assertWithMessage(x + ": max - 1 is short of the edge").that(MenuLayout.fill(max - 1, min, max) < 1f).isTrue();
            if (boost > 0) assertWithMessage(x + ": Boost full").that(MenuLayout.fill(boost, min, boost)).isEqualTo(1f);
        }
    }

    @Test void boostIsAnnouncedWhenItTurnsOn() {
        assertWithMessage("notice when Boost turns on").that(MenuLayout.boostNoticeDue(false, true)).isTrue();
        assertWithMessage("no notice when it was on at open").that(MenuLayout.boostNoticeDue(null, true)).isFalse();
        assertWithMessage("no notice while it stays on").that(MenuLayout.boostNoticeDue(true, true)).isFalse();
        assertWithMessage("no notice when it turns off").that(MenuLayout.boostNoticeDue(true, false)).isFalse();
        assertWithMessage("no notice on a failed read").that(MenuLayout.boostNoticeDue(false, null)).isFalse();
    }

    @Test void theIrisUnderTheBrightness() {
        // x50-iris-quick: the iris slider tile right under the brightness slider, each slider its own row
        List<String> sl = Arrays.asList("lamp", "picture.iris");
        Predicate<String> isSlider = sl::contains;
        List<List<String>> gi = MenuLayout.rows(Arrays.asList("theme", "general"), Arrays.asList("autocorrect", "picture"),
                Arrays.asList("keystone", "zoom", "sound", "focus"), sl);
        assertWithMessage("iris: the brightness row").that(gi.get(gi.size() - 2)).isEqualTo(Arrays.asList("lamp"));
        assertWithMessage("iris: the iris row under it").that(gi.get(gi.size() - 1)).isEqualTo(Arrays.asList("picture.iris"));
        int li = gi.size() - 2, ii = gi.size() - 1;
        assertWithMessage("iris: DOWN from the brightness slider")
                .that(box(MenuLayout.move(gi, li, 0, MenuLayout.DOWN, POPUPS::contains, isSlider))).isEqualTo(Arrays.asList(ii, 0, 0));
        assertWithMessage("iris: UP back to the brightness slider")
                .that(box(MenuLayout.move(gi, ii, 0, MenuLayout.UP, POPUPS::contains, isSlider))).isEqualTo(Arrays.asList(li, 0, 0));
        assertWithMessage("iris: LEFT steps the slider itself").that(MenuLayout.move(gi, ii, 0, MenuLayout.LEFT, POPUPS::contains, isSlider)).isNull();
        assertWithMessage("iris: RIGHT steps the slider itself, no popup").that(MenuLayout.move(gi, ii, 0, MenuLayout.RIGHT, k -> true, isSlider)).isNull();
        assertWithMessage("iris: brightness LEFT / RIGHT still its own")
                .that(MenuLayout.move(gi, li, 0, MenuLayout.RIGHT, k -> true, isSlider) == null
                        && MenuLayout.move(gi, li, 0, MenuLayout.LEFT, k -> true, isSlider) == null).isTrue();
        assertWithMessage("iris: DOWN at the iris stays (the last row)").that(MenuLayout.move(gi, ii, 0, MenuLayout.DOWN, POPUPS::contains, isSlider)).isNull();
        assertWithMessage("iris: DOWN from a tile row lands on the brightness slider")
                .that(box(MenuLayout.move(gi, li - 1, 1, MenuLayout.DOWN, POPUPS::contains, isSlider))).isEqualTo(Arrays.asList(li, 0, 0));
        assertWithMessage("one slider list = the old boolean grid")
                .that(MenuLayout.rows(Arrays.asList("general"), Arrays.asList("a"), Arrays.asList("b"), Arrays.asList("lamp"))).isEqualTo(MenuLayout.rows(Arrays.asList("general"), Arrays.asList("a"), Arrays.asList("b"), true));
        assertWithMessage("label box: the prototype's 64 for a level").that(MenuLayout.labelBox(40f, 1f)).isEqualTo(64f);
        assertWithMessage("label box: wider for a long option name").that(MenuLayout.labelBox(300f, 2f)).isEqualTo(150f);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.projector.R;

/**
 * The focus chart and the edge frame as data (FocusChart, EdgeFrame) against what was measured in the pictures of the stock (cp01_focus_bk,
 * bg_manuel_focus_short, img_logo_focus3, keystone_zoom_bk, keystone_zoom_move_bk), and the chart of every model.
 */
final class ChartTest {
    @Test void theFullChartHasTheMeasuresOfTheStockPicture() {
        // full chart: corner rings and the line (pixel runs of cp01_focus_bk along the corner rays)
        float[][] f = FocusChart.FULL_RINGS;
        assertWithMessage("full rings").that(f.length).isEqualTo(4);
        assertWithMessage("full ring 1").that(f[0][0]).isWithin(0.01f).of(53f);
        assertWithMessage("full ring 1 out").that(f[0][1]).isWithin(0.01f).of(70.5f);
        assertWithMessage("full bars band").that(f[1][1]).isWithin(0.01f).of(108.5f);
        assertWithMessage("full bar width").that(f[1][3]).isWithin(0.01f).of(10.5f);
        assertWithMessage("full bar step").that(f[1][5]).isWithin(0.01f).of(15f);
        assertWithMessage("spokes from").that(f[3][0]).isWithin(0.01f).of(123f);
        assertWithMessage("spokes to").that(f[3][1]).isWithin(0.01f).of(230f);
        assertWithMessage("spoke line width").that(f[3][3]).isWithin(0.01f).of(3.5f);
        assertWithMessage("spoke first").that(f[3][4]).isWithin(0.01f).of(1f);
        assertWithMessage("spoke step").that(f[3][5]).isWithin(0.01f).of(4f);
        assertWithMessage("spokes in a quarter (1 .. 89 every 4)").that(FocusChart.barAngles(f[3]).length).isEqualTo(23);
        assertWithMessage("bars in a quarter (0 .. 90 every 15)").that(FocusChart.barAngles(f[1]).length).isEqualTo(7);
        float[] l = FocusChart.FULL_LINE;
        assertWithMessage("line rows 848 .. 855, x 56 .. 1863").that(l[0] == 56f && l[1] == 848f && l[2] == 1864f && l[3] == 856f).isTrue();
        assertWithMessage("full page white").that(FocusChart.page(FocusChart.FULL)).isEqualTo(0xFFFFFFFF);
    }

    @Test void theShortChartToo() {
        // short chart (support_af_type 2)
        float[][] s = FocusChart.SHORT_RINGS;
        assertWithMessage("short disc").that(s[0][1]).isWithin(0.01f).of(85.5f);
        assertWithMessage("short bars").that(s[2][4]).isWithin(0.01f).of(1.25f);
        assertWithMessage("short bar step").that(s[2][5]).isWithin(0.01f).of(12.5f);
        assertWithMessage("short dashes in a quarter (0 .. 90, 14)").that(FocusChart.barAngles(s[6]).length).isEqualTo(14);
        assertWithMessage("short outer ring").that(s[7][1]).isWithin(0.01f).of(211.5f);
        assertWithMessage("short page clear").that(FocusChart.page(FocusChart.SHORT)).isEqualTo(0);
        assertWithMessage("short chart has no line").that(FocusChart.line(FocusChart.SHORT)).isNull();
    }

    @Test void theDialInTheMiddle() {
        // centre dial (img_logo_focus3, lefta_new, righta_new)
        assertWithMessage("96 ticks").that(Math.round(360f / FocusChart.TICK_STEP)).isEqualTo(96);
        assertWithMessage("12 grey parts").that(Math.round(360f / FocusChart.GREY_STEP)).isEqualTo(12);
        assertWithMessage("30 inner dashes").that(Math.round(360f / FocusChart.INNER_STEP)).isEqualTo(30);
        assertWithMessage("4 outer arcs").that(Math.round(360f / FocusChart.OUTER_STEP)).isEqualTo(4);
        assertWithMessage("rings turn 10 degrees per step").that(FocusChart.TURN_STEP).isWithin(0.01f).of(10f);
    }

    @Test void whichChartAScreenOpensWith() {
        // styles
        assertWithMessage("OFF opens without the chart")
                .that(!FocusChart.shownAtOpen(FocusChart.OFF) && FocusChart.shownAtOpen(FocusChart.FULL) && FocusChart.shownAtOpen(FocusChart.SHORT)).isTrue();
        assertWithMessage("OK on OFF draws the full chart").that(FocusChart.drawn(FocusChart.OFF)).isEqualTo(FocusChart.FULL);
        assertWithMessage("no profile = full").that(FocusChart.style(null)).isEqualTo(FocusChart.FULL);
    }

    @Test void theFrameAtTheEdge() {
        // edge frame: keystone_zoom_bk 2 black (the page), 2 grey #858585, 4 white; keystone_zoom_move_bk 4 white
        float[][] fb = EdgeFrame.bands(EdgeFrame.FRAME);
        assertWithMessage("frame bands 2..4 grey, 4..8 white")
                .that(fb.length == 2 && fb[0][0] == 2 && fb[0][1] == 4 && fb[1][0] == 4 && fb[1][1] == 8
                        && EdgeFrame.colours(EdgeFrame.FRAME)[0] == 0xFF858585 && EdgeFrame.colours(EdgeFrame.FRAME)[1] == 0xFFFFFFFF).isTrue();
        float[][] gb = EdgeFrame.bands(EdgeFrame.GUIDES);
        assertWithMessage("guides edge 0..4 white").that(gb.length == 1 && gb[0][0] == 0 && gb[0][1] == 4).isTrue();
        assertWithMessage("page black (color_33)").that(EdgeFrame.PAGE).isEqualTo(0xFF000000);
        assertWithMessage("frame has no guides").that(EdgeFrame.guides(EdgeFrame.FRAME).length).isEqualTo(0);
        assertWithMessage("guide lines").that(EdgeFrame.guides(EdgeFrame.GUIDES).length).isEqualTo(12);
        // dashes against the stock pixel runs
        List<float[]> d = EdgeFrame.dashes(9, 1911, 9);
        assertWithMessage("y 135: first dash 9..14, last 1905..1910")
                .that(d.get(0)[0] == 9 && d.get(0)[1] == 15 && d.get(d.size() - 1)[0] == 1905 && d.get(d.size() - 1)[1] == 1911).isTrue();
        assertWithMessage("y 135: 159 dashes").that(d.size()).isEqualTo(159);
        d = EdgeFrame.dashes(9, 755, 9);
        assertWithMessage("y 270 left ends in the cut dash 753..754").that(d.get(d.size() - 1)[0] == 753 && d.get(d.size() - 1)[1] == 755).isTrue();
        d = EdgeFrame.dashes(1165, 1911, 9);
        assertWithMessage("y 270 right starts with the cut dash 1165..1166, then 1173")
                .that(d.get(0)[0] == 1165 && d.get(0)[1] == 1167 && d.get(1)[0] == 1173).isTrue();
        d = EdgeFrame.dashes(4, 617, 11);
        assertWithMessage("centre line left: 4, then 11..16, last 611..616")
                .that(d.get(0)[0] == 4 && d.get(0)[1] == 5 && d.get(1)[0] == 11 && d.get(d.size() - 1)[0] == 611 && d.get(d.size() - 1)[1] == 617).isTrue();
        d = EdgeFrame.dashes(879, 1072, 10);
        assertWithMessage("centre column bottom: 879, then 886, last 1066..1071")
                .that(d.get(0)[0] == 879 && d.get(0)[1] == 880 && d.get(1)[0] == 886 && d.get(d.size() - 1)[0] == 1066 && d.get(d.size() - 1)[1] == 1072).isTrue();
    }

    @Test void theChartOfEveryModel() {
        // every model's style: the MIRA line short (feature.xml support_af_type 2), the Play 6 off, every other full
        int models = 0;
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            if (!p.has(FeatureId.FOCUS_MANUAL)) continue;
            models++;
            String raw = p.text(FeatureId.FOCUS_MANUAL, "chart");
            assertWithMessage(x.code + ": chart word known")
                    .that(raw == null || raw.equals(FocusChart.SHORT) || raw.equals(FocusChart.OFF) || raw.equals(FocusChart.FULL)).isTrue();
            String want = x.code.matches("g010[49]|g0110") ? FocusChart.SHORT
                    : x.code.equals("g0058") ? FocusChart.OFF : FocusChart.FULL;
            assertWithMessage(x.code + ": chart " + want).that(want).isEqualTo(FocusChart.style(p));
            assertWithMessage(x.code + ": geometry screens show the focus chart it draws")
                    .that(FocusChart.drawn(want).equals(FocusChart.geometry(p)) && !FocusChart.OFF.equals(FocusChart.geometry(p))).isTrue();
        }
        assertWithMessage("profiles with manual focus read (" + models + ")").that(models >= 20).isTrue();
        // the geometry screens' test chart: the model's focus chart, the full one without a profile
        assertWithMessage("geometry chart without a profile: full").that(FocusChart.geometry(null)).isEqualTo(FocusChart.FULL);
    }

    /** The row of the zoom names the shift too, as the stocks do, but on the one lens whose screen has no page that moves the picture. */
    @Test void theRowOfTheZoomSaysWhetherItsScreenMovesThePicture() {
        for (Model x : Model.all()) if (x.menu.has(FeatureId.ZOOM)) assertWithMessage(x.code).that(x.menu.title(FeatureId.ZOOM))
                .isEqualTo(x.code.equals("g0130") ? R.string.lumen_m_panel_optical_zoom : R.string.lumen_m_optical_zoom_and_shift);
        assertThat(Model.all().stream().filter(x -> x.menu.has(FeatureId.ZOOM)).map(x -> x.code).toList()).containsAtLeast("g0111", "g0153", "g0130", "g0082");
        for (FeatureId f : FeatureId.values()) if (f != FeatureId.ZOOM) assertThat(Model.all().iterator().next().menu.title(f)).isEqualTo(f.title);
        String profile = "{\"schema\": 1, \"device\": \"x\", \"model\": \"m\", \"features\": {\"zoom\": {\"shift\": \"none\"}}, "
                + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        assertThat(MenuProfile.parse(profile).problems()).isEmpty();
        assertThat(MenuProfile.parse(profile.replace("\"none\"}}", "\"lens\"}}")).ok()).isFalse();
    }

    @Test void okOnAGeometryScreenIsAPressOrAHold() {
        // OkPress: OK on the geometry screens, a short press (the test chart) or a hold (the screen's second key)
        OkPress k = new OkPress();
        assertWithMessage("short: nothing at its DOWN").that(k.feed(0, 0, 0, 0, false)).isEqualTo(OkPress.NONE);
        assertWithMessage("short: SHORT at its UP").that(k.feed(1, 0, 0, 120, false)).isEqualTo(OkPress.SHORT);
        assertWithMessage("a lone UP (its DOWN went to another surface): nothing").that(k.feed(1, 0, 3000, 3010, false)).isEqualTo(OkPress.NONE);
        k.feed(0, 0, 1000, 1000, false);
        assertWithMessage("repeat before the hold time: nothing").that(k.feed(0, 1, 1000, 1500, false)).isEqualTo(OkPress.NONE);
        assertWithMessage("hold: HOLD at the hold time").that(k.feed(0, 2, 1000, 1000 + OkPress.HOLD_MS, false)).isEqualTo(OkPress.HOLD);
        assertWithMessage("hold: only once").that(k.feed(0, 3, 1000, 1050 + OkPress.HOLD_MS, false)).isEqualTo(OkPress.NONE);
        assertWithMessage("hold: its release is nothing").that(k.feed(1, 0, 1000, 1100 + OkPress.HOLD_MS, false)).isEqualTo(OkPress.NONE);
        k.feed(0, 0, 4000, 4000, false);
        assertWithMessage("a cancelled UP: nothing").that(k.feed(1, 0, 4000, 4050, true)).isEqualTo(OkPress.NONE);
        k.feed(0, 0, 5000, 5000, false);
        assertWithMessage("after a cancel a new press is short again").that(k.feed(1, 0, 5000, 5100, false)).isEqualTo(OkPress.SHORT);
        assertWithMessage("OK keys: centre, enter, numpad enter; not the arrows, MENU, BACK")
                .that(OkPress.isOk(23) && OkPress.isOk(66) && OkPress.isOk(160) && !OkPress.isOk(21) && !OkPress.isOk(82) && !OkPress.isOk(4)).isTrue();
        assertWithMessage("hold time = the keystone reset hold").that(OkPress.HOLD_MS).isEqualTo(800);
    }
}

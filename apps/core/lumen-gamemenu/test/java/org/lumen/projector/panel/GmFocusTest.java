// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** Where a key leads in the game menu: over the dock, the presets and the popups, with the crosshair and with the shifted picture. */
final class GmFocusTest {
    private static void ok(boolean c, String what) {
        assertWithMessage(what).that(c).isTrue();
    }

    private static void eq(Object got, Object want, String what) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    private static String arr(int[] a) { return Arrays.toString(a); }

    @Test void theFocus() {
        int D = GmFocus.Z_DOCK, P = GmFocus.Z_PRESETS;
        eq(arr(GmFocus.move(D, 0, 0, GmFocus.LEFT, 10, 3)), "[0, 0, 0]", "dock LEFT at the first tile stays");
        eq(arr(GmFocus.move(D, 9, 9, GmFocus.RIGHT, 10, 3)), "[0, 9, 9]", "dock RIGHT at the last tile stays");
        eq(arr(GmFocus.move(D, 4, 4, GmFocus.RIGHT, 10, 3)), "[0, 5, 5]", "dock RIGHT");
        eq(arr(GmFocus.move(D, 4, 4, GmFocus.LEFT, 10, 3)), "[0, 3, 3]", "dock LEFT");
        eq(arr(GmFocus.move(D, 0, 0, GmFocus.UP, 10, 3)), "[1, 0, 0]", "UP from the first tile to Competitive");
        eq(arr(GmFocus.move(D, 5, 5, GmFocus.UP, 10, 3)), "[1, 1, 5]", "UP from the middle to Balance");
        eq(arr(GmFocus.move(D, 9, 9, GmFocus.UP, 10, 3)), "[1, 2, 9]", "UP from the last tile to Story");
        eq(arr(GmFocus.move(D, 3, 3, GmFocus.DOWN, 10, 3)), "[0, 3, 3]", "DOWN on the dock stays");
        eq(arr(GmFocus.move(P, 1, 7, GmFocus.DOWN, 10, 3)), "[0, 7, 7]", "DOWN from presets back to the remembered tile");
        eq(arr(GmFocus.move(P, 2, 7, GmFocus.RIGHT, 10, 3)), "[1, 2, 7]", "presets RIGHT at the end stays");
        eq(arr(GmFocus.move(P, 0, 7, GmFocus.LEFT, 10, 3)), "[1, 0, 7]", "presets LEFT at the start stays");
        eq(arr(GmFocus.move(P, 0, 7, GmFocus.RIGHT, 10, 3)), "[1, 1, 7]", "presets RIGHT");
        eq(arr(GmFocus.move(P, 1, 7, GmFocus.UP, 10, 3)), "[1, 1, 7]", "UP on presets stays");
        eq(arr(GmFocus.move(P, 0, 12, GmFocus.DOWN, 6, 3)), "[0, 5, 12]", "remembered tile clamped to a shorter dock");
        eq(GmFocus.presetBelow(2, 6, 3), 1, "6 tiles: third tile under Balance");
        eq(GmFocus.presetBelow(0, 1, 3), 0, "one tile: Competitive");
        eq(GmFocus.popupMove(0, GmFocus.UP, 4), 0, "popup UP at the top stays");
        eq(GmFocus.popupMove(3, GmFocus.DOWN, 4), 3, "popup DOWN at the bottom stays");
        eq(GmFocus.popupMove(1, GmFocus.DOWN, 4), 2, "popup DOWN");
        eq(GmFocus.popupMove(1, GmFocus.LEFT, 4), 1, "popup LEFT does nothing");
    }

    @Test void theCrosshair() {
        int S = GmFocus.AIM_ROW_STYLE, C = GmFocus.AIM_ROW_COLOUR;
        eq(arr(GmFocus.aimMove(S, 0, 0, GmFocus.LEFT)), "[1, 9, 0]", "style LEFT wraps to the last");
        eq(arr(GmFocus.aimMove(S, 9, 0, GmFocus.RIGHT)), "[1, 0, 0]", "style RIGHT wraps to the first");
        eq(arr(GmFocus.aimMove(S, 2, 0, GmFocus.DOWN)), "[1, 7, 0]", "DOWN to the second line");
        eq(arr(GmFocus.aimMove(S, 7, 0, GmFocus.DOWN)), "[2, 7, 0]", "DOWN from the second line to the colours");
        eq(arr(GmFocus.aimMove(S, 7, 0, GmFocus.UP)), "[1, 2, 0]", "UP to the first line");
        eq(arr(GmFocus.aimMove(S, 2, 0, GmFocus.UP)), "[0, 2, 0]", "UP from the first line to the switch");
        eq(arr(GmFocus.aimMove(C, 0, 0, GmFocus.LEFT)), "[2, 0, 4]", "colour LEFT wraps");
        eq(arr(GmFocus.aimMove(C, 0, 4, GmFocus.RIGHT)), "[2, 0, 0]", "colour RIGHT wraps");
        eq(arr(GmFocus.aimMove(C, 0, 1, GmFocus.DOWN)), "[3, 0, 1]", "colours DOWN to Move");
        eq(arr(GmFocus.aimMove(GmFocus.AIM_ROW_MOVE, 0, 1, GmFocus.DOWN)), "[3, 0, 1]", "Move is the last row");
        eq(arr(GmFocus.aimMove(GmFocus.AIM_ROW_TOGGLE, 3, 1, GmFocus.LEFT)), "[0, 3, 1]", "LEFT on the switch does nothing");
        eq(GmFocus.AIM_COLOURS[0], 0xFF51E915, "stock default colour first");
        eq(GmFocus.AIM_COLOURS.length, 5, "5 colours");
        eq(arr(GmFocus.aimNudge(960, 540, GmFocus.LEFT)), "[954, 540]", "nudge 6 px");
        eq(arr(GmFocus.aimNudge(80, 80, GmFocus.UP)), "[80, 80]", "top edge kept");
        eq(arr(GmFocus.aimNudge(1840, 1000, GmFocus.RIGHT)), "[1840, 1000]", "right edge kept");
        eq(arr(GmFocus.aimNudge(1840, 1000, GmFocus.DOWN)), "[1840, 1000]", "bottom edge kept");
        eq(arr(GmFocus.aimNudge(83, 500, GmFocus.LEFT)), "[80, 500]", "clamped at the left");
        // stock draws both in its HDMI activity under the game menu activity: the open menu covers them
        ok(GmFocus.layerAim(false, false, true), "menu closed: the layer draws the crosshair");
        ok(!GmFocus.layerAim(true, false, true), "menu open: not the layer, the menu draws it under itself");
        ok(GmFocus.layerAim(true, true, false) && GmFocus.layerAim(true, true, true), "moving: the layer draws it");
        ok(!GmFocus.layerAim(false, false, false), "crosshair off: nothing");
        ok(GmFocus.layerFps(false, GmModel.FPS_LEFT) && !GmFocus.layerFps(true, GmModel.FPS_LEFT), "frame counter: layer only with the menu closed");
        ok(!GmFocus.layerFps(false, 0), "frame counter off: nothing");
        ok(GmFocus.menuAim(false, true) && !GmFocus.menuAim(true, true) && !GmFocus.menuAim(false, false), "under the menu: on and not moving");
    }

    /** The band in UI lines from the panel area (vOffset = 1080f / disp_height), 3 lines per key kept on screen, the panel line sent = (int) (top / vOffset). */
    @Test void theBandOfTheShift() {
        int[] band = GmShift.band(new int[] {0, 257, 3840, 1646, 2160});
        eq(band[0] + "," + band[1], "128,823", "21:9 on the 2160-line panel, band top 128 height 823 (stock casts)");
        int[] one = GmShift.band(new int[] {0, 129, 1920, 823, 0});
        eq(one[0] + "," + one[1], "129,823", "unknown panel lines, vOffset 1 (stock start value)");
        eq(GmShift.nudge(128, 823, GmFocus.UP), 125, "UP 3 lines");
        eq(GmShift.nudge(128, 823, GmFocus.DOWN), 131, "DOWN 3 lines");
        eq(GmShift.nudge(2, 823, GmFocus.UP), 0, "top kept at 0");
        eq(GmShift.nudge(256, 823, GmFocus.DOWN), 257, "bottom kept on screen (1080 - 823)");
        eq(GmShift.nudge(257, 823, GmFocus.DOWN), 257, "no move past the bottom");
        eq(GmShift.nudge(128, 823, GmFocus.LEFT), 128, "LEFT moves nothing");
        eq(GmShift.wire(131, 2160), 262, "panel line (int) (131 / 0.5)");
        eq(GmShift.wire(125, 1080), 125, "panel line on a 1080-line panel");
        eq(GmShift.wire(101, 2000), 187, "panel line truncated as stock (101 / 0.54)");
    }
}

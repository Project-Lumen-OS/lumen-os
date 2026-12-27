// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.Arrow;

/** Where a key of the remote leads: over the dock and the presets, in a popup, and with the crosshair. Plain Java. */
final class GmFocus {
    private GmFocus() {}

    enum Zone { DOCK, PRESETS }

    /** The tile or the preset with the focus, and the tile that DOWN from the presets goes back to. */
    record Place(Zone zone, int at, int lastDock) {}

    /**
     * Where {@code key} leads from {@code p}. Dock: LEFT / RIGHT along the tiles (no wrap),
     * UP to the preset below the tile's third of the dock. Presets: LEFT / RIGHT, DOWN back to the remembered tile.
     */
    static Place move(Place p, Arrow key, int tiles, int presets) {
        if (tiles <= 0) return new Place(Zone.PRESETS, clamp(p.at, presets), 0);
        int step = key == Arrow.LEFT ? -1 : key == Arrow.RIGHT ? 1 : 0;
        if (p.zone == Zone.DOCK) {
            if (key == Arrow.UP) return new Place(Zone.PRESETS, presetBelow(p.at, tiles, presets), p.at);
            int at = clamp(p.at + step, tiles);
            return new Place(Zone.DOCK, at, at);
        }
        if (key == Arrow.DOWN) return new Place(Zone.DOCK, clamp(p.lastDock, tiles), p.lastDock);
        return new Place(Zone.PRESETS, clamp(p.at + step, presets), p.lastDock);
    }

    private static int clamp(int at, int count) { return Math.max(0, Math.min(count - 1, at)); }

    static int presetBelow(int tile, int tiles, int presets) { return clamp(tile * presets / Math.max(1, tiles), presets); }

    /** Popup list: UP / DOWN clamp; returns the new row. */
    static int popupMove(int row, Arrow key, int rows) {
        if (key == Arrow.UP) return Math.max(0, row - 1);
        if (key == Arrow.DOWN) return Math.min(rows - 1, row + 1);
        return row;
    }

    // ---- the crosshair: its popup (the switch, styles 5 x 2, colours, move) and its place on the screen
    enum AimRow { TOGGLE, STYLE, COLOUR, MOVE }

    /** The row with the focus, and the style and the colour that are chosen. */
    record Aim(AimRow row, int style, int colour) {}

    static final int AIM_STYLES = 10, AIM_COLS = 5;
    /** Colours of the crosshair, the stock default #51E915 first. */
    static final int[] AIM_COLOURS = {0xFF51E915, 0xFFFFE600, 0xFF1A8DF2, 0xFFF62522, 0xFFFFFFFF};

    /**
     * A key in the popup of the crosshair: in the style grid LEFT / RIGHT walk all styles (wrapping), DOWN on the
     * first line goes to the second line, UP on the second line to the first; in the colours LEFT / RIGHT wrap; other
     * UP / DOWN move between rows.
     */
    static Aim aimMove(Aim a, Arrow key) {
        int step = key == Arrow.LEFT ? -1 : key == Arrow.RIGHT ? 1 : 0;
        if (a.row == AimRow.STYLE) {
            if (step != 0) return new Aim(a.row, Math.floorMod(a.style + step, AIM_STYLES), a.colour);
            if (key == Arrow.DOWN && a.style < AIM_COLS) return new Aim(a.row, a.style + AIM_COLS, a.colour);
            if (key == Arrow.UP && a.style >= AIM_COLS) return new Aim(a.row, a.style - AIM_COLS, a.colour);
        }
        if (a.row == AimRow.COLOUR && step != 0) return new Aim(a.row, a.style, Math.floorMod(a.colour + step, AIM_COLOURS.length));
        AimRow[] rows = AimRow.values();
        return new Aim(rows[popupMove(a.row.ordinal(), key, rows.length)], a.style, a.colour);
    }

    /**
     * Where the crosshair and the frame counter are drawn. Stock xhplayer draws them inside its HDMI activity
     * (InputActivity GameView: CrossHairCell, FpsCell; their visibility is their own switch only) and its game menu is a
     * translucent activity above it (GameMenuActivity), so the open menu covers them. Here the layer window draws them
     * while the menu is closed; while it is open the menu draws them as its bottom layer (GmView: under the shade, the
     * cards, the dock and the popups) and the layer keeps only the crosshair being moved (Lumen's move mode).
     */
    static boolean layerAim(boolean menu, boolean moving, boolean aimOn) { return moving || (aimOn && !menu); }

    /** The frame counter of the layer window: only while the menu is closed (the menu draws it under itself). */
    static boolean layerFps(boolean menu, int fpsPos) { return fpsPos != 0 && !menu; }

    /** The crosshair the open menu draws under itself: switched on and not being moved (the layer shows that one). */
    static boolean menuAim(boolean moving, boolean aimOn) { return aimOn && !moving; }

    /** The crosshair in design px (1920 x 1080): 6 px per key, kept 80 px off the edges. */
    static final int AIM_STEP = 6, AIM_MIN_X = 80, AIM_MAX_X = 1840, AIM_MIN_Y = 80, AIM_MAX_Y = 1000;

    static int[] aimNudge(int x, int y, Arrow key) {
        int dx = key == Arrow.LEFT ? -AIM_STEP : key == Arrow.RIGHT ? AIM_STEP : 0;
        int dy = key == Arrow.UP ? -AIM_STEP : key == Arrow.DOWN ? AIM_STEP : 0;
        return new int[] {Math.max(AIM_MIN_X, Math.min(AIM_MAX_X, x + dx)), Math.max(AIM_MIN_Y, Math.min(AIM_MAX_Y, y + dy))};
    }
}

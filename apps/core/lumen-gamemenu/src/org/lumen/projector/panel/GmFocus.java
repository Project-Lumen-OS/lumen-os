// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/** Where a key of the remote leads: over the dock and the presets, in a popup, and with the crosshair. Plain Java. */
final class GmFocus {
    private GmFocus() {}

    static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3;
    static final int Z_DOCK = 0, Z_PRESETS = 1;

    /**
     * Next focus {zone, index, rememberedDockIndex} for a D-pad key. Dock: LEFT / RIGHT along the tiles (no wrap),
     * UP to the preset below the tile's third of the dock. Presets: LEFT / RIGHT, DOWN back to the remembered tile.
     */
    static int[] move(int zone, int idx, int lastDock, int key, int tiles, int presets) {
        if (tiles <= 0) return new int[] {Z_PRESETS, Math.max(0, Math.min(idx, presets - 1)), 0};
        if (zone == Z_DOCK) {
            switch (key) {
                case LEFT: return new int[] {Z_DOCK, Math.max(0, idx - 1), Math.max(0, idx - 1)};
                case RIGHT: return new int[] {Z_DOCK, Math.min(tiles - 1, idx + 1), Math.min(tiles - 1, idx + 1)};
                case UP: return new int[] {Z_PRESETS, presetBelow(idx, tiles, presets), idx};
                default: return new int[] {Z_DOCK, idx, idx};
            }
        }
        switch (key) {
            case LEFT: return new int[] {Z_PRESETS, Math.max(0, idx - 1), lastDock};
            case RIGHT: return new int[] {Z_PRESETS, Math.min(presets - 1, idx + 1), lastDock};
            case DOWN: return new int[] {Z_DOCK, Math.max(0, Math.min(tiles - 1, lastDock)), lastDock};
            default: return new int[] {Z_PRESETS, idx, lastDock};
        }
    }

    static int presetBelow(int idx, int tiles, int presets) {
        if (presets <= 0) return 0;
        return Math.max(0, Math.min(presets - 1, idx * presets / Math.max(1, tiles)));
    }

    /** Popup list: UP / DOWN clamp; returns the new row. */
    static int popupMove(int row, int key, int rows) {
        if (key == UP) return Math.max(0, row - 1);
        if (key == DOWN) return Math.min(rows - 1, row + 1);
        return row;
    }

    // ---- the crosshair: its popup (the switch, styles 5 x 2, colours, move) and its place on the screen
    static final int AIM_ROW_TOGGLE = 0, AIM_ROW_STYLE = 1, AIM_ROW_COLOUR = 2, AIM_ROW_MOVE = 3, AIM_ROWS = 4;
    static final int AIM_STYLES = 10, AIM_COLS = 5;
    /** Colours of the crosshair, the stock default #51E915 first. */
    static final int[] AIM_COLOURS = {0xFF51E915, 0xFFFFE600, 0xFF1A8DF2, 0xFFF62522, 0xFFFFFFFF};

    /**
     * Crosshair popup key {row, style, colour}: in the style grid LEFT / RIGHT walk all styles (wrapping), DOWN on the
     * first line goes to the second line, UP on the second line to the first; in the colours LEFT / RIGHT wrap; other
     * UP / DOWN move between rows.
     */
    static int[] aimMove(int row, int style, int colour, int key) {
        if (row == AIM_ROW_STYLE) {
            if (key == LEFT) return new int[] {row, (style + AIM_STYLES - 1) % AIM_STYLES, colour};
            if (key == RIGHT) return new int[] {row, (style + 1) % AIM_STYLES, colour};
            if (key == DOWN && style < AIM_COLS) return new int[] {row, style + AIM_COLS, colour};
            if (key == UP && style >= AIM_COLS) return new int[] {row, style - AIM_COLS, colour};
        }
        if (row == AIM_ROW_COLOUR) {
            int n = AIM_COLOURS.length;
            if (key == LEFT) return new int[] {row, style, (colour + n - 1) % n};
            if (key == RIGHT) return new int[] {row, style, (colour + 1) % n};
        }
        return new int[] {popupMove(row, key, AIM_ROWS), style, colour};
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

    static int[] aimNudge(int x, int y, int key) {
        int dx = key == LEFT ? -AIM_STEP : key == RIGHT ? AIM_STEP : 0;
        int dy = key == UP ? -AIM_STEP : key == DOWN ? AIM_STEP : 0;
        return new int[] {Math.max(AIM_MIN_X, Math.min(AIM_MAX_X, x + dx)), Math.max(AIM_MIN_Y, Math.min(AIM_MAX_Y, y + dy))};
    }
}

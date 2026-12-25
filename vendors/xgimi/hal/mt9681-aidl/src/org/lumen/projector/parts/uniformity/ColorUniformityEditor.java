// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import org.lumen.projector.geometry.Keystone;

/**
 * The state of the colour uniformity editor (stock ColorUniformityView + ColorUniformityRepository), plain Java,
 * host-tested; ColorUniformityActivity draws it and routes the keys. Every vendor call is caught here as the stock
 * runCatching does (a failure reads as -1 / no data), so a refused or failed call never closes the editor.
 *  - open: the vendor's info (217) gives the mode and the gain range; no answer or not supported = the editor is
 *    refused (the stock would show a grid that changes nothing); the grid of the mode (220), else every cell at the top
 *    of the range;
 *  - OK on a cell reads that cell again (218, and the range) before the panel shows it;
 *  - each arrow on R / G / B moves that channel by one within the range and saves the cell at once (219), the whole
 *    grid (221) only when the cell call fails;
 *  - the block size switch asks first when the mode has user data (stock color_uniformity_switch_mode_dialog), then
 *    switches (222) and reads the new mode's grid with the selection back at the top left;
 *  - reset clears the current mode (223 scope 0) and reads it again, or shows the defaults if the vendor refuses.
 */
final class ColorUniformityEditor {
    /** {@link #requestMode} answers */
    static final int SAME = 0, CONFIRM = 1, SWITCHED = 2;

    private final UniformityHal hal;
    int mode = ColorUniformity.BASIC, col, row;
    int[] range = {ColorUniformity.DEFAULT_MIN, ColorUniformity.DEFAULT_MAX};
    int[][] values = defaults(ColorUniformity.BASIC, range);
    boolean hasUserData;

    ColorUniformityEditor(UniformityHal hal) { this.hal = hal; }

    /** Reads the vendor's state; false when the vendor does not offer the adjustment. */
    boolean open() {
        int[] info = info();
        if (info == null) return false;
        range = ColorUniformity.range(info[5], info[6]);
        mode = ColorUniformity.modeOf(info[2], info[3], info[4]);
        load();
        return true;
    }

    int[] selected() { return values[index()]; }

    int index() { return row * ColorUniformity.cols(mode) + col; }

    void move(int dc, int dr) {
        col = ColorUniformity.wrap(col, dc, ColorUniformity.cols(mode));
        row = ColorUniformity.wrap(row, dr, ColorUniformity.rows(mode));
    }

    /** stock openParamPanel: the chosen cell and the range read again (loadCell) */
    void openPanel() {
        int[] info = info();
        if (info != null) range = ColorUniformity.range(info[5], info[6]);
        int[] c = null;
        try {
            c = hal.uniformityCell(mode, row, col);
        } catch (Exception ignored) { }
        if (c != null && c[0] == 0) {
            int[] rgb = {c[3], c[4], c[5]};
            if (ColorUniformity.inRange(rgb, range)) values[index()] = rgb;
        }
    }

    /** One step of a channel (stock adjustChannel): false when the value is already at its end. */
    boolean adjust(int channel, int delta) {
        int[] now = selected(), next = ColorUniformity.withChannel(now, channel, delta, range);
        if (java.util.Arrays.equals(now, next)) return false;
        values[index()] = next;
        hasUserData = true;
        boolean saved = false;
        try {
            saved = hal.uniformityCellSet(mode, row, col, next);
        } catch (Exception ignored) { }
        if (!saved) {
            try {
                hal.uniformityGridSet(mode, values);
            } catch (Exception ignored) { }
        }
        return true;
    }

    int requestMode(int newMode) {
        if (newMode == mode) return SAME;
        if (hasUserData) return CONFIRM;
        switchMode(newMode);
        return SWITCHED;
    }

    void switchMode(int newMode) {
        try {
            hal.uniformityMode(newMode);
        } catch (Exception ignored) { }
        mode = newMode;
        col = 0;
        row = 0;
        load();
    }

    void resetCurrent() {
        int r = -1;
        try {
            r = hal.uniformityReset(mode, ColorUniformity.RESET_CURRENT);
        } catch (Exception ignored) { }
        if (r == 0) {
            load();
        } else {
            values = defaults(mode, range);
            hasUserData = true;
        }
    }

    /**
     * stock GmDisplayManager.isAccurateKeyStone (GmTrapzoidUtils.isTrapzoid, gmui API 300 and up): the vendor's
     * isKeystoneAdjusted for the keystone mode when it answers, else the four corners against the output timing;
     * any failure = not adjusted (the stock simpleCatch).
     */
    static boolean keystoneAdjusted(UniformityHal h) {
        try {
            boolean[] a = null;
            try {
                a = h.keystoneAdjusted(Keystone.MODE_FOUR_POINT);
            } catch (Exception ignored) { }
            if (a != null && a[0]) return a[1];
            Keystone.Grid g = h.keystoneGet();
            int[] size = h.outputSize();
            return ColorUniformity.cornersMoved(g.x, g.y, size[0], size[1]);
        } catch (Exception e) {
            return false;
        }
    }

    private int[] info() {
        try {
            int[] i = hal.uniformityInfo();
            return i != null && i[0] == 0 && i[1] != 0 ? i : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void load() {
        ColorUniformity.Grid g = null;
        try {
            g = hal.uniformityGrid(mode);
        } catch (Exception ignored) { }
        int[][] v = g == null ? null : g.values(mode, range);
        values = v != null ? v : defaults(mode, range);
        hasUserData = v != null && g.hasUserData;
    }

    static int[][] defaults(int mode, int[] range) {
        int[][] v = new int[ColorUniformity.cells(mode)][];
        for (int i = 0; i < v.length; i++) v[i] = new int[]{range[1], range[1], range[1]};
        return v;
    }
}

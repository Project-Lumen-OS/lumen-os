// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.Arrow;

/** The numbers of the screen shift (stock ScreenOffsetDialog): the 21:9 or 32:9 picture as a band on the lines of the UI and of the panel. Plain Java. */
final class GmShift {
    private GmShift() {}

    /** GameMenu.Io.shift ops. */
    static final int READ = 0, MOVE = 1, RESET = 2;
    /** Stock ScreenOffsetDialog: 3 UI lines per UP / DOWN on the 1080-line UI. */
    static final int STEP = 3, UI_LINES = 1080;

    /** Stock vOffset = 1080f / the panel lines (DM 57 disp_height); 1 while unknown (the stock field's start value). */
    static float scale(int panel) { return panel > 0 ? UI_LINES / (float) panel : 1f; }

    /** The band in UI lines {top, height} of an Io.shift answer {left, top, width, height, panel} (stock initDisplayArea). */
    static int[] band(int[] a) {
        float k = scale(a[4]);
        return new int[] {(int) (a[1] * k), (int) (a[3] * k)};
    }

    /** UP / DOWN: the band top 3 lines up or down, kept on the screen (stock dispatchKeyEvent); other keys: as is. */
    static int nudge(int top, int height, Arrow key) {
        if (key == Arrow.UP) return Math.max(0, top - STEP);
        if (key == Arrow.DOWN) return Math.max(0, Math.min(UI_LINES - height, top + STEP));
        return top;
    }

    /** The panel line stock sends for a UI top: (int) (top / vOffset). */
    static int wire(int top, int panel) { return (int) (top / scale(panel)); }
}

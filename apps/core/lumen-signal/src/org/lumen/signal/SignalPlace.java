// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import org.lumen.ui.theme.Theme;

/**
 * Where the panel sits, in design px of the 1920x1080 interface (scaled to the screen by SignalWindow):
 * a compact card with small, calm type (a 100 inch picture reads it well), inside the title safe area and
 * below an app's header (the first card covered the Lumen Home clock and gear). Pure, host tested.
 */
public final class SignalPlace {
    private SignalPlace() {}

    public static final int SCREEN_W = 1920;
    /** Title safe area (EBU R 95: 5 % of the width and of the height, lumen-ui Theme.Space.MARGIN / SAFE). */
    public static final int SAFE_X = Theme.Space.MARGIN, SAFE_Y = Theme.Space.SAFE;
    /** The lowest app header we know: Lumen Home 2.0 (its bottom at 112 when measured), plus a gap. */
    public static final int HEADER_BOTTOM = 112, HEADER_GAP = Theme.Space.MENU_TITLE_GAP_OVERLAY;
    /** The small card: top right, below the header. */
    public static final int CARD_W = 440, CARD_TOP = HEADER_BOTTOM + HEADER_GAP, CARD_RIGHT = SAFE_X;
    /** The full panel: right side, the whole title safe height (it takes the keys while open). */
    public static final int SHEET_W = 560, SHEET_TOP = SAFE_Y, SHEET_RIGHT = SAFE_X, SHEET_BOTTOM = SAFE_Y;

    /** The full panel's height on a screen {@code screenH} px high at scale {@code px}. */
    public static int sheetHeight(int screenH, float px) {
        return screenH - Math.round((SHEET_TOP + SHEET_BOTTOM) * px);
    }
}

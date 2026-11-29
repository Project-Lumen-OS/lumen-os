// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.text.Layout;
import android.util.TypedValue;
import android.widget.TextView;

import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The measures of the two-pane page ({@link TwoPane}): design px of the 1920x1080 interface, taken from the approved
 * mock (report screen option A, owner pick 2026-11-26). Type, spacing, radii, shadow and focus come from the theme
 * ({@link Theme}); colours from the shared {@link org.lumen.ui.Palette}; what is left here is the page's own geometry.
 */
public final class PaneStyle {
    private PaneStyle() {}

    // ------------------------------------------------------------------ the guide (left) and the pane (right)
    static final int GUIDE_W = 800, GUIDE_PAD_START = Theme.Space.S120, GUIDE_PAD_END = Theme.Space.S72,
            PAD_BOTTOM = Theme.Space.S120;
    static final int PANE_PAD_START = Theme.Space.S64, PANE_PAD_END = Theme.Space.S120, GAP = Theme.Space.S12,
            GAP_DENSE = Theme.Space.S4;
    static final int FOOT_W = 620, FOOT_BOTTOM = Theme.Space.S72, FOOT_ICON = 26, FOOT_GAP = Theme.Space.S14;
    /** The field's glow: centre at 30 % / 10 % of the screen, radius in design px. */
    static final float GLOW_X = 0.3f, GLOW_Y = 0.1f;
    static final int GLOW_R = 1000; // theme: the glow's reach, page geometry

    // ------------------------------------------------------------------ type: size, weight, line height (x size)
    static final int CRUMB = Theme.Type.T26, W_CRUMB = Theme.Weight.MEDIUM, CRUMB_GAP = Theme.Space.S22;
    static final int TITLE = Theme.Type.PAGE_TITLE, W_TITLE = Theme.Weight.PAGE_TITLE;
    static final float TITLE_LH = 1.08f, TITLE_TRACK = -0.015f;
    static final int BODY = Theme.Type.PAGE_BODY, BODY_GAP = Theme.Space.S28;
    static final float BODY_LH = 1.42f;
    static final int META_LABEL = Theme.Type.T24, META_VALUE = Theme.Type.T30, W_META = Theme.Weight.MEDIUM,
            META_GAP = Theme.Space.S56, META_VALUE_GAP = Theme.Space.S8;
    static final int FOOT = Theme.Type.T22;
    static final float FOOT_LH = 1.35f;

    // ------------------------------------------------------------------ rows
    static final int ROW_H = 108, ROW_PAD = Theme.Space.S32, ROW_RADIUS = Theme.Radius.ROW, ROW_ICON = 36,
            ROW_ICON_GAP = Theme.Space.S28;
    static final int ROW_TITLE = Theme.Type.PAGE_ROW, W_ROW_TITLE = Theme.Weight.PAGE_ROW, ROW_SUB = Theme.Type.T24,
            ROW_SUB_GAP = Theme.Space.S6;
    static final float ROW_FOCUS_SCALE = Theme.Focus.PANE_ROW, SUB_ON_FOCUS = Theme.Alpha.A72;
    static final int ROW_ELEVATION = Theme.Elevation.E18;
    static final int SWITCH_W = 76, SWITCH_H = 42, KNOB = 32, KNOB_INSET = Theme.Space.S5, CHEVRON = 34;

    // ------------------------------------------------------------------ lists, progress, code
    static final int SECTION = Theme.Type.T24, W_SECTION = Theme.Weight.SEMIBOLD, SECTION_TOP = Theme.Space.S6,
            SECTION_BOTTOM = Theme.Space.S4, SECTION_BREAK = Theme.Space.S26;
    static final float SECTION_TRACK = 0.02f;
    static final int ITEM = Theme.Type.T27, ITEM_ICON = 32, ITEM_GAP = Theme.Space.S22, ITEM_PAD_V = Theme.Space.S7;
    static final int PROG_TITLE = Theme.Type.T34, W_PROG = Theme.Weight.MEDIUM, PROG_PAD_TOP = Theme.Space.S8,
            PROG_PAD_BOTTOM = Theme.Space.S28, BAR_H = 10, BAR_GAP = Theme.Space.S28, PROG_SUB = Theme.Type.T24,
            PROG_SUB_GAP = Theme.Space.S18;
    static final int CODE_LABEL = Theme.Type.T24, CODE = Theme.Type.T92, W_CODE = Theme.Weight.SEMIBOLD,
            CODE_GAP = Theme.Space.S10, CODE_PAD_V = Theme.Space.S40, CODE_PAD_H = Theme.Space.S44,
            CODE_RADIUS = Theme.Radius.R24, CODE_BOTTOM = Theme.Space.S18;
    static final float CODE_TRACK = 0.01f;
    /** Inter's open digits and single-storey a, as the mock draws every text. */
    static final String FEATURES = "'cv11', 'ss01'";

    /** A text in Inter at a design size and weight, its line height {@code lh} x size (0: the font's own). */
    public static TextView text(Context c, float size, int weight, int color, float lh) {
        TextView t = new TextView(c);
        t.setIncludeFontPadding(false);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.pxf(c, size));
        t.setTypeface(Inter.of(c, weight, size));
        t.setFontFeatureSettings(FEATURES);
        t.setTextColor(color);
        t.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY);
        if (lh > 0) t.setLineHeight(Math.round(size * lh * Ui.scale(c)));
        return t;
    }
}

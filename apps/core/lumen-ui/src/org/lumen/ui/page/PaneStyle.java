// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.text.Layout;
import android.util.TypedValue;
import android.widget.TextView;

import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.TextStyle;

/**
 * The measures of the two-pane page ({@link TwoPane}): design px of the 1920x1080 interface, taken from the approved
 * mock (report screen option A, owner pick 2026-11-26). Type, spacing, radii, shadow and focus come from the theme
 * ({@link Theme}); colours from the shared {@link org.lumen.ui.Palette}; what is left here is the page's own geometry.
 */
public final class PaneStyle {
    private PaneStyle() {}

    // ------------------------------------------------------------------ the guide (left) and the pane (right)
    static final int GUIDE_W = 800, GUIDE_PAD_START = Theme.Space.PAGE_PAD_H_PANE_GUIDE_PAD_START, GUIDE_PAD_END = Theme.Space.PAGE_PAD_H_PANE_GUIDE_PAD_END,
            PAD_BOTTOM = Theme.Space.PAGE_PAD_V_PANE_PAD_BOTTOM;
    static final int PANE_PAD_START = Theme.Space.PAGE_PAD_H_PANE_PAD_START, PANE_PAD_END = Theme.Space.PAGE_PAD_H_PANE_GUIDE_PAD_START, GAP = Theme.Space.ITEM_GAP_PANE_GAP,
            GAP_DENSE = Theme.Space.ITEM_GAP_PANE_GAP_DENSE;
    static final int FOOT_W = 620, FOOT_BOTTOM = Theme.Space.PAGE_PAD_V_PANE_FOOT_BOTTOM, FOOT_ICON = 26, FOOT_GAP = Theme.Space.SECTION_GAP_PANE_FOOT_GAP;
    /** The field's glow: centre at 30 % / 10 % of the screen, radius in design px. */
    static final float GLOW_X = 0.3f, GLOW_Y = 0.1f;
    static final int GLOW_R = 1000; // theme: the glow's reach, page geometry

    // ------------------------------------------------------------------ type: size, weight, line height (x size)
    static final TextStyle CRUMB = Theme.Text.CAPTION, TITLE = Theme.Text.HEADLINE,
            BODY = Theme.Text.BODY, META_LABEL = Theme.Text.CAPTION, META_VALUE = Theme.Text.VALUE,
            FOOT = Theme.Text.CAPTION;
    static final int CRUMB_GAP = Theme.Space.TITLE_GAP, BODY_GAP = Theme.Space.TITLE_GAP_PANE, META_GAP = Theme.Space.TEXT_GAP_PANE_META_GAP,
            META_VALUE_GAP = Theme.Space.TEXT_GAP_PANE_META_VALUE_GAP;
    /** Line heights of the page (x size, as the mock's CSS line-height). */
    static final float TITLE_LH = 1.08f, BODY_LH = 1.42f, FOOT_LH = 1.35f;

    // ------------------------------------------------------------------ rows
    static final int ROW_H = 108, ROW_PAD = Theme.Space.ROW_PAD_H_PANE, ROW_RADIUS = Theme.Radius.ROW, ROW_ICON = 36,
            ROW_ICON_GAP = Theme.Space.ICON_GAP_PANE;
    static final TextStyle ROW_TITLE = Theme.Text.LABEL_PANE, ROW_SUB = Theme.Text.CAPTION;
    static final int ROW_SUB_GAP = Theme.Space.ROW_GAP_PANE_ROW_SUB_GAP;
    static final float ROW_FOCUS_SCALE = Theme.Focus.PANE_ROW, SUB_ON_FOCUS = Theme.Alpha.MUTED_PANE;
    static final int ROW_ELEVATION = Theme.Elevation.E18;
    static final int SWITCH_W = 76, SWITCH_H = 42, KNOB = 32, KNOB_INSET = Theme.Space.INSET_PANE, CHEVRON = 34;

    // ------------------------------------------------------------------ lists, progress, code
    static final TextStyle SECTION = Theme.Text.SECTION, ITEM = Theme.Text.BODY,
            PROG_TITLE = Theme.Text.TITLE, PROG_SUB = Theme.Text.CAPTION,
            CODE_LABEL = Theme.Text.CAPTION, CODE = Theme.Text.DISPLAY_PANE_CODE;
    static final int SECTION_TOP = Theme.Space.SECTION_GAP_PANE_SECTION_TOP, SECTION_BOTTOM = Theme.Space.SECTION_GAP_PANE_SECTION_BOTTOM, SECTION_BREAK = Theme.Space.SECTION_GAP_PANE_SECTION_BREAK;
    static final int ITEM_ICON = 32, ITEM_GAP = Theme.Space.ITEM_GAP_PANE_ITEM_GAP, ITEM_PAD_V = Theme.Space.ROW_PAD_V_PANE;
    static final int PROG_PAD_TOP = Theme.Space.PAGE_PAD_V_PANE_PROG_PAD_TOP, PROG_PAD_BOTTOM = Theme.Space.PAGE_PAD_V_PANE_PROG_PAD_BOTTOM, BAR_H = 10,
            BAR_GAP = Theme.Space.SECTION_GAP_PANE_BAR_GAP, PROG_SUB_GAP = Theme.Space.TEXT_GAP_PANE_PROG_SUB_GAP;
    static final int CODE_GAP = Theme.Space.SECTION_GAP_PANE_CODE_GAP, CODE_PAD_V = Theme.Space.PAGE_PAD_V, CODE_PAD_H = Theme.Space.PAGE_PAD_H_PANE_CODE_PAD_H,
            CODE_RADIUS = Theme.Radius.CARD_PANE, CODE_BOTTOM = Theme.Space.SECTION_GAP_PANE_CODE_BOTTOM;
    /** Inter's open digits and single-storey a, as the mock draws every text. */
    static final String FEATURES = "'cv11', 'ss01'";

    /** A text in a role (Inter at its size and weight, its letter spacing), line height {@code lh} x size (0: the font's own). */
    public static TextView text(Context c, TextStyle s, int color, float lh) {
        TextView t = new TextView(c);
        t.setIncludeFontPadding(false);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.pxf(c, s.size));
        t.setTypeface(Inter.of(c, s.weight, s.size));
        t.setFontFeatureSettings(FEATURES);
        t.setTextColor(color);
        t.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY);
        if (lh > 0) t.setLineHeight(Math.round(s.size * lh * Ui.scale(c)));
        if (s.tracking != 0f) t.setLetterSpacing(s.tracking);
        return t;
    }
}

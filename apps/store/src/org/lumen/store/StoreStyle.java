// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.widget.TextView;

import org.lumen.ui.page.PaneStyle;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The measures of the Store's showcase (owner pick 2026-12-13, option A "Витрина",
 * ~/lumen-build-tmp/store-design-1213/A_*.png): design px of the 1920x1080 interface, everything inside the 5 % safe
 * area. Type, spacing, radii, strokes and elevation are theme roles ({@link Theme}); colours come from the palette;
 * what is left here is the screen's own geometry (positions and box sizes).
 */
final class StoreStyle {
    private StoreStyle() {}

    // ------------------------------------------------------------------ the screen
    static final int SAFE_X = Theme.Space.MARGIN, SAFE_Y = Theme.Space.SAFE;
    /** The glyph on a module's tile: this share of the tile (the mock's 52 %). */
    static final float TILE_GLYPH = 0.52f; // theme: the tile's glyph share, screen geometry
    static final int CONTENT_W = 1728;
    /** The field's glow: centre at 30 % / 10 % of the screen, radius in design px (the shared pages' field). */
    static final float GLOW_X = 0.3f, GLOW_Y = 0.1f; // theme: the glow's place, screen geometry
    static final int GLOW_R = 1000; // theme: the glow's reach, screen geometry
    static final int HEADER_H = 64, MARK = 60, HEADER_GAP = Theme.Space.ICON_GAP_STORE_HEADER;
    static final TextStyle APP = Theme.Text.STORE_TITLE, DEVICE = Theme.Text.STORE_META;

    // ------------------------------------------------------------------ tabs
    static final int TABS_Y = 150, TAB_H = 60, TAB_PAD = Theme.Space.BUTTON_PAD_H_STORE_TAB,
            TAB_GAP = Theme.Space.ITEM_GAP_STORE_TAB, BADGE = 36, BADGE_PAD = Theme.Space.CHIP_PAD_H_STORE_BADGE;
    static final TextStyle TAB = Theme.Text.STORE_TAB, TAB_ON = Theme.Text.STORE_TAB_ON, BADGE_TEXT = Theme.Text.STORE_STRONG;

    // ------------------------------------------------------------------ the grid of cards and the passport
    static final int GRID_Y = 246, GRID_W = 1040, GRID_H = 780, GRID_GAP = Theme.Space.ITEM_GAP_STORE_GRID;
    static final int CARD_PAD_H = Theme.Space.CARD_PAD_H_STORE, CARD_PAD_V = Theme.Space.CARD_PAD_V,
            CARD_RADIUS = Theme.Radius.CARD_STORE, CARD_ICON = 64, CARD_ICON_RADIUS = Theme.Radius.TILE_STORE_CARD,
            NAME_GAP = Theme.Space.TEXT_GAP;
    static final TextStyle NAME = Theme.Text.TITLE, STATE = Theme.Text.STORE_STATE;
    static final int STATE_ICON = 28, STATE_GAP = Theme.Space.ICON_GAP_STORE_STATE;
    static final int TAG_H = 34, TAG_PAD = Theme.Space.CHIP_PAD_H_STORE_TAG, TAG_RADIUS = Theme.Radius.CHIP,
            TAG_STROKE = Theme.Stroke.W2;
    static final TextStyle TAG = Theme.Text.STORE_STRONG;
    static final int RING = Theme.Stroke.W5, RING_GAP = Theme.Stroke.W5;
    static final float CARD_FOCUS = Theme.Focus.CARD;
    static final int CARD_ELEVATION = Theme.Elevation.E4, CARD_ELEVATION_FOCUSED = Theme.Elevation.E24;

    static final int PASS_X = 1176, PASS_W = 648, PASS_PAD_H = Theme.Space.CARD_PAD_H_STORE_PASSPORT,
            PASS_PAD_V = Theme.Space.CARD_PAD_V_STORE_PASSPORT, PASS_RADIUS = Theme.Radius.PANEL_STORE_PASSPORT,
            PASS_ICON = 88, PASS_ICON_RADIUS = Theme.Radius.TILE, PASS_HEAD_GAP = Theme.Space.ICON_GAP_STORE_PASSPORT,
            BY_GAP = Theme.Space.TEXT_GAP_STORE_BY, BLOCK_GAP = Theme.Space.TITLE_GAP, TEXT_GAP = Theme.Space.TEXT_GAP;
    static final TextStyle PASS_NAME = Theme.Text.STORE_TITLE, META = Theme.Text.STORE_META, BODY = Theme.Text.STORE_BODY;

    // ------------------------------------------------------------------ the menu row preview and the pin places
    static final int MENU_PAD = Theme.Space.CARD_PAD_V_STORE_MENU, MENU_RADIUS = Theme.Radius.CARD_STORE_MENU,
            MENU_ROW_H = 66, MENU_ROW_PAD = Theme.Space.CARD_PAD_V_STORE_MENU, MENU_ROW_RADIUS = Theme.Radius.FIELD,
            MENU_ROW_STROKE = Theme.Stroke.W3, MENU_ICON = 30, MENU_ICON_GAP = Theme.Space.ICON_GAP,
            MENU_HEAD_GAP = Theme.Space.SECTION_GAP;
    static final int SWITCH_W = 60, SWITCH_H = 34, KNOB = 26;
    /** A choice before the module is installed: one dot per option; a slider: its track. */
    static final int OPTION_DOT = 14, OPTION_GAP = Theme.Space.ICON_GAP_STORE_STATE, TRACK_W = 120, TRACK_H = 8;
    static final TextStyle MENU_HEAD = Theme.Text.STORE_STRONG, MENU_ROW = Theme.Text.STORE_META;
    static final int PINS_GAP = Theme.Space.ITEM_GAP_STORE_PINS, PINS_TOP = Theme.Space.SECTION_GAP_STORE_PINS;

    // ------------------------------------------------------------------ a module's art (catalog format 3)
    /**
     * The art: the module's own picture at the full width of the passport or the page's column (its height by its
     * aspect, at most ART_MAX_H), in the menu card's radius; with art the passport keeps ART_DESC_LINES of the text.
     */
    static final int ART_RADIUS = Theme.Radius.CARD_STORE_MENU, ART_GAP = Theme.Space.TITLE_GAP, ART_MAX_H = 240,
            ART_DESC_LINES = 3;

    // ------------------------------------------------------------------ a module's page
    static final int CRUMB_ICON = 30, CRUMB_GAP = Theme.Space.ICON_GAP_STORE_STATE;
    /**
     * The hero: the tile (HERO_ICON) and next to it the name, the author line and the version chips, centred on each
     * other in a box of HERO_H (the text column is taller than the tile at the fonts' real line heights).
     */
    static final int HERO_Y = 108, HERO_H = 182, HERO_ICON = 156, HERO_RADIUS = Theme.Radius.TILE_STORE_HERO,
            HERO_GAP = Theme.Space.ICON_GAP_STORE_HERO, HERO_BY_GAP = Theme.Space.TEXT_GAP_STORE_HERO_BY,
            CHIPS_GAP = Theme.Space.TITLE_GAP;
    static final TextStyle HERO = Theme.Text.STORE_HERO, HERO_BY = Theme.Text.STORE_META;
    static final int BUTTONS_Y = 320, BUTTON_H = 76, BUTTON_PAD = Theme.Space.BUTTON_PAD_H_STORE,
            BUTTON_GAP = Theme.Space.ITEM_GAP_STORE_BUTTONS, BUTTON_ICON = 34, BUTTON_ICON_GAP = Theme.Space.ICON_GAP_STORE_BUTTON;
    static final TextStyle BUTTON = Theme.Text.STORE_BUTTON;
    static final float BUTTON_FOCUS = Theme.Focus.BUTTON;
    static final int RULE_Y = 428, RULE_H = 2, COLS_Y = 452, COLS_Y_STEPS = 480, COL_W = 560,
            COL_GAP = Theme.Space.ITEM_GAP_STORE_COLUMNS, SECTION_GAP = Theme.Space.TEXT_GAP, BOTTOM = Theme.Space.SAFE;
    static final TextStyle SECTION = Theme.Text.BODY_STRONG, LIST = Theme.Text.STORE_LIST, FACT = Theme.Text.STORE_STATE;
    static final int BULLET = 9, BULLET_TOP = 13, BULLET_PAD = Theme.Space.ICON_GAP_STORE_BULLET, BULLET_GAP = Theme.Space.SECTION_GAP,
            FACT_GAP = Theme.Space.TITLE_GAP, FACT_ROW_GAP = Theme.Space.SECTION_GAP, FACT_LABEL_W = 120;

    // ------------------------------------------------------------------ install steps
    /** The install block: the progress column (title, bar, steps) and Back, centred on each other in STEPS_H. */
    static final int STEPS_Y = 304, STEPS_H = 120, BAR_H = 14, BAR_GAP = Theme.Space.ICON_GAP_STORE_HEADER,
            STEPS_GAP = Theme.Space.ITEM_GAP_STORE_STEPS, STEPS_TOP = Theme.Space.ICON_GAP_STORE_STATE_STEPS,
            STEPS_BUTTON_GAP = Theme.Space.ITEM_GAP_STORE_COLUMNS;
    static final TextStyle PROGRESS = Theme.Text.STORE_PROGRESS, STEP = Theme.Text.STORE_STATE;

    // ------------------------------------------------------------------ helpers
    /**
     * A text in a role and colour, as the shared pages draw it (Inter's open digits, no font padding). Lines break
     * where the next word no longer fits (the mock's wrapping): Android's default balanced breaking moved a fitting
     * word to the next line and made the columns longer.
     */
    static TextView text(Context c, TextStyle s, int color) {
        TextView t = PaneStyle.text(c, s, color, s.line);
        t.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        return t;
    }

    /** A rounded fill. */
    static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Ui.pxf(c, radius));
        return d;
    }
}

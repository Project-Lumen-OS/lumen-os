// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.graphics.Paint;
import android.text.TextPaint;
import android.view.animation.Interpolator;

import org.lumen.ui.Inter;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Stroke;
import org.lumen.ui.theme.Theme.Text;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Ui;
import org.lumen.ui.theme.TextStyle;

/**
 * The look of every overlay window of the app: panels, rows, the notification card and dialogs, with the measures of the stock
 * panels. All sizes are "design px" of a 1920-wide screen
 * (stock SystemUI / newsettings layouts), scaled by displayWidth / 1920 with {@link #px}. They are
 * NOT Android dp: on the 1080p UI (1920x1080, density 240 as stock) 1 design px = 1 real px, 1 dp = 1.5 px.
 * Design px follow the width of the screen, so nothing here may assume 1 design px = 1 px.
 *
 * Sources (stock analysis):
 *  - 1.2 capsule notifier: 468x156, #FA292929, radius 36, stroke 3 #1AFFFFFF, icon 72, title bold
 *    #B2FFFFFF, description #99FFFFFF, margin 48, slide-in 500 ms, hold 5500 ms (VERIFIED SystemUI).
 *  - 1.3 quick panel: tiles #E5545454 / text #B2FFFFFF; focused #FFFFFFFF / text #E5000000, no
 *    scale; radius 24; enter 360 ms PathInterpolator(0,0,0,1) over 608 px, alpha 250 ms, row i
 *    delayed i*16 ms; exit 260 ms (VERIFIED newsettings misckey). Stock draws that column on the
 *    left; our panel is the right-side SettingService variant (stock analysis), so the slide
 *    is mirrored.
 * Panel width 0.34 x W (~650 px, stock analysis decision "Panel window").
 */
public final class PanelTheme {
    private PanelTheme() {}

    public static final float DESIGN_WIDTH = Ui.DESIGN_W;

    // ------------------------------------------------------------------ colours
    public static final int PANEL_BG = Color.STOCK_PANEL;
    public static final int PANEL_STROKE = Color.WHITE_HAIRLINE;
    public static final int ROW_BG_FOCUSED = org.lumen.ui.theme.Theme.Color.WHITE;
    public static final int TILE_BG = Color.STOCK_TILE;
    public static final int TEXT = Color.STOCK_TEXT;
    public static final int TEXT_DIM = Color.STOCK_TEXT_DIM;
    public static final int TEXT_FAINT = Color.WHITE_MUTED_PANEL_THEME;
    /** Text and icons of a disabled row: an opaque neutral grey (Row.disabledPaint), the menu's dark DISABLED. */
    public static final int TEXT_DISABLED = Color.DISABLED_DARK;
    public static final int TEXT_FOCUSED = Color.STOCK_TEXT_FOCUSED;
    public static final int TEXT_FOCUSED_DIM = Color.BLACK_MUTED_PANEL_TEXT_FOCUSED_DIM;
    public static final int ACCENT = Color.LUMEN_BLUE;
    public static final int SWITCH_OFF = Color.WHITE_TRACK;
    public static final int SWITCH_OFF_FOCUSED = Color.BLACK_TRACK;
    public static final int TRACK = Color.WHITE_TRACK_PANEL_TRACK;
    public static final int TRACK_FOCUSED = Color.BLACK_TRACK_PANEL_THEME;
    public static final int NOTIFY_BG = Color.STOCK_NOTIFY;
    public static final int NOTIFY_STROKE = Color.WHITE_HAIRLINE;
    public static final int NOTIFY_TITLE = Color.STOCK_TEXT_DIM;
    public static final int NOTIFY_DESC = Color.WHITE_MUTED_PANEL_TEXT_FOCUSED_DIM;

    // ------------------------------------------------------------------ sizes (design px)
    public static final float PANEL_WIDTH_FRACTION = 0.34f;
    public static final float PANEL_MARGIN = Space.STOCK_PANEL_MARGIN;
    public static final float PANEL_RADIUS = Radius.STOCK_PANEL;
    public static final float PANEL_PAD_H = Space.STOCK_PANEL_PAD_H;
    public static final float PANEL_PAD_TOP = Space.STOCK_PANEL_PAD_TOP;
    public static final TextStyle PANEL_TITLE = Text.STOCK_PANEL_TITLE;
    public static final float ROW_HEIGHT = Size.STOCK_ROW_H;
    public static final float ROW_SLIDER_HEIGHT = Size.STOCK_ROW_SLIDER_H;
    public static final float ROW_RADIUS = Radius.STOCK_ROW;
    public static final float ROW_PAD_H = Space.STOCK_ROW_PAD_H;
    public static final float ROW_GAP = Space.STOCK_ROW_GAP;
    public static final TextStyle ROW_TITLE = Text.STOCK_ROW_TITLE;
    public static final TextStyle ROW_VALUE = Text.STOCK_ROW_VALUE;
    public static final TextStyle HEADER = Text.STOCK_HEADER;
    /** The keystone panel's bold title and value; the regular panel title of a notice band. */
    public static final TextStyle ROW_TITLE_BOLD = Text.STOCK_ROW_TITLE_BOLD, ROW_VALUE_BOLD = Text.STOCK_ROW_VALUE_BOLD,
            PANEL_TITLE_REGULAR = Text.STOCK_PANEL_TITLE_REGULAR;
    public static final float HEADER_HEIGHT = Size.STOCK_HEADER_H;
    public static final float STROKE = Stroke.STOCK;
    public static final float NOTIFY_W = Size.STOCK_NOTIFY_W;
    public static final float NOTIFY_H = Size.STOCK_NOTIFY_H;
    public static final float NOTIFY_RADIUS = Radius.STOCK_PANEL;
    public static final float NOTIFY_MARGIN = Space.STOCK_NOTIFY_MARGIN;
    public static final float NOTIFY_ICON = Size.STOCK_NOTIFY_ICON;
    public static final TextStyle NOTIFY_TITLE_TEXT = Text.STOCK_NOTIFY_TITLE;
    public static final TextStyle NOTIFY_DESC_TEXT = Text.STOCK_NOTIFY_TEXT;
    public static final float DIALOG_WIDTH = Size.STOCK_DIALOG_W;
    /**
     * The video format cards (video.VideoCards) on the notifier capsule: the screen tip (width, paddings, title, text,
     * the OK line) and the logo (one slot's size and its name).
     */
    public static final float VIDEO_TIP_W = Size.VIDEO_TIP_W;
    public static final float VIDEO_TIP_PAD_H = Space.CARD_PAD_H;
    public static final float VIDEO_TIP_PAD_V = Space.CARD_PAD_V_VIDEO_TIP;
    public static final float VIDEO_TIP_TEXT_GAP = Space.TITLE_GAP_VIDEO_TIP;
    public static final float VIDEO_TIP_ACTION_GAP = Space.SECTION_GAP_VIDEO_TIP;
    public static final TextStyle VIDEO_TIP_TITLE = Text.VIDEO_TIP;
    public static final TextStyle VIDEO_TIP_TEXT = Text.VIDEO_TIP_TEXT;
    public static final TextStyle VIDEO_TIP_ACTION = Text.VIDEO_TIP_ACTION;
    public static final TextStyle VIDEO_LOGO_TEXT = Text.VIDEO_LOGO;
    public static final float VIDEO_LOGO_W = Size.VIDEO_LOGO_W, VIDEO_LOGO_H = Size.VIDEO_LOGO_H;
    /** The logo window from the right screen edge and the gap between its video and audio slot. */
    public static final float VIDEO_LOGO_EDGE = Space.EDGE, VIDEO_LOGO_GAP = Space.ITEM_GAP;

    // ------------------------------------------------------------------ motion (ms)
    public static final long PANEL_ENTER_MS = Motion.STOCK_PANEL_ENTER;
    public static final long PANEL_FADE_MS = Motion.STOCK_PANEL_FADE;
    public static final long PANEL_EXIT_MS = Motion.STOCK_PANEL_EXIT;
    public static final long ROW_STAGGER_MS = Motion.STOCK_ROW_STAGGER;
    public static final float PANEL_SLIDE = Space.STOCK_PANEL_SLIDE;
    public static final long NOTIFY_SLIDE_MS = Motion.STOCK_NOTIFY_SLIDE;
    public static final long NOTIFY_HOLD_MS = Motion.STOCK_NOTIFY_HOLD;
    public static final long PAGE_SWITCH_MS = Motion.STOCK_PAGE_SWITCH;

    /** The stock quick panel curve (0, 0, 0, 1): the theme's shared Curves.ENTER. */
    public static Interpolator panelInterpolator() {
        return Curves.ENTER;
    }

    // ------------------------------------------------------------------ scale
    /** displayWidth / 1920: the theme's {@link Ui#scale}. */
    public static float scale(Context c) {
        return Ui.scale(c);
    }

    /** Design px -> real px ({@link Ui#px}). */
    public static int px(Context c, float design) {
        return Ui.px(c, design);
    }

    public static float pxf(Context c, float design) {
        return Ui.pxf(c, design);
    }

    /** Drawn text at a design size in the theme's face: Inter, bold or regular. */
    /** A paint in a text role and colour: lumen-ui's {@link Ui#paint}. */
    public static TextPaint text(Context c, TextStyle s, int color) {
        return Ui.paint(c, s, color);
    }

    public static Paint fill(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }

    public static Paint stroke(Context c, int color, float designWidth) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(color);
        p.setStrokeWidth(pxf(c, designWidth));
        return p;
    }
}

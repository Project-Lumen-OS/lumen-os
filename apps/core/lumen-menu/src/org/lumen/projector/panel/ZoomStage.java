// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.EdgeFrame;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.R;
import org.lumen.projector.ui.Theme;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Ui;

/**
 * The zoom and shift screen of every family that has one (stock newsettings ZoomMoveView, the Z9X and HB zoom_and_move
 * node), one layout in 1920 x 1080 design px:
 *   the black page with the stock edge frame and its guides (EdgeFrameView GUIDES, the test chart under OK),
 *   the Size / Position tabs at the top (TabListView: a pill 72 px down, the selected tab on a white slider),
 *   the dial in the middle (ZoomDialView, 640 px, the zoom ratios along its lossless part) with the shift pad inside it
 *   (ShiftRangeView PICTURE, the 460 px scene), the page in use at full strength and the other at 40 % (ZoomMoveView
 *   229-237, faded in 300 ms),
 *   the arrows at the screen's edges (EdgeArrowsView: left / right on Size, all four on Position),
 *   the title 161 px up (ZoomMoveAutoTextView: \"Optical zoom\" with the quiet \"No loss of sharpness\" under it,
 *   \"Digital zoom\", or \"Digital shift\" on the Position page); the quiet line also carries a short note (an end, a
 *   refusal, wait) while there is one,
 *   one row of key hints 72 px up (GuideZoomMoveView: a round key cap and a short word each).
 * The maintainer's keys stay (OK = test chart, hold OK = Size / Position, MENU = zoom reset); the screen only draws them.
 * Without a Position page (no shift on that HAL) the tabs and the hold OK hint are left out and Size is the only page.
 * Right to left (Arabic): the tabs and the hint row follow the reading order; the dial, the pad and the edge arrows
 * stay as they are, because they stand for the remote's LEFT / RIGHT / UP / DOWN, which do not swap.
 */
public final class ZoomStage extends FrameLayout {
    /** Page fade (stock AlphaToAction 300 ms) and the other page's strength (ZoomMoveView: alpha 0.4 / 102). */
    static final long FADE_MS = Motion.MS300;
    static final float OTHER_PAGE = 0.4f;
    static final int PILL = Color.WHITE_ART, SLIDER = org.lumen.ui.theme.Theme.Color.WHITE,
            TAB_ON = Color.BLACK_ART_ZOOM_TAB_ON, TAB_OFF = Color.WHITE_ART_ZOOM_TAB_OFF;
    /** Stock ZoomMoveAutoTextView: title 40 px, the quiet line 28 px at 70 % white, 24 px apart, 161 px up. */
    static final TextStyle TITLE = org.lumen.ui.theme.Theme.Text.TITLE_ZOOM,
            LINE = org.lumen.ui.theme.Theme.Text.BODY_ZOOM_LINE, TAB = org.lumen.ui.theme.Theme.Text.LABEL_ZOOM_TAB;
    static final float LINE_GAP = Space.TEXT_GAP_ZOOM, TITLE_UP = 161f, GUIDE_UP = Space.OFFSET_ZOOM_GUIDE;
    static final long TITLE_FADE_MS = Motion.MS360, SLIDE_MS = Motion.MS200;

    private final boolean hasPosition;
    private final EdgeFrameView frame;
    private final EdgeArrowsView arrows;
    private final ZoomDialView dial;
    private final ShiftRangeView pad;
    private final TextView title, line;
    private final KeyGuide guide;
    private TextView tabSize, tabPos;
    private ImageView iconSize, iconPos;
    private View slider;
    private boolean position, digital, shown;
    private int sizeWays;
    private CharSequence note = "";
    private PictureSpot spot = PictureSpot.UNKNOWN;

    public ZoomStage(Context c, boolean hasPosition) {
        super(c);
        this.hasPosition = hasPosition;
        frame = new EdgeFrameView(c, EdgeFrame.GUIDES).withChart();
        addView(frame, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        arrows = new EdgeArrowsView(c);
        addView(arrows, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dial = new ZoomDialView(c);
        addView(dial, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        pad = new ShiftRangeView(c);
        pad.side(ShiftRangeView.SIZE);
        pad.ownArrows(false);
        pad.show(PictureSpot.UNKNOWN);
        pad.setAlpha(OTHER_PAGE);
        pad.setVisibility(hasPosition ? VISIBLE : GONE);            // no shift on this HAL: the dial alone
        addView(pad, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (hasPosition) addTabs(c);

        LinearLayout bottom = new LinearLayout(c);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        title = text(c, TITLE, Theme.TEXT);
        line = text(c, LINE, Theme.TEXT_DIM);
        // full width rows, centred text: the block never resizes with its words (no line jumps, no scrolled text)
        bottom.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = Theme.px(c, LINE_GAP);
        bottom.addView(line, ll);                                    // always laid out: the title never jumps
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = Theme.px(c, TITLE_UP);
        addView(bottom, blp);

        guide = new KeyGuide(c);
        LayoutParams glp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        glp.bottomMargin = Theme.px(c, GUIDE_UP);                   // stock GuideZoomMoveView: 72 px up, clear of the down arrow
        addView(guide, glp);
        showTitle(false);
        showGuide();
        arrows.set(PictureSpot.LEFT | PictureSpot.RIGHT, 0);
    }

    /** The tabs pill: Size and Position with their icons, the white slider under the selected one. */
    private void addTabs(Context c) {
        FrameLayout pill = new FrameLayout(c);
        int pad = Theme.px(c, 16);
        pill.setPadding(pad, pad, pad, pad);
        pill.setBackground(round(PILL, Theme.px(c, 48)));
        slider = new View(c);
        slider.setBackground(round(SLIDER, Theme.px(c, 32)));
        pill.addView(slider, new LayoutParams(0, 0, Gravity.LEFT | Gravity.TOP));     // sized to the selected tab
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        iconSize = icon(c, R.drawable.lumen_ic_fit_screen);
        tabSize = tabText(c, R.string.lumen_size);
        iconPos = icon(c, R.drawable.lumen_ic_open_with);
        tabPos = tabText(c, R.string.lumen_position);
        row.addView(tab(c, iconSize, tabSize));
        row.addView(tab(c, iconPos, tabPos));
        // both from the pill's left edge, so the slider's x is the tab's left in the row (also right to left)
        pill.addView(row, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.LEFT | Gravity.TOP));
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Theme.px(c, Space.OFFSET_ZOOM_TABS);
        addView(pill, lp);
        row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> moveSlider(false));
        tabColours();
    }

    private LinearLayout tab(Context c, ImageView icon, TextView label) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Theme.px(c, Space.BUTTON_PAD_H_ZOOM_TAB), Theme.px(c, Space.BUTTON_PAD_V),
                Theme.px(c, Space.BUTTON_PAD_H_ZOOM_TAB), Theme.px(c, Space.BUTTON_PAD_V));
        int side = Theme.px(c, 32);
        t.addView(icon, new LinearLayout.LayoutParams(side, side));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(Theme.px(c, Space.ITEM_GAP_ZOOM_TAB));
        t.addView(label, lp);
        return t;
    }

    // =================================================================== what the panel shows

    /**
     * The scale: the limit positions, the last lossless position, the last one (with the digital steps) and the
     * vendor's zoom ratios x100 at the lens start and at the limit position (0 = unknown: no ratio labels).
     */
    public void scale(int limit, int opticalLast, int last, int endRatio, int limitRatio) {
        dial.setScale(limit, opticalLast, last, endRatio, limitRatio);
    }

    /**
     * The size now: the dial turns there (at once the first time), the title follows the part (lossless or digital),
     * the left / right arrows of the Size page are lit while the picture can still get smaller / bigger.
     */
    public void zoom(int progress, int last, boolean isDigital) {
        dial.show(progress, shown);
        sizeWays = (progress < last ? PictureSpot.LEFT : 0) | (progress > 0 ? PictureSpot.RIGHT : 0);
        boolean changed = isDigital != digital || !shown;
        digital = isDigital;
        if (changed) showTitle(shown);
        shown = true;
        pad.digital(isDigital);
        showArrows();
    }

    /** Where the picture stands in the panel and which ways it can still move (the Position page's arrows). */
    public void picture(PictureSpot now) {
        spot = now == null ? PictureSpot.UNKNOWN : now;
        pad.show(spot);
        showArrows();
    }

    /** The page in use: Size (the dial) or Position (the pad); the other one stays at 40 %. */
    public void page(boolean positionPage) {
        boolean p = positionPage && hasPosition;
        if (p == position) return;
        position = p;
        note = "";                                                   // a note belongs to the page it came from
        dial.animate().alpha(p ? OTHER_PAGE : 1f).setDuration(FADE_MS).start();
        pad.animate().alpha(p ? 1f : OTHER_PAGE).setDuration(FADE_MS).start();
        tabColours();
        moveSlider(true);
        showArrows();
        showTitle(true);
        showGuide();
    }

    public boolean positionPage() { return position; }

    /** A short note on the quiet line (an end reached, a refusal, wait); empty gives the line back to the title. */
    public void status(CharSequence s) {
        note = s == null ? "" : s;
        showLine();
    }

    /** OK: the test chart on / off. */
    public boolean toggleChart() { return frame.toggleChart(); }

    public boolean chartShown() { return frame.chartShown(); }

    /** What the screen says now, for logs and the emulator walk: the title, the quiet line, the key row. */
    public String said() {
        return title.getText() + " / " + line.getText() + " / " + guide.said();
    }

    // =================================================================== drawing helpers

    /** The title of the page and part: Digital shift on Position, else Optical zoom or Digital zoom. */
    private void showTitle(boolean animate) {
        Context c = getContext();
        title.setText(c.getString(position ? R.string.lumen_digital_shift
                : digital ? R.string.lumen_digital_zoom : R.string.lumen_optical_zoom));
        showLine();
        if (animate) {
            title.setAlpha(0f);
            title.animate().alpha(1f).setDuration(TITLE_FADE_MS).start();
        }
    }

    /** The quiet line: a note while there is one, else the lossless part's \"No loss of sharpness\" (stock 光学无损). */
    private void showLine() {
        boolean lossless = !position && !digital;
        line.setText(note.length() > 0 ? note : lossless ? getContext().getString(R.string.lumen_zoom_lossless) : "");
    }

    /**
     * The key row (the maintainer's keys): hold OK to the other page (where there is one), the arrows (zoom on Size, move
     * on Position), OK the test chart, MENU the reset.
     */
    private void showGuide() {
        Context c = getContext();
        int arrowsKey = position ? KeyCap.ARROWS : KeyCap.LEFT_RIGHT;
        CharSequence arrowsWord = c.getString(position ? R.string.lumen_move : R.string.lumen_qpd_zoom);
        CharSequence chart = c.getString(R.string.lumen_test_chart), reset = c.getString(R.string.lumen_reset);
        if (hasPosition) {
            guide.set(new int[] {KeyCap.HOLD_OK, arrowsKey, KeyCap.OK, KeyCap.MENU},
                    new CharSequence[] {c.getString(position ? R.string.lumen_size : R.string.lumen_position),
                            arrowsWord, chart, reset});
        } else {
            guide.set(new int[] {arrowsKey, KeyCap.OK, KeyCap.MENU}, new CharSequence[] {arrowsWord, chart, reset});
        }
    }

    private void showArrows() {
        if (position) arrows.set(PictureSpot.ALL, spot.ways());
        else arrows.set(PictureSpot.LEFT | PictureSpot.RIGHT, sizeWays);
    }

    private void tabColours() {
        if (tabSize == null) return;
        tabSize.setTextColor(position ? TAB_OFF : TAB_ON);
        tabPos.setTextColor(position ? TAB_ON : TAB_OFF);
        iconSize.setImageTintList(ColorStateList.valueOf(position ? TAB_OFF : TAB_ON));
        iconPos.setImageTintList(ColorStateList.valueOf(position ? TAB_ON : TAB_OFF));
    }

    /** The slider under the selected tab (stock TabLayoutCell follows the selected item). */
    private void moveSlider(boolean animate) {
        if (slider == null) return;
        View sel = (View) (position ? tabPos.getParent() : tabSize.getParent());
        if (sel.getWidth() == 0) return;
        ViewGroup.LayoutParams lp = slider.getLayoutParams();
        if (lp.width != sel.getWidth() || lp.height != sel.getHeight()) {
            lp.width = sel.getWidth();
            lp.height = sel.getHeight();
            slider.setLayoutParams(lp);
        }
        float x = sel.getLeft();
        slider.setTranslationY(sel.getTop());
        if (animate) slider.animate().translationX(x).setDuration(SLIDE_MS).start();
        else slider.setTranslationX(x);
    }

    private static GradientDrawable round(int colour, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(radius);
        return d;
    }

    private static ImageView icon(Context c, int res) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        return v;
    }

    private static TextView tabText(Context c, int res) {
        TextView t = new TextView(c);
        t.setText(res);
        Ui.text(t, TAB, TAB_OFF);
        t.setSingleLine(true);
        return t;
    }

    private static TextView text(Context c, TextStyle style, int colour) {
        TextView t = new TextView(c);
        Ui.text(t, style, colour);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);                       // not setSingleLine: a centred scrolling line can draw off screen
        t.setIncludeFontPadding(false);
        return t;
    }
}

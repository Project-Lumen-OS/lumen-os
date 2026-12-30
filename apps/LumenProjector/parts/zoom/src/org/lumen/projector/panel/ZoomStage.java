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
import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The zoom and shift screen of every projector that has one (stock newsettings ZoomMoveView), one layout in 1920 x 1080
 * design px:
 *   the black page with the stock edge frame and its guides (EdgeFrameView GUIDES, with the test chart),
 *   the Size / Position tabs at the top (TabListView: a pill 72 px down, the selected tab on a white slider),
 *   the dial in the middle (ZoomDialView, 640 px, the zoom ratios along its lossless part) with the shift pad inside it
 *   (ShiftRangeView, the 460 px scene: the picture in the panel, or the lens in its travel), the page in use at full
 *   strength and the other at 40 % (ZoomMoveView 229-237, faded in 300 ms),
 *   the arrows at the screen's edges (EdgeArrowsView: left / right on Size, all four on Position),
 *   the title 161 px up (ZoomMoveAutoTextView: \"Optical zoom\" with the quiet \"No loss of sharpness\" under it,
 *   \"Digital zoom\" with the size as a number, or what moves the picture on the Position page); the quiet line also
 *   carries a short note (an end, a refusal, wait) while there is one,
 *   one row of key hints 72 px up (GuideZoomMoveView: a round key cap and a short word each).
 * OK is the other page, as in the stock, and a held OK the test chart of Lumen; the screen only draws them. With one page there
 * are no tabs, OK is the chart, and where the volume keys change the size ({@link Pages#BOTH}) both are in use at once.
 * Right to left (Arabic): the tabs and the hint row follow the reading order; the dial, the pad and the edge arrows
 * stay as they are, because they stand for the remote's LEFT / RIGHT / UP / DOWN, which do not swap.
 */
public final class ZoomStage extends FrameLayout {
    /** The pages of a projector. */
    public enum Pages {
        SIZE, POSITION, TABS, BOTH;

        boolean size() { return this != POSITION; }

        boolean position() { return this != SIZE; }
    }

    /** Page fade (stock AlphaToAction 300 ms) and the other page's strength (ZoomMoveView: alpha 0.4 / 102). */
    static final long FADE_MS = Motion.MS300;
    static final float OTHER_PAGE = 0.4f;
    /** The travel of the lens inside the dial, clear of its ratios. */
    static final float LENS_IN_DIAL = 0.86f; // theme: stock scene geometry
    static final int PILL = Color.WHITE_ART, SLIDER = org.lumen.ui.theme.Theme.Color.WHITE,
            TAB_ON = Color.BLACK_ART_ZOOM_TAB_ON, TAB_OFF = Color.WHITE_ART_ZOOM_TAB_OFF;
    /** Stock ZoomMoveAutoTextView: title 40 px, the quiet line 28 px at 70 % white, 24 px apart, 161 px up. */
    static final TextStyle TITLE = org.lumen.ui.theme.Theme.Text.TITLE_ZOOM,
            LINE = org.lumen.ui.theme.Theme.Text.BODY_ZOOM_LINE, TAB = org.lumen.ui.theme.Theme.Text.LABEL_ZOOM_TAB;
    static final float LINE_GAP = Space.TEXT_GAP_ZOOM, TITLE_UP = 161f, GUIDE_UP = Space.OFFSET_ZOOM_GUIDE;
    static final long TITLE_FADE_MS = Motion.MS360, SLIDE_MS = Motion.MS200;

    private final EdgeFrameView frame;
    private final EdgeArrowsView arrows;
    private final ZoomDialView dial;
    private final ShiftRangeView pad;
    private final TextView title, line;
    private final KeyGuide guide;
    private TextView tabSize, tabPos;
    private ImageView iconSize, iconPos;
    private View slider, tabs;
    /** What the projector has, and what of it can be used now. */
    private final Pages all;
    private Pages pages;
    private boolean position, digital, shown, lensless, asks, resets = true;
    private int sizeWays, ways;
    private CharSequence note = "", number = "", positionTitle, positionLine = "";

    public ZoomStage(Context c, Pages pages) {
        super(c);
        this.all = this.pages = pages;
        position = pages == Pages.POSITION;
        positionTitle = c.getString(R.string.lumen_digital_shift);
        frame = new EdgeFrameView(c, EdgeFrame.GUIDES).withChart();
        addView(frame, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        arrows = new EdgeArrowsView(c);
        addView(arrows, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dial = new ZoomDialView(c);
        addView(dial, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        pad = new ShiftRangeView(c);
        pad.show(PictureSpot.UNKNOWN);
        pad.setAlpha(pages == Pages.TABS ? OTHER_PAGE : 1f);
        pad.setVisibility(pages.position() ? VISIBLE : GONE);
        dial.setVisibility(pages.size() ? VISIBLE : GONE);
        addView(pad, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (pages == Pages.TABS) addTabs(c);

        LinearLayout bottom = new LinearLayout(c);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        title = text(c, TITLE, PanelTheme.TEXT);
        line = text(c, LINE, PanelTheme.TEXT_DIM);
        // full width rows, centred text: the block never resizes with its words (no line jumps, no scrolled text)
        bottom.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = PanelTheme.px(c, LINE_GAP);
        bottom.addView(line, ll);                                    // always laid out: the title never jumps
        LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = PanelTheme.px(c, TITLE_UP);
        addView(bottom, blp);

        guide = new KeyGuide(c);
        LayoutParams glp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        glp.bottomMargin = PanelTheme.px(c, GUIDE_UP);                   // stock GuideZoomMoveView: 72 px up, clear of the down arrow
        addView(guide, glp);
        showTitle(false);
        showGuide();
        showArrows();
    }

    /** The tabs pill: Size and Position with their icons, the white slider under the selected one. */
    private void addTabs(Context c) {
        FrameLayout pill = new FrameLayout(c);
        int pad = PanelTheme.px(c, 16);
        pill.setPadding(pad, pad, pad, pad);
        pill.setBackground(round(PILL, PanelTheme.px(c, 48)));
        tabs = pill;
        slider = new View(c);
        slider.setBackground(round(SLIDER, PanelTheme.px(c, 32)));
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
        lp.topMargin = PanelTheme.px(c, Space.OFFSET_ZOOM_TABS);
        addView(pill, lp);
        row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> moveSlider(false));
        tabColours();
    }

    private LinearLayout tab(Context c, ImageView icon, TextView label) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(PanelTheme.px(c, Space.BUTTON_PAD_H_ZOOM_TAB), PanelTheme.px(c, Space.BUTTON_PAD_V),
                PanelTheme.px(c, Space.BUTTON_PAD_H_ZOOM_TAB), PanelTheme.px(c, Space.BUTTON_PAD_V));
        int side = PanelTheme.px(c, 32);
        t.addView(icon, new LinearLayout.LayoutParams(side, side));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(PanelTheme.px(c, Space.ITEM_GAP_ZOOM_TAB));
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
        lensless = opticalLast == 0;
    }

    /**
     * The size now: the dial turns there (at once the first time), the title follows the part (lossless or digital),
     * the left / right arrows of the Size page are lit while the picture can still get smaller / bigger.
     */
    public void zoom(int progress, int last, boolean isDigital) {
        dial.show(progress, shown);
        sizeWays = (progress < last ? PictureSpot.LEFT : 0) | (progress > 0 ? PictureSpot.RIGHT : 0);
        boolean part = isDigital || lensless, changed = part != digital || !shown;
        digital = part;
        number = getContext().getString(R.string.lumen_size_1_d_of_2, last - progress + 1, last + 1);
        if (changed) showTitle(shown);
        else showLine();
        shown = true;
        pad.digital(part);
        showArrows();
    }

    /** Where the picture stands in the panel and which ways it can still move (the Position page's arrows). */
    public void picture(PictureSpot now) {
        pad.show(now);
        ways = now.ways();
        showArrows();
    }

    /** Where the lens stands in its travel. From an unknown place it may go every way. */
    public void lens(LensSpot now) {
        pad.show(now);
        float scale = pages.size() ? LENS_IN_DIAL : 1f;
        pad.setScaleX(scale);
        pad.setScaleY(scale);
        ways = (now.atTop() ? 0 : PictureSpot.UP) | (now.atBottom() ? 0 : PictureSpot.DOWN)
                | (now.atLeft() ? 0 : PictureSpot.LEFT) | (now.atRight() ? 0 : PictureSpot.RIGHT);
        showArrows();
    }

    /** Whether the size can be changed now; without it the picture can only be moved. */
    public void sizes(boolean known) {
        Pages now = known ? all : Pages.POSITION;
        if (now == pages) return;
        pages = now;
        position = now == Pages.POSITION;
        dial.setVisibility(now.size() ? VISIBLE : GONE);
        if (tabs != null) tabs.setVisibility(now == Pages.TABS ? VISIBLE : GONE);
        dial.animate().cancel();
        dial.setAlpha(1f);
        pad.animate().cancel();
        pad.setAlpha(now == Pages.TABS ? OTHER_PAGE : 1f);
        tabColours();
        moveSlider(false);
        showArrows();
        showTitle(false);
        showGuide();
    }

    /** What moves the picture on the Position page, and its quiet line while there is no note. */
    public void positionText(CharSequence title, CharSequence quiet) {
        if (title.equals(positionTitle) && quiet.equals(positionLine)) return;
        positionTitle = title;
        positionLine = quiet;
        showTitle(false);
    }

    /** Whether a held gear resets; the key row says so. */
    public void resets(boolean on) {
        resets = on;
        showGuide();
    }

    /** The question before a reset: OK does it, the gear or BACK does not. */
    public void ask(boolean on) {
        if (on == asks) return;
        asks = on;
        showTitle(true);
        showGuide();
    }

    /** The page in use: Size (the dial) or Position (the pad); the other one stays at 40 %. */
    public void page(boolean positionPage) {
        boolean p = positionPage || pages == Pages.POSITION;
        if (p == position || pages != Pages.TABS) return;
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

    /** There are two pages now, and OK turns them. */
    public boolean tabs() { return pages == Pages.TABS; }

    /** The test chart on / off. */
    public boolean toggleChart() { return frame.toggleChart(); }

    public boolean chartShown() { return frame.chartShown(); }

    /** What the screen says now, for logs and the emulator walk: the title, the quiet line, the key row. */
    public String said() {
        return title.getText() + " / " + line.getText() + " / " + guide.said();
    }

    // =================================================================== drawing helpers

    /** The title of the page and part: what moves the picture on Position, else Optical zoom or Digital zoom. */
    private void showTitle(boolean animate) {
        Context c = getContext();
        if (asks) title.setText(c.getString(R.string.lumen_reset));
        else if (position) title.setText(positionTitle);
        else if (pages == Pages.BOTH) title.setText(c.getString(R.string.lumen_zoom_and_shift));
        else title.setText(c.getString(digital ? R.string.lumen_digital_zoom : R.string.lumen_optical_zoom));
        showLine();
        if (animate) {
            title.setAlpha(0f);
            title.animate().alpha(1f).setDuration(TITLE_FADE_MS).start();
        }
    }

    /**
     * The quiet line: a note while there is one, else the lossless part's \"No loss of sharpness\" (stock 光学无损), and the
     * size as a number in the digital part, where the dial has no ratios.
     */
    private void showLine() {
        line.setText(note.length() > 0 ? note : position ? positionLine : digital ? number : getContext().getString(R.string.lumen_zoom_lossless));
    }

    /**
     * The key row: OK to the other page (where there is one), the arrows (zoom on Size, move on Position) and the
     * volume keys where they change the size, OK or, beside the pages, a held OK the test chart, the held gear the reset.
     */
    private void showGuide() {
        List<Integer> keys = new ArrayList<>();
        List<CharSequence> words = new ArrayList<>();
        if (asks) {
            hint(keys, words, KeyCap.OK, R.string.lumen_reset);
            hint(keys, words, KeyCap.MENU, R.string.lumen_cancel);
        } else {
            if (tabs()) hint(keys, words, KeyCap.OK, position ? R.string.lumen_size : R.string.lumen_position);
            if (position || pages == Pages.BOTH) hint(keys, words, KeyCap.ARROWS, R.string.lumen_move);
            if (!position) hint(keys, words, pages == Pages.BOTH ? KeyCap.VOLUME : KeyCap.LEFT_RIGHT, R.string.lumen_qpd_zoom);
            hint(keys, words, tabs() ? KeyCap.HOLD_OK : KeyCap.OK, R.string.lumen_test_chart);
            if (resets) hint(keys, words, KeyCap.HOLD_MENU, R.string.lumen_reset);
        }
        int[] caps = new int[keys.size()];
        for (int i = 0; i < caps.length; i++) caps[i] = keys.get(i);
        guide.set(caps, words.toArray(new CharSequence[0]));
    }

    private void hint(List<Integer> keys, List<CharSequence> words, int cap, int word) {
        keys.add(cap);
        words.add(getContext().getString(word));
    }

    private void showArrows() {
        if (position || pages == Pages.BOTH) arrows.set(PictureSpot.ALL, ways);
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

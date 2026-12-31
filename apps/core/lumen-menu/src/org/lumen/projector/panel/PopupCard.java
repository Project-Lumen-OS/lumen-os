// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.lumen.projector.R;
import org.lumen.projector.ui.Page;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The side panel: every popup is the full height panel right of the card, with an optional
 * header (the tile's icon, the page title, its value), the hint, the page's rows
 * (MenuRowFrame) inside a scroll view, the key hints at the bottom. 600 x 1000 px at 1920 x 1080.
 */
final class PopupCard extends ViewGroup {
    final LinearLayout body;
    final PopupParts.Header head;
    final ScrollView scroll;
    final LinearLayout list;
    final PopupParts.Keys keys;
    private final RowList frames;
    final GradientDrawable bg = new GradientDrawable();
    View tip;
    /** filled again after every read, it keeps its scroll position */
    private Page shown;
    int maxH = Integer.MAX_VALUE;

    PopupCard(Context c) {
        super(c);
        bg.setColor(MenuStyle.PANEL);
        bg.setCornerRadius(Ui.pxf(c, MenuLayout.SIDE_RADIUS));
        setBackground(bg);
        setElevation(Ui.pxf(c, Theme.Elevation.E30));
        setPadding(Ui.px(c, MenuLayout.SIDE_PAD_H), Ui.px(c, MenuLayout.SIDE_PAD_TOP), Ui.px(c, MenuLayout.SIDE_PAD_H),
                Ui.px(c, MenuLayout.SIDE_PAD_BOTTOM));
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        head = new PopupParts.Header(c);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        frames = new RowList(list, MenuRowFrame.POPUP);
        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.px(c, 48));
        scroll.setClipChildren(false);
        scroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        keys = new PopupParts.Keys(c);
        keys.set(c.getText(R.string.lumen_qe_select), c.getText(R.string.lumen_qe_close_panel));
        body.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout clip = new FrameLayout(c);          // the scrolled rows never draw over the header or the hints
        clip.setClipChildren(true);
        clip.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(clip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(keys, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(body);
    }

    void setMaxHeight(int h) { maxH = h; }

    void retheme() {
        bg.setColor(MenuStyle.PANEL);
        head.invalidate();
        keys.invalidate();
        for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).invalidate();
    }

    /** Shows the rows of {@code page} under its header: the icon of its tile, its title, its value; {@code newTip}: its hint, or null. */
    void fill(Page page, View newTip, TileIcon icon, CharSequence value) {
        if (tip != null && tip != newTip) body.removeView(tip);
        if (newTip != null && newTip.getParent() != body) {
            if (newTip.getParent() instanceof ViewGroup) ((ViewGroup) newTip.getParent()).removeView(newTip);
            body.addView(newTip, 1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));      // under the header
        }
        tip = newTip;
        bg.setColor(MenuStyle.PANEL);
        head.set(icon, page.getTitle(), value, null);
        frames.fill(page.rows());
        if (page != shown) scroll.scrollTo(0, 0);
        shown = page;
    }

    void clear() {
        frames.clear();
        shown = null;
    }

    View target(int idx) { return RowList.target(list, idx); }

    void staggerRows(boolean right) { RowList.stagger(list, getContext(), right); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = Ui.px(getContext(), MenuLayout.SIDE_W);
        int h = Math.min(maxH, Ui.px(getContext(), MenuLayout.SIDE_H));
        body.measure(MeasureSpec.makeMeasureSpec(w - getPaddingLeft() - getPaddingRight(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h - getPaddingTop() - getPaddingBottom(), MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        body.layout(getPaddingLeft(), getPaddingTop(), getPaddingLeft() + body.getMeasuredWidth(),
                getPaddingTop() + body.getMeasuredHeight());
    }
}

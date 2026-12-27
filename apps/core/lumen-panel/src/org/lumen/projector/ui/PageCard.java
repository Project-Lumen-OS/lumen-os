// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Ui;

/**
 * A card with the rows of one {@link Page} over the picture (the sleep timer of the power menu). The menu has a view of its own for its pages.
 */
public class PageCard extends Panel {
    private static final String TAG = "LumenPageCard";
    private final Page page;
    private LinearLayout list;

    public PageCard(Page page) { this.page = page; }

    @Override
    protected View onCreateView(Context c) {
        int padH = PanelTheme.px(c, PanelTheme.PANEL_PAD_H);
        int padTop = PanelTheme.px(c, PanelTheme.PANEL_PAD_TOP);
        int margin = PanelTheme.px(c, PanelTheme.PANEL_MARGIN);

        FrameLayout outer = new FrameLayout(c);
        outer.setClipToPadding(false);
        outer.setPadding(margin, margin, margin, margin);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PanelTheme.PANEL_BG);
        bg.setCornerRadius(PanelTheme.pxf(c, PanelTheme.PANEL_RADIUS));
        bg.setStroke(PanelTheme.px(c, PanelTheme.STROKE), PanelTheme.PANEL_STROKE);
        card.setBackground(bg);
        card.setPadding(padH, padTop, padH, padH);
        outer.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView titleView = new TextView(c);
        titleView.setTextColor(PanelTheme.TEXT);
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, PanelTheme.pxf(c, PanelTheme.PANEL_TITLE.size));
        titleView.setTypeface(Ui.font(c, PanelTheme.PANEL_TITLE));
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPaddingRelative(PanelTheme.px(c, PanelTheme.ROW_PAD_H), 0, 0, PanelTheme.px(c, Space.BUTTON_PAD_V_PANEL));
        titleView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        titleView.setText(page.getTitle());
        card.addView(titleView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(PanelTheme.px(c, 48));
        scroll.setSmoothScrollingEnabled(true);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        fill();
        return outer;
    }

    @Override
    protected void onShown(View root) {
        super.onShown(root);
        // Row i starts i*16 ms later (stock misckey stagger), mirrored slide.
        float dx = PanelTheme.pxf(root.getContext(), 40);
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            v.setTranslationX(dx);
            v.animate().translationX(0f).setStartDelay(i * PanelTheme.ROW_STAGGER_MS)
                    .setDuration(PanelTheme.PANEL_ENTER_MS).setInterpolator(PanelTheme.panelInterpolator()).start();
        }
    }

    @Override
    protected void onDismissed() {
        page.hidden();
        if (list != null) list.removeAllViews();                // the rows may stand in another list later
    }

    /** The rows, the focus on the page's own first choice or on the first row that takes it. */
    private void fill() {
        View target = null;
        for (View v : page.rows()) {
            if (v.getParent() instanceof ViewGroup before) before.removeView(v);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = PanelTheme.px(list.getContext(), PanelTheme.ROW_GAP);
            v.setTranslationX(0f);
            list.addView(v, lp);
            if (v.isFocusable() && (target == null || page.rows().indexOf(v) == page.getInitialFocus())) target = v;
        }
        View focus = target;
        if (focus != null) focus.post(() -> { if (focus.isAttachedToWindow()) focus.requestFocus(); });
        try {
            page.shown();
        } catch (Throwable t) {
            Log.w(TAG, "page shown hook: " + t);
        }
    }
}

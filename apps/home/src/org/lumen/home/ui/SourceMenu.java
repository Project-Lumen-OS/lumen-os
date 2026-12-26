// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;

import java.util.ArrayList;
import java.util.List;
import org.lumen.ui.theme.Theme.Text;

/**
 * "Источник сигнала" (SourceMenu): a 540 px panel under the header's source button. Rows of 80 px: icon,
 * name, the device or state under it, a check mark at the current source; a line, then "Настройки проектора". Opens
 * in 280 ms (24 px down plus fade). UP and DOWN move, OK picks, LEFT and BACK close.
 */
public class SourceMenu extends FrameLayout {
    public static final class Entry {
        public final int icon;
        public final String title, sub;
        public final boolean current, chevron;
        public final Runnable action;

        public Entry(int icon, String title, String sub, boolean current, boolean chevron, Runnable action) {
            this.icon = icon;
            this.title = title;
            this.sub = sub == null ? "" : sub;
            this.current = current;
            this.chevron = chevron;
            this.action = action;
        }
    }

    private final LinearLayout mPanel;
    private final ArrayList<Entry> mEntries = new ArrayList<>();
    private final ArrayList<View> mRows = new ArrayList<>();
    private int mFocus;
    private boolean mOpen;

    public SourceMenu(Context c) {
        super(c);
        setClipChildren(false);
        mPanel = new LinearLayout(c);
        mPanel.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.px(Space.PANEL_PAD);
        mPanel.setPadding(pad, pad, pad, pad);
        mPanel.setClipChildren(false);
        mPanel.setClipToPadding(false);
        mPanel.setElevation(Theme.pxf(Elevation.E40));
        LayoutParams lp = new LayoutParams(Theme.px(Size.PANEL_W), LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.TOP);
        lp.topMargin = Theme.px(Space.EDGE_HOME_SOURCE_MENU);
        lp.setMarginEnd(Theme.px(Space.MARGIN));
        addView(mPanel, lp);
        setVisibility(GONE);
    }

    public boolean isOpen() {
        return mOpen;
    }

    public void open(List<Entry> entries, int focus) {
        mEntries.clear();
        mEntries.addAll(entries);
        build();
        mFocus = Math.max(0, Math.min(focus, mEntries.size() - 1));
        mark();
        mOpen = true;
        setVisibility(VISIBLE);
        mPanel.setAlpha(0f);
        mPanel.setTranslationY(-Theme.pxf(Space.PANEL_SLIDE));
        mPanel.animate().alpha(1f).translationY(0).setDuration(Theme.PANEL_MS).setInterpolator(Theme.EMPHASIZED).start();
    }

    public void close() {
        if (!mOpen) return;
        mOpen = false;
        mPanel.animate().alpha(0f).translationY(-Theme.pxf(Space.PANEL_SLIDE)).setDuration(Theme.FOCUS_OUT_MS)
                .setInterpolator(Theme.EMPHASIZED).withEndAction(() -> setVisibility(GONE)).start();
    }

    /** true when consumed. */
    public boolean key(int dir) {
        switch (dir) {
            case 0: // up
                if (mFocus > 0) mFocus--;
                mark();
                return true;
            case 1: // down
                if (mFocus < mEntries.size() - 1) mFocus++;
                mark();
                return true;
            default:
                return true;
        }
    }

    public void pick() {
        if (mFocus < 0 || mFocus >= mEntries.size()) return;
        Entry e = mEntries.get(mFocus);
        close();
        if (e.action != null) post(e.action);
    }

    private void build() {
        Context c = getContext();
        mPanel.removeAllViews();
        mRows.clear();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.P.panel);
        bg.setCornerRadius(Theme.pxf(Radius.PANEL));
        bg.setStroke(Math.max(1, Theme.px(1)), Theme.P.panelLine);
        mPanel.setBackground(bg);
        TextView h = new TextView(c);
        Theme.text(h, Text.SECTION, Theme.P.ptext3);
        h.setText(R.string.source_title);
        h.setPadding(Theme.px(Space.INSET_HOME_A), Theme.px(Space.SECTION_GAP), Theme.px(Space.INSET_HOME_A), Theme.px(Space.TITLE_GAP_HOME));
        mPanel.addView(h);
        for (int i = 0; i < mEntries.size(); i++) {
            Entry e = mEntries.get(i);
            if (e.chevron && i > 0) {
                View sep = new View(c);
                sep.setBackgroundColor(Theme.P.panelLine);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, Theme.px(1)));
                sp.setMargins(Theme.px(Space.INSET_HOME_A), Theme.px(Space.SECTION_GAP_HOME_A), Theme.px(Space.INSET_HOME_A), Theme.px(Space.SECTION_GAP_HOME_A));
                mPanel.addView(sep, sp);
            }
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Theme.px(Space.ROW_PAD_H_HOME), 0, Theme.px(Space.ROW_PAD_H_HOME), 0);
            ImageView ic = new ImageView(c);
            ic.setImageDrawable(c.getDrawable(e.icon).mutate());
            row.addView(ic, new LinearLayout.LayoutParams(Theme.px(32), Theme.px(32)));
            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(c);
            t.setText(e.title);
            t.setSingleLine(true);
            tx.addView(t);
            if (!e.sub.isEmpty()) {
                TextView s = new TextView(c);
                s.setText(e.sub);
                s.setSingleLine(true);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                slp.topMargin = Theme.px(Space.TEXT_GAP_HOME_TOP);
                tx.addView(s, slp);
            }
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(Theme.px(Space.ITEM_GAP));
            row.addView(tx, tp);
            if (e.current || e.chevron) {
                ImageView r = new ImageView(c);
                r.setImageDrawable(c.getDrawable(e.current ? R.drawable.ic_check : R.drawable.ic_chevron_right).mutate());
                row.addView(r, new LinearLayout.LayoutParams(Theme.px(30), Theme.px(30)));
            }
            final int idx = i;
            row.setOnClickListener(v -> {
                mFocus = idx;
                mark();
                pick();
            });
            mPanel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.px(Size.PANEL_ROW_H)));
            mRows.add(row);
        }
    }

    private void mark() {
        for (int i = 0; i < mRows.size(); i++) {
            LinearLayout row = (LinearLayout) mRows.get(i);
            Entry e = mEntries.get(i);
            boolean f = i == mFocus;
            GradientDrawable g = null;
            if (f) {
                g = new GradientDrawable();
                g.setColor(Theme.P.pfocus);
                g.setCornerRadius(Theme.pxf(Radius.ROW));
            }
            row.setBackground(g);
            row.setElevation(f ? Theme.pxf(Elevation.E10) : 0);
            float s = f && Theme.animations() ? Focus.ROW : 1f;
            row.animate().scaleX(s).scaleY(s).setDuration(f ? Theme.FOCUS_IN_MS : Theme.FOCUS_OUT_MS).start();
            ImageView ic = (ImageView) row.getChildAt(0);
            ic.getDrawable().setTint(f ? Theme.P.onPfocus : Theme.P.ptext2);
            LinearLayout tx = (LinearLayout) row.getChildAt(1);
            Theme.text((TextView) tx.getChildAt(0), Text.LABEL, f ? Theme.P.onPfocus : Theme.P.ptext1);
            if (tx.getChildCount() > 1) {
                Theme.text((TextView) tx.getChildAt(1), Text.CAPTION, f ? Theme.P.onPfocus : Theme.P.ptext2);
            }
            if (row.getChildCount() > 2) {
                Drawable d = ((ImageView) row.getChildAt(2)).getDrawable();
                d.setTint(f ? Theme.P.onPfocus : e.current ? Theme.P.accent : Theme.P.ptext2);
            }
        }
    }
}

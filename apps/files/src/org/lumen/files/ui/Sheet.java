// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.icons.Icons;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

import java.util.List;

/** The actions of a row (long OK or MENU): a panel on the right over a dim field, filled focus rows, no ring. */
public final class Sheet extends FrameLayout {
    /** The view that had the focus when the panel came up. */
    private View mBack;
    /** Where the focus goes when that view is gone (the screen keeps it for the list). */
    Runnable lost;
    /** One row of the panel. */
    public static final class Action {
        final int icon;
        /** An app's own icon ("Open with"): drawn in its colours, never inked. */
        final Drawable drawable;
        final CharSequence label;
        /** A short word at the end of the row ("Always"), or null. */
        final CharSequence note;
        final Runnable run;

        public Action(int icon, CharSequence label, Runnable run) {
            this(icon, null, label, null, run);
        }

        public Action(Drawable app, CharSequence label, CharSequence note, Runnable run) {
            this(0, app, label, note, run);
        }

        private Action(int icon, Drawable drawable, CharSequence label, CharSequence note, Runnable run) {
            this.icon = icon;
            this.drawable = drawable;
            this.label = label;
            this.note = note;
            this.run = run;
        }
    }

    static final int W = 600;
    private final LinearLayout mPanel, mRows;
    private final TextView mTitle, mSub;

    public Sheet(Context c) {
        super(c);
        setVisibility(GONE);
        setClickable(true);
        mPanel = new LinearLayout(c);
        mPanel.setOrientation(LinearLayout.VERTICAL);
        mPanel.setPadding(Ui.px(Theme.Space.CARD_PAD_H_FILES_SHEET), Ui.px(Ui.SAFE), Ui.px(Theme.Space.CARD_PAD_H_FILES_SHEET), Ui.px(Ui.SAFE));
        mTitle = Ui.line(c, "", Theme.Text.TITLE, Ui.P.ptext1);
        mSub = Ui.line(c, "", Theme.Text.CAPTION, Ui.P.ptext2);
        // a file or app name in Latin letters still starts at the panel's start in a right-to-left language
        mTitle.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        mSub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        mPanel.addView(mTitle);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = Ui.px(Theme.Space.TITLE_GAP_FILES);
        sl.bottomMargin = Ui.px(Theme.Space.TEXT_GAP_FILES_SHEET);
        mPanel.addView(mSub, sl);
        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setDefaultFocusHighlightEnabled(false);
        mRows = new LinearLayout(c);
        mRows.setOrientation(LinearLayout.VERTICAL);
        sv.addView(mRows);
        mPanel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        addView(mPanel, new FrameLayout.LayoutParams(Ui.px(W), -1, Gravity.END));
        restyle();
    }

    public void restyle() {
        Palette p = Ui.P;
        setBackgroundColor(Palette.alpha(p.scrim, Theme.Alpha.SCRIM_FILES_A));
        mPanel.setBackground(Ui.round(p.panel, 0));
        mTitle.setTextColor(p.ptext1);
        mSub.setTextColor(p.ptext2);
    }

    public boolean shown() {
        return getVisibility() == VISIBLE;
    }

    public void show(CharSequence title, CharSequence sub, List<Action> actions) {
        restyle();
        mTitle.setText(title);
        mSub.setText(sub);
        mSub.setVisibility(sub == null || sub.length() == 0 ? GONE : VISIBLE);
        if (!shown()) mBack = getRootView().findFocus();
        mRows.removeAllViews();
        Context c = getContext();
        Box first = null;
        for (Action a : actions) {
            Box b = new Box(c);
            b.ring = false;
            b.radius = 14;
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(Ui.px(Theme.Space.CARD_PAD_H_FILES_A), 0, Ui.px(Theme.Space.CARD_PAD_H_FILES_A), 0);
            if (a.drawable != null) b.addView(appIcon(c, a.drawable), new LinearLayout.LayoutParams(Ui.px(40), Ui.px(40)));
            else b.addView(b.inked(Icons.view(c, a.icon, 24)), new LinearLayout.LayoutParams(Ui.px(32), Ui.px(32)));
            TextView t = Ui.line(c, a.label, Theme.Text.LABEL, Ui.P.ptext1);
            t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
            tl.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_INFO));
            b.addView(b.inked(t), tl);
            if (a.note != null) {
                TextView n = Ui.line(c, a.note, Theme.Text.CAPTION, Ui.P.ptext2);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
                nl.setMarginStart(Ui.px(Theme.Space.ICON_GAP_FILES_INFO));
                b.addView(b.inked(n), nl);
            }
            b.look(0, Ui.P.pfocus, Ui.P.ptext1, Ui.P.onPfocus);
            b.setOnClickListener(v -> {
                hide();
                a.run.run();
            });
            mRows.addView(b, new LinearLayout.LayoutParams(-1, Ui.px(68)));
            if (first == null) first = b;
        }
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(Theme.Motion.MS160).start();
        if (first != null) first.requestFocus();
    }

    private static ImageView appIcon(Context c, Drawable d) {
        ImageView i = new ImageView(c);
        i.setImageDrawable(d);
        i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return i;
    }

    public void hide() {
        give(mBack, lost);
        mBack = null;
        setVisibility(GONE);
        mRows.removeAllViews();
    }

    /**
     * The focus goes back to the row the panel was opened on before the panel's own rows go, else Android would hand it
     * to the first view of the screen (the Search pill). The action then refocuses whatever it changed.
     */
    static void give(View back, Runnable lost) {
        if (back != null && back.isAttachedToWindow() && back.isShown()) back.requestFocus();
        else if (lost != null) lost.run();
    }

    /** Keeps the focus inside the panel while it is up. */
    public boolean owns(View focused) {
        for (View v = focused; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) if (v == this) return true;
        return false;
    }
}

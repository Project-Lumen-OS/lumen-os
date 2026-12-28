// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.ui.theme.Theme.Alpha;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Type;
import org.lumen.ui.theme.Theme.Weight;
import org.lumen.ui.theme.Theme.Text;

/**
 * "Подробнее" over the showcase: the whole description, the facts line (year, genres, length, age), the TMDB rating
 * and where to watch, the watch button (the app it opens in, or Найти) and the TMDB notice the data source asks for.
 * LEFT and RIGHT move between the two buttons, OK acts, BACK closes.
 */
public class DetailsView extends FrameLayout {
    private final LinearLayout mCol;
    private final TextView mTitle, mMeta, mFacts, mBody, mNote;
    private final TextView[] mBtn = new TextView[2];
    private int mFocus;
    private boolean mOpen;
    private Runnable mWatch;

    public DetailsView(Context c) {
        super(c);
        mCol = new LinearLayout(c);
        mCol.setOrientation(LinearLayout.VERTICAL);
        mCol.setClipChildren(false);
        LayoutParams lp = new LayoutParams(Theme.px(1040), LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        lp.setMarginStart(Theme.px(Space.MARGIN + Space.PAGE_PAD_H_HOME_DETAILS));
        addView(mCol, lp);
        mTitle = add(c, 0);
        mMeta = add(c, Space.SECTION_GAP_HOME_META);
        mFacts = add(c, Space.SECTION_GAP);
        mBody = add(c, Space.SECTION_GAP_HOME_BODY);
        LinearLayout btns = new LinearLayout(c);
        btns.setClipChildren(false);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
                Theme.px(Size.BUTTON_H));
        bl.topMargin = Theme.px(Space.ROW_GAP);
        mCol.addView(btns, bl);
        int[] labels = { R.string.hero_watch, R.string.close };
        for (int i = 0; i < 2; i++) {
            TextView b = new TextView(c);
            b.setText(labels[i]);
            b.setGravity(Gravity.CENTER);
            b.setPadding(Theme.px(Space.BUTTON_PAD_H_HOME_DETAILS), 0, Theme.px(Space.BUTTON_PAD_H_HOME_DETAILS), 0);
            final int k = i;
            b.setOnClickListener(v -> {
                mFocus = k;
                act();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
            if (i > 0) p.setMarginStart(Theme.px(Space.ICON_GAP));
            btns.addView(b, p);
            mBtn[i] = b;
        }
        mNote = add(c, 40);
        setVisibility(GONE);
    }

    private TextView add(Context c, int top) {
        TextView t = new TextView(c);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        p.topMargin = Theme.px(top);
        mCol.addView(t, p);
        return t;
    }

    public boolean isOpen() {
        return mOpen;
    }

    /**
     * {@code rating} and {@code where} are whole lines ("" = none), {@code watchLabel} the button (null = Смотреть). {@code tmdb}: something of it
     * may come from TMDB, which wants to be named then.
     */
    public void open(String title, String meta, String body, String rating, String where, String watchLabel, boolean tmdb, Runnable watch) {
        setBackgroundColor(Theme.alpha(Theme.P.scrim, Alpha.SCRIM_HOME_VEIL_PAINT));
        Theme.text(mTitle, Text.HEADLINE, Theme.WHITE);
        mTitle.setMaxLines(2);
        mTitle.setEllipsize(TextUtils.TruncateAt.END);
        Theme.text(mMeta, Text.CAPTION, Color.WHITE_MUTED_HOME_THEME_A);
        Theme.text(mFacts, Text.CAPTION, Color.WHITE_MUTED_HOME_THEME_A);
        mFacts.setMaxLines(2);
        mFacts.setEllipsize(TextUtils.TruncateAt.END);
        Theme.text(mBody, Text.BODY, Color.WHITE_INK);
        mBody.setLineHeight(Math.round(Theme.pxf(Text.BODY.size) * 1.45f));
        mBody.setMaxLines(9);
        mBody.setEllipsize(TextUtils.TruncateAt.END);
        Theme.text(mNote, Text.CAPTION, Color.WHITE_MUTED_HOME_THEME);
        mTitle.setText(title);
        mMeta.setText(meta);
        String facts = rating.isEmpty() ? where : where.isEmpty() ? rating : rating + "\n" + where;
        mFacts.setText(facts);
        mFacts.setVisibility(facts.isEmpty() ? GONE : VISIBLE);
        mBody.setText(body);
        if (watchLabel == null || watchLabel.isEmpty()) mBtn[0].setText(R.string.hero_watch);
        else mBtn[0].setText(watchLabel);
        mNote.setText(R.string.tmdb_attribution);
        mNote.setVisibility(tmdb ? VISIBLE : GONE);
        mWatch = watch;
        mFocus = 0;
        mark();
        mOpen = true;
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(Theme.PANEL_MS).setInterpolator(Theme.EMPHASIZED).start();
    }

    public void close() {
        if (!mOpen) return;
        mOpen = false;
        animate().alpha(0f).setDuration(Theme.FOCUS_OUT_MS).withEndAction(() -> setVisibility(GONE)).start();
    }

    public void key(boolean right) {
        mFocus = right ? 1 : 0;
        mark();
    }

    public void act() {
        Runnable w = mWatch;
        close();
        if (mFocus == 0 && w != null) post(w);
    }

    private void mark() {
        for (int i = 0; i < 2; i++) {
            boolean f = i == mFocus;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(Theme.pxf(Radius.BUTTON));
            g.setColor(f ? Theme.WHITE : Color.WHITE_ART);
            mBtn[i].setBackground(g);
            Theme.text(mBtn[i], Text.BUTTON, f ? Color.FILM_BUTTON_INK : Theme.WHITE);
            float s = f ? Focus.BUTTON : 1f;
            mBtn[i].animate().scaleX(s).scaleY(s).setDuration(Theme.FOCUS_IN_MS).start();
        }
    }
}

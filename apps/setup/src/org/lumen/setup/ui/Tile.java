// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.ui;

import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.ui.theme.Theme;


/**
 * Tile of the picture step: a 52 px icon at the top, the name
 * (24 / 620) and an optional line (20 / 520, text3) at the bottom, surface fill; focused it scales 1.06 and gets the
 * card ring ({@link Ring}, drawn in its own margin so nothing clips it). A busy tile keeps its focus, ignores clicks
 * and looks dimmed.
 */
public class Tile extends LinearLayout {
    public static final int W = 300, H = 208;
    public final TextView title;
    public final TextView sub;
    private boolean mBusy;

    public Tile(Context c, int icon, CharSequence name) {
        super(c);
        setOrientation(VERTICAL);
        setFocusable(true);
        setClickable(true);
        setFocusableInTouchMode(false);
        int in = Ui.px(Ring.INSET);
        setPadding(in + Ui.px(Theme.Space.PAGE_PAD_H_SETUP_TILE), in + Ui.px(Theme.Space.PAGE_PAD_V_SETUP_TILE_TOP), in + Ui.px(Theme.Space.PAGE_PAD_H_SETUP_TILE), in + Ui.px(Theme.Space.PAGE_PAD_V_SETUP_TILE));
        setBackground(new Ring(Ui.SURFACE, Ui.P.dark ? 0 : Ui.PANEL_LINE, Theme.Radius.TILE_SETUP));
        StateIcon i = new StateIcon(c, icon, Ui.TEXT);
        addView(i, new LayoutParams(Ui.px(52), Ui.px(52)));
        addView(new android.view.View(c), new LayoutParams(1, 0, 1f));
        title = Ui.text(c, Theme.Text.LABEL, Ui.TEXT);
        title.setText(name);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        addView(title);
        sub = Ui.text(c, Theme.Text.CAPTION, Ui.TEXT3);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setVisibility(GONE);
        addView(sub, Ui.lpTop(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Theme.Space.TITLE_GAP_SETUP_ROW));
        setGravity(Gravity.START);
    }

    /** Layout params of a tile: its visible size plus the ring margin on every side. */
    public static LayoutParams lp() {
        int in = Ui.px(Ring.INSET);
        return new LayoutParams(Ui.px(W) + 2 * in, Ui.px(H) + 2 * in);
    }

    public Tile subtitle(CharSequence s) {
        sub.setText(s);
        sub.setVisibility(s == null || s.length() == 0 ? GONE : VISIBLE);
        return this;
    }

    public void setBusy(boolean busy) {
        mBusy = busy;
        setAlpha(busy ? Theme.Alpha.DIM_SETUP_BUSY : 1f);
    }

    @Override
    public boolean performClick() {
        if (mBusy) return true;
        return super.performClick();
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        Ui.focusScale(this, gainFocus, Theme.Focus.TILE);
    }
}

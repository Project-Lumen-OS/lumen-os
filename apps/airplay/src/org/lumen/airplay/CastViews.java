/*
 * The cards and the rows of the casting page: how they look. What stands on them and what a press does is CastActivity's.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.airplay.cast.CardState;
import org.lumen.airplay.cast.CastRules;
import org.lumen.icons.Icons;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

final class CastViews {
    /** A choice row steps forward (OK, RIGHT) or back (LEFT). */
    interface Step { void go(int dir); }

    private final Context c;
    final Palette pal;

    CastViews(Context c, Palette pal) {
        this.c = c;
        this.pal = pal;
    }

    /** One receiver: its name (the same text as its row on the left), the devices it serves, the how-to, the state. */
    void card(LinearLayout cards, int icon, int title, int devices, String how, CardState st) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(Theme.Space.CARD_PAD_H_CAST_CARD), px(Theme.Space.CARD_PAD_V_CAST), px(Theme.Space.CARD_PAD_H_CAST_CARD), px(Theme.Space.CARD_PAD_V_CAST));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.surface);
        bg.setCornerRadius(px(Theme.Radius.CARD));
        if (pal.dark) bg.setStroke(Math.max(1, px(1)), pal.panelLine);
        box.setBackground(bg);
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iv = Icons.view(c, icon, 0);
        iv.setImageDrawable(Icons.drawable(c, icon, pal.text1));
        top.addView(iv, new LinearLayout.LayoutParams(px(44), px(44)));
        TextView t = text(c.getString(title), Theme.Text.TITLE, pal.text1);
        t.setPadding(px(Theme.Space.INSET_CAST_CARD_START), 0, px(Theme.Space.INSET_CAST_CARD), 0);
        top.addView(t);
        top.addView(text(c.getString(devices), Theme.Text.CAPTION, pal.text3),
                new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(chip(st));
        box.addView(top);
        TextView h = text(how, Theme.Text.BODY, pal.text2);
        h.setLineSpacing(0, 1.2f); // theme: a line height multiplier, not a size (TextStyle has none yet)
        h.setPadding(0, px(Theme.Space.TEXT_GAP), 0, 0);
        box.addView(h);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (cards.getChildCount() > 0) lp.topMargin = px(Theme.Space.ROW_GAP_CAST);
        cards.addView(box, lp);
    }

    private TextView chip(CardState st) {
        TextView v = text(c.getString(stateText(st)), Theme.Text.CHIP,
                CastRules.good(st) ? pal.ok : st == CardState.ERROR ? pal.error : pal.text2);
        v.setPadding(px(Theme.Space.CHIP_PAD_H_CAST), px(Theme.Space.CHIP_PAD_V), px(Theme.Space.CHIP_PAD_H_CAST), px(Theme.Space.CHIP_PAD_V));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(Theme.Radius.BUTTON));
        g.setStroke(Math.max(1, px(Theme.Stroke.W2)), CastRules.good(st) ? pal.ok : pal.panelLine);
        v.setBackground(g);
        return v;
    }

    private static int stateText(CardState s) {
        switch (s) {
            case OFF: return R.string.cast_state_off;
            case STARTING: return R.string.cast_state_starting;
            case READY: return R.string.cast_state_ready;
            case NOT_VISIBLE: return R.string.cast_state_not_visible;
            case CONNECTED: return R.string.cast_state_connected;
            case NO_WIFI: return R.string.cast_state_no_wifi;
            default: return R.string.cast_state_error;
        }
    }

    /** A value row: OK and RIGHT take the next choice, LEFT the one before. */
    void choice(LinearLayout rows, String label, String value, Step step) {
        View r = row(rows, label, value, 0, v -> step.go(1));
        r.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) step.go(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            return true;
        });
    }

    /** The caption over a group of rows, as the menu's section headers. */
    void header(LinearLayout rows, String s) {
        TextView h = text(s, Theme.Text.CAPTION, pal.text3);
        h.setPadding(px(Theme.Space.INSET), px(Theme.Space.TEXT_GAP_CAST_HEADER_TOP), px(Theme.Space.INSET), px(Theme.Space.TEXT_GAP_CAST_HEADER));
        rows.addView(h, new LinearLayout.LayoutParams(-1, -2));
    }

    /**
     * One focusable row: the label, then a value, a switch ({@code kind} 1 = on, 2 = off) or a chevron (3). The focused
     * row is filled with the menu's focus colour under white text, as the rows of the quick menu (Palette.focusFill).
     */
    View row(LinearLayout rows, String label, String value, int kind, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(Theme.Space.ROW_PAD_H), 0, px(Theme.Space.ROW_PAD_H_CAST), 0);
        r.setFocusable(true);
        r.setClickable(true);
        r.setOnClickListener(click);
        String tag = label;
        for (int n = 2; rows.findViewWithTag(tag) != null; n++) tag = label + "#" + n;   // two groups, one label
        r.setTag(tag);
        TextView l = text(label, Theme.Text.LABEL, pal.text1);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = value == null ? null : text(value, Theme.Text.VALUE, pal.text2);
        if (v != null) r.addView(v);
        ImageView end = null;
        if (kind > 0) {
            int icon = kind == 1 ? org.lumen.icons.R.drawable.lumen_ic_toggle_on : kind == 2
                    ? org.lumen.icons.R.drawable.lumen_ic_toggle_off : org.lumen.icons.R.drawable.lumen_ic_chevron_right;
            end = Icons.view(c, icon, 0);
            // a switch says its state (accessibility and the key walk read it): the shared on / off texts
            if (kind != 3) end.setContentDescription(c.getString(kind == 1 ? R.string.lumen_on : R.string.lumen_off));
            r.addView(end, new LinearLayout.LayoutParams(px(kind == 3 ? 32 : 48), px(kind == 3 ? 32 : 48)));
        }
        final ImageView endIcon = end;
        final int endKind = kind;
        View.OnFocusChangeListener paint = (x, has) -> {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(px(Theme.Radius.ROW));
            g.setColor(has ? pal.focusFill : 0);
            r.setBackground(g);
            l.setTextColor(has ? Theme.Color.WHITE : pal.text1);
            if (v != null) v.setTextColor(has ? Theme.Color.WHITE : pal.text2);
            if (endIcon != null) {
                int col = has ? Theme.Color.WHITE : endKind == 1 ? pal.accentOnBg : pal.text2;
                endIcon.setImageDrawable(Icons.drawable(c, endKind == 1 ? org.lumen.icons.R.drawable.lumen_ic_toggle_on
                        : endKind == 2 ? org.lumen.icons.R.drawable.lumen_ic_toggle_off
                        : org.lumen.icons.R.drawable.lumen_ic_chevron_right, col));
            }
        };
        r.setOnFocusChangeListener(paint);
        paint.onFocusChange(r, false);
        rows.addView(r, new LinearLayout.LayoutParams(-1, px(72)));
        return r;
    }

    TextView text(String s, TextStyle style, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        Ui.text(t, style, color);
        t.setIncludeFontPadding(false);
        // the layout's direction, not the text's: an AirPlay label in an Arabic row still starts at the right
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    /** A theme size (design px) in px of this screen. */
    int px(@ThemeDimen float design) {
        return Ui.px(c, design);
    }
}

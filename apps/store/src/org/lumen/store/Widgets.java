// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Ui;

/** The small parts the showcase repeats: the module tile, the beta tag, an icon, a line of icon and text. */
final class Widgets {
    private Widgets() {}

    static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT, MATCH = LinearLayout.LayoutParams.MATCH_PARENT;

    /** A module's tile: the category glyph on the inverse fill of the theme (dark on Sand, light on dark). */
    static View tile(Context c, Palette p, int icon, int size, int radius) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(StoreStyle.round(c, p.focus, radius));
        ImageView g = icon(c, icon, p.onFocus);
        int s = Ui.px(c, Math.round(size * StoreStyle.TILE_GLYPH));
        f.addView(g, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** A lumen-icons glyph in a colour. */
    static ImageView icon(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(c.getDrawable(res).mutate());
        v.setColorFilter(color);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** The outlined beta tag. */
    static TextView tag(Context c, Palette p) {
        TextView t = StoreStyle.text(c, StoreStyle.TAG, p.text2);
        t.setText(c.getString(R.string.store_beta));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        int pad = Ui.px(c, StoreStyle.TAG_PAD);
        t.setPaddingRelative(pad, 0, pad, 0);
        GradientDrawable d = StoreStyle.round(c, 0, StoreStyle.TAG_RADIUS);
        d.setStroke(Ui.px(c, StoreStyle.TAG_STROKE), p.text3);
        t.setBackground(d);
        t.setMinHeight(Ui.px(c, StoreStyle.TAG_H));
        return t;
    }

    /** A line of an icon and a text (a state, a step, a pin place), one line, cut at the end if it must. */
    static LinearLayout line(Context c, int icon, int iconColor, int iconSize, CharSequence text, TextStyle s, int color,
            int gap) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int is = Ui.px(c, iconSize);
        if (icon != 0) {
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(is, is);
            ip.setMarginEnd(Ui.px(c, gap));
            l.addView(icon(c, icon, iconColor), ip);
        }
        TextView t = StoreStyle.text(c, s, color);
        t.setText(text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(t, new LinearLayout.LayoutParams(WRAP, WRAP));
        return l;
    }

    /** The state line of a card (its icon and colour by state). */
    static LinearLayout state(Context c, Palette p, Card card, boolean long_) {
        int color = Looks.stateColor(p, card.state);
        return line(c, Looks.stateIcon(card.state), color, StoreStyle.STATE_ICON,
                long_ ? Looks.stateLong(c, card) : Looks.state(c, card), StoreStyle.STATE, color, StoreStyle.STATE_GAP);
    }

    /** A horizontal row, children centred vertically. */
    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** A vertical column. */
    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** Layout params with a top margin in design px. */
    static LinearLayout.LayoutParams below(Context c, int w, int h, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = Ui.px(c, top);
        return lp;
    }

    /** Layout params with a start margin in design px. */
    static LinearLayout.LayoutParams after(Context c, int w, int h, int start) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMarginStart(Ui.px(c, start));
        return lp;
    }

    /**
     * Gives {@code row} one view for each of {@code keys}, whose order never changes. A view that {@code shows} one of them already is not taken out of the row: out of it, or with a
     * new one in its place, what has the focus loses it, begins small and grows into it again.
     */
    static <K> void keep(LinearLayout row, List<K> keys, BiPredicate<View, K> shows, Function<K, View> make, int h, int gap) {
        for (int i = row.getChildCount() - 1; i >= 0; i--) {
            View v = row.getChildAt(i);
            if (keys.stream().noneMatch(k -> shows.test(v, k))) row.removeViewAt(i);
        }
        for (int i = 0; i < keys.size(); i++) {
            LinearLayout.LayoutParams lp = i == 0 ? new LinearLayout.LayoutParams(WRAP, h) : after(row.getContext(), WRAP, h, gap);
            if (i < row.getChildCount() && shows.test(row.getChildAt(i), keys.get(i))) row.getChildAt(i).setLayoutParams(lp);
            else row.addView(make.apply(keys.get(i)), i, lp);
        }
    }

    /** A space that takes the rest of a row or column. */
    static View fill(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
        return v;
    }

    /** The theme's elevation shadow colours on a view (light: warm shadow; dark: none). */
    static void shadow(View v, Palette p) {
        v.setOutlineAmbientShadowColor(p.shadow);
        v.setOutlineSpotShadowColor(p.shadow);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Objects;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * One card of the showcase grid: the module's tile and beta tag, its name (two lines at most), and at the bottom the day
 * of its newest version, in colour while that is new, over its state line. Focused it grows by the card focus scale,
 * lifts and wears the focus ring outside a clear gap (the parents do not clip). TalkBack reads the name, the day and the
 * state. It stays the view of its package for as long as the grid has it.
 */
final class CardView extends LinearLayout {
    /** What it shows now. */
    Card card;
    private Released released;
    private final Palette pal;
    private final String lang;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float radius;

    CardView(Context c, Palette p, String lang) {
        super(c);
        this.pal = p;
        this.lang = lang;
        setOrientation(VERTICAL);
        int ph = Ui.px(c, StoreStyle.CARD_PAD_H), pv = Ui.px(c, StoreStyle.CARD_PAD_V);
        setPaddingRelative(ph, pv, ph, pv);
        radius = Ui.pxf(c, StoreStyle.CARD_RADIUS);
        setBackground(StoreStyle.round(c, p.surface2, StoreStyle.CARD_RADIUS));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        Widgets.shadow(this, p);
        setElevation(Ui.px(c, StoreStyle.CARD_ELEVATION));
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        setClipChildren(false);
        setClipToPadding(false);
        ring.setStyle(Paint.Style.STROKE);
    }

    /** Shows {@code now} and when its newest version came out (null: not known). The view itself, its focus and its size stay: only what is written on it changes. */
    void show(Card now, Released day) {
        boolean same = card != null && now.module() == card.module() && now.state == card.state && now.percent == card.percent && Objects.equals(day, released);
        card = now;
        released = day;
        if (same) return;
        removeAllViews();
        Context c = getContext();
        Palette p = pal;
        Catalog.Module m = card.module();
        LinearLayout top = Widgets.row(c);
        top.setGravity(android.view.Gravity.TOP);
        int is = Ui.px(c, StoreStyle.CARD_ICON);
        top.addView(Widgets.tile(c, p, Looks.icon(c, m), StoreStyle.CARD_ICON, StoreStyle.CARD_ICON_RADIUS),
                new LayoutParams(is, is));
        top.addView(Widgets.fill(c));
        if (Shelf.beta(m.name(lang))) top.addView(Widgets.tag(c, p), new LayoutParams(Widgets.WRAP, Widgets.WRAP));
        addView(top, new LayoutParams(Widgets.MATCH, Widgets.WRAP));

        String plain = Looks.name(m, lang);
        TextView name = text(StoreStyle.NAME, p.text1, plain, 2);
        addView(name, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.NAME_GAP));
        addView(Widgets.fill(c));
        String when = day == null ? "" : Looks.dayShort(c, day);
        if (day != null) addView(text(StoreStyle.DAY, day.recent() ? p.accentOnBg : p.text3, when, 1), new LayoutParams(Widgets.MATCH, Widgets.WRAP));
        LinearLayout state = Widgets.state(c, p, card, false);
        ((TextView) state.getChildAt(state.getChildCount() - 1)).setFallbackLineSpacing(false);
        addView(state, new LayoutParams(Widgets.MATCH, Widgets.WRAP));
        setContentDescription(plain + ", " + (day == null ? "" : when + ", ") + Looks.state(c, card));
    }

    /** A text of at most {@code lines} lines, each as high as those of Inter: with the taller ones of a Chinese or Japanese font a name of two lines leaves no room for the day. */
    private TextView text(TextStyle s, int color, String words, int lines) {
        TextView t = StoreStyle.text(getContext(), s, color);
        t.setFallbackLineSpacing(false);
        t.setText(words);
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        float s = focused ? StoreStyle.CARD_FOCUS : 1f;
        boolean still = Ui.reducedMotion(getContext());
        animate().scaleX(s).scaleY(s).setDuration(still ? 0 : focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                .setInterpolator(Curves.STANDARD).start();
        setElevation(Ui.px(getContext(), focused ? StoreStyle.CARD_ELEVATION_FOCUSED : StoreStyle.CARD_ELEVATION));
        setTranslationZ(0);
        invalidate();
    }

    @Override
    public void draw(Canvas c) {
        super.draw(c);
        if (!isFocused()) return;
        float scale = Math.max(getScaleX(), 1f), px = Ui.scale(getContext());
        float w = StoreStyle.RING * px / scale;
        float o = (StoreStyle.RING_GAP + StoreStyle.RING / 2f) * px / scale;
        ring.setStrokeWidth(w);
        ring.setColor(pal.focusRing);
        box.set(-o, -o, getWidth() + o, getHeight() + o);
        c.drawRoundRect(box, radius + o, radius + o, ring);
    }
}

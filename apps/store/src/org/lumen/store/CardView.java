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

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * One card of the showcase grid: the module's tile and beta tag, its name (two lines at most), its state line at the
 * bottom. Focused it grows by the card focus scale, lifts and wears the focus ring outside a clear gap (the parents
 * do not clip). TalkBack reads the name and the state. It stays the view of its package for as long as the grid has it.
 */
final class CardView extends LinearLayout {
    /** What it shows now. */
    Card card;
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

    /** Shows {@code now}. The view itself, its focus and its size stay: only what is written on it changes. */
    void show(Card now) {
        boolean same = card != null && now.module() == card.module() && now.state == card.state && now.percent == card.percent;
        card = now;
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

        TextView name = StoreStyle.text(c, StoreStyle.NAME, p.text1);
        String plain = Looks.name(m, lang);
        name.setText(plain);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        addView(name, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.NAME_GAP));
        addView(Widgets.fill(c));
        LinearLayout state = Widgets.state(c, p, card, false);
        addView(state, new LayoutParams(Widgets.MATCH, Widgets.WRAP));
        setContentDescription(plain + ", " + Looks.state(c, card));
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

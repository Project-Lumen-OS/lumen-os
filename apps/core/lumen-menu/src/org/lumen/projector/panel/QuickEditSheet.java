// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.lumen.projector.R;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.List;

/**
 * The pencil editor's sheet in the side panel's place (mock qm-editor 02, 03, 04): a header, then the catalogue
 * (the menu look Плитки / Список, every item grouped by section with В меню / Добавить and the Новое mark, Вернуть как
 * было) or the inspector of one item (its looks with a preview, Переместить, Убрать из меню) or the move hint, and the
 * key hints at the bottom. Only views; QuickEditMode decides what it shows and what a press does.
 */
final class QuickEditSheet extends FrameLayout {
    final PopupParts.Header head;
    final LinearLayout top, list;
    final ScrollView scroll;
    final LinearLayout bottom;
    final PopupParts.Keys keys;
    private final GradientDrawable bg = new GradientDrawable();

    QuickEditSheet(Context c) {
        super(c);
        bg.setColor(MenuStyle.PANEL);
        bg.setCornerRadius(Ui.pxf(c, MenuLayout.SIDE_RADIUS));
        setBackground(bg);
        setElevation(Ui.pxf(c, Theme.Elevation.E30));
        setClipChildren(false);
        // the language's direction (the menu root is laid out left to right): a right to left language reverses the
        // rows of two cards and the bottom bar, and the picks below draw mirrored (MenuStyle.rtl)
        setLayoutDirection(MenuStyle.rtl(c) ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setPadding(Ui.px(c, MenuLayout.SIDE_PAD_H), Ui.px(c, MenuLayout.SIDE_PAD_TOP), Ui.px(c, MenuLayout.SIDE_PAD_H),
                Ui.px(c, MenuLayout.SIDE_PAD_BOTTOM));
        head = new PopupParts.Header(c);
        top = new LinearLayout(c);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setClipChildren(false);
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setPadding(Ui.px(c, Theme.Space.MENU_LIST_PAD), Ui.px(c, Theme.Space.MENU_LIST_PAD_EDIT), Ui.px(c, Theme.Space.MENU_LIST_PAD), Ui.px(c, Theme.Space.MENU_LIST_PAD_EDIT));   // room for a focused row to grow
        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.px(c, 48));
        scroll.setClipToPadding(true);                      // rows never draw over the head or the bottom bar
        scroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom = new LinearLayout(c);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(android.view.Gravity.CENTER_VERTICAL);
        keys = new PopupParts.Keys(c);
        body.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sl.leftMargin = -Ui.px(c, Theme.Space.MENU_ITEM_GAP);
        sl.rightMargin = -Ui.px(c, Theme.Space.MENU_ITEM_GAP);
        sl.bottomMargin = Ui.px(c, Theme.Space.MENU_SECTION_GAP);
        FrameLayout clip = new FrameLayout(c);              // clips the scrolled rows to the list's own box
        clip.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(clip, sl);
        body.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    }

    void clear() {
        bg.setColor(MenuStyle.PANEL);
        top.removeAllViews();
        list.removeAllViews();
        bottom.removeAllViews();
        scroll.scrollTo(0, 0);
    }

    private int px(float d) { return Ui.px(getContext(), d); }

    /** A section label ("Вид меню", "Что показывать", "Место") or a group label of the catalogue (small). */
    View label(LinearLayout into, CharSequence t, boolean small) {
        Label l = new Label(getContext(), t, small, false);
        into.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    /** A note with the info icon (what a look does, why an item stays). */
    void note(LinearLayout into, CharSequence t) {
        Label l = new Label(getContext(), t, true, true);
        into.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Two cards side by side (the menu look, two looks of an item). */
    LinearLayout pair(LinearLayout into) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(Theme.Space.MENU_ROW_GAP);
        into.addView(row, lp);
        return row;
    }

    /**
     * Closes a pair holding one card: an empty half keeps the card half wide (the 2 x 2 grid of the mock). The half
     * matches the row's height like the cards: a row whose children are not all MATCH_PARENT takes only the others'
     * heights, so a fixed 1 px half squeezed a lone card (the third look, Circle) to 1 px and its text ran over the
     * cards above (beta17).
     */
    void endPair(LinearLayout pair) {
        if (pair == null || pair.getChildCount() != 1) return;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp.setMarginStart(px(Theme.Space.MENU_ITEM_GAP));
        pair.addView(new View(getContext()), lp);
    }

    Pick add(LinearLayout into, Pick p) {
        boolean inRow = into.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp = inRow ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                : new LinearLayout.LayoutParams(p.style == Pick.PILL ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (inRow && into.getChildCount() > 0) lp.setMarginStart(px(Theme.Space.MENU_ITEM_GAP));
        into.addView(p, lp);
        return p;
    }

    /** The first focusable pick of the sheet. */
    View first() {
        for (LinearLayout l : new LinearLayout[]{top, list, bottom}) {
            View v = firstIn(l);
            if (v != null) return v;
        }
        return null;
    }

    private static View firstIn(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Pick && v.isFocusable() && v.getVisibility() == VISIBLE) return v;
            if (v instanceof ViewGroup) {
                View w = firstIn((ViewGroup) v);
                if (w != null) return w;
            }
        }
        return null;
    }

    /** The pick showing {@code key}, or null. */
    Pick pick(String key) { return find(this, key); }

    private static Pick find(ViewGroup g, String key) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof Pick && key.equals(((Pick) v).key)) return (Pick) v;
            if (v instanceof ViewGroup) {
                Pick p = find((ViewGroup) v, key);
                if (p != null) return p;
            }
        }
        return null;
    }

    /** A line of key caps and what they do (the move sheet, mock 04): "‹ › ˄ ˅ Двигать", "OK Поставить сюда". */
    /** A key legend line: one key cap per icon of apps/core/lumen-icons (the remote's arrows, BACK), then the text. */
    void legend(LinearLayout into, CharSequence text, int... icons) {
        add(into, new Legend(getContext(), null, icons, text));
    }

    /** A key legend line with a word on its one cap (OK). */
    void legend(LinearLayout into, CharSequence text, String cap) {
        add(into, new Legend(getContext(), cap, new int[0], text));
    }

    private void add(LinearLayout into, Legend l) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = px(Theme.Space.MENU_TEXT_GAP_EDIT);
        into.addView(l, lp);
    }

    static final class Legend extends View {
        private final String word;
        private final int[] icons;
        private final CharSequence text;
        private final Paint capP = new Paint(Paint.ANTI_ALIAS_FLAG), keyP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint textP = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Legend(Context c, String word, int[] icons, CharSequence text) {
            super(c);
            this.word = word;
            this.icons = icons;
            this.text = text;
            MenuStyle.style(c, keyP, Theme.Text.MENU_CHIP);
            MenuStyle.style(c, textP, Theme.Text.MENU_HINT);
            setFocusable(false);
        }

        @Override protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), Ui.px(getContext(), 44));
        }

        @Override protected void onDraw(Canvas c) {
            // right to left: the caps from the right edge, the text left of them (the arrows keep their direction:
            // they are the remote's keys)
            boolean rtl = MenuStyle.rtl(getContext());
            int vw = getWidth();
            float h = getHeight(), cap = Ui.pxf(getContext(), 34), gap = Ui.pxf(getContext(), 8), x = 0;
            capP.setColor(MenuStyle.TILE_HI);
            keyP.setColor(MenuStyle.INK);
            textP.setColor(MenuStyle.INK);
            float radius = Ui.pxf(getContext(), 9);
            for (int icon : icons) {
                float cl = MenuLayout.atStart(rtl, vw, x, cap);
                r.set(cl, (h - cap) / 2f, cl + cap, (h + cap) / 2f);
                c.drawRoundRect(r, radius, radius, capP);
                Drawable d = getContext().getDrawable(icon);
                if (d != null) {
                    d = d.mutate();
                    d.setTint(MenuStyle.INK);
                    int s = Math.round(Ui.pxf(getContext(), 26)), left = Math.round(cl + (cap - s) / 2f), top = Math.round((h - s) / 2f);
                    d.setBounds(left, top, left + s, top + s);
                    d.draw(c);
                }
                x += cap + gap;
            }
            if (word != null) {
                float w = Math.max(cap, keyP.measureText(word) + Ui.pxf(getContext(), 18)), cl = MenuLayout.atStart(rtl, vw, x, w);
                r.set(cl, (h - cap) / 2f, cl + w, (h + cap) / 2f);
                c.drawRoundRect(r, radius, radius, capP);
                c.drawText(word, cl + (w - keyP.measureText(word)) / 2f, h / 2f - (keyP.descent() + keyP.ascent()) / 2f, keyP);
                x += w + gap;
            }
            x += Ui.pxf(getContext(), 8);
            float boxW = Math.max(1f, vw - x), tw = textP.measureText(text, 0, text.length());
            MenuStyle.drawFaded(c, text, textP, MenuLayout.atStart(rtl, vw, x, boxW), boxW, 0, (int) h,
                    h / 2f - (textP.descent() + textP.ascent()) / 2f, MenuLayout.startDx(rtl, tw, boxW, 0f),
                    Ui.pxf(getContext(), MenuLayout.FADE));
        }
    }

    /** A label line: a section title (ink), a group of the catalogue (a small header, muted) or a note (muted). */
    static final class Label extends View {
        private final TextPaint p;
        private final CharSequence t;
        private final boolean small, info;
        private android.text.StaticLayout lay;

        Label(Context c, CharSequence t, boolean small, boolean info) {
            super(c);
            this.t = t == null ? "" : t;
            this.small = small;
            this.info = info;
            p = MenuStyle.text(c, !small ? Theme.Text.MENU_LABEL : info ? Theme.Text.MENU_HINT : Theme.Text.MENU_SECTION,
                    MenuStyle.INK);
            setFocusable(false);
        }

        private float px(float d) { return Ui.pxf(getContext(), d); }

        @Override
        protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            float indent = info ? px(30) : px(small ? 6 : 4);
            lay = android.text.StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, Math.round(width - indent)))
                    .setTextDirection(MenuStyle.rtl(getContext()) ? android.text.TextDirectionHeuristics.RTL
                            : android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR).build();
            float above = small ? px(info ? 6 : 14) : px(22), below = small ? px(8) : px(12);
            setMeasuredDimension(width, Math.round(above + lay.getHeight() + below));
        }

        @Override
        protected void onDraw(Canvas c) {
            p.setColor(small ? MenuStyle.MUTE : MenuStyle.INK);
            float above = small ? px(info ? 6 : 14) : px(22);
            float indent = info ? px(30) : px(small ? 6 : 4);
            boolean rtl = MenuStyle.rtl(getContext());       // right to left: the info icon at the right, the text ends left of it
            if (info) {
                Drawable d = getContext().getDrawable(R.drawable.lumen_ic_info);
                if (d != null) {
                    d = d.mutate();
                    d.setTint(MenuStyle.MUTE);
                    int s = Math.round(px(20)), l = Math.round(MenuLayout.atStart(rtl, getWidth(), px(2), s));
                    d.setBounds(l, Math.round(above), l + s, Math.round(above) + s);
                    d.draw(c);
                }
            }
            c.save();
            c.translate(rtl ? 0f : indent, above);
            lay.draw(c);
            c.restore();
        }
    }

    /**
     * One focusable thing of the sheet: a catalogue or action ROW (icon in a circle, name, right badge), a CARD (a
     * look or the menu look: preview icon, name, line, check badge when chosen) or a PILL (Вернуть как было). Focus:
     * the accent colour and the stock scale. OK runs {@link #onOk}.
     */
    static final class Pick extends View {
        static final int ROW = 0, CARD = 1, PILL = 2;
        static final int BADGE_NONE = 0, BADGE_IN = 1, BADGE_ADD = 2;
        final int style;
        final String key;
        int icon;
        CharSequence title, sub, badgeText, newText;
        int badge;
        boolean checked, current;
        /** A card with its preview on the left (the menu look cards, 96 px), else on top (the look cards). */
        boolean compact;
        /** A look card's drawn preview: one of the Presentation values, null for an icon. */
        org.lumen.menu.quick.Presentation preview;
        Runnable onOk;
        private float focus;
        private ValueAnimator anim;
        private final Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp, sp, bp, np;
        private final RectF r = new RectF();

        Pick(Context c, int style, String key, int icon, CharSequence title, CharSequence sub) {
            super(c);
            this.style = style;
            this.key = key;
            this.icon = icon;
            this.title = title == null ? "" : title;
            this.sub = sub;
            setFocusable(true);
            setFocusableInTouchMode(false);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription(this.title);
            tp = MenuStyle.text(c, style == PILL ? Theme.Text.MENU_BUTTON : Theme.Text.MENU_LABEL, MenuStyle.INK);   // a pill is a button
            sp = MenuStyle.text(c, Theme.Text.MENU_CAPTION, MenuStyle.MUTE);
            bp = MenuStyle.text(c, Theme.Text.MENU_HINT, MenuStyle.MUTE);
            np = MenuStyle.text(c, Theme.Text.MENU_CHIP, Theme.Color.WHITE);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.pxf(c, Theme.Stroke.W3));
        }

        private float px(float d) { return Ui.pxf(getContext(), d); }

        @Override
        protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            if (style == PILL) {
                width = Math.round(px(22 + 24 + 10 + 22) + tp.measureText(title, 0, title.length()));
                setMeasuredDimension(width, Math.round(px(56)));
                return;
            }
            int hh = Math.round(px(style == ROW ? 64 : compact || icon == 0 && preview == null ? 96 : 168));
            android.text.StaticLayout two = subLines(width);
            if (two != null) hh = Math.max(hh, Math.round(tp.descent() - tp.ascent() + px(4) + two.getHeight() + 2 * px(14)));
            // a row of two cards gives both the taller one's height (LinearLayout measures them again EXACTLY)
            setMeasuredDimension(width, MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : hh);
        }

        /**
         * A compact card's line on two lines when one does not hold it (Russian «Несколько в ряд» at MENU_CAPTION): the
         * card grows to fit them. Null when it fits on one line.
         */
        private android.text.StaticLayout subLines(int w) {
            if (!compact || sub == null || style != CARD) return null;
            float bw = Math.max(1f, w - px(14) - px(72) - px(14) - px(14));   // the text box of the compact card below
            if (sp.measureText(sub, 0, sub.length()) <= bw) return null;
            return android.text.StaticLayout.Builder.obtain(sub, 0, sub.length(), sp, Math.round(bw))
                    .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(2)
                    .setTextDirection(MenuStyle.rtl(getContext()) ? android.text.TextDirectionHeuristics.RTL
                            : android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED)
                    .setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE)
                    .setLineSpacing(0f, Theme.Text.MENU_CAPTION.lineSpacing()).build();
        }

        @Override
        protected void onFocusChanged(boolean gain, int dir, Rect prev) {
            super.onFocusChanged(gain, dir, prev);
            if (anim != null) anim.cancel();
            if (!isAttachedToWindow() || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                focus = gain ? 1f : 0f;
                apply();
                return;
            }
            anim = ValueAnimator.ofFloat(focus, gain ? 1f : 0f);
            anim.setDuration(MenuLayout.ROW_FOCUS_MS);
            anim.setInterpolator(Curves.EASE_OUT);
            anim.addUpdateListener(a -> { focus = (float) a.getAnimatedValue(); apply(); });
            anim.start();
        }

        private void apply() {
            float s = 1f + (style == ROW ? 0.02f : 0.03f) * focus;
            setScaleX(s);
            setScaleY(s);
            invalidate();
        }

        @Override
        public boolean onKeyUp(int keyCode, KeyEvent ev) {
            if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) && onOk != null && !ev.isCanceled()) {
                onOk.run();
                return true;
            }
            return super.onKeyUp(keyCode, ev);
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent ev) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) return true;
            return super.onKeyDown(keyCode, ev);
        }

        /** The mock's small drawing of a look: a slider bar, a wide tile, a tile, a circle or a footer button. */
        private void drawPreview(Canvas c, int w, int ink) {
            float cx = w / 2f, cy = px(26 + 32);
            int box = Palette.alpha(MenuStyle.PANEL, Theme.Alpha.OPAQUE);
            dot.setColor(box);
            float dotR = px(8);
            switch (preview) {
                case SLIDER: {
                    r.set(cx - px(100), cy - px(22), cx + px(100), cy + px(22));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_A), px(Theme.Radius.ART_EDIT_PREVIEW_A), dot);
                    dot.setColor(ink);
                    c.drawCircle(cx - px(78), cy, dotR, dot);
                    r.set(cx - px(56), cy - px(3), cx + px(52), cy + px(3));
                    dot.setAlpha(Math.round(255 * Theme.Alpha.ART_EDIT_PREVIEW));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW), px(Theme.Radius.ART_EDIT_PREVIEW), dot);
                    dot.setAlpha(255);
                    r.set(cx - px(56), cy - px(3), cx + px(18), cy + px(3));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW), px(Theme.Radius.ART_EDIT_PREVIEW), dot);
                    c.drawCircle(cx + px(80), cy, px(5), dot);
                    break;
                }
                case WIDE:
                case FOOTER: {
                    r.set(cx - px(76), cy - px(30), cx + px(76), cy + px(30));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_B), px(Theme.Radius.ART_EDIT_PREVIEW_B), dot);
                    dot.setColor(ink);
                    c.drawCircle(cx - px(52), cy, dotR, dot);
                    dot.setAlpha(Math.round(255 * Theme.Alpha.MUTED));
                    r.set(cx - px(34), cy - px(10), cx + px(48), cy - px(4));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW), px(Theme.Radius.ART_EDIT_PREVIEW), dot);
                    dot.setAlpha(Math.round(255 * Theme.Alpha.ART_EDIT_PREVIEW));
                    r.set(cx - px(34), cy + px(4), cx + px(20), cy + px(10));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW), px(Theme.Radius.ART_EDIT_PREVIEW), dot);
                    dot.setAlpha(255);
                    break;
                }
                case SMALL: {
                    r.set(cx - px(32), cy - px(32), cx + px(32), cy + px(32));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_B), px(Theme.Radius.ART_EDIT_PREVIEW_B), dot);
                    dot.setColor(MenuStyle.ACCENT);
                    c.drawCircle(cx, cy, px(11), dot);
                    break;
                }
                default: {
                    c.drawCircle(cx, cy, px(30), dot);
                    dot.setColor(ink);
                    c.drawCircle(cx, cy, dotR, dot);
                    break;
                }
            }
        }

        private void drawIcon(Canvas c, int res, float cx, float cy, float size, int tint) {
            Drawable d = res == 0 ? null : getContext().getDrawable(res);
            if (d == null) return;
            d = d.mutate();
            d.setTint(tint);
            int s = Math.round(size);
            d.setBounds(Math.round(cx - s / 2f), Math.round(cy - s / 2f), Math.round(cx - s / 2f) + s, Math.round(cy - s / 2f) + s);
            d.draw(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            boolean card = style == CARD;                   // cards: a ring and a lighter face on focus (mock 03), rows: blue
            float lit = card ? 0f : focus;
            int ink = MenuStyle.lerp(MenuStyle.INK, Theme.Color.WHITE, lit), mute = MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.VALUE_FOCUSED, lit);
            float rad = style == PILL ? h / 2f : px(style == ROW ? 22 : 24);
            int base = style == ROW ? (MenuStyle.TILE & 0x00FFFFFF) : MenuStyle.TILE;
            bgP.setColor(card ? MenuStyle.lerp(base, MenuStyle.TILE_HI, focus) : MenuStyle.lerp(base, MenuStyle.ACCENT, focus));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, rad, rad, bgP);
            if (card && focus > 0f) {
                ring.setColor(MenuStyle.lerp(0x00FFFFFF & MenuStyle.INK, MenuStyle.INK, focus));
                float in = ring.getStrokeWidth() / 2f;
                r.set(in, in, w - in, h - in);
                c.drawRoundRect(r, rad - in, rad - in, ring);
            }
            float focus = card ? 0f : this.focus;           // below: the face colours of a card do not follow focus
            tp.setColor(ink);
            sp.setColor(mute);
            // a right to left language mirrors the places (icon and name at the right, badge and check at the left);
            // texts and icons keep their own direction
            boolean rtl = MenuStyle.rtl(getContext());
            if (style == PILL) {
                drawIcon(c, icon, MenuLayout.atStart(rtl, w, px(22), px(24)) + px(12), h / 2f, px(24), ink);
                float tw = tp.measureText(title, 0, title.length());
                c.drawText(title, 0, title.length(), MenuLayout.atStart(rtl, w, px(22 + 24 + 10), tw),
                        h / 2f - (tp.descent() + tp.ascent()) / 2f, tp);
                return;
            }
            if (style == ROW) {
                float d = px(44), cx = MenuLayout.atStart(rtl, w, px(16), d) + d / 2f;
                dot.setColor(focus > 0.5f ? Theme.Color.WHITE_ART : MenuStyle.lerp(MenuStyle.TILE, Theme.Color.WHITE_ART, focus));
                c.drawCircle(cx, h / 2f, d / 2f, dot);
                drawIcon(c, icon, cx, h / 2f, px(24), ink);
                float x0 = px(16) + d + px(18);
                float right = w - px(18);
                if (badge != BADGE_NONE) {
                    int bc = badge == BADGE_IN ? MenuStyle.lerp(MenuStyle.SELECTED, Theme.Color.WHITE, focus) : mute;
                    bp.setColor(badge == BADGE_IN ? bc : ink);
                    CharSequence bt = badge == BADGE_IN || focus > 0.5f ? badgeText : null;
                    float bw = bt == null ? 0 : bp.measureText(bt, 0, bt.length());
                    if (bt != null) c.drawText(bt, 0, bt.length(), MenuLayout.atStart(rtl, w, right - bw, bw),
                            h / 2f - (bp.descent() + bp.ascent()) / 2f, bp);
                    float is = px(22);
                    drawIcon(c, badge == BADGE_IN ? R.drawable.lumen_ic_check_circle : R.drawable.lumen_ic_add_circle,
                            MenuLayout.atStart(rtl, w, right - bw - (bt == null ? 0 : px(8)) - is, is) + is / 2f, h / 2f, is,
                            badge == BADGE_IN ? bc : focus > 0.5f ? ink : mute);
                    right -= bw + (bt == null ? 0 : px(8)) + is + px(12);
                }
                if (newText != null) {
                    float nw = np.measureText(newText, 0, newText.length()) + px(16);
                    dot.setColor(MenuStyle.lerp(MenuStyle.ACCENT, Theme.Color.WHITE_ART_EDIT_ICON, focus));
                    float nl = MenuLayout.atStart(rtl, w, right - nw, nw);
                    r.set(nl, h / 2f - px(13), nl + nw, h / 2f + px(13));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_ICON), px(Theme.Radius.ART_EDIT_ICON), dot);
                    c.drawText(newText, 0, newText.length(), nl + px(8), h / 2f - (np.descent() + np.ascent()) / 2f, np);
                    right -= nw + px(10);
                }
                float boxW = Math.max(1f, right - x0), tw = tp.measureText(title, 0, title.length());
                MenuStyle.drawFaded(c, title, tp, MenuLayout.atStart(rtl, w, x0, boxW), boxW, 0, h,
                        h / 2f - (tp.descent() + tp.ascent()) / 2f, MenuLayout.startDx(rtl, tw, boxW, 0f), px(MenuLayout.FADE));
                return;
            }
            // CARD: preview icon on top, name and line at the bottom, a check badge when chosen
            float pad = px(18);
            if (compact) {
                pad = px(14);
                float pw = px(72), ph = px(52), py0 = (h - ph) / 2f;
                dot.setColor(focus > 0.5f ? Theme.Color.WHITE_ART : MenuStyle.lerp(Palette.alpha(MenuStyle.PANEL, Theme.Alpha.OPAQUE), Theme.Color.WHITE_ART, focus));
                float pl = MenuLayout.atStart(rtl, w, pad, pw);
                r.set(pl, py0, pl + pw, py0 + ph);
                c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_A), px(Theme.Radius.ART_EDIT_PREVIEW_A), dot);
                drawIcon(c, icon, pl + pw / 2f, h / 2f, px(30), ink);
                float x0 = pad + pw + px(14), bw = Math.max(1f, w - x0 - pad);
                float tb = h / 2f - px(4);                    // the check is beside the name, the line below runs under it
                android.text.StaticLayout two = subLines(w);  // a line one line cannot hold: two, the name above them
                if (two != null) tb = (h - (tp.descent() - tp.ascent()) - px(4) - two.getHeight()) / 2f - tp.ascent();
                float nb = Math.max(1f, bw - (checked ? px(30) : 0));
                MenuStyle.drawFaded(c, title, tp, MenuLayout.atStart(rtl, w, x0, nb), nb, 0, h, tb,
                        MenuLayout.startDx(rtl, tp.measureText(title, 0, title.length()), nb, 0f), px(MenuLayout.FADE));
                if (two != null) {
                    c.save();
                    c.translate(MenuLayout.atStart(rtl, w, x0, bw), tb + tp.descent() + px(4));
                    two.draw(c);
                    c.restore();
                } else if (sub != null) MenuStyle.drawFaded(c, sub, sp, MenuLayout.atStart(rtl, w, x0, bw), bw, 0, h, tb + px(24),
                        MenuLayout.startDx(rtl, sp.measureText(sub, 0, sub.length()), bw, 0f), px(MenuLayout.FADE));
                if (checked) {
                    float cr = px(14), cx = rtl ? px(22) : w - px(22), cy = px(22);
                    dot.setColor(focus > 0.5f ? Theme.Color.WHITE : MenuStyle.ACCENT);
                    c.drawCircle(cx, cy, cr, dot);
                    drawIcon(c, R.drawable.lumen_ic_check, cx, cy, px(20), focus > 0.5f ? MenuStyle.ACCENT : Theme.Color.WHITE);
                }
                return;
            }
            if (preview != null) drawPreview(c, w, ink);
            if (icon != 0 && preview == null) {
                float pw = px(120), ph = px(64), px0 = (w - pw) / 2f, py0 = px(26);
                dot.setColor(focus > 0.5f ? Theme.Color.WHITE_ART : MenuStyle.lerp(Palette.alpha(MenuStyle.PANEL, Theme.Alpha.OPAQUE), Theme.Color.WHITE_ART, focus));
                r.set(px0, py0, px0 + pw, py0 + ph);
                c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_B), px(Theme.Radius.ART_EDIT_PREVIEW_B), dot);
                drawIcon(c, icon, w / 2f, py0 + ph / 2f, px(36), ink);
            }
            float tb = h - pad - (sub == null ? 0 : px(22)) - tp.descent();
            float nb = w - 2 * pad - px(30), sb = w - 2 * pad;
            MenuStyle.drawFaded(c, title, tp, MenuLayout.atStart(rtl, w, pad, nb), nb, 0, h, tb,
                    MenuLayout.startDx(rtl, tp.measureText(title, 0, title.length()), nb, 0f), px(MenuLayout.FADE));
            if (sub != null) MenuStyle.drawFaded(c, sub, sp, MenuLayout.atStart(rtl, w, pad, sb), sb, 0, h, tb + px(24),
                    MenuLayout.startDx(rtl, sp.measureText(sub, 0, sub.length()), sb, 0f), px(MenuLayout.FADE));
            if (checked) {
                float cr = px(14), cx = rtl ? px(22) : w - px(22), cy = px(22);
                dot.setColor(focus > 0.5f ? Theme.Color.WHITE : MenuStyle.ACCENT);
                c.drawCircle(cx, cy, cr, dot);
                drawIcon(c, R.drawable.lumen_ic_check, cx, cy, px(20), focus > 0.5f ? MenuStyle.ACCENT : Theme.Color.WHITE);
            }
            if (current && focus < 0.5f) {                  // the look shown on the card now (preview)
                ring.setColor(MenuStyle.lerp(MenuStyle.INK, Palette.alpha(Theme.Color.WHITE, Theme.Alpha.TRANSPARENT), focus));
                float in = ring.getStrokeWidth() / 2f;
                r.set(in, in, w - in, h - in);
                c.drawRoundRect(r, rad - in, rad - in, ring);
            }
        }
    }
}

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
import org.lumen.ui.KeySound;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The pencil editor's sheet in the side panel's place: a header, then the catalogue
 * (the menu look Плитки / Список, every item grouped by section with В меню / Добавить / Заменить and the Новое mark, Вернуть как
 * было) or the inspector of one item (Переместить, Убрать из меню, its looks with a preview) or the keys of a move and of a choice on the card, and the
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

    /** A section label ("Вид меню", "Как показывать") or a group label of the catalogue (small). */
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

    /** A part of the list with a heading of its own, which can be filled anew while the others stay. */
    LinearLayout section() {
        LinearLayout part = new LinearLayout(getContext());
        part.setOrientation(LinearLayout.VERTICAL);
        part.setClipChildren(false);
        list.addView(part, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return part;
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
     * Closes a pair holding one card: an empty half keeps the card half wide. The half
     * matches the row's height like the cards: a row whose children are not all MATCH_PARENT takes only the others'
     * heights, so a fixed 1 px half squeezed a lone card (the third look, Circle) to 1 px and its text ran over the
     * cards above.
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
                : new LinearLayout.LayoutParams(p.style == Pick.Style.PILL ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT,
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

    /** The first line of the {@link #section} behind the one that {@code from} stands in; from outside of them, or null, that of the first one. Null behind the last one. */
    Pick nextGroup(View from) {
        for (int i = from == null ? 0 : list.indexOfChild((View) from.getParent()) + 1; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof LinearLayout part && firstIn(part) instanceof Pick p) return p;
        }
        return null;
    }

    /** What stands above the line with the focus may have grown or gone: it is on screen again. */
    void keepInSight() {
        View f = findFocus();
        if (f != null) f.getParent().requestChildFocus(f, f);
    }

    /** The key of the pick with the focus, null: none has it. */
    String focused() { return findFocus() instanceof Pick p ? p.key : null; }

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

    /** A key legend line of the move sheet ("‹ › ˄ ˅ Двигать"): one key cap per icon of apps/core/lumen-icons (the remote's arrows, BACK), then the text. */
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
                MenuStyle.icon(c, getContext(), icon, cl + cap / 2f, h / 2f, Ui.pxf(getContext(), 26), MenuStyle.INK);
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
            if (info) MenuStyle.icon(c, getContext(), R.drawable.lumen_ic_info, MenuLayout.atStart(rtl, getWidth(), px(2), px(20)) + px(10), above + px(10), px(20), MenuStyle.MUTE);
            c.save();
            c.translate(rtl ? 0f : indent, above);
            lay.draw(c);
            c.restore();
        }
    }

    /** One focusable thing of the sheet. Focus: the accent colour and the stock scale. OK runs {@link #onOk}. */
    static final class Pick extends View {
        enum Style {
            /** a line of the catalogue or an action: an icon in a circle, the name, a badge at its end */
            ROW,
            /** a look of the whole menu: a card with its icon at the start */
            CARD,
            /** a look of one item: a card with a drawing of it on top ({@link #preview}) */
            LOOK,
            /** a button */
            PILL
        }

        enum Badge {
            IN_MENU(R.string.lumen_qe_in_menu), ADD(R.string.lumen_qe_add),
            /** the card is full: it comes in the place of another one */
            REPLACE(R.string.lumen_qe_replace);

            final int text;

            Badge(int text) { this.text = text; }
        }

        final Style style;
        final String key;
        final TileIcon picture;
        final CharSequence title;
        /** Loaded when it is drawn first: most lines of the list are never seen. */
        private Drawable icon;
        private boolean loaded;
        private final CharSequence sub;
        CharSequence newText;
        /** Null: none. */
        Badge badge;
        boolean checked;
        org.lumen.menu.quick.Presentation preview;
        Runnable onOk;
        private float focus;
        private ValueAnimator anim;
        private final Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp, sp, bp, np;
        private final RectF r = new RectF();

        Pick(Context c, Style style, String key, TileIcon picture, CharSequence title, CharSequence sub) {
            super(c);
            this.style = style;
            this.key = key;
            this.picture = picture;
            this.title = title == null ? "" : title;
            this.sub = sub;
            setFocusable(true);
            setFocusableInTouchMode(false);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription(this.title);
            tp = MenuStyle.text(c, style == Style.PILL ? Theme.Text.MENU_BUTTON : Theme.Text.MENU_LABEL, MenuStyle.INK);   // a pill is a button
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
            if (style == Style.PILL) {
                width = Math.round(px(22 + 24 + 10 + 22) + tp.measureText(title, 0, title.length()));
                setMeasuredDimension(width, Math.round(px(56)));
                return;
            }
            int hh = Math.round(px(style == Style.ROW ? 64 : style == Style.CARD ? 96 : 168));
            android.text.StaticLayout two = subLines(width);
            if (two != null) hh = Math.max(hh, Math.round(tp.descent() - tp.ascent() + px(4) + two.getHeight() + 2 * px(14)));
            // a row of two cards gives both the taller one's height (LinearLayout measures them again EXACTLY)
            setMeasuredDimension(width, MeasureSpec.getMode(h) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(h) : hh);
        }

        /**
         * A card's line on two lines when one does not hold it (Russian «Несколько в ряд» at MENU_CAPTION): the
         * card grows to fit them. Null when it fits on one line.
         */
        private android.text.StaticLayout subLines(int w) {
            if (sub == null || style != Style.CARD) return null;
            float bw = Math.max(1f, w - px(14) - px(72) - px(14) - px(14));   // the text box of drawCard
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
            float s = 1f + (style == Style.ROW ? 0.02f : 0.03f) * focus;
            setScaleX(s);
            setScaleY(s);
            invalidate();
        }

        @Override
        public boolean onKeyUp(int keyCode, KeyEvent ev) {
            if (KeySound.isOk(keyCode) && onOk != null && !ev.isCanceled()) {
                onOk.run();
                return true;
            }
            return super.onKeyUp(keyCode, ev);
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent ev) {
            if (KeySound.isOk(keyCode)) return true;
            return super.onKeyDown(keyCode, ev);
        }

        /** The small drawing of a look: a slider bar, a wide tile, a tile, a circle or a footer button. */
        private void drawPreview(Canvas c, int w) {
            float cx = w / 2f, cy = px(26 + 32);
            int box = Palette.alpha(MenuStyle.PANEL, Theme.Alpha.OPAQUE);
            dot.setColor(box);
            float dotR = px(8);
            switch (preview) {
                case SLIDER: {
                    r.set(cx - px(100), cy - px(22), cx + px(100), cy + px(22));
                    c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_A), px(Theme.Radius.ART_EDIT_PREVIEW_A), dot);
                    dot.setColor(MenuStyle.INK);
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
                    dot.setColor(MenuStyle.INK);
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
                    dot.setColor(MenuStyle.INK);
                    c.drawCircle(cx, cy, dotR, dot);
                    break;
                }
            }
        }

        private void drawIcon(Canvas c, int res, float cx, float cy, float size, int tint) { MenuStyle.icon(c, getContext(), res, cx, cy, size, tint); }

        /** The picture of the pick itself. */
        private void drawIcon(Canvas c, float cx, float cy, float size, int tint) {
            if (!loaded) icon = picture.load(getContext());
            loaded = true;
            if (icon != null) MenuStyle.icon(c, icon, cx, cy, picture.size(size), picture.coloured() ? 0 : tint);
        }

        /** The text baseline of a line in the middle of the view. */
        private float middle(TextPaint p) { return getHeight() / 2f - (p.descent() + p.ascent()) / 2f; }

        /** A line of text in a box that begins {@code start} px from the start edge; what does not fit fades out. */
        private void line(Canvas c, CharSequence t, TextPaint p, float start, float box, float base) {
            boolean rtl = MenuStyle.rtl(getContext());
            MenuStyle.drawFaded(c, t, p, MenuLayout.atStart(rtl, getWidth(), start, box), box, 0, getHeight(), base,
                    MenuLayout.startDx(rtl, p.measureText(t, 0, t.length()), box, 0f), px(MenuLayout.FADE));
        }

        /**
         * A right to left language mirrors the places (icon and name at the right, badge and check at the left);
         * texts and icons keep their own direction.
         */
        @Override
        protected void onDraw(Canvas c) {
            boolean rtl = MenuStyle.rtl(getContext());
            switch (style) {
                case PILL -> drawPill(c, getWidth(), getHeight(), rtl);
                case ROW -> drawRow(c, getWidth(), getHeight(), rtl);
                case CARD -> drawCard(c, getWidth(), getHeight(), rtl);
                case LOOK -> drawLook(c, getWidth(), getHeight(), rtl);
            }
        }

        /** The face of a pill and of a row: blue with the focus, and the texts on it follow. */
        private void drawBlueFace(Canvas c, int w, int h, float radius, int base) {
            bgP.setColor(MenuStyle.lerp(base, MenuStyle.ACCENT, focus));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, radius, radius, bgP);
            tp.setColor(MenuStyle.lerp(MenuStyle.INK, Theme.Color.WHITE, focus));
        }

        private void drawPill(Canvas c, int w, int h, boolean rtl) {
            drawBlueFace(c, w, h, h / 2f, MenuStyle.TILE);
            drawIcon(c, MenuLayout.atStart(rtl, w, px(22), px(24)) + px(12), h / 2f, px(24), tp.getColor());
            float tw = tp.measureText(title, 0, title.length());
            c.drawText(title, 0, title.length(), MenuLayout.atStart(rtl, w, px(22 + 24 + 10), tw), middle(tp), tp);
        }

        private void drawRow(Canvas c, int w, int h, boolean rtl) {
            drawBlueFace(c, w, h, px(22), MenuStyle.TILE & 0x00FFFFFF);
            boolean lit = focus > 0.5f;
            float d = px(44), cx = MenuLayout.atStart(rtl, w, px(16), d) + d / 2f;
            dot.setColor(lit ? Theme.Color.WHITE_ART : MenuStyle.lerp(MenuStyle.TILE, Theme.Color.WHITE_ART, focus));
            c.drawCircle(cx, h / 2f, d / 2f, dot);
            drawIcon(c, cx, h / 2f, px(24), tp.getColor());
            float start = px(16) + d + px(18), end = w - px(18);
            if (badge != null) end -= drawBadge(c, w, h, rtl, end, lit) + px(12);
            if (newText != null) end -= drawNew(c, w, h, rtl, end) + px(10);
            line(c, title, tp, start, Math.max(1f, end - start), middle(tp));
        }

        /** "In the menu" always says so, the others only on the row with the focus. Returns the width it took before {@code end}. */
        private float drawBadge(Canvas c, int w, int h, boolean rtl, float end, boolean lit) {
            boolean in = badge == Badge.IN_MENU;
            int ink = tp.getColor(), color = in ? MenuStyle.lerp(MenuStyle.SELECTED, Theme.Color.WHITE, focus) : ink;
            float text = 0, size = px(22);
            if (in || lit) {
                CharSequence t = getContext().getText(badge.text);
                float tw = bp.measureText(t, 0, t.length());
                bp.setColor(color);
                c.drawText(t, 0, t.length(), MenuLayout.atStart(rtl, w, end - tw, tw), middle(bp), bp);
                text = tw + px(8);
            }
            drawIcon(c, in ? R.drawable.lumen_ic_check_circle : R.drawable.lumen_ic_add_circle, MenuLayout.atStart(rtl, w, end - text - size, size) + size / 2f, h / 2f, size,
                    in || lit ? color : MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.VALUE_FOCUSED, focus));
            return text + size;
        }

        private float drawNew(Canvas c, int w, int h, boolean rtl, float end) {
            float nw = np.measureText(newText, 0, newText.length()) + px(16), left = MenuLayout.atStart(rtl, w, end - nw, nw);
            dot.setColor(MenuStyle.lerp(MenuStyle.ACCENT, Theme.Color.WHITE_ART_EDIT_ICON, focus));
            r.set(left, h / 2f - px(13), left + nw, h / 2f + px(13));
            c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_ICON), px(Theme.Radius.ART_EDIT_ICON), dot);
            c.drawText(newText, 0, newText.length(), left + px(8), middle(np), np);
            return nw;
        }

        /** The face of a card: lighter and with a ring on focus. What stands on it keeps its colours. */
        private void drawCardFace(Canvas c, int w, int h) {
            float radius = px(24);
            bgP.setColor(MenuStyle.lerp(MenuStyle.TILE, MenuStyle.TILE_HI, focus));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, radius, radius, bgP);
            if (focus > 0f) {
                ring.setColor(MenuStyle.lerp(0x00FFFFFF & MenuStyle.INK, MenuStyle.INK, focus));
                float in = ring.getStrokeWidth() / 2f;
                r.set(in, in, w - in, h - in);
                c.drawRoundRect(r, radius - in, radius - in, ring);
            }
            tp.setColor(MenuStyle.INK);
            sp.setColor(MenuStyle.MUTE);
        }

        /** The icon in its box at the start, the name and its line beside it. */
        private void drawCard(Canvas c, int w, int h, boolean rtl) {
            drawCardFace(c, w, h);
            float pad = px(14), pw = px(72), ph = px(52), left = MenuLayout.atStart(rtl, w, pad, pw);
            dot.setColor(Palette.alpha(MenuStyle.PANEL, Theme.Alpha.OPAQUE));
            r.set(left, (h - ph) / 2f, left + pw, (h + ph) / 2f);
            c.drawRoundRect(r, px(Theme.Radius.ART_EDIT_PREVIEW_A), px(Theme.Radius.ART_EDIT_PREVIEW_A), dot);
            drawIcon(c, left + pw / 2f, h / 2f, px(30), MenuStyle.INK);
            float start = pad + pw + px(14), box = Math.max(1f, w - start - pad);
            android.text.StaticLayout two = subLines(w);      // a line one line cannot hold: two, the name above them
            float base = two == null ? h / 2f - px(4) : (h - (tp.descent() - tp.ascent()) - px(4) - two.getHeight()) / 2f - tp.ascent();
            line(c, title, tp, start, Math.max(1f, box - (checked ? px(30) : 0)), base);     // the check is beside the name, the line below runs under it
            if (two != null) {
                c.save();
                c.translate(MenuLayout.atStart(rtl, w, start, box), base + tp.descent() + px(4));
                two.draw(c);
                c.restore();
            } else if (sub != null) line(c, sub, sp, start, box, base + px(24));
            drawCheck(c, w, rtl);
        }

        /** The drawing on top, the name and its line at the bottom. */
        private void drawLook(Canvas c, int w, int h, boolean rtl) {
            drawCardFace(c, w, h);
            drawPreview(c, w);
            float pad = px(18), base = h - pad - (sub == null ? 0 : px(22)) - tp.descent();
            line(c, title, tp, pad, w - 2 * pad - px(30), base);
            if (sub != null) line(c, sub, sp, pad, w - 2 * pad, base + px(24));
            drawCheck(c, w, rtl);
        }

        private void drawCheck(Canvas c, int w, boolean rtl) {
            if (!checked) return;
            float cx = rtl ? px(22) : w - px(22), cy = px(22);
            dot.setColor(MenuStyle.ACCENT);
            c.drawCircle(cx, cy, px(14), dot);
            drawIcon(c, R.drawable.lumen_ic_check, cx, cy, px(20), Theme.Color.WHITE);
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;

import org.lumen.menu.FeatureId;
import org.lumen.menu.quick.Density;
import org.lumen.menu.quick.Placement;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickPacker;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The card of the quick menu: clock and date top left, the round buttons top right, then the lines of the user's quick menu
 * as QuickPacker packed them (tile rows, sliders, list rows) and the footer buttons. With nothing stored that is the
 * card MenuSpec gives (QuickDefaults): the tile rows, the brightness slider and the iris slider under it. One backing
 * card under all of it (tiles floating over video looked bad), in the light or the dark colours of the theme.
 * In bar mode (remote brightness key) only the brightness slider is shown and the card is the slim bar. In the pencil
 * editor the clock gives way to the editor's heading and the chosen item wears a ring.
 */
final class QuickCardView extends ViewGroup {
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Clock clock;
    private final Map<String, CardTile> tiles = new LinkedHashMap<>();
    /** The slider tiles by key (feature id), top to bottom; the light level is one of them. */
    private final Map<String, CardSliderRow> sliders = new LinkedHashMap<>();
    /** Where each child goes, design px from the card's top left (computed from the packed card). */
    private final Map<View, Rect> slots = new HashMap<>();
    private QuickPacker.Card packed = QuickPacker.pack(new QuickLayout(QuickLayout.VERSION, Density.TILES,
            Collections.<Placement>emptyList(), Collections.<String>emptyList()));
    private List<List<String>> rows = new ArrayList<>();
    private boolean bar;
    private String last, marked;

    QuickCardView(Context c) {
        super(c);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.pxf(c, Theme.Stroke.W3));
        clock = new Clock(c);
        addView(clock);
        setElevation(Ui.pxf(c, Theme.Elevation.E30));
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.pxf(v.getContext(), MenuLayout.CARD_RADIUS));
                o.setAlpha(Theme.Alpha.SHADOW);
            }
        });
    }

    /**
     * Shows the packed quick menu {@code card}; {@code views} holds the CardTile or CardSliderRow of each of its items (an
     * item without a view is left out). The focus map rows follow the packing: the circles, each line, the footer.
     */
    void setContent(QuickPacker.Card card, Map<String, View> views) {
        for (int i = getChildCount() - 1; i >= 0; i--) if (getChildAt(i) != clock) removeViewAt(i);
        tiles.clear();
        sliders.clear();
        slots.clear();
        packed = card;
        rows = new ArrayList<>();
        for (List<String> row : card.keyRows()) {
            List<String> r = new ArrayList<>();
            for (String id : row) {
                View v = views.get(id);
                if (v == null) continue;
                if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
                addView(v);
                if (v instanceof CardSliderRow) sliders.put(id, (CardSliderRow) v);
                else if (v instanceof CardTile) tiles.put(id, (CardTile) v);
                final String key = id;
                v.setOnFocusChangeListener((x, has) -> {
                    if (!has) return;
                    last = key;
                    CardTile t = tiles.get(key);
                    clock.setLine(null);                                 // with the focus a long name starts anew
                    clock.setLine(t != null && t.kind == CardTile.Kind.ROUND ? t.title() : null);
                });
                r.add(id);
            }
            if (!r.isEmpty() || rows.isEmpty()) rows.add(r);       // row 0 = the circles, even when there are none
        }
        if (marked != null && cell(marked) == null) marked = null;
        requestLayout();
        invalidate();
    }

    /** True for the key of a slider tile (it steps itself on LEFT / RIGHT). */
    boolean isSlider(String key) { return sliders.containsKey(key); }

    /** The slider tiles, top to bottom. */
    java.util.Collection<CardSliderRow> sliders() { return sliders.values(); }

    /** The tiles (every look), in card order. */
    java.util.Collection<CardTile> tiles() { return tiles.values(); }

    List<List<String>> rows() { return rows; }

    CardTile tile(String key) { return tiles.get(key); }

    /** The brightness slider, or null. */
    CardSliderRow lamp() { return sliders.get(FeatureId.LAMP.id); }

    View cell(String key) {
        CardSliderRow s = sliders.get(key);
        return s != null ? s : tiles.get(key);
    }

    /** {left, right} of the cell {@code key} on the card, design px, or null (MenuLayout.move: UP / DOWN by place). */
    int[] span(String key) {
        View v = cell(key);
        Rect r = v == null ? null : slots.get(v);
        return r == null ? null : new int[]{r.left, r.right};
    }

    /** {row, col} of the focused cell, or null. */
    int[] focusedCell() {
        View f = findFocus();
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) if (cell(row.get(c)) == f && f != null) return new int[]{r, c};
        }
        return null;
    }

    /** Key of the focused cell, or null. */
    String focusedKey() {
        int[] at = focusedCell();
        return at == null ? null : rows.get(at[0]).get(at[1]);
    }

    String lastKey() { return last; }

    void remember(String key) { if (key != null && cell(key) != null) last = key; }

    /** The cell the focus comes back to: the remembered one, else the first wide tile, else the first cell. */
    private View home() {
        View v = last == null ? null : cell(last);
        if (v != null && v.getVisibility() == VISIBLE) return v;
        for (CardTile t : tiles.values()) if (t.kind == CardTile.Kind.WIDE && t.getVisibility() == VISIBLE) return t;
        for (int r = 1; r < rows.size(); r++) if (!rows.get(r).isEmpty()) return cell(rows.get(r).get(0));
        return rows.isEmpty() || rows.get(0).isEmpty() ? null : cell(rows.get(0).get(0));
    }

    /** Focus the remembered cell (or the first wide tile). */
    boolean focusRemembered() {
        View v = home();
        return v != null && v.requestFocus();
    }

    /**
     * The window's first focus (and any focus coming into the card) lands on the remembered cell, not on the first
     * focusable (the eye button).
     */
    @Override
    protected boolean onRequestFocusInDescendants(int direction, android.graphics.Rect previouslyFocusedRect) {
        View v = home();
        if (v != null && v.isFocusable() && v.requestFocus()) return true;
        return super.onRequestFocusInDescendants(direction, previouslyFocusedRect);
    }

    /** The pencil editor: its heading in place of the clock (null: the clock again). */
    void setHeading(CharSequence title, CharSequence sub) {
        clock.setHeading(title, sub);
    }

    /** The pencil editor's mark on the item {@code key}; the one before loses its own. */
    void setMark(String key, CardTile.Mark now) {
        unmark();
        marked = key;
        mark = now;
        CardTile t = tiles.get(key);
        if (t != null) t.setMark(now);
        invalidate();
    }

    void unmark() {
        CardTile t = marked == null ? null : tiles.get(marked);
        if (t != null) t.setMark(null);
        marked = null;
        invalidate();
    }

    private CardTile.Mark mark;

    void setBar(boolean on) {
        bar = on;
        clock.setVisibility(on ? GONE : VISIBLE);
        for (CardTile t : tiles.values()) t.setVisibility(on ? GONE : VISIBLE);
        CardSliderRow lamp = lamp();
        for (CardSliderRow s : sliders.values()) if (s != lamp) s.setVisibility(on ? GONE : VISIBLE);
        if (lamp != null) lamp.setBarMode(on);
        requestLayout();
        invalidate();
    }

    boolean isBar() { return bar; }

    void settle() {
        for (CardTile t : tiles.values()) t.settle();
        for (CardSliderRow s : sliders.values()) s.settle();
    }

    void tick() { clock.invalidate(); }

    /**
     * A tile's name changed (the theme button after a press): the line under the clock shows the focused round
     * button's name, so it changes with it.
     */
    void titleChanged(CardTile t) {
        if (t.kind == CardTile.Kind.ROUND && t.hasFocus()) clock.setLine(t.title());
    }

    /** The theme changed: every part redraws in the new colours. */
    void retheme() {
        invalidate();
        clock.invalidate();
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).invalidate();
    }

    // ------------------------------------------------------------------ layout (design px)
    private int px(float d) { return Ui.px(getContext(), d); }

    /** The slots of the packed card in design px: circles right in the top row, lines, footer. */
    private void place() {
        slots.clear();
        int pad = MenuLayout.CARD_PAD, inner = MenuLayout.CARD_W - 2 * pad;
        int bx = MenuLayout.CARD_W - pad - 8, by = pad + QuickPacker.HEADER - 22 - 4 - MenuLayout.ROUND;
        List<Placement> round = packed.round;
        for (int i = round.size() - 1; i >= 0; i--) {
            View v = cell(round.get(i).id);
            if (v == null) continue;
            slots.put(v, new Rect(bx - MenuLayout.ROUND, by, bx, by + MenuLayout.ROUND));
            bx -= MenuLayout.ROUND + MenuLayout.ROUND_GAP;
        }
        for (QuickPacker.Line l : packed.lines) {
            for (int i = 0; i < l.cells.size(); i++) {
                View v = cell(l.cells.get(i).id);
                int x = pad + l.left(i);
                if (v != null) slots.put(v, new Rect(x, l.top, x + l.width(i), l.top + l.height));
            }
        }
        if (!packed.footer.isEmpty()) {
            int n = 0;
            boolean pencil = false;
            for (Placement p : packed.footer) {
                if (QuickCatalog.EDIT.equals(p.id)) pencil = true;
                else n++;
            }
            int foot = QuickPacker.FOOT, gap = 12;
            int right = pad + inner - (pencil ? foot + (n > 0 ? gap : 0) : 0);
            int each = n == 0 ? 0 : (right - pad - (n - 1) * gap) / n;
            int x = pad;
            for (Placement p : packed.footer) {
                View v = cell(p.id);
                if (v == null) continue;
                if (QuickCatalog.EDIT.equals(p.id)) {
                    slots.put(v, new Rect(pad + inner - foot, packed.footerTop, pad + inner, packed.footerTop + foot));
                } else {
                    slots.put(v, new Rect(x, packed.footerTop, x + each, packed.footerTop + foot));
                    x += each + gap;
                }
            }
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = px(MenuLayout.CARD_W);
        CardSliderRow lamp = lamp();
        if (bar) {
            if (lamp != null) lamp.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(px(MenuLayout.SLIDER_H), MeasureSpec.EXACTLY));
            setMeasuredDimension(w, px(MenuLayout.SLIDER_H));
            return;
        }
        place();
        clock.measure(MeasureSpec.makeMeasureSpec(px(MenuLayout.clockWidth(packed.round.size())), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(px(94), MeasureSpec.EXACTLY));
        for (Map.Entry<View, Rect> e : slots.entrySet()) {
            Rect r = e.getValue();
            e.getKey().measure(MeasureSpec.makeMeasureSpec(px(r.width()), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(px(r.height()), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, px(packed.height));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (bar) {
            CardSliderRow lamp = lamp();
            if (lamp != null) lamp.layout(0, 0, lamp.getMeasuredWidth(), lamp.getMeasuredHeight());
            return;
        }
        int pad = px(MenuLayout.CARD_PAD);
        clock.layout(pad + px(8), pad + px(8), pad + px(8) + clock.getMeasuredWidth(), pad + px(8) + clock.getMeasuredHeight());
        for (Map.Entry<View, Rect> e : slots.entrySet()) {
            Rect s = e.getValue();
            View v = e.getKey();
            int x = px(s.left), y = px(s.top);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        bg.setColor(MenuStyle.PANEL);
        rect.set(0, 0, getWidth(), getHeight());
        float rad = Ui.pxf(getContext(), MenuLayout.CARD_RADIUS);
        c.drawRoundRect(rect, rad, rad, bg);
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        CardSliderRow s = marked == null ? null : sliders.get(marked);
        if (s == null || s.getVisibility() != VISIBLE) return;      // a slider's ring (tiles draw their own)
        ring.setColor(mark == CardTile.Mark.MOVING ? Theme.Color.WHITE : MenuStyle.SELECTED);
        float in = ring.getStrokeWidth() / 2f, rad = Ui.pxf(getContext(), MenuLayout.TILE_RADIUS);
        rect.set(s.getLeft() + in, s.getTop() + in, s.getRight() - in, s.getBottom() - in);
        c.drawRoundRect(rect, rad, rad, ring);
    }

    /**
     * Clock + date (Inter Light, tabular figures), updated by MenuView every 10 s while shown. A focused circle's name
     * takes the date line (the pencil: "Изменить меню"); the pencil editor puts its heading in place of both.
     */
    static final class Clock extends View {
        private final TextPaint time, date, line, head, sub;
        private CharSequence focusLine, heading, subline;
        /** Since when (uptime ms) a name that is too long runs. */
        private long lineSince;

        Clock(Context c) {
            super(c);
            time = MenuStyle.text(c, Theme.Text.MENU_DISPLAY, MenuStyle.INK);
            time.setFontFeatureSettings("'tnum', 'cv11', 'ss03'");
            date = MenuStyle.text(c, Theme.Text.MENU_CAPTION, MenuStyle.MUTE);
            line = MenuStyle.text(c, Theme.Text.MENU_LABEL, MenuStyle.INK);
            head = MenuStyle.text(c, Theme.Text.MENU_TITLE, MenuStyle.INK);
            sub = MenuStyle.text(c, Theme.Text.MENU_CAPTION, MenuStyle.MUTE);
        }

        void setLine(CharSequence t) {
            if (!TextUtils.equals(focusLine, t)) lineSince = SystemClock.uptimeMillis() + MenuLayout.FOCUS_MS + 20;
            focusLine = t;
            invalidate();
        }

        void setHeading(CharSequence t, CharSequence s) {
            heading = t;
            subline = s;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            Context ctx = getContext();
            if (heading != null) {
                head.setColor(MenuStyle.INK);
                sub.setColor(MenuStyle.MUTE);
                float hb = Ui.pxf(ctx, 12) - head.ascent();
                MenuStyle.drawFaded(c, heading, head, 0, getWidth(), 0, getHeight(), hb, 0f, Ui.pxf(ctx, MenuLayout.FADE));
                if (subline != null) {
                    float sb = hb + head.descent() + Ui.pxf(ctx, 10) - sub.ascent();
                    MenuStyle.drawFaded(c, subline, sub, 0, getWidth(), 0, getHeight(), sb, 0f, Ui.pxf(ctx, MenuLayout.FADE));
                }
                return;
            }
            time.setColor(MenuStyle.INK);
            date.setColor(MenuStyle.MUTE);
            line.setColor(MenuStyle.INK);
            Date now = new Date();
            String t = DateFormat.getTimeFormat(ctx).format(now);
            Locale loc = ctx.getResources().getConfiguration().getLocales().get(0);
            String d = new java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, "EEEEdMMMM"), loc).format(now);
            if (!d.isEmpty()) d = d.substring(0, 1).toUpperCase(loc) + d.substring(1);
            // the line box of the clock (64 px, line height .95): baseline = half-leading + ascent
            float asc = -time.ascent(), desc = time.descent();
            float clockBase = (0.95f * time.getTextSize() - (asc + desc)) / 2f + asc;
            float fit = MenuLayout.clockFit(time.measureText(t), getWidth());
            c.save();
            c.scale(fit, fit, 0, clockBase);
            c.drawText(t, 0, clockBase, time);
            c.restore();
            float dateBase = asc * 0.95f + desc * 0.4f + Ui.pxf(ctx, 10) - date.ascent();
            CharSequence under = focusLine != null ? focusLine : d;
            TextPaint p = focusLine != null ? line : date;
            float base = Math.min(getHeight() - p.descent(), dateBase);
            float tw = p.measureText(under, 0, under.length()), dx = 0f;
            if (focusLine != null && MenuLayout.needsMarquee(tw, getWidth())) {          // as the name of a wide tile
                dx = MenuLayout.startDx(MenuStyle.rtl(ctx), tw, getWidth(), MenuLayout.marqueeAt(tw, getWidth(), SystemClock.uptimeMillis() - lineSince, Ui.scale(ctx)));
                postInvalidateOnAnimation();
            }
            MenuStyle.drawFaded(c, under, p, 0, getWidth(), 0, getHeight(), base, dx, Ui.pxf(ctx, MenuLayout.FADE));
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.Objects;
import org.lumen.ui.theme.TextStyle;

/**
 * One row of a layout D popup or of the All settings list, drawn in the prototype look (.po in a popup, .r in the
 * list) around a shared row (ui/*Row). The shared row stays the focusable view inside this frame: it gets every key and
 * runs its own action, so every rule and vendor call is the one it always was; the frame only draws it: Inter, the
 * title on one or two lines (never cut; a title longer than two lines runs on focus with soft edges), the radio dot
 * on the left (filled ring for the chosen one), the 56 x 32 switch with a spring knob, value and chevron on the right,
 * the accent fill on focus. Rows of a type it does not know (equalizer bands, extension rows) draw themselves at 80 %.
 * In a right to left language the row mirrors (dot, title at the right, value, switch and chevron at the left, the
 * chevron pointing left), by the language's direction ({@link MenuStyle#rtl}); the slider track and a choice's arrows
 * keep their sides, since they are the remote's LEFT / RIGHT keys, which the menu does not swap.
 */
final class MenuRowFrame extends ViewGroup {
    static final int NATIVE = 0, RADIO = 1, TOGGLE = 2, NAV = 3, CHOICE = 4, SLIDER = 5, HEADER = 6, TEXT = 7;
    /** Scale of a row drawn by itself (its 30 px title becomes 24 px). */
    static final float NATIVE_SCALE = Theme.Focus.MENU_NATIVE;
    private static final CharSequence UNKNOWN = "\u2026";

    /**
     * A radio row of layout D's own (the input picker): selected state, a value on the right, a status dot. Its own
     * name for the selected state: a row is a View, whose isSelected() is Android's selection, not the radio's.
     */
    interface Radio {
        boolean radioSelected();
        /** Text on the right (state), or null. */
        CharSequence radioValue();
        /** Status dot before the value: 1 = signal (green), 0 = none (grey), -1 = no dot. */
        int radioDot();
    }

    /** Sizes of one look, design px. */
    static final class Look {
        final TextStyle title, value, header, desc;
        final float minH;
        final boolean list;

        Look(TextStyle title, TextStyle value, float minH, TextStyle header, TextStyle desc, boolean list) {
            this.title = title;
            this.value = value;
            this.minH = minH;
            this.header = header;
            this.desc = desc;
            this.list = list;
        }
    }

    static final Look POPUP = new Look(Theme.Text.MENU_LABEL, Theme.Text.MENU_VALUE, MenuLayout.ROW_MIN_H,
            Theme.Text.MENU_SECTION, Theme.Text.MENU_BODY, false);
    static final Look LIST = new Look(Theme.Text.MENU_LABEL, Theme.Text.MENU_VALUE, MenuLayout.LIST_ROW_MIN_H,
            Theme.Text.MENU_SECTION, Theme.Text.MENU_BODY, true);

    final View row;
    final int kind;
    private final Look look;
    private final TextPaint titleP, valueP, headP, descP;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path chev = new Path();
    private boolean divider;

    private float focusT;
    private boolean wasFocused;
    private ValueAnimator focusAnim;
    private float knobT = -1f;
    private Boolean wasOn;
    private ValueAnimator knobAnim;

    // text layouts (rebuilt when the text or the width changes)
    private StaticLayout titleL;
    private CharSequence titleText;
    private int titleW = -1, titleMode = 1;
    private boolean titleRtl;
    private float titleNeed;
    private StaticLayout descL;
    private CharSequence descText;
    private int descW = -1;
    private boolean descRtl;
    private long runStart = -1;
    private String measuredKey;

    MenuRowFrame(Context c, View row, Look look) {
        super(c);
        this.row = row;
        this.look = look;
        this.kind = kindOf(row);
        setWillNotDraw(false);
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        // no clipChildren: a clipping parent lets View.draw quick-reject the empty-clipped row (drawChild), the row is
        // then never marked drawn and its later invalidate() calls (a switch read back) stop reaching this frame
        setClipChildren(false);
        titleP = MenuStyle.text(c, look.title, MenuStyle.INK);
        valueP = MenuStyle.text(c, look.value, MenuStyle.MUTE);
        headP = MenuStyle.text(c, look.header, MenuStyle.MUTE);
        descP = MenuStyle.text(c, look.desc, MenuStyle.MUTE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        knobP.setShadowLayer(px(Theme.Elevation.E4), 0, px(1), MenuStyle.KNOB_SHADOW);
        if (kind == NATIVE) {
            row.setPivotX(0f);
            row.setPivotY(0f);
            row.setScaleX(NATIVE_SCALE);
            row.setScaleY(NATIVE_SCALE);
        }
        bind();
    }

    static int kindOf(View v) {
        if (v instanceof Radio) return RADIO;
        Class<?> c = v.getClass();
        if (c == CheckRow.class) return RADIO;
        if (c == ToggleRow.class) return TOGGLE;
        if (c == NavRow.class) return NAV;
        if (c == ChoiceRow.class) return CHOICE;
        if (c == SliderRow.class) return SLIDER;
        if (c == HeaderRow.class) return HEADER;
        if (c == TextRow.class) return TEXT;
        return NATIVE;
    }

    /** Takes the row back into this frame (it may sit in another container's frame since the last show). */
    void bind() {
        if (row.getParent() == this) return;
        if (row.getParent() instanceof ViewGroup) ((ViewGroup) row.getParent()).removeView(row);
        if (kind != NATIVE) {
            row.setScaleX(1f);
            row.setScaleY(1f);
        } else {
            row.setScaleX(NATIVE_SCALE);
            row.setScaleY(NATIVE_SCALE);
        }
        row.setTranslationX(0f);
        addView(row);
        wasFocused = row.isFocused();
        focusT = wasFocused ? 1f : 0f;
        measuredKey = null;
    }

    /** Thin line above the row (prototype .ln: the radio list ends, a link row follows). */
    void setDivider(boolean on) {
        if (divider == on) return;
        divider = on;
        requestLayout();
    }

    boolean isFocusableRow() {
        return row.getVisibility() == VISIBLE && row.isFocusable() && kind != HEADER;   // a readable text row too
    }

    /** A header without text: the stock line between two groups (MenuSpec.LINE), drawn as the divider alone. */
    boolean isLine() {
        return kind == HEADER && PageAccess.headerText((HeaderRow) row).length() == 0
                && ((HeaderRow) row).getState().length() == 0;
    }

    // ------------------------------------------------------------------ sizes
    private float px(float d) { return Ui.pxf(getContext(), d); }

    private int dividerH() { return divider ? Math.round(px(17)) : 0; }

    /** Width this row needs to show its title on one line (real px), for the popup width. */
    float naturalWidth() {
        if (kind == NATIVE || kind == HEADER || kind == TEXT || row.getVisibility() == GONE) return 0f;
        CharSequence t = title();
        return 2 * px(MenuLayout.ROW_PAD) + leftW() + titleP.measureText(t, 0, t.length()) + gapAndRight(Float.MAX_VALUE);
    }

    private CharSequence title() {
        if (row instanceof Row) return ((Row) row).getTitle();
        return "";
    }

    private float leftW() {
        return kind == RADIO ? px(MenuLayout.DOT + MenuLayout.DOT_GAP) : 0f;
    }

    private CharSequence valueText() {
        switch (kind) {
            case RADIO: return row instanceof Radio ? ((Radio) row).radioValue() : null;
            case NAV: return ((NavRow) row).getValue();
            case CHOICE: {
                CharSequence l = PageAccess.choiceLabel((ChoiceRow) row);
                return l == null ? UNKNOWN : l;
            }
            case SLIDER: {
                CharSequence l = PageAccess.sliderLabel((SliderRow) row);
                return l == null ? UNKNOWN : l;
            }
            case TOGGLE: return ((ToggleRow) row).isChecked() == null ? UNKNOWN : null;
            default: return null;
        }
    }

    private float valueW(float rowW, float maxFrac) {
        CharSequence v = valueText();
        if (v == null || v.length() == 0) return 0f;
        float w = valueP.measureText(v, 0, v.length());
        return rowW == Float.MAX_VALUE ? w : Math.min(w, rowW * maxFrac);
    }

    private float dotW() {
        return row instanceof Radio && ((Radio) row).radioDot() >= 0 ? px(14 + 8) : 0f;
    }

    /** Gap before the right part plus the right part, real px. */
    private float gapAndRight(float rowW) {
        float gap = px(MenuLayout.VALUE_GAP);
        switch (kind) {
            case TOGGLE: {
                Boolean on = ((ToggleRow) row).isChecked();
                return gap + (on == null ? valueW(rowW, 0.3f) : px(MenuLayout.SWITCH_W));
            }
            case NAV: {
                float v = valueW(rowW, 0.42f);
                boolean ch = PageAccess.navChevron((NavRow) row);
                float w = v + (ch ? px(MenuLayout.CHEVRON) + (v > 0 ? px(MenuLayout.CHEVRON_GAP) : 0) : 0);
                return w > 0 ? gap + w : 0f;
            }
            case CHOICE:
                return gap + valueW(rowW, 0.45f) + 2 * (px(18) + px(10));
            case SLIDER:
                return gap + valueW(rowW, 0.3f);
            case RADIO: {
                float v = valueW(rowW, 0.42f);
                return v > 0 ? gap + dotW() + v : 0f;
            }
            default:
                return 0f;
        }
    }

    private int titleAvail(int w) {
        return Math.max(1, Math.round(w - 2 * px(MenuLayout.ROW_PAD) - leftW() - gapAndRight(w)));
    }

    /** Paragraph direction of the row's texts: right to left in such a language (a Latin title then ends at the
     *  right edge too), else the text's own first strong character (StaticLayout's default). */
    private static TextDirectionHeuristic direction(boolean rtl) {
        return rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR;
    }

    private void layoutTitle(int avail) {
        CharSequence t = title();
        boolean rtl = MenuStyle.rtl(getContext());
        if (titleL != null && avail == titleW && rtl == titleRtl && TextUtils.equals(t, titleText)) return;
        titleText = t;
        titleW = avail;
        titleRtl = rtl;
        titleNeed = titleP.measureText(t, 0, t.length());
        StaticLayout all = StaticLayout.Builder.obtain(t, 0, t.length(), titleP, avail)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setTextDirection(direction(rtl))
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
        titleMode = MenuLayout.titleMode(titleNeed, avail, all.getLineCount());
        // more than two lines (rare): the first two are shown, the second fading out at its end (no ellipsis);
        // with the focus the whole title runs on one line
        titleL = all.getLineCount() <= MenuLayout.TITLE_LINES ? all
                : StaticLayout.Builder.obtain(t, 0, t.length(), titleP, avail).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false).setTextDirection(direction(rtl)).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).setMaxLines(MenuLayout.TITLE_LINES).build();
    }

    private StaticLayout descLayout(int w, CharSequence t, TextPaint p, float spacing) {
        int inner = Math.max(1, Math.round(w - 2 * px(MenuLayout.ROW_PAD)));
        boolean rtl = MenuStyle.rtl(getContext());
        if (descL != null && inner == descW && rtl == descRtl && TextUtils.equals(t, descText) && descL.getPaint() == p) {
            return descL;
        }
        descText = t;
        descW = inner;
        descRtl = rtl;
        descL = StaticLayout.Builder.obtain(t, 0, t.length(), p, inner).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false).setLineSpacing(0f, spacing).setTextDirection(direction(rtl))
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build();
        return descL;
    }

    private String key() {
        StringBuilder b = new StringBuilder();
        b.append(row.getVisibility()).append('|').append(title()).append('|').append(valueText());
        if (kind == HEADER) b.append(PageAccess.headerText((HeaderRow) row)).append('|').append(((HeaderRow) row).getState());
        if (kind == TEXT) b.append(PageAccess.text((TextRow) row));
        if (kind == TOGGLE) b.append(((ToggleRow) row).isChecked() == null);
        return b.toString();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        measuredKey = key();
        if (row.getVisibility() == GONE) {
            setMeasuredDimension(w, 0);
            return;
        }
        int h;
        switch (kind) {
            case NATIVE: {
                row.measure(MeasureSpec.makeMeasureSpec(Math.round(w / NATIVE_SCALE), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                h = Math.round(row.getMeasuredHeight() * NATIVE_SCALE);
                break;
            }
            case HEADER: {
                CharSequence t = PageAccess.headerText((HeaderRow) row);
                boolean state = ((HeaderRow) row).getState().length() > 0;
                StaticLayout l = descLayout(w, t.length() == 0 && state ? " " : t, headP, 1.2f);
                h = t.length() == 0 && !state ? 0 : Math.round(px(look.list ? 20 : 16) + l.getHeight() + px(look.list ? 6 : 8));
                break;
            }
            case TEXT: {
                CharSequence t = PageAccess.text((TextRow) row);
                StaticLayout l = descLayout(w, t, descP, look.desc.line);
                h = t.length() == 0 ? 0 : Math.round(px(4) + l.getHeight() + px(12));   // an empty hint takes no room
                break;
            }
            default: {
                layoutTitle(titleAvail(w));
                float textH = titleMode == 1 ? titleP.descent() - titleP.ascent() : titleL.getHeight();
                h = Math.round(MenuLayout.rowHeight(textH, px(look.minH), px(MenuLayout.ROW_VPAD)));
                if (kind == SLIDER) h += Math.round(px(26));
            }
        }
        if (kind != NATIVE) {
            row.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, h + dividerH());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int rr, int b) {
        int top = dividerH();
        if (kind == NATIVE) row.layout(0, top, row.getMeasuredWidth(), top + row.getMeasuredHeight());
        else row.layout(0, top, rr - l, b - t);
    }

    // ------------------------------------------------------------------ state from the row
    @Override
    public void onDescendantInvalidated(View child, View target) {
        super.onDescendantInvalidated(child, target);
        sync();
        invalidate();
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        sync();
    }

    private void sync() {
        boolean f = row.isFocused();
        if (f != wasFocused) {
            wasFocused = f;
            animateFocus(f);
        }
        if (kind == TOGGLE) {
            Boolean on = ((ToggleRow) row).isChecked();
            if (!Objects.equals(on, wasOn)) {
                boolean animate = wasOn != null && on != null;
                wasOn = on;
                animateKnob(on != null && on, animate);
            }
        }
        if (measuredKey != null && !measuredKey.equals(key())) requestLayout();
    }

    private void animateFocus(boolean on) {
        if (focusAnim != null) focusAnim.cancel();
        runStart = on ? SystemClock.uptimeMillis() + MenuLayout.ROW_FOCUS_MS : -1;
        if (!isAttachedToWindow()) {
            focusT = on ? 1f : 0f;
            return;
        }
        focusAnim = ValueAnimator.ofFloat(focusT, on ? 1f : 0f);
        focusAnim.setDuration(MenuLayout.ROW_FOCUS_MS);
        focusAnim.setInterpolator(Curves.EASE_OUT);
        focusAnim.addUpdateListener(a -> {
            focusT = (float) a.getAnimatedValue();
            invalidate();
        });
        focusAnim.start();
    }

    private void animateKnob(boolean on, boolean animate) {
        if (knobAnim != null) knobAnim.cancel();
        float to = on ? 1f : 0f;
        if (!animate || !isAttachedToWindow() || knobT < 0f) {
            knobT = to;
            invalidate();
            return;
        }
        knobAnim = ValueAnimator.ofFloat(knobT, to);
        knobAnim.setDuration(MenuLayout.SWITCH_MS);
        knobAnim.setInterpolator(Curves.SPRING);
        knobAnim.addUpdateListener(a -> {
            knobT = (float) a.getAnimatedValue();
            invalidate();
        });
        knobAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (focusAnim != null) focusAnim.cancel();
        if (knobAnim != null) knobAnim.cancel();
        wasFocused = row.isFocused();       // the look and its state together, or a focus back while away never shows
        focusT = wasFocused ? 1f : 0f;
        if (kind == TOGGLE) {
            Boolean on = ((ToggleRow) row).isChecked();
            knobT = on != null && on ? 1f : 0f;
        }
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------ drawing
    /**
     * A drawn row is "drawn" with an empty clip: the framework marks it drawn (so its next invalidate() reaches
     * onDescendantInvalidated again; a child never drawn reports only its first one) and it paints nothing.
     * The frame itself never clips its children for that reason (setClipChildren(false) in the constructor).
     */
    @Override
    protected boolean drawChild(Canvas c, View child, long drawingTime) {
        if (kind == NATIVE) return super.drawChild(c, child, drawingTime);
        int save = c.save();
        c.clipRect(0, 0, 0, 0);
        boolean more = super.drawChild(c, child, drawingTime);
        c.restoreToCount(save);
        return more;
    }

    @Override
    protected void onDraw(Canvas c) {
        // state read at draw time too: a row invalidated twice in one frame (title, then focus) reports only once
        sync();
        if (kind == NATIVE || row.getVisibility() == GONE) return;
        int w = getWidth();
        int top = dividerH();
        if (divider) {
            fill.setColor(MenuStyle.DIVIDER);
            float y = Math.round(px(8));
            c.drawRect(px(MenuLayout.ROW_PAD), y, w - px(MenuLayout.ROW_PAD), y + Math.max(1f, px(1)), fill);
        }
        if (kind == HEADER) {
            c.save();
            c.translate(px(MenuLayout.ROW_PAD), top + px(look.list ? 20 : 16));
            descLayout(w, PageAccess.headerText((HeaderRow) row), headP, 1.2f).draw(c);
            c.restore();
            drawHeaderState(c, w, top + px(look.list ? 20 : 16));
            return;
        }
        if (kind == TEXT) {
            c.save();
            c.translate(px(MenuLayout.ROW_PAD), top + px(4));
            descLayout(w, PageAccess.text((TextRow) row), descP, look.desc.line).draw(c);
            c.restore();
            return;
        }
        boolean enabled = !(row instanceof Row) || ((Row) row).isRowEnabled();
        int save = enabled ? c.save() : c.saveLayer(0, top, w, getHeight(), MenuStyle.disabledLayer());
        c.translate(0, top);
        drawRow(c, w, getHeight() - top);
        c.restoreToCount(save);
    }

    /**
     * The state text on the right of a header (the picture page's signal format, stock SubTitleWithStateCellView), on
     * the header's first line, in the accent colour so it reads as a value.
     */
    private void drawHeaderState(Canvas c, int w, float top) {
        CharSequence st = ((HeaderRow) row).getState();
        if (st.length() == 0) return;
        int was = headP.getColor();
        headP.setColor(MenuStyle.ACCENT);
        String s = st.toString();
        float tw = headP.measureText(s);
        float x = MenuLayout.atStart(MenuStyle.rtl(getContext()), w, w - px(MenuLayout.ROW_PAD) - tw, tw);   // at the end edge
        c.drawText(s, x, top - headP.ascent(), headP);
        headP.setColor(was);
    }

    private void drawRow(Canvas c, int w, int h) {
        float f = focusT;
        if (f > 0.001f) {
            fill.setColor(MenuStyle.lerp(MenuStyle.ACCENT & 0x00FFFFFF, MenuStyle.ACCENT, f));
            r.set(0, 0, w, h);
            float rad = px(MenuLayout.ROW_RADIUS);
            c.drawRoundRect(r, rad, rad, fill);
        }
        // a closed row (LockedRow sets the row's alpha below 1): this frame draws the row itself, so that alpha never
        // showed. Unfocused, its title, value and track take the disabled grey (one opaque ink, as a disabled row);
        // focused, it keeps the focus look and a press gives the stock note
        int closed = row.getAlpha() < 1f && f < 0.5f ? c.saveLayer(0, 0, w, h, MenuStyle.disabledLayer()) : -1;
        boolean rtl = MenuStyle.rtl(getContext());
        float pad = px(MenuLayout.ROW_PAD);
        float lineH = h - (kind == SLIDER ? px(26) : 0f);
        float cy = lineH / 2f;
        float x = pad;
        if (kind == RADIO) {
            drawDot(c, MenuLayout.atStart(rtl, w, x, px(MenuLayout.DOT)) + px(MenuLayout.DOT) / 2f, cy, f);
            x += leftW();
        }
        // the end part (value, switch, chevron): at the right, at the left in a right to left language
        float endW = gapAndRight(w) - px(MenuLayout.VALUE_GAP);
        float endL = MenuLayout.atStart(rtl, w, w - pad - endW, endW);
        drawRight(c, endL, endL + endW, cy, f, rtl);
        // title
        int avail = titleAvail(w);
        layoutTitle(avail);
        float tx = MenuLayout.atStart(rtl, w, x, avail);
        titleP.setColor(MenuStyle.lerp(MenuStyle.INK, Theme.Color.WHITE, f));
        if (titleMode == 2) {
            c.save();
            c.translate(tx, cy - titleL.getHeight() / 2f);
            titleL.draw(c);
            c.restore();
        } else {
            float base = cy - (titleP.descent() + titleP.ascent()) / 2f;
            CharSequence t = titleText;
            if (titleMode == 0 && runStart >= 0 && row.isFocused()) {
                long ms = SystemClock.uptimeMillis() - runStart;
                long oneWay = MenuLayout.marqueeMs(titleNeed, avail, Ui.scale(getContext()));
                float dx = MenuLayout.marqueeShift(titleNeed, avail) * MenuLayout.marqueePhase(Math.max(0, ms), oneWay);
                MenuStyle.drawFaded(c, t, titleP, tx, avail, 0, lineH, base, MenuLayout.startDx(rtl, titleNeed, avail, dx),
                        px(MenuLayout.FADE));
                postInvalidateOnAnimation();
            } else if (titleMode == 0) {
                float top = cy - titleL.getHeight() / 2f;
                int save = c.saveLayer(tx, top, tx + avail, top + titleL.getHeight(), null);
                c.translate(tx, top);
                titleL.draw(c);
                int last = titleL.getLineCount() - 1;
                MenuStyle.fadeEnd(c, 0, titleL.getLineTop(last), avail, titleL.getLineBottom(last), px(MenuLayout.FADE) * 2, rtl);
                c.restoreToCount(save);
            } else {
                c.drawText(t, 0, t.length(), tx + MenuLayout.startDx(rtl, titleNeed, avail, 0f), base, titleP);
            }
        }
        if (kind == SLIDER) drawTrack(c, w, h, f);
        if (closed >= 0) c.restoreToCount(closed);
    }

    private void drawDot(Canvas c, float cx, float cy, float f) {
        boolean sel = row instanceof Radio ? ((Radio) row).radioSelected() : ((CheckRow) row).isChecked();
        float d = px(MenuLayout.DOT);
        if (sel) {
            float ring = px(MenuLayout.DOT_SEL);
            stroke.setStrokeWidth(ring);
            stroke.setColor(MenuStyle.lerp(MenuStyle.ACCENT, Theme.Color.WHITE, f));
            c.drawCircle(cx, cy, d / 2f - ring / 2f, stroke);
        } else {
            float ring = px(MenuLayout.DOT_RING);
            stroke.setStrokeWidth(ring);
            stroke.setColor(MenuStyle.DOT_OFF);
            c.drawCircle(cx, cy, d / 2f - ring / 2f, stroke);
        }
    }

    /** The end part in the box [left, right]: its far edge is {@code right}, or {@code left} right to left. */
    private void drawRight(Canvas c, float left, float right, float cy, float f, boolean rtl) {
        valueP.setColor(MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.ROW_VALUE_FOCUSED, f));
        float vBase = cy - (valueP.descent() + valueP.ascent()) / 2f;
        float end = rtl ? left : right;
        switch (kind) {
            case TOGGLE: {
                ToggleRow t = (ToggleRow) row;
                if (t.isChecked() == null) {
                    drawValueEnd(c, UNKNOWN, end, vBase, right - left, rtl);
                    return;
                }
                if (knobT < 0f) knobT = t.isChecked() ? 1f : 0f;
                if (wasOn == null) wasOn = t.isChecked();
                drawSwitch(c, end, cy, f, t.isPending(), rtl);
                return;
            }
            case NAV: {
                float x = end, cw = px(MenuLayout.CHEVRON), step = cw + px(MenuLayout.CHEVRON_GAP);
                if (PageAccess.navChevron((NavRow) row)) {
                    drawChevron(c, rtl ? x : x - cw, cy, cw, rtl, 1f, f);
                    x += rtl ? step : -step;
                }
                CharSequence v = valueText();
                if (v != null && v.length() > 0) drawValueEnd(c, v, x, vBase, rtl ? right - x : x - left, rtl);
                return;
            }
            case CHOICE: {
                ChoiceRow ch = (ChoiceRow) row;
                float s = px(18), g = px(10);
                // each arrow full where its key changes the value (at an end of a list that goes round too); the
                // panel keeps LEFT the previous choice in every language, so the arrows never read the direction
                drawChevron(c, left, cy, s, true, ch.canStep(-1) ? 1f : 0.3f, f);
                drawChevron(c, right - s, cy, s, false, ch.canStep(1) ? 1f : 0.3f, f);
                CharSequence v = valueText();
                float room = right - left - 2 * (s + g);
                float vw = valueP.measureText(v, 0, v.length());
                if (vw > room && row.isFocused() && runStart >= 0) {
                    // the focused value runs between its arrows, never cut (soft edges)
                    long ms = SystemClock.uptimeMillis() - runStart;
                    long oneWay = MenuLayout.marqueeMs(vw, room, Ui.scale(getContext()));
                    float dx = MenuLayout.marqueeShift(vw, room) * MenuLayout.marqueePhase(Math.max(0, ms), oneWay);
                    MenuStyle.drawFaded(c, v, valueP, left + s + g, room, cy - px(20), cy + px(20), vBase,
                            MenuLayout.startDx(rtl, vw, room, dx), px(MenuLayout.FADE));
                    postInvalidateOnAnimation();
                    return;
                }
                if (vw > room) {
                    // unfocused and too long: the end fades out (prototype mask), no ellipsis
                    MenuStyle.drawFaded(c, v, valueP, left + s + g, room, cy - px(20), cy + px(20), vBase,
                            MenuLayout.startDx(rtl, vw, room, 0f), px(MenuLayout.FADE));
                    return;
                }
                c.drawText(v, 0, v.length(), left + s + g + (room - vw) / 2f, vBase, valueP);
                return;
            }
            case SLIDER:
                drawValueEnd(c, valueText(), end, vBase, right - left, rtl);
                return;
            case RADIO: {
                CharSequence v = valueText();
                if (v == null || v.length() == 0) return;
                float vw = drawValueEnd(c, v, end, vBase, right - left - dotW(), rtl);
                int dot = ((Radio) row).radioDot();
                if (dot >= 0) {
                    fill.setColor(dot == 1 ? Theme.Color.STATUS_ON : MenuStyle.lerp(Theme.Color.WHITE_ART_LIST_RIGHT, Theme.Color.WHITE_ART_LIST_QPD_STYLE, f));
                    float off = vw + px(8) + px(7);                // the dot before the value in reading order
                    c.drawCircle(rtl ? end + off : end - off, cy, px(7), fill);
                }
                return;
            }
            default:
        }
    }

    /**
     * Value text at the end edge {@code edge} (right-aligned there; right to left it starts there and runs right), at
     * most {@code room} wide; a longer one fades out at its end (no ellipsis). Returns the width used.
     */
    private float drawValueEnd(Canvas c, CharSequence v, float edge, float base, float room, boolean rtl) {
        if (v == null || v.length() == 0 || room <= 0) return 0f;
        float tw = valueP.measureText(v, 0, v.length());
        if (tw <= room) {
            c.drawText(v, 0, v.length(), rtl ? edge : edge - tw, base, valueP);
            return tw;
        }
        MenuStyle.drawFaded(c, v, valueP, rtl ? edge : edge - room, room, base + valueP.ascent() - px(4),
                base + valueP.descent() + px(4), base, MenuLayout.startDx(rtl, tw, room, 0f), px(MenuLayout.FADE));
        return room;
    }

    /**
     * Prototype .tg: 56 x 32 track, 26 px knob 3 px in; on = accent (focused: white track, accent knob). At the end
     * edge {@code end}: the right edge, right to left the left edge, where the knob is on at the left (it mirrors).
     */
    private void drawSwitch(Canvas c, float end, float cy, float f, boolean pending, boolean rtl) {
        float tw = px(MenuLayout.SWITCH_W), th = px(MenuLayout.SWITCH_H);
        float k = Math.max(0f, Math.min(1f, knobT));
        int onCol = MenuStyle.lerp(MenuStyle.ACCENT, MenuStyle.SWITCH_ON_FOCUSED, f);
        fill.setColor(MenuStyle.lerp(MenuStyle.SWITCH_OFF, onCol, k));
        if (pending) fill.setAlpha((int) (fill.getAlpha() * Theme.Alpha.DIM));
        float right = rtl ? end + tw : end;
        r.set(right - tw, cy - th / 2f, right, cy + th / 2f);
        c.drawRoundRect(r, th / 2f, th / 2f, fill);
        float kr = px(MenuLayout.KNOB) / 2f, inset = px(MenuLayout.KNOB_INSET);
        float lo = right - tw + inset + kr, hi = right - inset - kr;     // the knob's left and right stops
        float x0 = rtl ? hi : lo, x1 = rtl ? lo : hi;                        // off, on
        float kx = x0 + (x1 - x0) * knobT;
        knobP.setColor(MenuStyle.lerp(Theme.Color.WHITE, MenuStyle.lerp(Theme.Color.WHITE, MenuStyle.ACCENT, f), k));
        if (pending) knobP.setAlpha(0x99);
        c.drawCircle(kx, cy, kr, knobP);
    }

    /** Lucide chevron (24 grid, 2.2 stroke) in a {@code size} box from {@code left}; left-pointing when asked. */
    private void drawChevron(Canvas c, float left, float cy, float size, boolean pointLeft, float alpha, float f) {
        float u = size / 24f;
        chev.rewind();
        if (pointLeft) {
            chev.moveTo(left + 14.5f * u, cy - 6 * u);
            chev.lineTo(left + 8.5f * u, cy);
            chev.lineTo(left + 14.5f * u, cy + 6 * u);
        } else {
            chev.moveTo(left + 9.5f * u, cy - 6 * u);
            chev.lineTo(left + 15.5f * u, cy);
            chev.lineTo(left + 9.5f * u, cy + 6 * u);
        }
        stroke.setStrokeWidth(Theme.Stroke.W2_2 * u);
        int col = MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.ROW_VALUE_FOCUSED, f);
        stroke.setColor((col & 0x00FFFFFF) | (Math.round((col >>> 24) * alpha) << 24));
        c.drawPath(chev, stroke);
    }

    private void drawTrack(Canvas c, int w, int h, float f) {
        SliderRow s = (SliderRow) row;
        float pad = px(MenuLayout.ROW_PAD);
        float th = px(10), cy = h - px(26);
        fill.setColor(MenuStyle.lerp(MenuStyle.ROW_TRACK, MenuStyle.ROW_TRACK_FOCUSED, f));
        r.set(pad, cy - th / 2f, w - pad, cy + th / 2f);
        c.drawRoundRect(r, th / 2f, th / 2f, fill);
        if (!s.isKnown() || s.getMax() <= s.getMin()) return;
        float span = w - 2 * pad;
        float x = pad + span * MenuLayout.fill(s.getValue(), s.getMin(), s.getMax());
        float[] on = MenuLayout.fillSpan(s.getValue(), s.getMin(), s.getMax());   // a two-way slider fills from 0
        fill.setColor(MenuStyle.lerp(MenuStyle.ACCENT, Theme.Color.WHITE, f));
        if (on[0] > 0f) r.set(pad + span * on[0] - th / 2f, cy - th / 2f, pad + span * on[1] + th / 2f, cy + th / 2f);
        else r.set(pad, cy - th / 2f, Math.max(pad + th, pad + span * on[1]), cy + th / 2f);
        c.drawRoundRect(r, th / 2f, th / 2f, fill);
        if (f > 0.001f) {
            knobP.setColor(Theme.Color.WHITE);
            c.drawCircle(Math.max(pad + th / 2f, x), cy, px(11) * f, knobP);
        }
    }
}

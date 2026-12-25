// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;

import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * One cell of the quick panel layout D: a wide tile (icon, title, value line; the title runs left and right when it
 * does not fit), a small tile (icon only, the label slides up on focus: its state when it has one, else its title,
 * smaller where that fits, else running like a wide tile's title; a dot in the corner while its feature is on) or a
 * round header button. Focus as stock: scale 1.08 (round 1.12),
 * accent colour, 300 ms ease-out, plus the icon's own animation (AnimatedVectorDrawable, started on focus and reset on
 * blur, so an idle panel draws static vectors only; none while the system animations are off).
 */
final class CardTile extends View {
    private static final String TAG = "LumenPanel";
    static final int WIDE = 0, SMALL = 1, ROUND = 2;
    /** One row of the list look (pencil editor): icon, name, value on the right; All settings as a footer button too. */
    static final int LIST = 3;

    final String key;
    final int kind;
    private final Runnable onOk;
    /** A held OK (eye protection: its popup), run on the release. Null: a held OK is a plain OK. */
    private Runnable onLongOk;
    private boolean longOk;
    private MenuStyle.Icon icon;
    private CharSequence title;
    private CharSequence value;
    /** A small tile whose feature is on now (the 3D tile in a 3D mode): the dot in its corner. */
    private boolean active;
    /** A small tile's state (the 3D mode): its label on focus instead of the title, null = the title. */
    private CharSequence state;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titleP, valueP, labelP;
    private final RectF rect = new RectF();
    private final float radius;

    /** focus 0..1 (colour, scale), lift 0..1 (small icon up, spring), label 0..1 (small label in). */
    private float focus, lift, label;
    private ValueAnimator focusAnim, liftAnim, labelAnim;
    /** Marquee: start of the current focus (uptime ms), -1 while unfocused. */
    private long marqueeStart = -1;
    /** A wide tile's title on two lines (wideTitle), kept while its text, box and direction stay. */
    private StaticLayout twoLines;
    private CharSequence twoText;
    private int twoW = -1;
    private boolean twoRtl;

    CardTile(Context c, String key, int kind, int iconRes, CharSequence title, Runnable onOk) {
        super(c);
        this.key = key;
        this.kind = kind;
        this.onOk = onOk;
        this.title = title == null ? "" : title;
        setFocusable(true);
        setFocusableInTouchMode(false);
        setDefaultFocusHighlightEnabled(false);
        setContentDescription(this.title);
        radius = Ui.pxf(c, kind == ROUND ? MenuLayout.ROUND / 2f : kind == LIST ? MenuLayout.ROW_RADIUS : MenuLayout.TILE_RADIUS);
        titleP = MenuStyle.text(c, Theme.Text.MENU_LABEL, MenuStyle.INK);
        valueP = MenuStyle.text(c, Theme.Text.MENU_VALUE, MenuStyle.MUTE);
        labelP = MenuStyle.text(c, Theme.Text.MENU_CHIP, Theme.Color.WHITE);
        labelP.setTextAlign(Paint.Align.CENTER);
        setIcon(iconRes);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), kind == ROUND ? v.getHeight() / 2f : radius);
            }
        });
        setOutlineSpotShadowColor(MenuStyle.SHADOW_ACCENT);
        setOutlineAmbientShadowColor(MenuStyle.SHADOW_ACCENT);
    }

    void setIcon(int res) {
        if (icon != null) icon.release();
        icon = new MenuStyle.Icon(this, res);
        if (isFocused()) startIcon();
        requestLayout();
        invalidate();
    }

    void setTitle(CharSequence t) {
        title = t == null ? "" : t;
        setContentDescription(title);
        invalidate();
        if (getParent() instanceof QuickCardView) ((QuickCardView) getParent()).titleChanged(this);   // the clock line follows
    }

    CharSequence title() { return title; }

    void setValue(CharSequence v) {
        if (TextUtils.equals(v, value)) return;
        value = v;
        invalidate();
    }

    CharSequence value() { return value; }

    /** The 3D tile: the mode on, shown as the focused label (other small tiles keep their title). */
    void setState(CharSequence s) {
        if (s == null ? state == null : state != null && s.toString().equals(state.toString())) return;
        state = s;
        invalidate();
    }

    CharSequence state() { return state; }

    void setActive(boolean on) {
        if (active == on) return;
        active = on;
        invalidate();
    }

    boolean active() { return active; }

    /** A tile of a row the full menu greys or hides now (a signal rule, the picture mode): dimmed like that row. */
    void setUsable(boolean on) {
        float a = on ? 1f : USABLE_OFF_ALPHA;
        if (getAlpha() != a) setAlpha(a);
    }

    /** The dimming of a greyed row (Row.setRowEnabled). */
    static final float USABLE_OFF_ALPHA = Theme.Alpha.DIM_TILE;

    /** The icon's motion once more (a new value on a focused or lit tile), never while animations are off. */
    void playIcon() {
        if (isFocused() || held) startIcon();
    }

    void setOnLongOk(Runnable r) { onLongOk = r; }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return (icon != null && icon.is(who)) || super.verifyDrawable(who);
    }

    // ------------------------------------------------------------------ keys
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent ev) {
        if (isOk(keyCode)) {
            // the first repeat marks a held OK; it acts on the release, so the UP never lands on a popup row
            if (ev.getRepeatCount() == 0) longOk = false;
            else if (ev.getRepeatCount() == 1 && onLongOk != null) longOk = true;
            return true;
        }
        return super.onKeyDown(keyCode, ev);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent ev) {
        if (isOk(keyCode)) {
            Runnable r = longOk ? onLongOk : onOk;
            longOk = false;
            if (!ev.isCanceled() && r != null) {
                try {
                    r.run();
                } catch (Throwable t) {
                    Log.e(TAG, "tile " + key + " failed", t);
                }
            }
            return true;
        }
        return super.onKeyUp(keyCode, ev);
    }

    private static boolean isOk(int k) {
        return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    // ------------------------------------------------------------------ focus motion
    @Override
    protected void onFocusChanged(boolean gain, int direction, Rect prev) {
        super.onFocusChanged(gain, direction, prev);
        if (!gain && held) return;                       // its popup is open: the tile keeps its focused look
        animateFocus(gain);
    }

    /** True while this tile's popup is open (prototype: the tile stays lit beside its popup). */
    private boolean held;

    void setHeld(boolean h) {
        if (held == h) return;
        held = h;
        // a popup opened directly (KEYSTONE key, BACK from zoom) lights its tile, which never had the focus
        if (!isFocused()) animateFocus(h);
    }

    private void animateFocus(boolean on) {
        focusAnim = run(focusAnim, focus, on ? 1f : 0f, MenuLayout.FOCUS_MS, Curves.EASE_OUT, v -> {
            focus = v;
            float s = 1f + (focusScale() - 1f) * v;
            setScaleX(s);
            setScaleY(s);
            setElevation(kind == ROUND ? 0f : Ui.pxf(getContext(), Theme.Elevation.E14) * v);
        });
        if (kind == SMALL) {
            liftAnim = run(liftAnim, lift, on ? 1f : 0f, on ? 360 : 220, on ? Curves.SPRING : Curves.EASE_OUT,
                    v -> lift = v);
            labelAnim = run(labelAnim, label, on ? 1f : 0f, on ? 300 : 160, Curves.EASE_OUT, v -> label = v);
        }
        if (on) {
            startIcon();
            marqueeStart = SystemClock.uptimeMillis() + MenuLayout.FOCUS_MS + 20;
        } else {
            resetIcon();
            marqueeStart = -1;
        }
        invalidate();
    }

    /** Stock focus scale: 1.12 for a circle, 1.04 for a list row (it spans the card), 1.08 for a tile. */
    private float focusScale() {
        return kind == ROUND ? MenuLayout.ROUND_FOCUS_SCALE : kind == LIST ? MenuLayout.LIST_FOCUS_SCALE : MenuLayout.FOCUS_SCALE;
    }

    private interface F { void set(float v); }

    private ValueAnimator run(ValueAnimator old, float from, float to, long ms, android.animation.TimeInterpolator in, F f) {
        if (old != null) old.cancel();
        if (!isAttachedToWindow()) {
            f.set(to);
            invalidate();
            return null;
        }
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(ms);
        a.setInterpolator(in);
        a.addUpdateListener(x -> {
            f.set((float) x.getAnimatedValue());
            invalidate();
        });
        a.start();
        return a;
    }

    private void startIcon() {
        if (icon != null) icon.start();
    }

    /** Back to the resting icon (the vector's own values), not the animation's first frame. */
    private void resetIcon() {
        if (icon != null) icon.rest();
    }

    /** Panel closed or rebuilt: no running animation left behind. */
    void settle() {
        for (ValueAnimator a : new ValueAnimator[]{focusAnim, liftAnim, labelAnim}) if (a != null) a.cancel();
        boolean f = isFocused();
        focus = f ? 1f : 0f;
        lift = label = kind == SMALL && f ? 1f : 0f;
        float s = f ? focusScale() : 1f;
        setScaleX(s);
        setScaleY(s);
        setElevation(f && kind != ROUND ? Ui.pxf(getContext(), Theme.Elevation.E14) : 0f);
        if (!f) resetIcon();
        invalidate();
    }

    // ------------------------------------------------------------------ drawing
    private float px(float design) { return Ui.pxf(getContext(), design); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        bg.setColor(MenuStyle.lerp(MenuStyle.TILE, MenuStyle.ACCENT, focus));
        rect.set(0, 0, w, h);
        float rad = kind == ROUND ? h / 2f : radius;
        c.drawRoundRect(rect, rad, rad, bg);
        if (kind == WIDE) drawWide(c, w, h);
        else if (kind == SMALL) drawSmall(c, w, h);
        else if (kind == LIST) drawList(c, w, h);
        else drawIcon(c, w / 2f, h / 2f, px(28), 1f);
        if (mark != 0) {                                   // the editor: the item chosen (ring) or moving (white ring)
            markP.setColor(mark == MARK_MOVING ? Theme.Color.WHITE : MenuStyle.SELECTED);
            float in = markP.getStrokeWidth() / 2f;
            rect.set(in, in, w - in, h - in);
            c.drawRoundRect(rect, rad - in, rad - in, markP);
        }
    }

    static final int MARK_SELECTED = 1, MARK_MOVING = 2;
    private int mark;
    private final Paint markP = new Paint(Paint.ANTI_ALIAS_FLAG);
    {
        markP.setStyle(Paint.Style.STROKE);
        markP.setStrokeWidth(Ui.pxf(getContext(), Theme.Stroke.W3));
    }

    /** The pencil editor's mark on this tile: 0, {@link #MARK_SELECTED} or {@link #MARK_MOVING}. */
    void setMark(int m) {
        if (mark == m) return;
        mark = m;
        invalidate();
    }

    /** A list row: icon, name, the value right aligned (the list look of the pencil editor, All settings below). */
    /** A row that opens a panel shows a chevron at its end (list look, mock 06). */
    private boolean chevron;
    private final Paint chevronP = new Paint(Paint.ANTI_ALIAS_FLAG);

    void setChevron(boolean on) {
        if (chevron == on) return;
        chevron = on;
        invalidate();
    }

    private void drawList(Canvas c, int w, int h) {
        // a right to left language mirrors the row (icon and name at the right, value and chevron at the left); the
        // language's direction, since the menu's root is laid out left to right (MenuStyle.rtl)
        boolean rtl = MenuStyle.rtl(getContext());
        float pad = px(22), iconSize = px(30), gap = px(18);
        if (chevron) {
            chevronP.setStyle(Paint.Style.STROKE);
            chevronP.setStrokeWidth(px(Theme.Stroke.W2_5));
            chevronP.setStrokeCap(Paint.Cap.ROUND);
            chevronP.setStrokeJoin(Paint.Join.ROUND);
            chevronP.setColor(MenuStyle.lerp(MenuStyle.MUTE, Theme.Color.WHITE, focus));
            float cx = w - pad - px(4), cy = h / 2f, d = px(6);
            float s = rtl ? -1f : 1f;
            if (rtl) cx = pad + px(4);
            c.drawLine(cx - s * d, cy - d, cx, cy, chevronP);
            c.drawLine(cx, cy, cx - s * d, cy + d, chevronP);
            pad += px(24);
        }
        drawIcon(c, MenuLayout.atStart(rtl, w, pad, iconSize) + iconSize / 2f, h / 2f, iconSize, 1f);
        float x0 = pad + iconSize + gap;
        titleP.setColor(MenuStyle.lerp(MenuStyle.INK, Theme.Color.WHITE, focus));
        float size = titleP.getTextSize();
        titleP.setTextSize(px(Theme.Text.MENU_LABEL.size));
        float base = h / 2f - (titleP.descent() + titleP.ascent()) / 2f;
        float vw = 0f;
        if (value != null && value.length() > 0) {
            valueP.setColor(MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.VALUE_FOCUSED, focus));
            float tw = valueP.measureText(value, 0, value.length());
            vw = Math.min(tw, (w - x0 - pad) * 0.5f);
            MenuStyle.drawFaded(c, value, valueP, MenuLayout.atStart(rtl, w, w - pad - vw, vw), vw, 0, h,
                    h / 2f - (valueP.descent() + valueP.ascent()) / 2f, MenuLayout.startDx(rtl, tw, vw, 0f), px(MenuLayout.FADE));
            vw += px(16);
        }
        float boxW = Math.max(1f, w - pad - vw - x0);
        MenuStyle.drawFaded(c, title, titleP, MenuLayout.atStart(rtl, w, x0, boxW), boxW, 0, h, base,
                MenuLayout.startDx(rtl, titleP.measureText(title, 0, title.length()), boxW, 0f), px(MenuLayout.FADE));
        titleP.setTextSize(size);
    }

    private void drawIcon(Canvas c, float cx, float cy, float size, float scale) {
        Drawable icon = this.icon == null ? null : this.icon.drawable();
        if (icon == null) return;
        int half = Math.round(size / 2f);
        icon.setBounds(0, 0, 2 * half, 2 * half);
        icon.setTint(MenuStyle.lerp(MenuStyle.ICON, Theme.Color.WHITE, focus));
        int save = c.save();
        c.translate(cx, cy);
        if (scale != 1f) c.scale(scale, scale);
        c.translate(-half, -half);
        icon.draw(c);
        c.restoreToCount(save);
    }

    private void drawSmall(Canvas c, int w, int h) {
        float iconSize = px(36);
        drawIcon(c, w / 2f, h / 2f - px(13) * lift, iconSize, 1f - 0.1f * lift);
        if (active) {
            dotP.setColor(MenuStyle.lerp(MenuStyle.ACCENT, Theme.Color.WHITE, focus));
            c.drawCircle(w - px(MenuLayout.ACTIVE_DOT_INSET), px(MenuLayout.ACTIVE_DOT_INSET), px(MenuLayout.ACTIVE_DOT) / 2f, dotP);
        }
        if (label <= 0.001f) return;
        CharSequence title = state != null && state.length() > 0 ? state : this.title;
        float a = Math.min(1f, label * 300f / 220f);
        labelP.setAlpha(Math.round(255 * a));
        float room = w - px(12);
        labelP.setTextSize(px(MenuLayout.LABEL));
        float tw = labelP.measureText(title, 0, title.length());
        labelP.setTextSize(px(MenuLayout.LABEL) * MenuLayout.labelScale(tw, room));
        float base = h - px(15) - labelP.descent() + px(10) * (1f - label);
        if (!MenuLayout.labelRuns(tw, room)) {
            c.drawText(title, 0, title.length(), w / 2f, base, labelP);
            return;
        }
        float dx = 0f;
        if (marqueeStart >= 0) {
            long t = SystemClock.uptimeMillis() - marqueeStart;
            dx = MenuLayout.marqueeShift(tw, room) * MenuLayout.marqueePhase(Math.max(0, t),
                    MenuLayout.marqueeMs(tw, room, Ui.scale(getContext())));
            postInvalidateOnAnimation();
        }
        labelP.setTextAlign(Paint.Align.LEFT);
        MenuStyle.drawFaded(c, title, labelP, (w - room) / 2f, room, base + labelP.ascent() - px(4),
                base + labelP.descent() + px(4), base, dx, px(MenuLayout.FADE));
        labelP.setTextAlign(Paint.Align.CENTER);
    }

    private void drawWide(Canvas c, int w, int h) {
        boolean rtl = MenuStyle.rtl(getContext());           // mirrored: the icon at the right, the text right-aligned
        float pad = px(22), iconSize = px(36), gap = px(16);
        drawIcon(c, MenuLayout.atStart(rtl, w, pad, iconSize) + iconSize / 2f, h / 2f, iconSize, 1f);
        float boxW = Math.max(1f, w - pad - (pad + iconSize + gap));
        float x0 = MenuLayout.atStart(rtl, w, pad + iconSize + gap, boxW);
        boolean hasValue = value != null && value.length() > 0;
        float valueH = hasValue ? px(5) - valueP.ascent() + valueP.descent() : 0f;
        float tw = titleP.measureText(title, 0, title.length());
        StaticLayout two = wideTitle(tw, boxW, valueH, h, rtl);
        float titleH = two != null ? two.getHeight() : -titleP.ascent() + titleP.descent();
        float top = (h - titleH - valueH) / 2f;
        float tBase = top - titleP.ascent();
        titleP.setColor(MenuStyle.lerp(MenuStyle.INK, Theme.Color.WHITE, focus));
        int save = c.save();
        c.clipRect(x0, 0, x0 + boxW, h);
        if (two != null) {
            c.translate(x0, top);
            two.draw(c);
        } else if (MenuLayout.needsMarquee(tw, boxW)) {
            if (marqueeStart >= 0) {
                long t = SystemClock.uptimeMillis() - marqueeStart;
                long oneWay = MenuLayout.marqueeMs(tw, boxW, Ui.scale(getContext()));
                float dx = MenuLayout.marqueeShift(tw, boxW) * MenuLayout.marqueePhase(Math.max(0, t), oneWay);
                titleP.setShader(null);
                // soft edges where the running title is cut (prototype mask), never a hard clip
                MenuStyle.drawFaded(c, title, titleP, x0, boxW, 0, h, tBase, MenuLayout.startDx(rtl, tw, boxW, dx),
                        px(MenuLayout.FADE));
                postInvalidateOnAnimation();
            } else {
                // unfocused: the end fades out (prototype mask from 80 %; its left end right to left)
                float from = rtl ? x0 + boxW * 0.2f : x0 + boxW * 0.8f, to = rtl ? x0 : x0 + boxW;
                titleP.setShader(new LinearGradient(from, 0, to, 0, titleP.getColor(),
                        titleP.getColor() & 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawText(title, 0, title.length(), x0 + MenuLayout.startDx(rtl, tw, boxW, 0f), tBase, titleP);
                titleP.setShader(null);
            }
        } else {
            c.drawText(title, 0, title.length(), x0 + MenuLayout.startDx(rtl, tw, boxW, 0f), tBase, titleP);
        }
        c.restoreToCount(save);
        if (hasValue) {
            valueP.setColor(MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.VALUE_FOCUSED, focus));
            float vBase = top + titleH + px(5) - valueP.ascent();
            float vw = valueP.measureText(value, 0, value.length());
            float dx = 0f;
            if (MenuLayout.needsMarquee(vw, boxW) && marqueeStart >= 0) {
                // a long value runs like the title (never an ellipsis), soft edges
                long t = SystemClock.uptimeMillis() - marqueeStart;
                dx = MenuLayout.marqueeShift(vw, boxW) * MenuLayout.marqueePhase(Math.max(0, t),
                        MenuLayout.marqueeMs(vw, boxW, Ui.scale(getContext())));
                postInvalidateOnAnimation();
            }
            MenuStyle.drawFaded(c, value, valueP, x0, boxW, vBase + valueP.ascent() - px(4), vBase + valueP.descent() + px(4),
                    vBase, MenuLayout.startDx(rtl, vw, boxW, dx), px(MenuLayout.FADE));
        }
    }

    /**
     * The title on two lines where one does not hold it (a list row's rule, MenuLayout.wideTitleMode): Russian «Игровой
     * режим» at MENU_LABEL. Null when it fits on one line, or two would cut a word or not leave the value its room:
     * then it fades out at its end and runs on focus.
     */
    private StaticLayout wideTitle(float tw, float boxW, float valueH, int h, boolean rtl) {
        if (!MenuLayout.needsMarquee(tw, boxW)) return null;
        int avail = Math.max(1, Math.round(boxW));
        if (twoLines == null || avail != twoW || rtl != twoRtl || !TextUtils.equals(title, twoText)) {
            twoText = title;
            twoW = avail;
            twoRtl = rtl;
            twoLines = StaticLayout.Builder.obtain(title, 0, title.length(), titleP, avail)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
                    .setTextDirection(rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                    .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                    .setLineSpacing(0f, Theme.Text.MENU_LABEL.lineSpacing()).build();
        }
        boolean cut = false;
        for (int i = 0; i < twoLines.getLineCount() - 1; i++) cut |= MenuLayout.cutsWord(title, twoLines.getLineEnd(i));
        return MenuLayout.wideTitleMode(tw, boxW, twoLines.getLineCount(), cut, twoLines.getHeight() + valueH, h,
                px(MenuLayout.ROW_VPAD)) == 2 ? twoLines : null;
    }
}

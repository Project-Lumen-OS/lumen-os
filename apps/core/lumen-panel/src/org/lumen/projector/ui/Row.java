// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.icons.IconText;

/**
 * Base of every list row of the panels: ONE View per row, drawn with Canvas (no nested
 * layouts, no XML), hardware accelerated, invalidate() on change only.
 *
 * Look: unfocused = transparent background, title #E5FFFFFF, value
 * #B2FFFFFF; focused = white rounded background (radius 24), title #E5000000, value #99000000; no
 * scale. Disabled rows are not focusable and draw every text and icon in the theme's disabled grey
 * ({@link #disabledPaint}), never as a transparent copy of an enabled row.
 *
 * Keys: DPAD_CENTER / ENTER -> {@link #onActivate()} on the release of a press whose DOWN this row got
 * (a row that opens another window on the DOWN, the optical zoom or the manual keystone, let
 * the UP of the same press reach the window below, Lumen Home, which clicked its focused tile and
 * replaced the new screen; a whole press now stays in one window); DPAD_LEFT / RIGHT -> {@link #onStep(int, int)}
 * (repeat count passed). UP / DOWN are left to the framework focus search (ScrollView keeps the
 * focused row visible). Subclasses draw their right-hand part in {@link #drawRight}.
 *
 * RTL (Arabic; the app declares supportsRtl): subclasses always draw in LTR terms. When the row's
 * layout direction is RTL, onDraw mirrors the canvas horizontally, so the title ends up on the
 * right and the value / switch / chevrons / slider on the left; text is drawn through
 * {@link #drawTextAt}, which un-mirrors each string in place so glyphs stay readable. LEFT / RIGHT
 * are swapped in RTL ({@link #onStep} keeps its logical meaning: -1 = towards the start).
 */
public abstract class Row extends View {
    protected final TextPaint titlePaint;
    protected final TextPaint valuePaint;
    protected final Paint bgPaint;
    protected final float padH;
    protected final float radius;
    private final RectF rect = new RectF();
    private final Path chevron = new Path();
    private final Paint chevronPaint;
    private CharSequence title;
    private CharSequence shownTitle;
    private int shownTitleWidth = -1;
    private boolean rowEnabled = true;
    /** True while onDraw runs with the mirrored canvas (RTL). */
    private boolean mirrored;
    /** Running line for a title that does not fit, while the row has the focus (Marquee). */
    private final Marquee titleMarquee = new Marquee();
    /** downTime of the OK press whose DOWN reached this row, -1 when none: only its UP activates. */
    private long okDownTime = -1;

    private String key;

    protected Row(Context c, CharSequence title) {
        super(c);
        this.title = title == null ? "" : title;
        titlePaint = PanelTheme.text(c, PanelTheme.ROW_TITLE, PanelTheme.TEXT);
        valuePaint = PanelTheme.text(c, PanelTheme.ROW_VALUE, PanelTheme.TEXT_DIM);
        bgPaint = PanelTheme.fill(PanelTheme.ROW_BG_FOCUSED);
        chevronPaint = PanelTheme.stroke(c, PanelTheme.TEXT_DIM, 3);
        chevronPaint.setStrokeCap(Paint.Cap.ROUND);
        chevronPaint.setStrokeJoin(Paint.Join.ROUND);
        padH = PanelTheme.pxf(c, PanelTheme.ROW_PAD_H);
        radius = PanelTheme.pxf(c, PanelTheme.ROW_RADIUS);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        setWillNotDraw(false);
    }

    // ------------------------------------------------------------------ API
    public void setTitle(CharSequence t) {
        title = t == null ? "" : t;
        shownTitleWidth = -1;
        invalidate();
    }

    public CharSequence getTitle() { return title; }

    /**
     * The row's stable name (the menu's feature id, a device page's own name): what names a row from outside the
     * menu, e.g. a remote key given that setting (lumen-menu ProKeys). Null: the row has none (nothing names it).
     */
    public Row setKey(String k) { key = k; return this; }

    public String key() { return key; }

    private boolean unread;

    /** The projector was asked for the value and did not say it: a dash, and not the dots of a value on its way. */
    public void setUnread(boolean u) {
        if (unread == u) return;
        unread = u;
        invalidate();
    }

    public boolean isUnread() { return unread; }

    /** Disabled rows are drawn in the disabled grey and skipped by D-pad focus. */
    public void setRowEnabled(boolean enabled) {
        if (rowEnabled == enabled) return;
        rowEnabled = enabled;
        setFocusable(enabled);
        setAlpha(1f);                                       // the grey is the ink, not transparency (a lock's dim comes after)
        invalidate();
    }

    /** Alpha gain of the disabled layer: a quiet part (value line .56, an unchecked ring .45) reaches the same grey. */
    public static final float DISABLED_GAIN = 1.5f;
    private static Paint disabledInk = disabledPaint(PanelTheme.TEXT_DISABLED);

    /** The menu's theme names its disabled grey (MenuStyle.theme): every row that draws itself follows it. */
    public static void setDisabledInk(int ink) { disabledInk = disabledPaint(ink); }

    /**
     * The layer paint of a disabled row: everything drawn under it comes out in {@code ink} (an opaque grey), its alpha
     * times {@link #DISABLED_GAIN}, so a greyed row reads as one solid grey on any theme and over any video.
     */
    public static Paint disabledPaint(int ink) {
        Paint p = new Paint();
        p.setColorFilter(new ColorMatrixColorFilter(new float[] {
                0, 0, 0, 0, Color.red(ink),
                0, 0, 0, 0, Color.green(ink),
                0, 0, 0, 0, Color.blue(ink),
                0, 0, 0, DISABLED_GAIN, 0}));
        return p;
    }

    public boolean isRowEnabled() { return rowEnabled; }

    // ------------------------------------------------------------------ subclass hooks
    /** Design-px height of this row. */
    protected float designHeight() { return PanelTheme.ROW_HEIGHT; }

    /** Width (real px) reserved at the right for the value part. */
    protected abstract float rightWidth();

    /** Width of the full title (a right part may use what the title does not need). */
    protected float titleWidth() { return titlePaint.measureText(title, 0, title.length()); }

    /** Draws the value part; {@code right} is the inner right edge, {@code cy} the title baseline centre. */
    protected abstract void drawRight(Canvas c, float right, float cy, boolean focused);

    /** CENTER / ENTER. Return true when handled. */
    protected boolean onActivate() { return false; }

    /**
     * OK on this row from somewhere else, a tile of the quick menu or a key of the remote: a switch flips, a page opens, an action runs,
     * with the row's own locks, notes and commits. False on a greyed row.
     */
    public final boolean activate() { return rowEnabled && onActivate(); }

    /** LEFT (-1) / RIGHT (+1). Return true when handled (consumes the key). */
    protected boolean onStep(int dir, int repeatCount) { return false; }

    /** The same for one step of a slider or a choice: LEFT (-1) or RIGHT (1). */
    public final boolean step(int dir, int repeatCount) { return rowEnabled && onStep(dir, repeatCount); }

    /** Vertical centre of the title line (sliders use the upper half). */
    protected float titleCenterY() { return getHeight() / 2f; }

    // ------------------------------------------------------------------ View
    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(PanelTheme.pxf(getContext(), designHeight())));
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (!gainFocus) okDownTime = -1;                    // the press began on this row, it ends elsewhere
        invalidate();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) okDownTime = -1;
    }

    /** True when this row is laid out right-to-left (RTL locale, supportsRtl). */
    public boolean isRtl() {
        return getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    @Override
    protected void onDraw(Canvas c) {
        int grey = rowEnabled ? -1 : c.saveLayer(0, 0, getWidth(), getHeight(), disabledInk);
        mirrored = isRtl();
        if (mirrored) {
            c.save();
            c.scale(-1f, 1f, getWidth() / 2f, 0f);
        }
        try {
            drawRow(c);
        } finally {
            if (mirrored) c.restore();
            mirrored = false;
            if (grey >= 0) c.restoreToCount(grey);
        }
    }

    private void drawRow(Canvas c) {
        boolean focused = isFocused();
        if (focused) {
            rect.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(rect, radius, radius, bgPaint);
        }
        titlePaint.setColor(focused ? PanelTheme.TEXT_FOCUSED : PanelTheme.TEXT);
        valuePaint.setColor(focused ? PanelTheme.TEXT_FOCUSED_DIM : PanelTheme.TEXT_DIM);
        float right = getWidth() - padH;
        float rw = rightWidth();
        int avail = (int) Math.max(0, right - rw - padH - (rw > 0 ? padH / 2 : 0));
        if (avail != shownTitleWidth) {
            shownTitle = TextUtils.ellipsize(title, titlePaint, avail, TextUtils.TruncateAt.END);
            shownTitleWidth = avail;
        }
        float cy = titleCenterY();
        float base = cy - (titlePaint.descent() + titlePaint.ascent()) / 2f;
        if (focused && !mirrored && titlePaint.measureText(title, 0, title.length()) > avail) {
            titleMarquee.draw(this, c, title, padH, avail, base, titlePaint);
        } else {
            titleMarquee.reset();
            drawTextAt(c, shownTitle, padH, base, titlePaint);
        }
        drawRight(c, right, cy, focused);
    }

    /**
     * Draws {@code text} with its left edge at {@code x} (LTR coordinates). Inside the mirrored RTL
     * canvas the string is flipped back around its own centre, so it reads normally at the mirrored
     * position. Subclasses must draw text only through this method.
     */
    /** True while onDraw runs mirrored (RTL): the running line is LTR only. */
    protected boolean isMirroredNow() { return mirrored; }

    protected void drawTextAt(Canvas c, CharSequence text, float x, float base, Paint p) {
        if (text == null || text.length() == 0) return;
        if (!mirrored) {
            IconText.draw(c, text, x, base, p);                  // a key hint's arrows as icons (lumen-icons)
            return;
        }
        float w = IconText.measure(text, p);
        c.save();
        c.scale(-1f, 1f, x + w / 2f, 0f);
        IconText.draw(c, text, x, base, p);
        c.restore();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent ev) {
        if (!rowEnabled) return super.onKeyDown(keyCode, ev);
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // only noted here; the row acts on the UP of this press (onKeyUp). Held repeats: nothing.
                if (ev.getRepeatCount() == 0) okDownTime = ev.getDownTime();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:                   // mirrored in RTL
                return onStep(isRtl() ? 1 : -1, ev.getRepeatCount()) || super.onKeyDown(keyCode, ev);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return onStep(isRtl() ? -1 : 1, ev.getRepeatCount()) || super.onKeyDown(keyCode, ev);
            default:
                return super.onKeyDown(keyCode, ev);
        }
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent ev) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: {
                // the release of the press this row saw go down; a lone UP (its DOWN went to another
                // window or row) and a canceled press do nothing. Never View's own click.
                boolean ours = okDownTime != -1 && ev.getDownTime() == okDownTime;
                okDownTime = -1;
                if (ours && rowEnabled && !ev.isCanceled() && onActivate()) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK);
                }
                return true;
            }
            default:
                return super.onKeyUp(keyCode, ev);
        }
    }

    // ------------------------------------------------------------------ drawing helpers
    /** Draws a right-pointing chevron whose right edge is {@code right}. Returns its width. */
    protected float drawChevron(Canvas c, float right, float cy, boolean focused) {
        float h = PanelTheme.pxf(getContext(), 18);
        float w = h * 0.55f;
        chevron.rewind();
        chevron.moveTo(right - w, cy - h / 2);
        chevron.lineTo(right, cy);
        chevron.lineTo(right - w, cy + h / 2);
        chevronPaint.setColor(focused ? PanelTheme.TEXT_FOCUSED_DIM : PanelTheme.TEXT_DIM);
        c.drawPath(chevron, chevronPaint);
        return w;
    }

    /** Draws a left-pointing chevron whose left edge is {@code left}. */
    protected void drawChevronLeft(Canvas c, float left, float cy, boolean focused, boolean faint) {
        float h = PanelTheme.pxf(getContext(), 18);
        float w = h * 0.55f;
        chevron.rewind();
        chevron.moveTo(left + w, cy - h / 2);
        chevron.lineTo(left, cy);
        chevron.lineTo(left + w, cy + h / 2);
        int col = focused ? PanelTheme.TEXT_FOCUSED_DIM : PanelTheme.TEXT_DIM;
        chevronPaint.setColor(faint ? (col & 0x00FFFFFF) | 0x33000000 : col);
        c.drawPath(chevron, chevronPaint);
    }

    /** Right chevron variant that can be faint (end of a choice list). */
    protected void drawChevronRight(Canvas c, float right, float cy, boolean focused, boolean faint) {
        float h = PanelTheme.pxf(getContext(), 18);
        float w = h * 0.55f;
        chevron.rewind();
        chevron.moveTo(right - w, cy - h / 2);
        chevron.lineTo(right, cy);
        chevron.lineTo(right - w, cy + h / 2);
        int col = focused ? PanelTheme.TEXT_FOCUSED_DIM : PanelTheme.TEXT_DIM;
        chevronPaint.setColor(faint ? (col & 0x00FFFFFF) | 0x33000000 : col);
        c.drawPath(chevron, chevronPaint);
    }

    protected static float chevronWidth(Context c) { return PanelTheme.pxf(c, 18) * 0.55f; }

    /** Draws {@code text} right-aligned ending at {@code right}, vertically centred on cy. */
    protected float drawValueRight(Canvas c, CharSequence text, float right, float cy) {
        if (text == null || text.length() == 0) return 0;
        float w = valuePaint.measureText(text, 0, text.length());
        float base = cy - (valuePaint.descent() + valuePaint.ascent()) / 2f;
        drawTextAt(c, text, right - w, base, valuePaint);
        return w;
    }
}

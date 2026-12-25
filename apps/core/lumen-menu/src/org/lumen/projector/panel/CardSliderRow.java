// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;

import org.lumen.projector.R;
import org.lumen.projector.ui.SliderRow;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * A slider tile of the card (MenuSpec.sliders, bottom of the card): the brightness slider (alone as the remote
 * brightness bar too) and the iris slider under it. A SliderRow, so the steps, the 200 ms commit, the Boost edge and
 * every gate of MenuWindow.onKey work on it unchanged; only the look is new: the feature's icon, thin track with a
 * knob that grows on focus, the value on the right (the level, the Boost word in yellow, or a choice's option label).
 */
final class CardSliderRow extends SliderRow {
    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint num;
    private final RectF r = new RectF();
    private final MenuStyle.Icon sun;
    private final String boostWord;
    /** A choice slider's option label per step (the iris), null for a number slider. */
    private java.util.function.IntFunction<CharSequence> labels;
    private float widestLabel;

    private boolean bar;
    /** The profile's Boost level (the step after the top light level); 0 = no Boost on this model. */
    private int boostLevel;
    private float focus, knob;
    private ValueAnimator focusAnim, knobAnim;
    // fill animation (200 ms ease) towards the level's fraction
    private float shown = -1f, animFrom, animTo = -1f;
    private long animAt;

    /** The name drawn above the track (sliders the user added, list rows); the card's own sliders show none. */
    private boolean named;
    private final CharSequence name;
    private final android.text.TextPaint nameP;

    CardSliderRow(Context c, CharSequence title, int min, int max, OnSlide l, int icon) {
        super(c, title, min, max, l);
        name = title == null ? "" : title;
        nameP = MenuStyle.text(c, Theme.Text.MENU_SECTION, MenuStyle.MUTE);   // the small name over the track
        boostWord = c.getString(R.string.lumen_m_panel_boost);
        tile.setColor(MenuStyle.TILE);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Ui.pxf(c, Theme.Stroke.W2_5));
        track.setColor(MenuStyle.TRACK);
        knobP.setShadowLayer(Ui.pxf(c, Theme.Elevation.E8), 0, Ui.pxf(c, Theme.Elevation.E2), Theme.Color.BLACK_SHADOW_SLIDER);
        num = MenuStyle.text(c, Theme.Text.MENU_VALUE, MenuStyle.INK);
        num.setTextAlign(Paint.Align.RIGHT);
        num.setFontFeatureSettings("'tnum', 'cv11', 'ss03'");
        sun = new MenuStyle.Icon(this, icon);
        setDefaultFocusHighlightEnabled(false);
    }

    /** Remote brightness bar: no tile of its own (the card is the bar), knob always shown, no focus ring. */
    void setBarMode(boolean on) {
        bar = on;
        settle();
    }

    boolean isBarMode() { return bar; }

    /** A choice slider: step i shows {@code labels.apply(i)}; the text box fits the widest of them. */
    void setLabels(java.util.function.IntFunction<CharSequence> labels) {
        this.labels = labels;
        widestLabel = 0f;
        for (int v = getMin(); labels != null && v <= getMax(); v++) {
            CharSequence t = labels.apply(v);
            if (t != null) widestLabel = Math.max(widestLabel, num.measureText(t, 0, t.length()));
        }
        invalidate();
    }

    /** Shows the slider's name above its track. */
    void setNamed(boolean on) {
        if (named == on) return;
        named = on;
        invalidate();
    }

    void setBoostLevel(int level) {
        boostLevel = level;
        invalidate();
    }

    @Override
    protected float designHeight() { return MenuLayout.SLIDER_H; }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return sun.is(who) || super.verifyDrawable(who);
    }

    @Override
    protected void onFocusChanged(boolean gain, int direction, Rect prev) {
        super.onFocusChanged(gain, direction, prev);
        if (bar) return;
        if (focusAnim != null) focusAnim.cancel();
        if (knobAnim != null) knobAnim.cancel();
        if (!isAttachedToWindow()) { settle(); return; }
        focusAnim = ValueAnimator.ofFloat(focus, gain ? 1f : 0f);
        focusAnim.setDuration(MenuLayout.FOCUS_MS);
        focusAnim.setInterpolator(Curves.EASE_OUT);
        focusAnim.addUpdateListener(a -> {
            focus = (float) a.getAnimatedValue();
            float s = 1f + (MenuLayout.SLIDER_FOCUS_SCALE - 1f) * focus;
            setScaleX(s);
            setScaleY(s);
            invalidate();
        });
        focusAnim.start();
        knobAnim = ValueAnimator.ofFloat(knob, gain ? 1f : 0f);
        knobAnim.setDuration(Theme.Motion.MS260);
        knobAnim.setInterpolator(gain ? Curves.SPRING : Curves.EASE_OUT);
        knobAnim.addUpdateListener(a -> { knob = Math.max(0f, (float) a.getAnimatedValue()); invalidate(); });
        knobAnim.start();
        if (gain) sun.start();
        else sun.rest();
    }

    void settle() {
        if (focusAnim != null) focusAnim.cancel();
        if (knobAnim != null) knobAnim.cancel();
        boolean f = isFocused() && !bar;
        focus = f ? 1f : 0f;
        knob = bar || f ? 1f : 0f;
        float s = f ? MenuLayout.SLIDER_FOCUS_SCALE : 1f;
        setScaleX(s);
        setScaleY(s);
        invalidate();
    }

    private float px(float d) { return Ui.pxf(getContext(), d); }

    private Integer level() { return isKnown() ? getValue() : null; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        Integer lv = level();
        boolean boost = lv != null && MenuLayout.isBoost(lv, boostLevel);
        float radius = px(MenuLayout.TILE_RADIUS);
        float padH = px(bar ? 30 : 26);
        if (!bar) {
            tile.setColor(MenuStyle.lerp(MenuStyle.TILE, MenuStyle.TILE_HI, focus));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, radius, radius, tile);
            if (focus > 0.01f) {
                ring.setColor(boost ? MenuStyle.BOOST_RING : MenuStyle.RING);
                ring.setAlpha(Math.round(ring.getAlpha() * focus));
                float in = ring.getStrokeWidth() / 2f;
                r.set(in, in, w - in, h - in);
                c.drawRoundRect(r, radius - in, radius - in, ring);
            }
        }
        float icon = px(bar ? 34 : 36), gap = px(20);
        Drawable sun = this.sun.drawable();
        if (sun != null) {
            sun.setTintList(ColorStateList.valueOf(boost ? MenuStyle.BOOST_TEXT : MenuStyle.ICON));
            int s = Math.round(icon);
            int save = c.save();
            c.translate(padH, (h - s) / 2f);
            sun.setBounds(0, 0, s, s);
            sun.draw(c);
            c.restoreToCount(save);
        }
        float numW = px(MenuLayout.labelBox(widestLabel, px(1)));
        float tx0 = padH + icon + gap, tx1 = w - padH - numW - gap;
        float th = px(named ? 10 : 12), cy = h / 2f;
        if (named) {                                       // the name above the track (a slider the user added)
            nameP.setColor(MenuStyle.lerp(MenuStyle.MUTE, MenuStyle.INK, focus));
            c.drawText(name, 0, name.length(), tx0, h / 2f - px(6), nameP);
            cy = h / 2f + px(16);
        }
        track.setColor(MenuStyle.TRACK);
        r.set(tx0, cy - th / 2f, tx1, cy + th / 2f);
        c.drawRoundRect(r, th / 2f, th / 2f, track);
        float frac = animatedFill(MenuLayout.fill(lv, getMin(), getMax()));
        float fx = tx0 + (tx1 - tx0) * frac;
        if (frac > 0f) {
            if (boost) fillP.setShader(new LinearGradient(tx0, 0, tx1, 0, MenuStyle.BOOST_A, MenuStyle.BOOST_B, Shader.TileMode.CLAMP));
            else {
                fillP.setShader(null);
                fillP.setColor(MenuStyle.FILL);
            }
            r.set(tx0, cy - th / 2f, Math.max(tx0 + th, fx), cy + th / 2f);
            c.drawRoundRect(r, th / 2f, th / 2f, fillP);
        }
        if (knob > 0.01f && lv != null) {
            knobP.setColor(boost ? MenuStyle.BOOST_KNOB : MenuStyle.FILL);
            c.drawCircle(fx, cy, px(13) * knob, knobP);
        }
        num.setColor(boost ? MenuStyle.BOOST_TEXT : MenuStyle.INK);
        CharSequence t = labels == null ? MenuLayout.label(lv, getMin(), getMax(), boostLevel, boostWord)
                : lv == null ? "" : labels.apply(lv);
        if (t == null) t = "";
        c.drawText(t, 0, t.length(), w - padH, cy - (num.descent() + num.ascent()) / 2f, num);
    }

    private float animatedFill(float target) {
        long now = SystemClock.uptimeMillis();
        if (shown < 0f) { shown = target; animTo = target; return target; }
        if (target != animTo) { animFrom = shown; animTo = target; animAt = now; }
        float t = Math.min(1f, (now - animAt) / 200f);
        shown = animFrom + (animTo - animFrom) * Curves.EASE_OUT.getInterpolation(t);
        if (t < 1f) postInvalidateOnAnimation();
        else shown = animTo;
        return shown;
    }
}

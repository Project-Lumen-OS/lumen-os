// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import org.lumen.ui.FocusRing;
import org.lumen.ui.Palette;
import org.lumen.ui.RingPaint;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * A button of a Lumen page or card: a pill in the palette's tile colour, focused the palette's filled pill with the focus
 * ring outside it and a little larger. {@code zoom} makes everything larger, for a card that is read from the couch over a
 * running picture. Its parents keep setClipChildren(false).
 */
public final class PillButton extends TextView {
    private static final int H = 56;

    private final RingPaint ring = new RingPaint();
    private final int ringColor;
    private final float radius, scale;
    private ValueAnimator anim;
    private float focus;

    /** {@code main}: the button that does what the card is about, a step brighter than the others. */
    public PillButton(Context c, Palette p, CharSequence label, boolean main, float zoom) {
        super(c);
        ringColor = p.focusRing;
        scale = Ui.scale(c);
        radius = Ui.pxf(c, Theme.Radius.BUTTON * zoom);
        setText(label);
        Ui.textSp(this, Theme.Text.LABEL, p.ptext1);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(c, Theme.Text.LABEL.size * zoom));
        setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {p.onFocus, p.ptext1}));
        setIncludeFontPadding(false);
        setSingleLine(true);
        setEllipsize(TextUtils.TruncateAt.END);
        setGravity(Gravity.CENTER);
        int pad = Ui.px(c, Theme.Space.BUTTON_PAD_H_ASK * zoom);
        setPadding(pad, 0, pad, 0);
        setMinHeight(Ui.px(c, H * zoom));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, fill(p.focus));
        bg.addState(new int[0], fill(main ? p.surface2 : p.surface));
        setBackground(bg);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
    }

    private GradientDrawable fill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(focus, focused ? 1f : 0f);
        anim.setDuration(focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT);
        anim.setInterpolator(Curves.STANDARD);
        anim.addUpdateListener(a -> {
            focus = (float) a.getAnimatedValue();
            float s = 1f + (Theme.Focus.BUTTON - 1f) * focus;
            setScaleX(s);
            setScaleY(s);
            invalidate();
        });
        anim.start();
    }

    @Override
    public void draw(Canvas c) {
        super.draw(c);
        int x = getScrollX(), y = getScrollY();                     // a text in the middle of a line is a scrolled one
        ring.draw(c, ringColor, x, y, x + getWidth(), y + getHeight(), radius, scale, getScaleX(), FocusRing.alpha(isFocused(), focus));
    }
}

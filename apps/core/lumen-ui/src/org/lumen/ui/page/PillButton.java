// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import java.util.List;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The button of every Lumen page and card. Only the button with the focus is filled, larger and lifted, so nobody presses
 * another one than the one that looks chosen. At rest the main button of a screen is an outline in the accent colour, any
 * other one a quiet pill. {@code zoom} makes everything larger. Its parents keep setClipChildren(false).
 */
public final class PillButton extends TextView {
    /** What a button does: the main thing of its screen, something else, or it throws something away. */
    public enum Role { PRIMARY, SECONDARY, DESTRUCTIVE }

    /** The zoom on a page of few and large words. */
    public static final float PAGE = 1.6f; // theme: a button of such a page against one of a card
    private static final int ICON = 28;

    public final Role role;
    private final ColorStateList ink;
    private final float zoom;

    public PillButton(Context c, Palette p, CharSequence label, Role role) {
        this(c, p, label, role, 1f);
    }

    public PillButton(Context c, Palette p, CharSequence label, Role role, float zoom) {
        super(c);
        this.role = role;
        this.zoom = zoom;
        boolean main = role == Role.PRIMARY;
        int[] focused = {android.R.attr.state_focused}, pressed = {android.R.attr.state_pressed}, rest = {};
        ink = new ColorStateList(new int[][] {focused, pressed, rest}, new int[] {p.onFocus, p.onFocus, main ? p.accentOnBg : p.text1});
        setText(label);
        Ui.textSp(this, Theme.Text.BUTTON, p.text1);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(c, Theme.Text.BUTTON.size * zoom));
        setTextColor(ink);
        setIncludeFontPadding(false);
        setSingleLine(true);
        setEllipsize(TextUtils.TruncateAt.END);
        setGravity(Gravity.CENTER);
        int pad = px(Theme.Space.BUTTON_PAD_H_PILL);
        setPadding(pad, 0, pad, 0);
        setMinHeight(px(Theme.Size.BUTTON_H));
        GradientDrawable quiet = pill(main ? Color.TRANSPARENT : p.pill);
        if (main) quiet.setStroke(px(Theme.Stroke.W2), p.accentOnBg);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(focused, pill(p.focus));
        bg.addState(pressed, pill(p.focus));
        bg.addState(rest, quiet);
        setBackground(bg);
        setOutlineAmbientShadowColor(p.shadow);
        setOutlineSpotShadowColor(p.shadow);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
    }

    private int px(float design) {
        return Ui.px(getContext(), design * zoom);
    }

    private static GradientDrawable pill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Theme.Radius.PILL);
        return g;
    }

    /** An icon before the words, in their colour. */
    public PillButton icon(int res) {
        Drawable d = getContext().getDrawable(res).mutate();
        d.setBounds(0, 0, px(ICON), px(ICON));
        d.setTintList(ink);
        setCompoundDrawablesRelative(d, null, null, null);
        setCompoundDrawablePadding(px(Theme.Space.ICON_GAP));
        return this;
    }

    /**
     * Where the focus of a new screen starts: on its main button, else on the first one that throws nothing away, null if
     * there is none.
     */
    public static PillButton first(List<PillButton> buttons) {
        for (Role r : new Role[] {Role.PRIMARY, Role.SECONDARY}) {
            for (PillButton b : buttons) if (b.role == r) return b;
        }
        return null;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        float s = focused ? Theme.Focus.BUTTON : 1f;
        boolean still = Ui.reducedMotion(getContext());
        setElevation(focused ? px(Theme.Elevation.E14) : 0);
        animate().cancel();
        animate().scaleX(s).scaleY(s).setDuration(still ? 0 : focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                .setInterpolator(Curves.STANDARD).start();
    }
}

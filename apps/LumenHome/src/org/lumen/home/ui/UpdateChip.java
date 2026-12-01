// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.TextView;

import org.lumen.home.model.UpdateOffer;
import org.lumen.ui.FocusRing;
import org.lumen.ui.Grid;
import org.lumen.ui.RingPaint;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Motion;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Text;

/**
 * The update chip in Home's corner, before the network mark (2026-11-30: people did not see that an update
 * waits). Update Lumen OS X.Y with the install glyph and an amber dot (new), Updating while it downloads or installs,
 * Restart to update once it is installed. OK opens the update screen in one press; held OK offers Hide until the next
 * version. It never takes the focus by itself: UP from the hero reaches it (FocusMap HEADER).
 *
 * <p>The look of the hero's buttons, so Home keeps one focus language: at rest a quiet pill (white tint over art, the
 * theme's tile on the bare field), focused the white (or the theme's focus) fill with the accent ring, grown to
 * {@link Focus#HERO_BUTTON} with a shadow.
 */
public class UpdateChip extends TextView {
    private static final int ICON = 26, DOT = 10;
    private final RingPaint mRing = new RingPaint();
    private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean mFocused, mOnArt = true, mDotOn;
    private int mIconRes;

    public UpdateChip(Context c) {
        super(c);
        setGravity(Gravity.CENTER_VERTICAL);
        setSingleLine(true);
        setEllipsize(TextUtils.TruncateAt.END);
        setCompoundDrawablePadding(Theme.px(Space.ICON_GAP_HOME_STATUS));
        setFocusable(false);   // the focus is Home's own (FocusMap), the framework never holds it here
        setVisibility(GONE);
        restyle();
    }

    /** Show {@code o} with its text ({@link UpdateOffer#NONE} hides the chip). */
    public void show(UpdateOffer o, CharSequence label) {
        if (!o.shown()) {
            setVisibility(GONE);
            return;
        }
        mDotOn = o.kind != UpdateOffer.BUSY;
        mIconRes = o.kind == UpdateOffer.RESTART ? org.lumen.icons.R.drawable.lumen_ic_refresh
                : org.lumen.icons.R.drawable.lumen_ic_install;
        setText(label);
        setContentDescription(label);
        int start = Theme.px(Space.CHIP_PAD_H_HOME_UPDATE);
        int end = start + (mDotOn ? Theme.px(DOT + Space.ICON_GAP_HOME_STATUS) : 0);
        setPaddingRelative(start, 0, end, 0);
        setVisibility(VISIBLE);
        restyle();
    }

    /** White over art, the theme's ink on the bare field (as the clock beside it). */
    public void setInk(boolean onArt) {
        if (onArt == mOnArt) return;
        mOnArt = onArt;
        restyle();
    }

    public void setFocusedState(boolean f, boolean animate) {
        if (f == mFocused) return;
        mFocused = f;
        restyle();
        float s = f && Theme.animations() ? Focus.HERO_BUTTON : 1f;
        animate().cancel();
        animate().scaleX(s).scaleY(s).setDuration(animate ? (f ? Motion.FOCUS_IN : Motion.FOCUS_OUT) : 0)
                .setInterpolator(Curves.EMPHASIZED).start();
    }

    public boolean focusedState() {
        return mFocused;
    }

    public void restyle() {
        int bg, fg;
        if (mOnArt) {
            bg = mFocused ? Theme.WHITE : Color.WHITE_TINT_HOME_BUTTON_FOCUS;
            fg = mFocused ? Color.INK_ON_WHITE : Theme.WHITE;
        } else {
            bg = mFocused ? Theme.FOCUS : Theme.dark() ? Color.WHITE_TINT : Theme.SURFACE;
            fg = mFocused ? Theme.ON_FOCUS : Theme.TEXT1;
        }
        Theme.text(this, Text.LABEL, fg);
        setTextAlignment(TEXT_ALIGNMENT_GRAVITY);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Theme.pxf(Grid.STATUS_H / 2f));
        g.setColor(bg);
        setBackground(g);
        if (mIconRes != 0) {
            Drawable d = Theme.icon(getContext(), mIconRes, fg);
            int s = Theme.px(ICON);
            d.setBounds(0, 0, s, s);
            setCompoundDrawablesRelative(d, null, null, null);
        }
        mDot.setColor(Theme.P.warn);
        setElevation(mFocused ? Theme.pxf(Elevation.E14) : !mOnArt && !Theme.dark() ? Theme.pxf(Elevation.E2) : 0);
        invalidate();
    }

    @Override
    public void draw(Canvas cv) {
        super.draw(cv);
        float h = getHeight(), w = getWidth();
        if (mDotOn) {
            float r = Theme.pxf(DOT / 2f), inset = Theme.pxf(Space.CHIP_PAD_H_HOME_UPDATE) + r;
            float x = Theme.rtl(this) ? inset : w - inset;
            cv.drawCircle(x, h / 2f, r, mDot);
        }
        mRing.draw(cv, Theme.P.focusRing, 0, 0, w, h, h / 2f, Theme.pxf(1f), getScaleX(), FocusRing.alpha(mFocused, 1f));
    }
}

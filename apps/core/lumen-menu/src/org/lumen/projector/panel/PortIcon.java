// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;

/** The HDMI plug with the number of its input on it: a small tile shows nothing else, and two of them would look the same. */
final class PortIcon extends Drawable {
    /** The height of the number, a part of the plug's. */
    private static final float DIGIT = 0.36f;

    private final Drawable plug;
    private final String number;
    private final Paint paint;
    private ColorStateList tint;

    PortIcon(Context c, int port) {
        plug = c.getDrawable(R.drawable.lumen_ic_hdmi).mutate();
        number = Integer.toString(port);
        paint = MenuStyle.text(c, Theme.Text.MENU_CHIP, MenuStyle.ICON);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        plug.setBounds(b);
        plug.draw(c);
        paint.setTextSize(b.height() * DIGIT);
        c.drawText(number, b.exactCenterX(), b.exactCenterY() - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    /** A tile gives the colour before each frame. The one that is there already asks for no other frame, as with the drawables of Android. */
    @Override public void setTintList(ColorStateList tint) {
        if (tint == this.tint) return;
        this.tint = tint;
        plug.setTintList(tint);
        if (tint != null) paint.setColor(tint.getDefaultColor());
        invalidateSelf();
    }

    @Override public void setAlpha(int alpha) {
        plug.setAlpha(alpha);
        paint.setAlpha(alpha);
    }

    @Override public void setColorFilter(ColorFilter f) {
        plug.setColorFilter(f);
        paint.setColorFilter(f);
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

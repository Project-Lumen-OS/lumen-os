// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import org.lumen.home.ui.Theme;
import org.lumen.ui.FocusRing;
import org.lumen.ui.RingPaint;
import org.lumen.ui.theme.Theme.Radius;

/** The search field's box: the surface, and the Lumen focus ring (accent, gap) like every Home element. */
final class FieldBox extends View {
    private final RingPaint mRing = new RingPaint();
    private boolean mOn;

    FieldBox(Context c) {
        super(c);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Theme.pxf(Radius.FIELD_HOME));
        g.setColor(Theme.P.surface);
        setBackground(g);
    }

    void setRing(boolean on) {
        mOn = on;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        mRing.draw(c, Theme.P.focusRing, 0, 0, getWidth(), getHeight(), Theme.pxf(44), Theme.pxf(1f), getScaleX(),
                FocusRing.alpha(mOn, 1f));
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/** Section header inside a page, with an optional state text on the right (stock SubTitleWithStateCellView). Not focusable. */
public class HeaderRow extends View {
    private final TextPaint paint;
    private final float padH;
    private CharSequence text;
    private CharSequence state = "";

    public HeaderRow(Context c, CharSequence text) {
        super(c);
        this.text = text == null ? "" : text;
        paint = PanelTheme.text(c, PanelTheme.HEADER, PanelTheme.TEXT_FAINT);
        padH = PanelTheme.pxf(c, PanelTheme.ROW_PAD_H);
        setFocusable(false);
        setWillNotDraw(false);
    }

    public CharSequence getText() { return text; }

    public void setText(CharSequence t) { text = t == null ? "" : t; invalidate(); }

    /** The text on the right (the picture page's signal format), "" for none. */
    public void setState(CharSequence s) {
        CharSequence n = s == null ? "" : s;
        if (n.toString().equals(state.toString())) return;
        state = n;
        invalidate();
    }

    public CharSequence getState() { return state; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), Math.round(PanelTheme.pxf(getContext(), PanelTheme.HEADER_HEIGHT)));
    }

    @Override
    protected void onDraw(Canvas c) {
        CharSequence t = TextUtils.ellipsize(text, paint, getWidth() - 2 * padH, TextUtils.TruncateAt.END);
        float base = getHeight() - PanelTheme.pxf(getContext(), 14);
        float x = padH;
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {            // right-aligned in RTL
            x = getWidth() - padH - paint.measureText(t, 0, t.length());
        }
        c.drawText(t, 0, t.length(), x, base, paint);
        if (state.length() == 0) return;
        float sw = paint.measureText(state, 0, state.length());
        float sx = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? padH : getWidth() - padH - sw;
        c.drawText(state, 0, state.length(), sx, base, paint);
    }
}

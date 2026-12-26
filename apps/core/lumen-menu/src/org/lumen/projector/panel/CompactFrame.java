// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/**
 * The compact menu (MenuLook): the page is laid out larger by 1 / scale and drawn at the scale from the menu's side,
 * so the same rows take less room and more of them fit. Keys and focus are untouched.
 */
final class CompactFrame extends FrameLayout {
    private final View inner;
    private final float scale;
    private final boolean right;

    CompactFrame(Context c, View inner, float scale, boolean right) {
        super(c);
        this.inner = inner;
        this.scale = scale;
        this.right = right;
        setClipChildren(false);
        addView(inner);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        inner.measure(MeasureSpec.makeMeasureSpec(Math.round(w / scale), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.round(h / scale), MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int iw = inner.getMeasuredWidth(), ih = inner.getMeasuredHeight();
        int left = right ? (r - l) - iw : 0;
        inner.layout(left, 0, left + iw, ih);
        inner.setPivotX(right ? iw : 0);
        inner.setPivotY(0);
        inner.setScaleX(scale);
        inner.setScaleY(scale);
    }
}

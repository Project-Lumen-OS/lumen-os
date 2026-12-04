// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.viewpager.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewGroup;

/**
 * Compile-time stand-in with the signatures of the class in the base IntentResolver (LineageOS 21). The real class
 * stays in the base dex; this file never reaches the image.
 */
public class ViewPager extends ViewGroup {
    public ViewPager(Context context) {
        super(context);
    }

    public ViewPager(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {}

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return false;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {}
}

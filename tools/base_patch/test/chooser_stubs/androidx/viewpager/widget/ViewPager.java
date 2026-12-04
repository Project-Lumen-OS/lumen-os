// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.viewpager.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;

/**
 * Host stand-in for test/ChooserPagesTest.java: focusable and after its descendants, as androidx ViewPager sets itself
 * up (initViewPager), so a pager with nothing focusable in its pages is itself the remote's only stop.
 */
public class ViewPager extends ViewGroup {
    public ViewPager(Context context) {
        super(context);
        setFocusable(true);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    }

    public ViewPager(Context context, AttributeSet attrs) {
        this(context);
    }
}

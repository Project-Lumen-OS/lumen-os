// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import java.util.ArrayList;
import java.util.List;

/** Host stand-in for test/ChooserPagesTest.java: the global layout listeners of a window, called after a layout. */
public final class ViewTreeObserver {
    public interface OnGlobalLayoutListener {
        void onGlobalLayout();
    }

    private final List<OnGlobalLayoutListener> layout = new ArrayList<>();

    public void addOnGlobalLayoutListener(OnGlobalLayoutListener l) {
        layout.add(l);
    }

    /** the window finished a layout pass */
    public void dispatchOnGlobalLayout() {
        for (OnGlobalLayoutListener l : new ArrayList<>(layout)) l.onGlobalLayout();
    }
}

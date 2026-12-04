// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.widget;

import android.view.ViewGroup;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class LinearLayout extends ViewGroup {
    public LinearLayout(int id) { super(id); }
    public static class LayoutParams extends ViewGroup.LayoutParams {
        public LayoutParams(int w, int h) { super(w, h); }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import java.util.ArrayList;
import java.util.List;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class View {
    public static final int VISIBLE = 0, GONE = 8;
    public final int id;
    View parent;
    final List<View> children = new ArrayList<>();
    public boolean filterTouches;
    public int visibility;
    public Object layoutParams;

    public View(int id) { this.id = id; }
    public View add(View child) { children.add(child); child.parent = this; return this; }
    @SuppressWarnings("unchecked")
    public <T extends View> T findViewById(int want) {
        if (id == want) return (T) this;
        for (View c : children) { View v = c.findViewById(want); if (v != null) return (T) v; }
        return null;
    }
    public View getRootView() { View v = this; while (v.parent != null) v = v.parent; return v; }
    public void setFilterTouchesWhenObscured(boolean on) { filterTouches = on; }
    public void setVisibility(int v) { visibility = v; }
    public void setLayoutParams(ViewGroup.LayoutParams p) { layoutParams = p; }
}

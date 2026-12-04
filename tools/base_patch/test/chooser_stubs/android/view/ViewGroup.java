// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Host stand-in for test/ChooserPagesTest.java: children, descendantFocusability as android.view.ViewGroup applies it
 * when FocusFinder collects the views a remote can reach (addFocusables) and when focus is requested, and onViewAdded
 * after every addView.
 */
public class ViewGroup extends View implements ViewParent {
    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;
    public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;
    public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;
    private final List<View> children = new ArrayList<>();
    private int descendantFocusability = FOCUS_BEFORE_DESCENDANTS;

    public ViewGroup() {}

    public ViewGroup(Context context) {
        super(context);
    }

    public ViewGroup(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
    }

    public void addView(View child) {
        children.add(child);
        child.parent = this;
        onViewAdded(child);
    }

    public void onViewAdded(View child) {}

    public int getChildCount() { return children.size(); }
    public View getChildAt(int i) { return children.get(i); }
    public int getDescendantFocusability() { return descendantFocusability; }
    public void setDescendantFocusability(int f) { descendantFocusability = f; }

    @Override
    public View findFocus() {
        if (isFocused()) return this;
        for (View c : children) {
            View f = c.findFocus();
            if (f != null) return f;
        }
        return null;
    }

    /** ViewGroup.requestFocus of Android 14: block = only itself, before = itself first, after = descendants first */
    @Override
    public boolean requestFocus(int direction) {
        if (descendantFocusability == FOCUS_BLOCK_DESCENDANTS) return super.requestFocus(direction);
        if (descendantFocusability == FOCUS_BEFORE_DESCENDANTS) {
            return super.requestFocus(direction) || inDescendants(direction);
        }
        return inDescendants(direction) || super.requestFocus(direction);
    }

    private boolean inDescendants(int direction) {
        for (View c : children) {
            if (c.getVisibility() == VISIBLE && c.requestFocus(direction)) return true;
        }
        return false;
    }

    /** ViewGroup.addFocusables of Android 14: block = only itself, before = itself first, after = itself only when
     *  no descendant can take focus */
    @Override
    public void addFocusables(ArrayList<View> views, int direction) {
        if (getVisibility() != VISIBLE) return;
        int before = views.size();
        if (descendantFocusability == FOCUS_BLOCK_DESCENDANTS) {
            super.addFocusables(views, direction);
            return;
        }
        if (descendantFocusability == FOCUS_BEFORE_DESCENDANTS) super.addFocusables(views, direction);
        for (View c : children) c.addFocusables(views, direction);
        if (descendantFocusability == FOCUS_AFTER_DESCENDANTS && views.size() == before) {
            super.addFocusables(views, direction);
        }
    }

    protected void onLayout(boolean changed, int l, int t, int r, int b) {}

    public static String focusName(int f) {
        return f == FOCUS_BLOCK_DESCENDANTS ? "block" : f == FOCUS_AFTER_DESCENDANTS ? "after" : "before";
    }
}

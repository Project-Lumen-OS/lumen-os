// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

import android.content.Context;

import java.util.ArrayList;

/**
 * Host stand-in for test/ChooserPagesTest.java: a view with a name, its focusability, visibility and place in its row,
 * the focus of its window (one focused view per tree, requestFocus as android.view.View) and what the fixes of tools/base_patch compile
 * against (measure calls are recorded, not computed). The window's ViewTreeObserver and touch mode are shared by the
 * views of one test sheet.
 */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static final int FOCUS_LEFT = 17, FOCUS_UP = 33, FOCUS_RIGHT = 66, FOCUS_DOWN = 130;
    public static final int NOT_FOCUSABLE = 0, FOCUSABLE = 1, FOCUSABLE_AUTO = 16;
    public static ViewTreeObserver sObserver = new ViewTreeObserver();
    public static boolean sTouchMode;
    public String name = getClass().getSimpleName();
    int focusable = NOT_FOCUSABLE;
    boolean clickable, rtl, focused;
    int visibility = VISIBLE, measuredWidth, measuredHeight;
    int left = 0, right = 100, scrollX;
    ViewGroup parent;
    public Runnable onClick;

    public View() {}

    public View(Context context) {}

    public View(Context context, android.util.AttributeSet attrs) {}

    public View named(String n) {
        name = n;
        return this;
    }

    public void setFocusable(boolean f) { focusable = f ? FOCUSABLE : NOT_FOCUSABLE; }
    public void setFocusable(int f) { focusable = f; }
    public int getFocusable() { return focusable; }
    /** View.isFocusable: FOCUSABLE_AUTO counts when the view is clickable */
    public boolean isFocusable() { return focusable == FOCUSABLE || (focusable == FOCUSABLE_AUTO && clickable); }
    public void setClickable(boolean c) { clickable = c; }
    public void setVisibility(int v) { visibility = v; }
    public int getVisibility() { return visibility; }
    public boolean isLayoutRtl() { return rtl; }
    public void setLayoutRtl(boolean r) { rtl = r; }
    public ViewParent getParent() { return parent; }
    public ViewTreeObserver getViewTreeObserver() { return sObserver; }
    public boolean isInTouchMode() { return sTouchMode; }
    public boolean isFocused() { return focused; }
    public final int getLeft() { return left; }
    public final int getRight() { return right; }
    public final int getWidth() { return right - left; }
    public final int getScrollX() { return scrollX; }

    /** where its parent laid the view out (x only), and how far it scrolled its own content sideways */
    public View at(int l, int r) {
        left = l;
        right = r;
        return this;
    }

    public View scrolledTo(int x) {
        scrollX = x;
        return this;
    }

    public boolean isShown() {
        for (View v = this; v != null; v = v.parent) {
            if (v.visibility != VISIBLE) return false;
        }
        return true;
    }

    public View getRootView() {
        View v = this;
        while (v.parent != null) v = v.parent;
        return v;
    }

    public View findFocus() { return focused ? this : null; }

    /** View.requestFocus: only a visible focusable view takes it, and then it is the window's only focused view */
    public boolean requestFocus(int direction) {
        if (!isFocusable() || !isShown()) return false;
        takeFocusItself();
        return true;
    }

    public final boolean requestFocus() { return requestFocus(FOCUS_DOWN); }

    /** the view holds the focus itself, as the sheet's scroll view does after the first layout (nothing on screen) */
    public void takeFocusItself() {
        View f = getRootView().findFocus();
        if (f != null) f.focused = false;
        focused = true;
    }

    /** what FocusFinder collects from this view (View.addFocusables) */
    public void addFocusables(ArrayList<View> views, int direction) {
        if (visibility == VISIBLE && isFocusable()) views.add(this);
    }

    /** OK on a focused view: performClick when it can */
    public boolean pressOk() {
        if (clickable && onClick != null) {
            onClick.run();
            return true;
        }
        return false;
    }

    public final void measure(int widthMeasureSpec, int heightMeasureSpec) {
        onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        measuredWidth = MeasureSpec.getSize(widthMeasureSpec);
        measuredHeight = MeasureSpec.getSize(heightMeasureSpec);
    }

    public final int getMeasuredWidth() { return measuredWidth; }
    public final int getMeasuredHeight() { return measuredHeight; }

    public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }

    public static class MeasureSpec {
        public static final int UNSPECIFIED = 0, EXACTLY = 1 << 30, AT_MOST = 2 << 30;
        public static int makeMeasureSpec(int size, int mode) { return (size & ~(3 << 30)) | mode; }
        public static int getMode(int spec) { return spec & (3 << 30); }
        public static int getSize(int spec) { return spec & ~(3 << 30); }
    }
}

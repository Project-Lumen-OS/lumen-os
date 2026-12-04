/*
 * Copyright (C) 2019 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.intentresolver;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.viewpager.widget.ViewPager;

import java.util.HashMap;
import java.util.Map;

/**
 * A {@link ViewPager} which wraps around its tallest child's height.
 * <p>Normally {@link ViewPager} instances expand their height to cover all remaining space in
 * the layout.
 * <p>This class is used for the intent resolver and share sheet's tabbed view.
 */
public class ResolverViewPager extends ViewPager {

    // Lumen OS: public as in the shipped dex (R8 inlined setSwipingEnabled, its callers write the field)
    public boolean mSwipingEnabled = true;

    // Lumen OS: the views of this pager kept out of the remote's reach while they lie outside their row (see
    // hideOffRow), with the focusable state they had
    private final Map<View, Integer> mOffRow = new HashMap<>();

    public ResolverViewPager(Context context) {
        super(context);
        getViewTreeObserver().addOnGlobalLayoutListener(this::onSheetLayout);
    }

    public ResolverViewPager(Context context, AttributeSet attrs) {
        super(context, attrs);
        getViewTreeObserver().addOnGlobalLayoutListener(this::onSheetLayout);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.AT_MOST) {
            return;
        }
        widthMeasureSpec = MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
        int height = getMeasuredHeight();
        int maxHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.measure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
            if (maxHeight < child.getMeasuredHeight()) {
                maxHeight = child.getMeasuredHeight();
            }
        }
        if (maxHeight > 0) {
            height = maxHeight;
        }
        heightMeasureSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    /**
     * Sets whether swiping sideways should happen.
     * <p>Note that swiping is always disabled for RTL layouts (b/159110029 for context).
     */
    public void setSwipingEnabled(boolean swipingEnabled) {
        mSwipingEnabled = swipingEnabled;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return !isLayoutRtl() && mSwipingEnabled && super.onInterceptTouchEvent(ev);
    }

    // Lumen OS: a page of the share sheet is chooser_list_per_profile_wrap, which blocks the focus of everything in it
    // (descendantFocusability="blocksDescendants", so that a work profile tab switch does not scroll the sheet). With
    // a remote nothing in the page can then take focus: it stops on this pager and no app can be chosen. The later
    // IntentResolver dropped that block from the layout (keyboard_navigation_fix, b/325259478); a page added here
    // takes the layout's default again, so its apps take focus. A page that does not block stays as it is.
    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        if (child instanceof ViewGroup
                && ((ViewGroup) child).getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            ((ViewGroup) child).setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        }
    }

    // Lumen OS: after every layout of the sheet, first the views out of sight, then the first focus
    private void onSheetLayout() {
        mOffRow.entrySet().removeIf(e -> {
            if (outsideRow(e.getKey())) {
                return false;
            }
            e.getKey().setFocusable(e.getValue());
            return true;
        });
        hideOffRow(this);
        takeStrandedFocus();
    }

    // Lumen OS: the sheet takes its first focus before the app list is laid out, when nothing in it is on screen, so
    // the scroll view above this pager (or the pager itself, before it has pages) keeps the focus and no app looks
    // chosen until a key moves it. Once the list is laid out, focus left on this pager or a container above it goes to
    // the first app of the page, as the chooser of the stock Android TV 14 image opens. Focus anywhere else (an app,
    // a preview action, a tab) stays.
    private void takeStrandedFocus() {
        if (isInTouchMode() || !isShown()) {
            return;
        }
        View focused = getRootView().findFocus();
        for (ViewParent p = this; p != null; p = p.getParent()) {
            if (p == focused) {
                requestFocus(View.FOCUS_DOWN);
                return;
            }
        }
    }

    // Lumen OS: the row of direct share targets with none to show says "No recommended people to share with" across
    // the whole row and keeps its first, empty target focusable, laid out beyond the edge of the row where nobody can
    // see it. FocusFinder picked it for DOWN from the text preview (one more DOWN was needed to reach the apps) and
    // for RIGHT on the last app of the first row (LEFT in a right-to-left language): the focus vanished. A focusable
    // view of this pager lying wholly outside the width of its row is not focusable while it lies there, and gets its
    // focusable state back as soon as it is in its row again (the people arrive) or leaves it (recycled).
    private void hideOffRow(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isFocusable() && outsideRow(child) && !mOffRow.containsKey(child)) {
                mOffRow.put(child, child.getFocusable());
                child.setFocusable(View.NOT_FOCUSABLE);
            } else if (child instanceof ViewGroup) {
                hideOffRow((ViewGroup) child);
            }
        }
    }

    /** a view laid out wholly outside the width of its row (its parent clips it away); never one not laid out yet */
    private static boolean outsideRow(View view) {
        ViewParent parent = view.getParent();
        if (!(parent instanceof View) || view.getWidth() <= 0) {
            return false;
        }
        View row = (View) parent;
        return view.getLeft() - row.getScrollX() >= row.getWidth() || view.getRight() - row.getScrollX() <= 0;
    }
}

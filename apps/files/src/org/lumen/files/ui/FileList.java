// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.lumen.files.R;
import org.lumen.ui.theme.Theme;

import java.util.List;

/**
 * The box with the rows of a place. Building the rows anew would drop the focus to the first view of the screen (the
 * Search pill), so the box keeps it meanwhile, with no ring of its own, and the new rows take it back.
 */
final class FileList {
    private final ScrollView mScroll;
    private final LinearLayout mRows;
    /** A place was picked: its rows take the focus once they are read. */
    private boolean mWaits;
    /** The row that had the focus last, by its name. */
    private String mLast;
    /** The list scrolls inside its own box: rows below it never run under the bottom line (the ring keeps its 8 px). */
    final FrameLayout view;

    FileList(Context c) {
        mScroll = new ScrollView(c);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setClipChildren(false);
        mScroll.setClipToPadding(false);
        mScroll.setDefaultFocusHighlightEnabled(false);
        int pad = Ui.px(Theme.Space.LIST_PAD);
        mScroll.setPadding(pad, pad, pad, pad);
        mRows = new LinearLayout(c);
        mRows.setOrientation(LinearLayout.VERTICAL);
        mRows.setClipChildren(false);
        mScroll.addView(mRows);
        view = new FrameLayout(c);
        view.setClipChildren(true);
        view.addView(mScroll, new FrameLayout.LayoutParams(-1, -1));
    }

    // ------------------------------------------------------------------ the focus

    /** The rows that come next take the focus, wherever it is. */
    void take() {
        mWaits = true;
    }

    boolean waits() {
        return mWaits;
    }

    /** The box itself keeps the focus until {@link #release}. */
    void hold() {
        mScroll.setFocusable(true);
        mScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        mScroll.requestFocus();
        mScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    /** The focus has gone to where it belongs. */
    void release() {
        mScroll.setFocusable(false);
    }

    /** Nothing has the focus but perhaps the box, which keeps it for somebody. */
    private boolean free() {
        View f = mRows.getRootView().findFocus();
        return f == null || f == mScroll;
    }

    boolean holds() {
        return mScroll.isFocused();
    }

    /** {@code f} has the focus now. */
    void passed(View f) {
        if (f.getTag(R.id.files_name) instanceof String && contains(f)) mLast = (String) f.getTag(R.id.files_name);
    }

    /** The name of the row that had the focus last, null for none. */
    String last() {
        return mLast;
    }

    /** The row that had the focus last, else the first one; null for none. */
    View back() {
        for (int i = 0; i < mRows.getChildCount(); i++) {
            View r = mRows.getChildAt(i);
            if (mLast != null && mLast.equals(r.getTag(R.id.files_name))) return r;
        }
        return first();
    }

    /** The first row that takes the focus, null for none. */
    View first() {
        return firstFocusable(mRows);
    }

    boolean contains(View v) {
        return Views.inside(v, mRows);
    }

    boolean isFirst(View row) {
        return row == first();
    }

    void later(Runnable r) {
        mScroll.post(r);
    }

    static View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i).isFocusable()) return g.getChildAt(i);
        return null;
    }

    // ------------------------------------------------------------------ the rows

    /**
     * New rows. The one named {@code focus} takes the focus, else the first one if the list had it. {@code loading}: more rows are on their
     * way; {@code covered}: a window lies over them and keeps the focus; without a row the focus goes to {@code strip}.
     */
    void show(List<View> rows, String focus, boolean loading, boolean covered, PlacesStrip strip) {
        boolean had = mWaits || mRows.findFocus() != null || free();
        if (had && !holds()) hold();
        mRows.removeAllViews();
        View want = null;
        for (View r : rows) {
            mRows.addView(r, place());
            if (focus != null && focus.equals(r.getTag(R.id.files_name))) want = r;
        }
        View target = want != null ? want : had ? first() : null;
        if (target != null && !covered) {
            target.requestFocus();
            release();
            if (!loading) mWaits = false;
            mScroll.post(() -> scrollTo(target));
        } else if (first() == null && !loading && free()) {
            View c = strip.active();
            if (c != null) c.requestFocus();
            release();
            mWaits = false;
        }
    }

    private static LinearLayout.LayoutParams place() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, Ui.px(76));
        l.bottomMargin = Ui.px(Theme.Space.TEXT_GAP_FILES_CARD);
        return l;
    }

    private void scrollTo(View v) {
        int y = v.getTop() - (mScroll.getHeight() - v.getHeight()) / 2;
        mScroll.scrollTo(0, Math.max(0, y));
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import org.lumen.projector.ui.ListChanges;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Ui;

import java.util.List;
import java.util.WeakHashMap;

/**
 * The rows of a page in {@code list}, in the popup and in All settings: one frame per row object, so a refresh keeps each row's focus and switch
 * state. Nobody else puts something into the list or takes it out.
 */
final class RowList {
    private final WeakHashMap<View, MenuRowFrame> map = new WeakHashMap<>();
    private final LinearLayout list;
    private final MenuRowFrame.Look look;
    private final ListChanges changes = new ListChanges();

    RowList(LinearLayout list, MenuRowFrame.Look look) {
        this.list = list;
        this.look = look;
    }

    MenuRowFrame of(Context c, View row) {
        MenuRowFrame f = map.get(row);
        if (f == null) {
            f = new MenuRowFrame(c, row, look);
            map.put(row, f);
        } else {
            f.bind();
        }
        return f;
    }

    /**
     * Fills the list with the frames of {@code rows}; a link row right after a radio list gets a divider, and so
     * does a line header (the stock line between two groups).
     */
    void fill(List<View> rows) { changes.run(() -> put(rows)); }

    void clear() { changes.run(list::removeAllViews); }

    /**
     * Every read of the projector fills the page on screen anew, and mostly only values are other ones. Rows that stand there already stay
     * attached then: taken out and put back they would lose the focus for a moment, and the menu would blink.
     */
    private boolean holds(List<View> rows) {
        if (list.getChildCount() != rows.size()) return false;
        for (int i = 0; i < rows.size(); i++)
            if (!(list.getChildAt(i) instanceof MenuRowFrame f) || f.row != rows.get(i)) return false;
        return true;
    }

    private void put(List<View> rows) {
        Context c = list.getContext();
        boolean stay = holds(rows);
        if (!stay) list.removeAllViews();
        MenuRowFrame.Kind prev = null;
        for (View v : rows) {
            MenuRowFrame f = of(c, v);
            f.setDivider(prev == MenuRowFrame.Kind.RADIO && f.kind == MenuRowFrame.Kind.NAV || f.isLine());
            if (!stay) add(f);
            if (v.getVisibility() != View.GONE) prev = f.kind;
        }
    }

    private void add(MenuRowFrame f) {
        if (f.getParent() instanceof ViewGroup) ((ViewGroup) f.getParent()).removeView(f);
        f.setTranslationX(0f);
        f.setAlpha(1f);
        list.addView(f, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Focus target of a list of frames: the row at {@code idx} when it can take focus, else the first one. */
    static View target(LinearLayout list, int idx) {
        if (idx >= 0 && idx < list.getChildCount()) {
            View c = list.getChildAt(idx);
            if (c instanceof MenuRowFrame && ((MenuRowFrame) c).isFocusableRow()) return ((MenuRowFrame) c).row;
        }
        for (int k = 0; k < list.getChildCount(); k++) {
            View c = list.getChildAt(k);
            if (c instanceof MenuRowFrame && ((MenuRowFrame) c).isFocusableRow()) return ((MenuRowFrame) c).row;
        }
        return null;
    }

    /** Rows of a new popup or list come in one after the other (260 ms, 22 ms apart, 8 px). */
    static void stagger(LinearLayout list, Context c, boolean right) {
        float dx = (right ? 1 : -1) * Ui.pxf(c, MenuLayout.ROW_SHIFT);
        int k = 0;
        for (int i = 0; i < list.getChildCount(); i++) {
            View r = list.getChildAt(i);
            if (r.getVisibility() != View.VISIBLE || r.getHeight() == 0 && r.getMeasuredHeight() == 0) continue;
            r.animate().cancel();
            r.setTranslationX(dx);
            r.setAlpha(0f);
            r.animate().translationX(0f).alpha(1f).setStartDelay(k++ * MenuLayout.ROW_STAGGER_MS)
                    .setDuration(MenuLayout.ROW_IN_MS).setInterpolator(Curves.EASE_OUT).start();
        }
    }
}

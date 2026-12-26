// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Ui;

import java.util.List;
import java.util.WeakHashMap;

/** The rows of a page in a list, in the popup and in All settings: one frame per row object, so a refresh keeps each row's focus and switch state. */
final class RowList {
    private final WeakHashMap<View, MenuRowFrame> map = new WeakHashMap<>();
    private final MenuRowFrame.Look look;

    RowList(MenuRowFrame.Look look) { this.look = look; }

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
     * Fills {@code list} with the frames of {@code rows}; a link row right after a radio list gets a divider, and so
     * does a line header (the stock line between two groups).
     */
    void fill(Context c, LinearLayout list, List<View> rows) {
        list.removeAllViews();
        int prev = -1;
        for (View v : rows) {
            MenuRowFrame f = of(c, v);
            if (f.getParent() instanceof ViewGroup) ((ViewGroup) f.getParent()).removeView(f);
            f.setDivider(prev == MenuRowFrame.RADIO && f.kind == MenuRowFrame.NAV || f.isLine());
            f.setTranslationX(0f);
            f.setAlpha(1f);
            list.addView(f, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            if (v.getVisibility() != View.GONE) prev = f.kind;
        }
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

    /** Rows of a new popup or list come in one after the other (prototype rowin: 260 ms, 22 ms apart, 8 px). */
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

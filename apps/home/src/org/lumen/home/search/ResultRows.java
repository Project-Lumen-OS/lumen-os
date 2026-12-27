// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.widget.FrameLayout;

import org.lumen.home.ui.RowView;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;
import org.lumen.ui.theme.Theme.Space;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/** The rows of tiles under the field: what a press on each tile does, which tile of a row has the focus, and where the rows stand so that it is seen. */
final class ResultRows {
    /** Gap between the rows, and the room under a row of results for the focused tile's two caption lines. */
    private static final int ROW_GAP = Space.ROW_GAP_HOME_ROW_GAP, CAPTION_H = 64;
    /** Design y of the first row, and the lowest that the focused one may reach. */
    private static final int TOP = 240, BOTTOM = 1000;

    private final FrameLayout box;
    private final IntConsumer clicked;
    private final List<RowView> rows = new ArrayList<>();
    private final List<List<Runnable>> presses = new ArrayList<>();
    /** The tile of each row that has the focus while the row has it. */
    private final List<Integer> at = new ArrayList<>();

    /** {@code clicked}: a mouse is on a tile of this row. */
    ResultRows(FrameLayout box, IntConsumer clicked) {
        this.box = box;
        this.clicked = clicked;
    }

    int size() { return rows.size(); }

    void clear() {
        box.removeAllViews();
        rows.clear();
        presses.clear();
        at.clear();
    }

    /** One more row, unless it is empty; each tile with what a press on it does. */
    void add(String title, String sub, Map<TileView, Runnable> row) {
        if (row.isEmpty()) return;
        List<TileView> tiles = new ArrayList<>(row.keySet());
        List<Runnable> press = new ArrayList<>(row.values());
        RowView rv = new RowView(box.getContext());
        rv.setTitle(title, sub);
        final int number = rows.size();
        for (int i = 0; i < tiles.size(); i++) {
            final int tile = i;
            tiles.get(i).setOnClickListener(v -> {
                at.set(number, tile);
                clicked.accept(number);
                press.get(tile).run();
            });
        }
        rv.setTiles(tiles);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.setMarginStart(Theme.px(Space.MARGIN));
        box.addView(rv, lp);
        rows.add(rv);
        presses.add(press);
        at.add(0);
    }

    /** The focus is on a tile of {@code row}, on none of them with -1 and less. */
    void focus(int row) {
        for (int r = 0; r < rows.size(); r++) {
            RowView rv = rows.get(r);
            int tile = at.get(r);
            for (int i = 0; i < rv.tiles().size(); i++) rv.tiles().get(i).setFocusedState(r == row && i == tile, true);
            rv.scrollTo(Math.max(0, Math.min(tile, rv.tiles().size() - rv.geometry().visible())), true);
        }
        place(row);
    }

    /** The tile beside it; false at the end of the row. */
    boolean move(int row, int by) {
        int to = at.get(row) + by;
        if (to < 0 || to >= rows.get(row).tiles().size()) return false;
        at.set(row, to);
        return true;
    }

    /** OK on the tile that has the focus. */
    void press(int row) { presses.get(row).get(at.get(row)).run(); }

    /** A row's height plus the gap; a row of results also keeps room for the focused tile's caption (title, app). */
    private float pitch(int r) {
        RowView rv = rows.get(r);
        boolean caption = !rv.tiles().isEmpty() && rv.tiles().get(0).kind == TileView.REC;
        return rv.designHeight() + ROW_GAP + (caption ? CAPTION_H : 0);
    }

    private void place(int focus) {
        float y = TOP, shift = 0;
        for (int r = 0; r < rows.size(); r++) {
            if (r == focus) shift = Math.min(0, BOTTOM - y - rows.get(r).designHeight());
            rows.get(r).animate().translationY(Theme.pxf(y)).setDuration(Theme.PAGE_SCROLL_MS).setInterpolator(Theme.EMPHASIZED).start();
            y += pitch(r);
        }
        box.animate().translationY(Theme.pxf(shift)).setDuration(Theme.PAGE_SCROLL_MS).setInterpolator(Theme.EMPHASIZED).start();
    }
}

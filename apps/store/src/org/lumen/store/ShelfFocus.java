// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

/**
 * Where the remote's arrows take the focus on the showcase (plain Java, host tested): the card grid of {@link #COLS}
 * columns, {@link #ROWS} rows on screen (more rows scroll by whole rows, the focused row always on screen), the tabs
 * above it. Directions are logical (START is the left in a left to right UI, the right in Arabic): the view turns the
 * key into one.
 */
final class ShelfFocus {
    static final int COLS = 3, ROWS = 3;

    /** A key's direction along the reading order. */
    enum Dir { START, END, UP, DOWN }

    /** {@link #move}: the focus leaves the grid upward, to the tabs. */
    static final int TABS = -1;

    private ShelfFocus() {}

    /**
     * The card the focus moves to from card {@code from} of {@code count}: along a row within it, up and down by a row;
     * DOWN from a row above a shorter last row lands on the last card; UP from the first row gives {@link #TABS}; at an
     * edge the focus stays.
     */
    static int move(int from, int count, Dir d) {
        if (count <= 0) return TABS;
        int at = Math.max(0, Math.min(count - 1, from));
        int col = at % COLS;
        switch (d) {
            case START:
                return col > 0 ? at - 1 : at;
            case END:
                return col < COLS - 1 && at + 1 < count ? at + 1 : at;
            case UP:
                return at >= COLS ? at - COLS : TABS;
            default:
                if (at + COLS < count) return at + COLS;
                return row(at) < row(count - 1) ? count - 1 : at;
        }
    }

    /** The row of card {@code i}. */
    static int row(int i) {
        return i / COLS;
    }

    /** Rows of a grid of {@code count} cards. */
    static int rows(int count) {
        return (count + COLS - 1) / COLS;
    }

    /**
     * The first row on screen once card {@code i} has the focus, from {@code top} before: unchanged while the card's
     * row shows, else the least scroll that shows it; never past the last full screen of rows.
     */
    static int top(int i, int top, int count) {
        int r = row(Math.max(0, i));
        int t = Math.min(top, r);                            // above the screen: scroll up to its row
        if (r >= t + ROWS) t = r - ROWS + 1;                 // below it: the least scroll down
        return Math.max(0, Math.min(t, Math.max(0, rows(count) - ROWS)));
    }

    /** The tab the focus moves to from tab {@code from} of {@code count} (START / END only; at an edge it stays). */
    static int tab(int from, int count, Dir d) {
        if (d == Dir.START) return Math.max(0, from - 1);
        if (d == Dir.END) return Math.min(count - 1, from + 1);
        return from;
    }

    /** The card DOWN from the tabs lands on: the one focused before when it still exists, else the first. */
    static int enter(int last, int count) {
        return last < count ? Math.max(0, last) : 0;
    }
}

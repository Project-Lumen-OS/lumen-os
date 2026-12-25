// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * One level of a {@link PagedPanel}: a title and an ordered list of row views (Row subclasses,
 * HeaderRow, TextRow or any light View). Build pages in code; a page may be rebuilt or edited
 * while shown (call {@link PagedPanel#refreshPage()} after adding/removing rows).
 */
public class Page {
    private CharSequence title;
    final ArrayList<View> rows = new ArrayList<>();
    private int focusIndex = -1;
    private Runnable onShown;
    private Runnable onHidden;
    private final ArrayList<Runnable> whenRead = new ArrayList<>();

    public Page(CharSequence title) {
        this.title = title;
    }

    public CharSequence getTitle() { return title; }

    public Page setTitle(CharSequence t) { title = t; return this; }

    /** Appends a row and returns it (fluent building). */
    public <T extends View> T add(T row) {
        rows.add(row);
        return row;
    }

    public void remove(View row) { rows.remove(row); }

    public void clear() { rows.clear(); focusIndex = -1; }

    public List<View> rows() { return rows; }

    /** Index of the row to focus first (default: first focusable). */
    public Page setInitialFocus(int index) { focusIndex = index; return this; }

    /** The row that has the focus when the page is shown, -1 for the first that can take it. */
    public int getInitialFocus() { return focusIndex; }

    /** Runs each time the page becomes visible (load values from the HAL here, async). */
    public Page setOnShown(Runnable r) { onShown = r; return this; }

    /** Runs {@code r} too each time the page becomes visible, after what {@link #setOnShown} gave (rows other modules put here). */
    public Page alsoOnShown(Runnable r) {
        Runnable first = onShown;
        onShown = first == null ? r : () -> { first.run(); r.run(); };
        return this;
    }

    /** Runs when the page is left (pop, push of a child, panel closed). */
    public Page setOnHidden(Runnable r) { onHidden = r; return this; }

    /** For the window that shows the page. */
    public void shown() { if (onShown != null) onShown.run(); }

    /**
     * Runs {@code r} once, when the rows next show a read of the device (a remote key that acts on a row needs its
     * value as the device has it now, not the one shown last time the page was open).
     */
    public void whenRead(Runnable r) { if (r != null) whenRead.add(r); }

    /** The page's builder applied a read to its rows (after each read): the waiters of {@link #whenRead} run. */
    public void valuesShown() {
        if (whenRead.isEmpty()) return;
        Runnable[] now = whenRead.toArray(new Runnable[0]);
        whenRead.clear();
        for (Runnable r : now) r.run();
    }

    /** For the window that showed it. */
    public void hidden() { if (onHidden != null) onHidden.run(); }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

/**
 * The changes of one list of rows, one after the other and never one inside another.
 *
 * <p>A row that leaves the window sends what the user chose on it last ({@link SliderRow}, {@link ChoiceRow}). The answer can be there at once, a
 * refusal for example, and draws the page anew: in the middle of the change that has just taken the row away. Android's ViewGroup does not
 * expect that. It leaves holes among its children, which crash the next drawing, or a row that already has a parent. So a change that comes
 * inside another one runs when that one is through, and of several the newest, as each fills the whole list. Main thread.
 */
public final class ListChanges {
    private boolean runs;
    private Runnable next;

    /** {@code change} now, or when the one that runs is through. */
    public void run(Runnable change) {
        next = change;
        if (runs) return;
        runs = true;
        try {
            while (next != null) {
                Runnable now = next;
                next = null;
                now.run();
            }
        } finally {
            runs = false;
            next = null;
        }
    }
}

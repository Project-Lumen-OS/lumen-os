// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

/** One step through the options of a {@link ChoiceRow}: where it ends, which arrow is full, when it goes round. Plain Java. */
final class ListStep {
    private ListStep() {}

    /**
     * The option after one step of {@code dir} (-1 towards the first, 1 towards the last; Row swaps LEFT and RIGHT in a
     * right to left language) from {@code index} of {@code count} options. A value that is none of the options (-1)
     * steps to the first. At an end a list that {@code wraps} (options with no order of their own: colour space,
     * picture mode, gamma presets; profile features without "ordered") goes round, past the last the first and before
     * the first the last; an ordered list (levels, numbers, on and off) stays, as stock.
     */
    static int next(int index, int count, int dir, boolean wraps) {
        if (count <= 0) return index;
        if (index < 0) return 0;
        int n = index + dir;
        if (n >= 0 && n < count) return n;
        return wraps ? (n + count) % count : index;
    }

    /** True when the row's arrow towards {@code dir} is drawn full (a key there changes the option), faint otherwise. */
    static boolean arrow(int index, int count, int dir, boolean wraps) { return index >= 0 && next(index, count, dir, wraps) != index; }

    /**
     * True when this press may go round: a list that wraps, on a fresh press; the repeats of a held key stop at the end
     * of the list, so holding RIGHT rests on the last option instead of spinning through the list.
     */
    static boolean round(boolean wraps, int repeatCount) { return wraps && repeatCount == 0; }
}

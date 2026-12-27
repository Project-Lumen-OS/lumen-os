// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import java.util.Comparator;
import java.util.List;

/** Row order: folders first, then the chosen order, ties by name. */
public final class Sorter {
    private Sorter() {}

    public static void sort(List<Entry> l, Sort by, Comparator<String> names) {
        Comparator<Entry> name = Comparator.comparing(e -> e.name, names), folders = Comparator.comparing(e -> !e.dir());
        Comparator<Entry> order = switch (by) {
            case NAME -> name;
            case DATE -> Comparator.comparingLong((Entry e) -> e.modified).reversed().thenComparing(name);
            case SIZE -> Comparator.comparingLong((Entry e) -> e.dir() ? 0 : e.size).reversed().thenComparing(name);
        };
        l.sort(folders.thenComparing(order));
    }

    /** Keeps the first {@code max} rows (each one is a view); returns how many were cut. */
    public static int cap(List<Entry> l, int max) {
        int cut = Math.max(0, l.size() - max);
        if (cut > 0) l.subList(max, l.size()).clear();
        return cut;
    }

    public static Sort next(Sort s) {
        Sort[] all = Sort.values();
        return all[(s.ordinal() + 1) % all.length];
    }
}

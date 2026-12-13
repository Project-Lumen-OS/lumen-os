// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import org.lumen.moduleapi.ModuleRows;

/**
 * What the menu row preview of a card shows (passport and page): the row (the installed module's own, else the rows the
 * catalog build names, else none), its control at its value (a switch, the choice among its options, the slider's
 * place, a screen's chevron) and the places the row may be pinned. Plain Java, host tested; MenuPreview draws it.
 */
final class RowPreview {
    private RowPreview() {}

    /** The row the preview shows: the first of the installed module's rows, else of the catalog build's; null when none. */
    static ModuleRows.Row row(ModuleRows installed, Catalog.Build build) {
        if (!installed.rows().isEmpty()) return installed.rows().get(0);
        if (build != null && !build.rows.rows().isEmpty()) return build.rows.rows().get(0);
        return null;
    }

    /**
     * True when the preview names {@code place} under the row: the row allows it (rows.tsv pin) and the unit's Lumen
     * Core serves module rows (its OP_INFO lists the rows capability), so the quick menu and the remote's keys take it.
     */
    static boolean pin(ModuleRows.Row r, ModuleRows.Pin place, boolean coreRows) {
        return coreRows && r != null && r.pinnable(place);
    }

    /** A choice's option at {@code value} (the row's default when it is none of them): its place among the options. */
    static int choice(ModuleRows.Row r, String value) {
        return r.tokens().indexOf(r.value(value));
    }

    /** A slider at {@code value} (the default when out of range): its knob's place on the track, 0 at MIN to 1 at MAX. */
    static float slider(ModuleRows.Row r, String value) {
        return (Integer.parseInt(r.value(value)) - r.min) / (float) (r.max - r.min);   // ModuleRows: MAX > MIN
    }
}

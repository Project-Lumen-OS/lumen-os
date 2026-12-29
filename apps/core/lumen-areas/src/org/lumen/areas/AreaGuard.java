// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.util.List;

/**
 * Every write to a partition is asked here before anything is opened. Allowed, and nothing else: the place of super that the update goes to, while the image is
 * written; the copies of the second table and the note in misc once the image was read back; the copies of the table that starts at last. The file on the other
 * partition is no write to a partition. Never vendor, never the rest of super, never boot, recovery or anything else of the maker.
 */
final class AreaGuard {
    enum Stage { IMAGE, BEFORE, SWITCH }

    private final long[] starts, before;
    private final int table;
    /** the pieces of super that the image goes to, empty when it goes to the other partition */
    private final List<Sectors> room;
    Stage stage = Stage.IMAGE;

    AreaGuard(Lp.Geometry g, List<Sectors> room) throws Lp.LpException {
        starts = Lp.slotOffsets(g, SpareTable.STARTS);
        before = Lp.slotOffsets(g, SpareTable.BEFORE);
        table = g.maxSize;
        this.room = room;
    }

    /** null when this write may be made now, else why not */
    String why(String partition, long off, long len) {
        if (off < 0 || len <= 0) return "odd write " + off + "+" + len;
        if (partition.equals(AreaNote.PARTITION))
            return off == AreaNote.OFFSET && len == AreaNote.SIZE && stage != Stage.IMAGE ? null : "misc: only the note, and only behind the image";
        if (!partition.equals(SpareTable.SUPER)) return partition + " is never written";
        if (stage == Stage.IMAGE)
            return room.stream().anyMatch(s -> off >= s.offsetBytes() && off + len <= s.offsetBytes() + s.bytes()) ? null : "super: not the place of the new system";
        if (len == table && (off == before[0] || off == before[1])) return null;
        return stage == Stage.SWITCH && len == table && (off == starts[0] || off == starts[1]) ? null : "super: no copy of a table that may be written now";
    }
}

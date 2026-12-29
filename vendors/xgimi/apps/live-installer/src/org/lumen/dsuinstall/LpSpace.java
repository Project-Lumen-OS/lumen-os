// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;

/** The space of super: what the tables take of it, and the free pieces between, each from an aligned sector on. */
final class LpSpace {
    /** a taken piece, the partition that has it, and the slot of the table that says so: {@link #PLANNED} for one that no table has yet */
    record Taken(Sectors at, String name, int slot) {
        String who() { return name + "@" + table(); }

        String table() { return slot == PLANNED ? "new" : Integer.toString(slot); }
    }

    static final int PLANNED = -1;

    /** whether the space of this partition in the table of this slot counts as free */
    interface Free { boolean is(int slot, Lp.Partition p); }

    private static final Comparator<Taken> IN_ORDER = Comparator.<Taken>comparingLong(t -> t.at().start()).thenComparingLong(t -> t.at().end());

    private final List<Taken> taken;
    private final Lp.BlockDevice device;
    private final long align;

    /** {@code align}: a free piece begins at a multiple of so many sectors */
    LpSpace(List<Taken> taken, Lp.BlockDevice device, long align) {
        this.taken = new ArrayList<>(taken);
        this.taken.sort(IN_ORDER);
        this.device = device;
        this.align = align;
    }

    /** Every linear extent that a copy of a table names, primary or backup, in the order of the tables. */
    static List<Taken> taken(byte[] head, Free free) throws Lp.LpException {
        List<Taken> out = new ArrayList<>();
        Lp.Geometry g = Lp.geometry(head);
        for (int slot = 0; slot < g.slotCount; slot++)
            for (boolean backup : new boolean[] {false, true}) {
                Lp.Metadata table = Lp.slotOrNull(head, slot, backup);
                if (table == null) continue;                                  // an empty or never-written copy: it names nothing
                for (Lp.Partition p : table.parts)
                    if (!free.is(slot, p))
                        for (Lp.Extent e : p.extents) if (e.targetType == 0) out.add(new Taken(e.sectors(), p.name, slot));
            }
        return out;
    }

    void take(Taken t) {
        taken.add(t);
        taken.sort(IN_ORDER);
    }

    private List<Sectors> free() {
        List<Sectors> out = new ArrayList<>();
        long at = device.firstLogicalSector;
        for (Taken t : taken) {
            piece(out, at, t.at().start());
            at = Math.max(at, t.at().end());
        }
        piece(out, at, device.size / Lp.SECTOR);
        return out;
    }

    private void piece(List<Sectors> out, long from, long end) {
        long start = (from + align - 1) / align * align;
        if (end > start) out.add(new Sectors(start, end - start));
    }

    /** so many sectors at the start of the first free piece that has room for them, null when none has */
    Sectors firstFit(long sectors) {
        for (Sectors s : free()) if (s.count() >= sectors) return new Sectors(s.start(), sectors);
        return null;
    }

    long freeBytes() {
        long sum = 0;
        for (Sectors s : free()) sum += s.bytes();
        return sum;
    }

    /**
     * Where super has no room, for the report of a refused plan: the free space, its largest piece, and every
     * extent that is taken, merged per range with the tables naming it ("vendor_a@0,1,2" = metadata slots 0, 1 and 2).
     * A refusal on a real unit is then readable from the report alone, without a second read of its super head.
     */
    String room() {
        long largest = free().stream().mapToLong(Sectors::bytes).max().orElse(0);
        Map<List<String>, TreeSet<String>> slots = new LinkedHashMap<>();
        for (Taken t : taken)
            slots.computeIfAbsent(List.of(t.name(), (t.at().offsetBytes() >> 20) + "-" + (t.at().end() * Lp.SECTOR >> 20)), k -> new TreeSet<>()).add(t.table());
        List<String> lines = new ArrayList<>();
        slots.forEach((where, tables) -> lines.add(where.get(0) + "@" + String.join(",", tables) + " " + where.get(1)));
        return (freeBytes() >> 20) + " MiB free, largest piece " + (largest >> 20) + " MiB of " + (device.size >> 20)
                + " MiB; taken (MiB from the start, metadata slots): " + String.join("; ", lines);
    }
}

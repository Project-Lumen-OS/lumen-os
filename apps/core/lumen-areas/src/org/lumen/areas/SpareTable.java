// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The table of super of a projector with one half. {@link #of} gives it {@code system} on another partition: liblp knows a table over several block devices, and
 * the first stage of Android 11 maps such a partition like any other. {@link #inSuper} brings {@code system} into super, and the other partition out of the
 * table, so that nothing holds it any more. Everything else stays word for word. It only reckons.
 */
public final class SpareTable {
    /** the partition that has the system, and that of the maker, in every table here */
    public static final String SYSTEM = "system", SUPER = "super";
    /** the table that starts, and the one that keeps the system before it */
    public static final int STARTS = 0, BEFORE = 1;
    /** the block of the file system that the pieces belong to. A file may lie anywhere behind the first one, which has the superblock */
    private static final int BLOCK = 4096;

    private SpareTable() {}

    /** what is wrong with the running table for this, null when nothing is */
    public static String refusal(Lp.Metadata running) {
        if (running.bdevs.size() != 1) return "expected one block device (super), found " + running.bdevs.size();
        Lp.Partition system = running.find(SYSTEM);
        if (system == null || system.extents.isEmpty()) return "the stock has no " + SYSTEM + " in its table";
        return null;
    }

    /** the bytes of the table in which system is the {@code bytes} at these places of the partition, one after the other */
    public static byte[] of(byte[] head, String partition, long partitionBytes, List<Sectors> at, long bytes) throws Lp.LpException {
        Lp.Metadata m = Lp.readSlot(head, STARTS, false);
        String why = refusal(m);
        if (why != null) throw new Lp.LpException(why);
        return with(m, partition, partitionBytes, at, bytes);
    }

    static byte[] with(Lp.Metadata m, String partition, long partitionBytes, List<Sectors> at, long bytes) throws Lp.LpException {
        long sum = 0;
        for (int i = 0; i < at.size(); i++) {
            Sectors s = at.get(i);
            if (s.count() <= 0 || s.start() < BLOCK / Lp.SECTOR || s.end() * Lp.SECTOR > partitionBytes) throw new Lp.LpException("a piece outside " + partition + ": " + s);
            for (Sectors other : at.subList(0, i)) if (s.overlaps(other)) throw new Lp.LpException("two pieces of " + partition + " overlap: " + other + ", " + s);
            sum += s.bytes();
        }
        if (sum != bytes) throw new Lp.LpException("the pieces of " + partition + " have " + sum + " bytes, the image has " + bytes);
        Lp.BlockDevice spare = new Lp.BlockDevice();
        spare.name = partition; spare.size = partitionBytes; spare.alignment = BLOCK;
        m.bdevs.add(spare);
        return system(m, at, m.bdevs.size() - 1);
    }

    /** The table in which system is this place of super. */
    static byte[] inSuper(Lp.Metadata m, Sectors at) throws Lp.LpException {
        for (Lp.Partition p : m.parts) for (Lp.Extent e : p.extents)
            if (!p.name.equals(SYSTEM) && (e.targetSource != 0 || e.sectors().overlaps(at))) throw new Lp.LpException(p.name + " is in the way of " + at);
        m.bdevs.subList(1, m.bdevs.size()).clear();
        return system(m, List.of(at), 0);
    }

    private static byte[] system(Lp.Metadata m, List<Sectors> at, int device) throws Lp.LpException {
        List<Lp.Extent> system = m.find(SYSTEM).extents;
        system.clear();
        for (Sectors s : at) system.add(new Lp.Extent(s.count(), 0, s.start(), device));
        byte[] blob = Lp.serialize(m);
        Lp.parse(blob, 0, blob.length);
        return blob;
    }

    /**
     * The first place of super for {@code bytes} that no partition but system has. On a projector where a file on another partition has the system this is where
     * the system of the maker lies or lay. Null when there is none.
     */
    static Sectors room(Lp.Metadata m, long bytes) {
        Lp.BlockDevice sup = m.bdevs.get(0);
        long need = (bytes + Lp.SECTOR - 1) / Lp.SECTOR, from = sup.firstLogicalSector, step = Math.max(sup.alignment / Lp.SECTOR, BLOCK / Lp.SECTOR);
        List<Sectors> taken = new ArrayList<>();
        for (Lp.Partition p : m.parts) for (Lp.Extent e : p.extents) if (!p.name.equals(SYSTEM) && e.targetSource == 0 && e.targetType == 0) taken.add(e.sectors());
        taken.sort(Comparator.comparingLong(Sectors::start));
        taken.add(new Sectors(sup.size / Lp.SECTOR, 1));
        for (Sectors t : taken) {
            if (t.start() - from >= need) return new Sectors(from, need);
            from = Math.max(from, (t.end() + step - 1) / step * step);
        }
        return null;
    }
}

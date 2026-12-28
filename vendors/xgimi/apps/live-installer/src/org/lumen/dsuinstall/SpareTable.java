// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.List;

/**
 * The table of super with {@code system} on another partition: liblp knows a table over several block devices, and the first stage of Android 11 maps
 * such a partition like any other. Everything else stays word for word. It only reckons.
 */
final class SpareTable {
    /** the block of the file system that the pieces belong to. A file may lie anywhere behind the first one, which has the superblock */
    private static final int BLOCK = 4096;

    private SpareTable() {}

    /** what is wrong with the running table for this, null when nothing is */
    static String refusal(Lp.Metadata running) {
        if (running.bdevs.size() != 1) return "expected one block device (super), found " + running.bdevs.size();
        Lp.Partition system = running.find(Profile.SYSTEM);
        if (system == null || system.extents.isEmpty()) return "the stock has no " + Profile.SYSTEM + " in its table";
        return null;
    }

    /** the bytes of the table in which system is the {@code bytes} at these places of the partition, one after the other */
    static byte[] of(byte[] head, String partition, long partitionBytes, List<Sectors> at, long bytes) throws Lp.LpException {
        Lp.Metadata m = Lp.readSlot(head, Spare.TABLE, false);
        String why = refusal(m);
        if (why != null) throw new Lp.LpException(why);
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
        List<Lp.Extent> system = m.find(Profile.SYSTEM).extents;
        system.clear();
        for (Sectors s : at) system.add(new Lp.Extent(s.count(), 0, s.start(), m.bdevs.size() - 1));
        byte[] blob = Lp.serialize(m);
        Lp.parse(blob, 0, blob.length);
        return blob;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

/** The begin of super for the host tests. */
public final class SuperHead {
    private SuperHead() {}

    /** geometry twice + every metadata copy = md */
    public static byte[] of(Lp.Metadata md, int slots, int max, int block) throws Lp.LpException {
        byte[] g = new byte[Lp.GEOM_SIZE];
        Bin.put32le(g, 0, Lp.GEOMETRY_MAGIC); Bin.put32le(g, 4, Lp.GEOM_SIZE);
        Bin.put32le(g, 40, max); Bin.put32le(g, 44, slots); Bin.put32le(g, 48, block);
        System.arraycopy(Bin.sha256(g), 0, g, 8, 32);
        Lp.Geometry geo = new Lp.Geometry();
        geo.maxSize = max; geo.slotCount = slots; geo.blockSize = block;
        byte[] head = new byte[(int) Lp.metadataAreaBytes(geo)];
        System.arraycopy(g, 0, head, Lp.RESERVED, g.length);
        System.arraycopy(g, 0, head, Lp.RESERVED + Lp.GEOMETRY_SIZE, g.length);
        byte[] blob = Lp.serialize(md);
        for (int s = 0; s < slots; s++) for (long off : Lp.slotOffsets(geo, s)) System.arraycopy(blob, 0, head, (int) off, blob.length);
        return head;
    }

    public static Lp.Partition part(String name, String group, long start, long sectors) {
        Lp.Partition p = new Lp.Partition();
        p.name = name; p.group = group; p.attributes = Lp.ATTR_READONLY;
        if (sectors > 0) p.extents.add(new Lp.Extent(sectors, 0, start, 0));
        return p;
    }
}

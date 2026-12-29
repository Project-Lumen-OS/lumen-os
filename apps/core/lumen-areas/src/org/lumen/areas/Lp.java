// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * LP metadata (liblp metadata_format.h v10.x) of super: geometry + per-slot tables in its first MiB. The same
 * tables as those of the first prototype, which reproduced all six metadata copies of the HB and
 * X50 stock super byte for byte; LpTest holds this class to its answers, RealStockTest to the same bytes.
 * What the new table of a slot is say LpPlan of the installer and {@link SpareTable}.
 */
public final class Lp {
    private Lp() {}

    public static final int RESERVED = 4096, GEOMETRY_SIZE = 4096, SECTOR = 512;
    public static final long GEOMETRY_MAGIC = 0x616C4467L, HEADER_MAGIC = 0x414C5030L;
    /** LP_PARTITION_ATTR_*: NONE, READONLY, and UPDATED (written by an update into its target slot) */
    public static final int ATTR_NONE = 0, ATTR_READONLY = 1, ATTR_UPDATED = 4;
    public static final long HEADER_FLAG_VIRTUAL_AB = 1;
    public static final int GEOM_SIZE = 52, HDR_V10_0 = 128;
    /** the four tables behind a header, in this order: partitions, extents, groups, block devices */
    private static final int PARTS = 0, EXTENTS = 1, GROUPS = 2, DEVICES = 3;
    /** the bytes of an entry of each */
    private static final int[] ENTRY = {52, 24, 48, 64};

    public static final class LpException extends Exception {
        public LpException(String m) { super(m); }
    }

    public static final class Geometry {
        public int maxSize, slotCount, blockSize;
    }

    public static final class Extent {
        public long numSectors, targetData;
        public int targetType, targetSource;

        public Extent(long n, int type, long data, int src) { numSectors = n; targetType = type; targetData = data; targetSource = src; }

        /** this piece of super as it is */
        public static Extent linear(Sectors s) { return new Extent(s.count(), 0, s.start(), 0); }

        public Extent copy() { return new Extent(numSectors, targetType, targetData, targetSource); }

        public Sectors sectors() { return new Sectors(targetData, numSectors); }
    }

    public static final class Partition {
        public String name, group;
        public int attributes;
        public List<Extent> extents = new ArrayList<>();

        public long bytes() {
            long s = 0;
            for (Extent e : extents) s += e.numSectors;
            return s * SECTOR;
        }

        /** its pieces of super, as device-mapper is told them */
        public List<Sectors> sectors() { return extents.stream().map(Extent::sectors).toList(); }
    }

    public static final class Group {
        public String name;
        public int flags;
        public long maxSize;

        /** the same group under this name */
        public Group as(String other) {
            Group g = new Group();
            g.name = other; g.flags = flags; g.maxSize = maxSize;
            return g;
        }
    }

    public static final class BlockDevice {
        public long firstLogicalSector, size;
        public int alignment, alignmentOffset, flags;
        public String name;
    }

    public static final class Metadata {
        public int major, minor, headerSize;
        public long flags;
        public byte[] rawHeader;
        public List<Partition> parts = new ArrayList<>();
        public List<Group> groups = new ArrayList<>();
        public List<BlockDevice> bdevs = new ArrayList<>();
        public String sha256;     // of header + tables, as liblp writes them

        public Partition find(String name) {
            for (Partition p : parts) if (p.name.equals(name)) return p;
            return null;
        }

        public Group group(String name) {
            for (Group g : groups) if (g.name.equals(name)) return g;
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------- reading

    public static Geometry geometry(byte[] head) throws LpException {
        if (head.length < RESERVED + GEOM_SIZE) throw new LpException("super head too short");
        long magic = Bin.u32le(head, RESERVED);
        if (magic != GEOMETRY_MAGIC) throw new LpException(String.format("no LP geometry (magic 0x%08x)", magic));
        int structSize = (int) Bin.u32le(head, RESERVED + 4);
        if (structSize < GEOM_SIZE || structSize > GEOMETRY_SIZE) throw new LpException("bad geometry size " + structSize);
        byte[] g = Bin.slice(head, RESERVED, structSize);
        byte[] want = Bin.slice(g, 8, 32);
        Arrays.fill(g, 8, 40, (byte) 0);
        if (!Arrays.equals(Bin.sha256(g), want)) throw new LpException("geometry checksum mismatch");
        Geometry r = new Geometry();
        r.maxSize = (int) Bin.u32le(head, RESERVED + 40);
        r.slotCount = (int) Bin.u32le(head, RESERVED + 44);
        r.blockSize = (int) Bin.u32le(head, RESERVED + 48);
        if (r.maxSize <= 0 || r.maxSize % SECTOR != 0 || r.slotCount < 1 || r.slotCount > 3) throw new LpException("odd geometry");
        return r;
    }

    /** {primary, backup} byte offsets of metadata slot {@code slot} inside super. */
    public static long[] slotOffsets(Geometry g, int slot) throws LpException {
        if (slot < 0 || slot >= g.slotCount) throw new LpException("slot " + slot + " not in 0.." + (g.slotCount - 1));
        long base = RESERVED + 2L * GEOMETRY_SIZE;
        return new long[] {base + (long) slot * g.maxSize, base + (long) g.slotCount * g.maxSize + (long) slot * g.maxSize};
    }

    /** Bytes of super that hold geometry and every metadata copy (what a backup must keep). */
    public static long metadataAreaBytes(Geometry g) {
        return RESERVED + 2L * GEOMETRY_SIZE + 2L * g.slotCount * g.maxSize;
    }

    public static Metadata parse(byte[] blob, int off, int avail) throws LpException {
        Metadata m = new Metadata();
        byte[] header = header(blob, off, avail);
        m.rawHeader = header;
        m.major = Bin.u16le(header, 4); m.minor = Bin.u16le(header, 6); m.headerSize = header.length;
        m.flags = header.length >= 132 ? Bin.u32le(header, 128) : 0;
        long size = Bin.u32le(header, 44);
        if (size > avail - header.length) throw new LpException("tables outside the metadata area");
        byte[] t = Bin.slice(blob, off + header.length, (int) size);
        if (!Arrays.equals(Bin.sha256(t), Bin.slice(header, 48, 32))) throw new LpException("tables checksum mismatch");
        int[][] entries = new int[ENTRY.length][];
        for (int i = 0; i < ENTRY.length; i++) entries[i] = entries(header, i, t.length);

        List<Extent> extents = new ArrayList<>();
        for (int o : entries[EXTENTS])
            extents.add(new Extent(Bin.u64le(t, o), (int) Bin.u32le(t, o + 8), Bin.u64le(t, o + 12), (int) Bin.u32le(t, o + 20)));
        for (int o : entries[GROUPS]) {
            Group g = new Group();
            g.name = Bin.cstr(t, o, 36); g.flags = (int) Bin.u32le(t, o + 36); g.maxSize = Bin.u64le(t, o + 40);
            m.groups.add(g);
        }
        for (int o : entries[PARTS]) {
            Partition p = new Partition();
            p.name = Bin.cstr(t, o, 36);
            p.attributes = (int) Bin.u32le(t, o + 36);
            int first = (int) Bin.u32le(t, o + 40), num = (int) Bin.u32le(t, o + 44), group = (int) Bin.u32le(t, o + 48);
            if (first < 0 || num < 0 || first + num > extents.size() || group < 0 || group >= m.groups.size()) throw new LpException("bad partition entry " + p.name);
            for (Extent e : extents.subList(first, first + num)) p.extents.add(e.copy());
            p.group = m.groups.get(group).name;
            m.parts.add(p);
        }
        for (int o : entries[DEVICES]) {
            BlockDevice b = new BlockDevice();
            b.firstLogicalSector = Bin.u64le(t, o); b.alignment = (int) Bin.u32le(t, o + 8);
            b.alignmentOffset = (int) Bin.u32le(t, o + 12); b.size = Bin.u64le(t, o + 16);
            b.name = Bin.cstr(t, o + 24, 36); b.flags = (int) Bin.u32le(t, o + 60);
            m.bdevs.add(b);
        }
        m.sha256 = Bin.hex(Bin.sha256(Bin.join(header, t)));
        return m;
    }

    /** the header there, with its magic, a version that we know and its own checksum */
    private static byte[] header(byte[] blob, int off, int avail) throws LpException {
        if (avail < HDR_V10_0) throw new LpException("short metadata");
        long magic = Bin.u32le(blob, off);
        if (magic != HEADER_MAGIC) throw new LpException(String.format("bad metadata header magic 0x%08x", magic));
        int major = Bin.u16le(blob, off + 4), size = (int) Bin.u32le(blob, off + 8);
        if (major != 10) throw new LpException("unsupported LP version " + major + "." + Bin.u16le(blob, off + 6));
        if (size < HDR_V10_0 || size > avail) throw new LpException("bad header size " + size);
        byte[] header = Bin.slice(blob, off, size), unsigned = header.clone();
        Arrays.fill(unsigned, 12, 44, (byte) 0);
        if (!Arrays.equals(Bin.sha256(unsigned), Bin.slice(header, 12, 32))) throw new LpException("header checksum mismatch");
        return header;
    }

    /** where each entry of a table begins in the {@code size} bytes behind the header */
    private static int[] entries(byte[] header, int table, int size) throws LpException {
        int o = 80 + 12 * table, start = (int) Bin.u32le(header, o), count = (int) Bin.u32le(header, o + 4), entry = (int) Bin.u32le(header, o + 8);
        if (entry != ENTRY[table]) throw new LpException("table " + table + " entry size " + entry + " != " + ENTRY[table]);
        if (start < 0 || count < 0 || start + (long) count * entry > size) throw new LpException("table " + table + " outside tables");
        int[] at = new int[count];
        for (int i = 0; i < count; i++) at[i] = start + i * entry;
        return at;
    }

    public static Metadata readSlot(byte[] head, int slot, boolean backup) throws LpException {
        Geometry g = geometry(head);
        long off = slotOffsets(g, slot)[backup ? 1 : 0];
        if (off + g.maxSize > head.length) throw new LpException("super head too short for slot " + slot);
        return parse(head, (int) off, g.maxSize);
    }

    /** a metadata copy, or null when it does not parse (an empty or never-written copy) */
    public static Metadata slotOrNull(byte[] head, int slot, boolean backup) {
        try {
            return readSlot(head, slot, backup);
        } catch (LpException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------- writing

    private static void name36(byte[] t, int o, String s) throws LpException {
        byte[] n = s.getBytes(StandardCharsets.US_ASCII);
        if (n.length > 35) throw new LpException("name too long: " + s);
        System.arraycopy(n, 0, t, o, n.length);
    }

    /** Serialize like liblp's SerializeMetadata: partitions, extents, groups, block devices; fresh checksums. */
    public static byte[] serialize(Metadata m) throws LpException {
        int extents = 0;
        for (Partition p : m.parts) extents += p.extents.size();
        int[] count = {m.parts.size(), extents, m.groups.size(), m.bdevs.size()}, start = new int[ENTRY.length];
        int size = 0;
        for (int i = 0; i < ENTRY.length; i++) {
            start[i] = size;
            size += count[i] * ENTRY[i];
        }
        byte[] t = new byte[size];
        Map<String, Integer> groups = new HashMap<>();
        int o = start[GROUPS];
        for (int i = 0; i < m.groups.size(); i++) {
            Group g = m.groups.get(i);
            groups.put(g.name, i);
            name36(t, o, g.name); Bin.put32le(t, o + 36, g.flags); Bin.put64le(t, o + 40, g.maxSize);
            o += ENTRY[GROUPS];
        }
        o = start[PARTS];
        int written = 0;
        for (Partition p : m.parts) {
            Integer group = groups.get(p.group);
            if (group == null) throw new LpException("partition " + p.name + " names a missing group " + p.group);
            name36(t, o, p.name);
            Bin.put32le(t, o + 36, p.attributes);
            Bin.put32le(t, o + 40, written);   // liblp: extents written so far, also for 0-extent partitions
            Bin.put32le(t, o + 44, p.extents.size());
            Bin.put32le(t, o + 48, group);
            o += ENTRY[PARTS];
            for (Extent e : p.extents) {
                int q = start[EXTENTS] + written++ * ENTRY[EXTENTS];
                Bin.put64le(t, q, e.numSectors); Bin.put32le(t, q + 8, e.targetType);
                Bin.put64le(t, q + 12, e.targetData); Bin.put32le(t, q + 20, e.targetSource);
            }
        }
        o = start[DEVICES];
        for (BlockDevice b : m.bdevs) {
            Bin.put64le(t, o, b.firstLogicalSector); Bin.put32le(t, o + 8, b.alignment);
            Bin.put32le(t, o + 12, b.alignmentOffset); Bin.put64le(t, o + 16, b.size);
            name36(t, o + 24, b.name); Bin.put32le(t, o + 60, b.flags);
            o += ENTRY[DEVICES];
        }
        byte[] h = m.rawHeader.clone();
        if (h.length != m.headerSize) throw new LpException("raw header size mismatch");
        Bin.put32le(h, 0, HEADER_MAGIC); Bin.put16le(h, 4, m.major); Bin.put16le(h, 6, m.minor); Bin.put32le(h, 8, m.headerSize);
        Arrays.fill(h, 12, 44, (byte) 0);
        Bin.put32le(h, 44, t.length);
        System.arraycopy(Bin.sha256(t), 0, h, 48, 32);
        for (int i = 0; i < ENTRY.length; i++) {
            Bin.put32le(h, 80 + 12 * i, start[i]); Bin.put32le(h, 84 + 12 * i, count[i]); Bin.put32le(h, 88 + 12 * i, ENTRY[i]);
        }
        if (m.headerSize >= 132) Bin.put32le(h, 128, m.flags);
        System.arraycopy(Bin.sha256(h), 0, h, 12, 32);
        return Bin.join(h, t);
    }

    public static int slotIndex(String suffix) throws LpException {
        if ("_a".equals(suffix)) return 0;
        if ("_b".equals(suffix)) return 1;
        throw new LpException("bad slot suffix " + suffix);
    }
}

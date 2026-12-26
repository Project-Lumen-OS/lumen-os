// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * LP metadata (liblp metadata_format.h v10.x) of super: geometry + per-slot tables in its first MiB. The same
 * tables as those of the first prototype, which reproduced all six metadata copies of the HB and
 * X50 stock super byte for byte; LpTest holds this class to its answers, RealStockTest to the same bytes.
 *
 * The installer only ever writes the INACTIVE slot's table ({@link #planInactive}); the running slot's table is
 * read, hashed and never changed.
 */
public final class Lp {
    private Lp() {}

    public static final int RESERVED = 4096, GEOMETRY_SIZE = 4096, SECTOR = 512;
    public static final long GEOMETRY_MAGIC = 0x616C4467L, HEADER_MAGIC = 0x414C5030L;
    /** LP_PARTITION_ATTR_*: NONE, READONLY, and UPDATED (written by an update into its target slot) */
    public static final int ATTR_NONE = 0, ATTR_READONLY = 1, ATTR_UPDATED = 4;
    public static final long HEADER_FLAG_VIRTUAL_AB = 1;
    static final int GEOM_SIZE = 52, HDR_V10_0 = 128, PART = 52, EXT = 24, GROUP = 48, BDEV = 64;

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

        Extent copy() { return new Extent(numSectors, targetType, targetData, targetSource); }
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
    }

    public static final class Group {
        public String name;
        public int flags;
        public long maxSize;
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
        if (avail < HDR_V10_0) throw new LpException("short metadata");
        if (Bin.u32le(blob, off) != HEADER_MAGIC) throw new LpException(String.format("bad metadata header magic 0x%08x", Bin.u32le(blob, off)));
        int major = Bin.u16le(blob, off + 4), minor = Bin.u16le(blob, off + 6);
        int headerSize = (int) Bin.u32le(blob, off + 8);
        if (major != 10) throw new LpException("unsupported LP version " + major + "." + minor);
        if (headerSize < HDR_V10_0 || headerSize > avail) throw new LpException("bad header size " + headerSize);
        byte[] header = Bin.slice(blob, off, headerSize);
        byte[] hsum = Bin.slice(header, 12, 32);
        byte[] z = header.clone();
        Arrays.fill(z, 12, 44, (byte) 0);
        if (!Arrays.equals(Bin.sha256(z), hsum)) throw new LpException("header checksum mismatch");
        long tablesSize = Bin.u32le(header, 44);
        if (tablesSize > avail - headerSize) throw new LpException("tables outside the metadata area");
        byte[] tables = Bin.slice(blob, off + headerSize, (int) tablesSize);
        if (!Arrays.equals(Bin.sha256(tables), Bin.slice(header, 48, 32))) throw new LpException("tables checksum mismatch");
        Metadata m = new Metadata();
        m.major = major; m.minor = minor; m.headerSize = headerSize; m.rawHeader = header;
        m.flags = headerSize >= 132 ? Bin.u32le(header, 128) : 0;
        int[] d = new int[12];
        for (int i = 0; i < 12; i++) d[i] = (int) Bin.u32le(header, 80 + 4 * i);
        int[] esz = {PART, EXT, GROUP, BDEV};
        for (int t = 0; t < 4; t++) {
            if (d[3 * t + 2] != esz[t]) throw new LpException("table " + t + " entry size " + d[3 * t + 2] + " != " + esz[t]);
            if ((long) d[3 * t] + (long) d[3 * t + 1] * esz[t] > tables.length) throw new LpException("table " + t + " outside tables");
        }
        List<Extent> exts = new ArrayList<>();
        for (int k = 0; k < d[4]; k++) {
            int o = d[3] + k * EXT;
            exts.add(new Extent(Bin.u64le(tables, o), (int) Bin.u32le(tables, o + 8), Bin.u64le(tables, o + 12), (int) Bin.u32le(tables, o + 20)));
        }
        for (int k = 0; k < d[7]; k++) {
            int o = d[6] + k * GROUP;
            Group g = new Group();
            g.name = Bin.cstr(tables, o, 36); g.flags = (int) Bin.u32le(tables, o + 36); g.maxSize = Bin.u64le(tables, o + 40);
            m.groups.add(g);
        }
        for (int k = 0; k < d[1]; k++) {
            int o = d[0] + k * PART;
            Partition p = new Partition();
            p.name = Bin.cstr(tables, o, 36);
            p.attributes = (int) Bin.u32le(tables, o + 36);
            int first = (int) Bin.u32le(tables, o + 40), num = (int) Bin.u32le(tables, o + 44), gi = (int) Bin.u32le(tables, o + 48);
            if (first < 0 || num < 0 || first + num > exts.size() || gi < 0 || gi >= m.groups.size()) throw new LpException("bad partition entry " + p.name);
            for (int e = first; e < first + num; e++) p.extents.add(exts.get(e).copy());
            p.group = m.groups.get(gi).name;
            m.parts.add(p);
        }
        for (int k = 0; k < d[10]; k++) {
            int o = d[9] + k * BDEV;
            BlockDevice b = new BlockDevice();
            b.firstLogicalSector = Bin.u64le(tables, o); b.alignment = (int) Bin.u32le(tables, o + 8);
            b.alignmentOffset = (int) Bin.u32le(tables, o + 12); b.size = Bin.u64le(tables, o + 16);
            b.name = Bin.cstr(tables, o + 24, 36); b.flags = (int) Bin.u32le(tables, o + 60);
            m.bdevs.add(b);
        }
        byte[] all = new byte[headerSize + tables.length];
        System.arraycopy(header, 0, all, 0, headerSize);
        System.arraycopy(tables, 0, all, headerSize, tables.length);
        m.sha256 = Bin.hex(Bin.sha256(all));
        return m;
    }

    public static Metadata readSlot(byte[] head, int slot, boolean backup) throws LpException {
        Geometry g = geometry(head);
        long off = slotOffsets(g, slot)[backup ? 1 : 0];
        if (off + g.maxSize > head.length) throw new LpException("super head too short for slot " + slot);
        return parse(head, (int) off, g.maxSize);
    }

    // ------------------------------------------------------------------------------------------- writing

    private static void name36(byte[] t, int o, String s) throws LpException {
        byte[] n = s.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        if (n.length > 35) throw new LpException("name too long: " + s);
        System.arraycopy(n, 0, t, o, n.length);
    }

    /** Serialize like liblp's SerializeMetadata: partitions, extents, groups, block devices; fresh checksums. */
    public static byte[] serialize(Metadata m) throws LpException {
        Map<String, Integer> gi = new LinkedHashMap<>();
        for (int i = 0; i < m.groups.size(); i++) gi.put(m.groups.get(i).name, i);
        int ne = 0;
        for (Partition p : m.parts) ne += p.extents.size();
        int pOff = 0, eOff = m.parts.size() * PART, gOff = eOff + ne * EXT, bOff = gOff + m.groups.size() * GROUP;
        byte[] t = new byte[bOff + m.bdevs.size() * BDEV];
        int ecount = 0;
        for (int i = 0; i < m.parts.size(); i++) {
            Partition p = m.parts.get(i);
            Integer g = gi.get(p.group);
            if (g == null) throw new LpException("partition " + p.name + " names a missing group " + p.group);
            int o = pOff + i * PART;
            name36(t, o, p.name);
            Bin.put32le(t, o + 36, p.attributes);
            Bin.put32le(t, o + 40, ecount);   // liblp: extents written so far, also for 0-extent partitions
            Bin.put32le(t, o + 44, p.extents.size());
            Bin.put32le(t, o + 48, g);
            for (Extent e : p.extents) {
                int q = eOff + ecount * EXT;
                Bin.put64le(t, q, e.numSectors); Bin.put32le(t, q + 8, e.targetType);
                Bin.put64le(t, q + 12, e.targetData); Bin.put32le(t, q + 20, e.targetSource);
                ecount++;
            }
        }
        for (int i = 0; i < m.groups.size(); i++) {
            Group g = m.groups.get(i);
            int o = gOff + i * GROUP;
            name36(t, o, g.name); Bin.put32le(t, o + 36, g.flags); Bin.put64le(t, o + 40, g.maxSize);
        }
        for (int i = 0; i < m.bdevs.size(); i++) {
            BlockDevice b = m.bdevs.get(i);
            int o = bOff + i * BDEV;
            Bin.put64le(t, o, b.firstLogicalSector); Bin.put32le(t, o + 8, b.alignment);
            Bin.put32le(t, o + 12, b.alignmentOffset); Bin.put64le(t, o + 16, b.size);
            name36(t, o + 24, b.name); Bin.put32le(t, o + 60, b.flags);
        }
        byte[] h = m.rawHeader.clone();
        if (h.length != m.headerSize) throw new LpException("raw header size mismatch");
        Bin.put32le(h, 0, HEADER_MAGIC); Bin.put16le(h, 4, m.major); Bin.put16le(h, 6, m.minor); Bin.put32le(h, 8, m.headerSize);
        Arrays.fill(h, 12, 44, (byte) 0);
        Bin.put32le(h, 44, t.length);
        System.arraycopy(Bin.sha256(t), 0, h, 48, 32);
        int[] desc = {pOff, m.parts.size(), PART, eOff, ne, EXT, gOff, m.groups.size(), GROUP, bOff, m.bdevs.size(), BDEV};
        for (int i = 0; i < 12; i++) Bin.put32le(h, 80 + 4 * i, desc[i]);
        if (m.headerSize >= 132) Bin.put32le(h, 128, m.flags);
        System.arraycopy(Bin.sha256(h), 0, h, 12, 32);
        byte[] out = new byte[h.length + t.length];
        System.arraycopy(h, 0, out, 0, h.length);
        System.arraycopy(t, 0, out, h.length, t.length);
        return out;
    }

    // ------------------------------------------------------------------------------------------- planning

    /** What the inactive slot's table must hold. Names are base names (no slot suffix). */
    public static final class Spec {
        public String sourceSuffix = "_a", targetSuffix = "_b";
        /** partitions that get NEW extents in free space, with their size in bytes (rounded up to a block) */
        public LinkedHashMap<String, Long> fresh = new LinkedHashMap<>();
        /** source partitions whose read-only extents the target shares (vendor, and on the HB product/system_ext) */
        public Set<String> share = new java.util.TreeSet<>();
        /** source partitions the target leaves out (the Z9X way drops XGIMI's product/system_ext) */
        public Set<String> drop = new java.util.TreeSet<>();
        /**
         * COW partitions of a FINISHED stock update in the source table (full names, e.g. system_b-cow), proven stale by
         * Snapshots.clearable: left out of the new table with their "cow" group, and their extents in the source
         * slot's own copies count as free, as libsnapshot / update_engine treat them when the next update is prepared.
         * Empty (always, unless proven): any -cow in the source table stops the plan.
         */
        public Set<String> staleCow = new java.util.TreeSet<>();
        /**
         * COW partitions of the same finished update history in the TARGET slot's old table (an earlier update into
         * slot t), not mapped: with no update in use (Snapshots.doubt) no table's COW partition is either, so their extents in the target
         * slot's own copies count as free too (Android ignores that old table entirely).
         */
        public Set<String> staleOld = new java.util.TreeSet<>();
    }

    public static final class Placement {
        public final String name;
        public final long startSector, numSectors;

        Placement(String n, long s, long k) { name = n; startSector = s; numSectors = k; }

        public long offsetBytes() { return startSector * SECTOR; }

        public long bytes() { return numSectors * SECTOR; }
    }

    public static final class Plan {
        public int sourceSlot, targetSlot;
        public String sourceTableSha256, currentTargetTableSha256, newTableSha256;
        public long primaryOffset, backupOffset;
        public int metadataMaxSize;
        public byte[] blob;
        public Map<String, Placement> placed = new LinkedHashMap<>();   // target partition name -> extent
        public List<String> shared = new ArrayList<>(), dropped = new ArrayList<>();
        /** stale COW partitions of the source table left out of the new one (Spec.staleCow), in source table order */
        public List<String> cleared = new ArrayList<>();
        /** COW partitions of the target slot's old table whose space counted as free (Spec.staleOld) */
        public List<String> ignoredOld = new ArrayList<>();
        /**
         * partitions of the target slot's old table ("name@slot") that only that table names and whose
         * space the plan reuses, because the layout no other table names had no room: an earlier install into slot t
         * that never started, or an earlier stock build there. Empty when the plan fits without them.
         */
        public List<String> reusedOld = new ArrayList<>();
        /** free space counting the stale COW extents as free / as taken (equal when nothing is cleared) */
        public long freeBytesBefore, freeBytesKept;
        public Metadata table;
    }

    static final class Range {
        final long a, b;
        final String who;

        Range(long a, long b, String w) { this.a = a; this.b = b; who = w; }
    }

    /** Every linear extent named by any metadata copy (primary and backup) that parses: never placed over. */
    static List<Range> busy(byte[] head, Geometry g) { return busy(head, g, -1, java.util.Collections.emptySet(), -1, java.util.Collections.emptySet()); }

    /**
     * {@link #busy(byte[], Geometry)}, except the extents of the proven-stale COW partitions {@code stale} (group "cow")
     * in the two copies of metadata slot {@code staleSlot} (the running stock table): libsnapshot's
     * UnmapAndDeleteCowPartition removes exactly those from its view of the running table before it looks for free
     * space. With them, the COW partitions {@code old} (group "cow") of the copies of slot {@code oldSlot} (the target
     * slot's old table, which the install replaces and Android never reads). The same names in any other copy, and
     * every other partition of every copy, stay taken.
     */
    static List<Range> busy(byte[] head, Geometry g, int staleSlot, Set<String> stale, int oldSlot, Set<String> old) {
        return busy(head, g, staleSlot, stale, oldSlot, old, false);
    }

    /**
     * {@code oldTable}: also the partitions of the copies of slot {@code oldSlot} count as free, the target slot's old
     * table the install replaces after it made slot t unbootable; its COW partitions only as {@code old} says (an
     * update into slot t is never assumed finished here). What another copy names stays taken.
     */
    static List<Range> busy(byte[] head, Geometry g, int staleSlot, Set<String> stale, int oldSlot, Set<String> old, boolean oldTable) {
        List<Range> r = new ArrayList<>();
        for (int s = 0; s < g.slotCount; s++) {
            for (int c = 0; c < 2; c++) {
                try {
                    Metadata m = readSlot(head, s, c == 1);
                    for (Partition p : m.parts) {
                        boolean cow = Snapshots.COW_GROUP.equals(p.group);
                        if (cow && ((s == staleSlot && stale.contains(p.name)) || (s == oldSlot && old.contains(p.name)))) continue;
                        if (oldTable && s == oldSlot && !cow && !p.name.endsWith(Snapshots.COW)) continue;
                        for (Extent e : p.extents)
                            if (e.targetType == 0) r.add(new Range(e.targetData, e.targetData + e.numSectors, p.name + "@" + s));
                    }
                } catch (LpException ignored) {
                    // an empty or never-written copy: it names nothing
                }
            }
        }
        r.sort((x, y) -> Long.compare(x.a, y.a));
        return r;
    }

    public static Plan planInactive(byte[] head, Spec spec) throws LpException {
        Geometry g = geometry(head);
        int src = slotIndex(spec.sourceSuffix), dst = slotIndex(spec.targetSuffix);
        if (src == dst) throw new LpException("source and target slot are the same");
        Metadata s = readSlot(head, src, false);
        if ((s.flags & HEADER_FLAG_VIRTUAL_AB) == 0) throw new LpException(String.format("source table is not a virtual A/B table (flags 0x%x)", s.flags));
        for (Partition p : s.parts)
            if (p.name.endsWith(Snapshots.COW) && !spec.staleCow.contains(p.name))
                throw new LpException("source table has -cow partitions: an update or merge is pending or stale");
        for (String c : spec.staleCow) {
            Partition p = s.find(c);
            if (p == null || !c.endsWith(Snapshots.COW) || !Snapshots.COW_GROUP.equals(p.group))
                throw new LpException("stale COW partition " + c + " is not a -cow partition of group cow in the source table");
        }
        for (String c : spec.staleOld)
            if (!c.endsWith(Snapshots.COW)) throw new LpException("old COW partition " + c + " is not a -cow partition");
        if (s.bdevs.size() != 1) throw new LpException("expected one block device (super), found " + s.bdevs.size());
        BlockDevice bd = s.bdevs.get(0);
        // never finer than the metadata's block: a table update_engine wrote names 512 (the real RS30 post-OTA slot 1)
        long align = Math.max(bd.alignment, g.blockSize) / SECTOR;
        long end = bd.size / SECTOR;
        // whose COW counts as free: the running table's proven-stale ones, the target table's old ones (both plans)
        final int staleSlot = src, oldSlot = dst;
        List<Range> busy = busy(head, g, staleSlot, spec.staleCow, oldSlot, spec.staleOld, false);

        // the source's slot partitions must all be known: fresh, shared or dropped (anything else: stop)
        for (Partition p : s.parts) {
            if (!p.name.endsWith(spec.sourceSuffix)) continue;
            String base = p.name.substring(0, p.name.length() - spec.sourceSuffix.length());
            if (!spec.fresh.containsKey(base) && !spec.share.contains(base) && !spec.drop.contains(base))
                throw new LpException("source partition " + p.name + " is not in this projector's profile");
        }
        for (String base : spec.share)
            if (s.find(base + spec.sourceSuffix) == null || s.find(base + spec.sourceSuffix).extents.isEmpty())
                throw new LpException("shared partition " + base + spec.sourceSuffix + " missing or empty in the running table");

        Plan plan = new Plan();
        plan.sourceSlot = src; plan.targetSlot = dst;
        plan.sourceTableSha256 = s.sha256;
        try { plan.currentTargetTableSha256 = readSlot(head, dst, false).sha256; } catch (LpException e) { plan.currentTargetTableSha256 = "unparseable"; }

        // place the fresh partitions one by one, each as ONE aligned extent in a gap no copy names; when that leaves no
        // room, once more with the target slot's old table counted as free (the install makes slot t unbootable before
        // its first write and replaces that table; an earlier install into slot t that never started keeps its
        // system/blobs/Google extents in it, and a retry must not need super twice over)
        try {
            place(plan, spec, busy, bd, g, align, end);
        } catch (LpException first) {
            List<Range> own = busy(head, g, staleSlot, spec.staleCow, oldSlot, spec.staleOld, true);
            if (freeBytes(own, bd, align) <= freeBytes(busy, bd, align)) throw first;
            plan.placed.clear();
            try {
                place(plan, spec, own, bd, g, align, end);
            } catch (LpException again) {
                throw new LpException(again.getMessage() + "; slot " + dst + "'s old table counted as free");
            }
            busy = own;
            for (Range r : named(head, g, dst))
                for (Placement pl : plan.placed.values())
                    if (r.a < pl.startSector + pl.numSectors && pl.startSector < r.b && !plan.reusedOld.contains(r.who)
                            && !spec.staleOld.contains(r.who.substring(0, r.who.lastIndexOf('@')))) plan.reusedOld.add(r.who);
        }
        plan.ignoredOld.addAll(spec.staleOld);
        plan.freeBytesBefore = freeBytes(busy, bd, align);
        plan.freeBytesKept = spec.staleCow.isEmpty() && spec.staleOld.isEmpty() ? plan.freeBytesBefore : freeBytes(busy(head, g), bd, align);

        // the new table: groups as in the source; _s partitions renamed to _t (shared or fresh), _t entries replaced;
        // stale COW partitions left out, and their "cow" group once it holds nothing (SnapshotMetadataUpdater::Update:
        // RemoveGroupAndPartitions(kCowGroupName))
        Metadata m = new Metadata();
        m.major = s.major; m.minor = s.minor; m.headerSize = s.headerSize; m.flags = s.flags; m.rawHeader = s.rawHeader;
        for (Group gr : s.groups) {
            if (!spec.staleCow.isEmpty() && Snapshots.COW_GROUP.equals(gr.name)
                    && s.parts.stream().allMatch(x -> !Snapshots.COW_GROUP.equals(x.group) || spec.staleCow.contains(x.name))) continue;
            Group c = new Group(); c.name = gr.name; c.flags = gr.flags; c.maxSize = gr.maxSize; m.groups.add(c);
        }
        for (BlockDevice b : s.bdevs) m.bdevs.add(b);
        Map<String, Long> groupUse = new TreeMap<>();
        for (Partition p : s.parts) {
            if (spec.staleCow.contains(p.name)) { plan.cleared.add(p.name); continue; }   // a stale COW partition: left out
            if (p.name.endsWith(spec.targetSuffix)) continue;          // replaced below
            if (!p.name.endsWith(spec.sourceSuffix)) { m.parts.add(p); continue; }   // unsuffixed: kept as is
            String base = p.name.substring(0, p.name.length() - spec.sourceSuffix.length());
            if (spec.drop.contains(base)) { plan.dropped.add(base + spec.targetSuffix); continue; }
            Partition q = new Partition();
            q.name = base + spec.targetSuffix;
            q.group = p.group.endsWith(spec.sourceSuffix)
                    ? p.group.substring(0, p.group.length() - spec.sourceSuffix.length()) + spec.targetSuffix : p.group;
            if (m.groups.stream().noneMatch(x -> x.name.equals(q.group))) {
                // a table written by a stock update holds only its own slot's group (liblp UpdateMetadataForInPlaceSnapshot
                // drops the other slot's group and renames its own): the target group is the source group renamed the
                // same way, with its size limit (found on the real RS30 table after a merged stock OTA)
                Group from = null;
                for (Group x : s.groups) if (x.name.equals(p.group)) from = x;
                if (from == null || !p.group.endsWith(spec.sourceSuffix)) throw new LpException("target group " + q.group + " missing");
                Group c = new Group(); c.name = q.group; c.flags = from.flags; c.maxSize = from.maxSize;
                m.groups.add(c);
            }
            Placement pl = plan.placed.get(q.name);
            // a fresh partition is written whole: UPDATED cleared, as fastbootd's flash does (commands.cpp); a shared
            // one keeps its attributes with its data
            q.attributes = pl != null ? p.attributes & ~ATTR_UPDATED : p.attributes;
            if (pl != null) q.extents.add(new Extent(pl.numSectors, 0, pl.startSector, 0));
            else { for (Extent e : p.extents) q.extents.add(e.copy()); plan.shared.add(q.name); }
            m.parts.add(q);
            groupUse.merge(q.group, q.bytes(), Long::sum);
        }
        // fresh partitions the stock table never had (lumen_blobs): group "default", no attributes, like fastbootd's
        // create-logical-partition makes them on a computer install
        for (Placement pl : plan.placed.values()) {
            if (m.find(pl.name) != null) continue;
            Partition q = new Partition();
            q.name = pl.name; q.attributes = ATTR_NONE; q.group = "default";
            if (m.groups.stream().noneMatch(x -> x.name.equals("default"))) throw new LpException("no default group");
            q.extents.add(new Extent(pl.numSectors, 0, pl.startSector, 0));
            m.parts.add(q);
        }
        for (Group gr : m.groups) {
            Long u = groupUse.get(gr.name);
            if (u != null && gr.maxSize != 0 && u > gr.maxSize) throw new LpException("group " + gr.name + " would hold " + u + " bytes > maximum " + gr.maxSize);
        }
        byte[] blob = serialize(m);
        if (blob.length > g.maxSize) throw new LpException("new table " + blob.length + " bytes > metadata_max_size");
        Metadata check = parse(blob, 0, blob.length);
        for (Placement pl : plan.placed.values())
            for (Range r : busy)
                if (r.a < pl.startSector + pl.numSectors && pl.startSector < r.b) throw new LpException("planned " + pl.name + " overlaps " + r.who);
        long[] off = slotOffsets(g, dst);
        plan.primaryOffset = off[0]; plan.backupOffset = off[1];
        plan.metadataMaxSize = g.maxSize;
        plan.blob = blob;
        plan.newTableSha256 = check.sha256;
        plan.table = check;
        return plan;
    }

    /** The free space of super that a plan of this kind may use at most: the old table of its slot counted as free, as {@link #planInactive} does in the end. */
    static long freeFor(byte[] head, Spec spec) throws LpException {
        Geometry g = geometry(head);
        int src = slotIndex(spec.sourceSuffix), dst = slotIndex(spec.targetSuffix);
        BlockDevice bd = readSlot(head, src, false).bdevs.get(0);
        return freeBytes(busy(head, g, src, spec.staleCow, dst, spec.staleOld, true), bd, Math.max(bd.alignment, g.blockSize) / SECTOR);
    }

    /** place spec's fresh partitions first-fit into the gaps of taken (each one aligned extent), into plan.placed */
    private static void place(Plan plan, Spec spec, List<Range> busy, BlockDevice bd, Geometry g, long align, long end) throws LpException {
        List<Range> taken = new ArrayList<>(busy);
        for (Map.Entry<String, Long> f : spec.fresh.entrySet()) {
            long bytes = (f.getValue() + g.blockSize - 1) / g.blockSize * g.blockSize;
            long need = bytes / SECTOR;
            taken.sort((x, y) -> Long.compare(x.a, y.a));
            long cursor = bd.firstLogicalSector;
            Long at = null;
            List<Range> scan = new ArrayList<>(taken);
            scan.add(new Range(end, end, "<end>"));
            for (Range r : scan) {
                long cand = (cursor + align - 1) / align * align;
                if (cand + need <= r.a) { at = cand; break; }
                cursor = Math.max(cursor, r.b);
            }
            if (at == null || at + need > end)
                throw new LpException("no free region of " + bytes + " bytes in super for " + f.getKey() + " (" + room(taken, bd, align) + ")");
            String name = f.getKey() + spec.targetSuffix;
            plan.placed.put(name, new Placement(name, at, need));
            taken.add(new Range(at, at + need, name));
        }
    }

    /** the linear extents the copies of metadata slot {@code slot} name, for the report of what a plan reused */
    private static List<Range> named(byte[] head, Geometry g, int slot) {
        List<Range> r = new ArrayList<>();
        for (int c = 0; c < 2; c++) {
            try {
                for (Partition p : readSlot(head, slot, c == 1).parts)
                    for (Extent e : p.extents)
                        if (e.targetType == 0) r.add(new Range(e.targetData, e.targetData + e.numSectors, p.name + "@" + slot));
            } catch (LpException ignored) {
                // an empty or never-written copy: it names nothing
            }
        }
        return r;
    }

    static long freeBytes(List<Range> busy, BlockDevice bd, long align) {
        long end = bd.size / SECTOR, cursor = bd.firstLogicalSector, free = 0;
        List<Range> scan = new ArrayList<>(busy);
        scan.add(new Range(end, end, "<end>"));
        for (Range r : scan) {
            long cand = (cursor + align - 1) / align * align;
            if (r.a > cand) free += r.a - cand;
            cursor = Math.max(cursor, r.b);
        }
        return free * SECTOR;
    }

    /**
     * Where super has no room, for the report of a refused plan: the free space, its largest aligned piece, and every
     * extent that is taken, merged per range with the tables naming it ("vendor_a@0,1,2" = metadata slots 0, 1 and 2).
     * A refusal on a real unit is then readable from the report alone, without a second read of its super head.
     */
    static String room(List<Range> taken, BlockDevice bd, long align) {
        List<Range> scan = new ArrayList<>(taken);
        scan.sort((x, y) -> x.a != y.a ? Long.compare(x.a, y.a) : Long.compare(x.b, y.b));
        long end = bd.size / SECTOR, cursor = bd.firstLogicalSector, largest = 0;
        for (Range r : scan) {
            long cand = (cursor + align - 1) / align * align;
            if (r.a > cand) largest = Math.max(largest, r.a - cand);
            cursor = Math.max(cursor, r.b);
        }
        long cand = (cursor + align - 1) / align * align;
        if (end > cand) largest = Math.max(largest, end - cand);
        LinkedHashMap<String, java.util.TreeSet<String>> who = new LinkedHashMap<>();
        for (Range r : scan) {
            int at = r.who.lastIndexOf('@');
            String name = at < 0 ? r.who : r.who.substring(0, at), slot = at < 0 ? "new" : r.who.substring(at + 1);
            who.computeIfAbsent(name + " " + mibs(r.a) + "-" + mibs(r.b), k -> new java.util.TreeSet<>()).add(slot);
        }
        StringBuilder b = new StringBuilder();
        b.append(freeBytes(scan, bd, align) >> 20).append(" MiB free, largest piece ").append((largest * SECTOR) >> 20)
                .append(" MiB of ").append(bd.size >> 20).append(" MiB; taken (MiB from the start, metadata slots):");
        for (Map.Entry<String, java.util.TreeSet<String>> e : who.entrySet()) {
            String[] nr = e.getKey().split(" ", 2);
            b.append(' ').append(nr[0]).append('@').append(String.join(",", e.getValue())).append(' ').append(nr[1]).append(';');
        }
        return b.substring(0, b.length() - 1);
    }

    private static long mibs(long sectors) { return (sectors * SECTOR) >> 20; }

    public static int slotIndex(String suffix) throws LpException {
        if ("_a".equals(suffix)) return 0;
        if ("_b".equals(suffix)) return 1;
        throw new LpException("bad slot suffix " + suffix);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SuperHead;

/**
 * What an update of the stock leaves on a projector: the -cow partitions in super, made step by step as libsnapshot and liblp of
 * Android do, the state in /metadata/ota, and the message of the boot HAL in misc.
 */
final class Updates {
    private Updates() {}

    static final String[] PARTS = {"system", "vendor", "product", "system_ext"};
    /** estimate_cow_size of the official Z9X 6.15.58 FULL OTA per partition (payload manifest, PartitionUpdate field 19) */
    static final long[] COW_61558 = {886689513L, 1427584221L, 131528310L, 34652972L};

    /** system, vendor, product and system_ext of the Z9X on 6.15.58, and its super (lpdump of a unit in the factory state) */
    static final long[] Z9X_PARTS = {947302400L, 1519472640L, 131313664L, 33226752L};
    static final long Z9X_SUPER = 4617928704L;

    /**
     * The start of super of a Z9X as it leaves the factory: stock in slot a, every copy of the table the same. {@code scale} 1 has the real
     * sizes, for the planner. An install that writes for real takes 1/{@code scale} of them, copies of an update too ({@link #afterOtas}).
     */
    static byte[] z9xHead(int scale) throws Exception {
        Lp.Metadata m = new Lp.Metadata();
        m.major = 10; m.minor = 2; m.headerSize = 256; m.flags = Lp.HEADER_FLAG_VIRTUAL_AB; m.rawHeader = new byte[256];
        long at = 2048;
        for (int i = 0; i < PARTS.length; i++) {
            long n = Z9X_PARTS[i] / scale / 4096 * 8;
            m.parts.add(SuperHead.part(PARTS[i] + "_a", "group_oem_a", at, n));
            m.parts.add(SuperHead.part(PARTS[i] + "_b", "group_oem_b", 0, 0));
            at += (n + 2047) / 2048 * 2048;
        }
        for (String[] g : new String[][] {{"default", "0"}, {"group_oem_a", "4613734400"}, {"group_oem_b", "4613734400"}}) {
            Lp.Group gr = new Lp.Group();
            gr.name = g[0]; gr.maxSize = Long.parseLong(g[1]) / scale;
            m.groups.add(gr);
        }
        Lp.BlockDevice b = new Lp.BlockDevice();
        b.firstLogicalSector = 2048; b.alignment = 1048576; b.size = Z9X_SUPER / scale; b.name = "super";
        m.bdevs.add(b);
        return SuperHead.of(m, 3, 65536, 4096);
    }

    // ---------------------------------------------------------------------- libsnapshot's steps, rebuilt for fixtures

    static Lp.Metadata copyOf(Lp.Metadata src) {
        Lp.Metadata m = new Lp.Metadata();
        m.major = src.major; m.minor = src.minor; m.headerSize = src.headerSize; m.flags = src.flags; m.rawHeader = src.rawHeader;
        m.bdevs.addAll(src.bdevs);
        return m;
    }

    static Lp.Partition part(String name, String group, int attr, List<Lp.Extent> ex) {
        Lp.Partition q = new Lp.Partition();
        q.name = name; q.group = group; q.attributes = attr;
        for (Lp.Extent e : ex) q.extents.add(e.copy());
        return q;
    }

    /** UnmapAndDeleteCowPartition + RemoveGroupAndPartitions(kCowGroupName): the table without its cow group */
    static Lp.Metadata withoutCow(Lp.Metadata src) {
        Lp.Metadata m = copyOf(src);
        for (Lp.Group g : src.groups) if (!g.name.equals("cow")) m.groups.add(g);
        for (Lp.Partition p : src.parts) if (!p.group.equals("cow")) m.parts.add(part(p.name, p.group, p.attributes, p.extents));
        return m;
    }

    /**
     * liblp UpdateMetadataForInPlaceSnapshot (AOSP 14): target-suffix groups and partitions dropped, source renamed,
     * UPDATED; the block device with update_engine's alignment of 512 (the real RS30 post-OTA table)
     */
    static Lp.Metadata inPlace(Lp.Metadata src, String from, String to) {
        Lp.Metadata m = copyOf(src);
        m.bdevs.clear();
        for (Lp.BlockDevice b : src.bdevs) {
            Lp.BlockDevice c = new Lp.BlockDevice();
            c.firstLogicalSector = b.firstLogicalSector; c.size = b.size; c.alignment = 512; c.alignmentOffset = b.alignmentOffset;
            c.flags = b.flags; c.name = b.name;
            m.bdevs.add(c);
        }
        for (Lp.Group g : src.groups) {
            if (g.name.endsWith(to)) continue;
            Lp.Group c = new Lp.Group();
            c.name = g.name.endsWith(from) ? g.name.substring(0, g.name.length() - from.length()) + to : g.name;
            c.flags = g.flags; c.maxSize = g.maxSize;
            m.groups.add(c);
        }
        for (Lp.Partition p : src.parts) {
            if (p.name.endsWith(to) || p.group.endsWith(to)) continue;
            String n = p.name.endsWith(from) ? p.name.substring(0, p.name.length() - from.length()) + to : p.name;
            String g = p.group.endsWith(from) ? p.group.substring(0, p.group.length() - from.length()) + to : p.group;
            m.parts.add(part(n, g, p.attributes | 4, p.extents));   // LP_PARTITION_ATTR_UPDATED
        }
        return m;
    }

    /** free sector ranges of super no given table names, 4 KiB aligned (what PartitionCowCreator takes from) */
    static List<long[]> gaps(Lp.BlockDevice bd, Lp.Metadata... tables) {
        List<long[]> used = new ArrayList<>();
        for (Lp.Metadata t : tables) for (Lp.Partition p : t.parts) for (Lp.Extent e : p.extents) used.add(new long[] {e.targetData, e.targetData + e.numSectors});
        used.sort((x, y) -> Long.compare(x[0], y[0]));
        List<long[]> g = new ArrayList<>();
        long cur = bd.firstLogicalSector, end = bd.size / 512;
        for (long[] u : used) {
            long a = (cur + 7) / 8 * 8;
            if (u[0] > a) g.add(new long[] {a, u[0]});
            cur = Math.max(cur, u[1]);
        }
        long a = (cur + 7) / 8 * 8;
        if (end > a) g.add(new long[] {a, end});
        return g;
    }

    /** CreateUpdateSnapshots: group "cow" (size 0), <p><to>-cow in the space free in both tables, min(COW, free) each */
    static void addCows(Lp.Metadata target, String to, Lp.Metadata current, int scale) {
        Lp.Group cg = new Lp.Group();
        cg.name = "cow";
        target.groups.add(cg);
        List<long[]> free = gaps(target.bdevs.get(0), target, current);
        for (int i = 0; i < PARTS.length; i++) {
            long want = COW_61558[i] / scale / 4096 * 8;
            List<Lp.Extent> ex = new ArrayList<>();
            while (want > 0 && !free.isEmpty()) {
                long[] g = free.get(0);
                long n = Math.min(want, g[1] - g[0]);
                ex.add(new Lp.Extent(n, 0, g[0], 0));
                g[0] += n;
                want -= n;
                if (g[0] >= g[1]) free.remove(0);
            }
            if (!ex.isEmpty()) target.parts.add(part(PARTS[i] + to + "-cow", "cow", 0, ex));
        }
    }

    /**
     * The head of {@link #z9xHead} of that scale after n merged stock full OTAs, each with the
     * 6.15.58 COW sizes: per update the running table without its old COW group is copied in place to the other slot
     * with new COW partitions in the free space, only that slot's two copies written, then the unit runs from it.
     */
    static byte[] afterOtas(int scale, int n) throws Exception {
        byte[] factory = z9xHead(scale);
        Lp.Geometry g = Lp.geometry(factory);
        Lp.Metadata[] slot = new Lp.Metadata[g.slotCount];
        for (int i = 0; i < g.slotCount; i++) slot[i] = Lp.readSlot(factory, i, false);
        String[] suf = {"_a", "_b"};
        int cur = 0;
        for (int i = 0; i < n; i++) {
            int tgt = 1 - cur;
            Lp.Metadata current = withoutCow(slot[cur]);
            Lp.Metadata t = inPlace(current, suf[cur], suf[tgt]);
            addCows(t, suf[tgt], current, scale);
            slot[tgt] = t;
            cur = tgt;
        }
        byte[] head = factory.clone();
        for (int i = 0; i < g.slotCount; i++) writeSlot(head, g, i, slot[i], true, true);
        return head;
    }

    /**
     * An update of the stock into slot {@code to} as Android has it from its first seconds (libsnapshot BeginUpdate, CreateUpdateSnapshots): the
     * table of that slot is made anew from the running one, its copies get all the free space of super, each partition has a status
     * file, and the state is initiated until the last byte is written.
     */
    static void begin(Scenario s, String from, String to) throws Exception {
        int run = from.equals("_a") ? 0 : 1;
        Lp.Metadata current = withoutCow(Lp.readSlot(s.head, run, false)), target = inPlace(current, from, to);
        addCows(target, to, current, 1);
        writeSlot(s.head, Lp.geometry(s.head), 1 - run, target, true, true);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.write(s.head); }
        for (String n : PARTS) s.put("/metadata/ota/snapshots/" + n + to, b(0x0a, 0x01, 0x78));
        state(s, b(0x08, org.lumen.snapshot.UpdateState.INITIATED));
    }

    /** the same after its cancel (RemoveAllUpdateState): the state is none, and the table of the slot stays as it was */
    static void cancel(Scenario s, String to) throws Exception {
        for (String n : PARTS) Files.delete(s.d.f("/metadata/ota/snapshots/" + n + to).toPath());
        state(s, new byte[0]);
    }

    static void writeSlot(byte[] head, Lp.Geometry g, int slot, Lp.Metadata m, boolean primary, boolean backup) throws Exception {
        byte[] blob = Lp.serialize(m);
        long[] off = Lp.slotOffsets(g, slot);
        for (int c = 0; c < 2; c++) {
            if (c == 0 ? !primary : !backup) continue;
            Arrays.fill(head, (int) off[c], (int) off[c] + g.maxSize, (byte) 0);
            System.arraycopy(blob, 0, head, (int) off[c], blob.length);
        }
    }

    /**
     * The fake projector on another head: super of the head's size, stock data (random) at the start and the end of
     * every extent of the running slot's partitions, random bytes in the COW extents, first stage maps the
     * running table (every partition with extents, the -cow ones too, as fs_mgr CreateLogicalPartitions does).
     */
    static void useHead(Scenario s, byte[] head) throws Exception { useHead(s, head, 0); }

    static void useHead(Scenario s, byte[] head, int runSlot) throws Exception {
        Lp.Metadata run = Lp.readSlot(head, runSlot, false);
        File sup = s.d.f(s.d.byName("super"));
        Files.delete(sup.toPath());
        try (RandomAccessFile r = new RandomAccessFile(sup, "rw")) {
            r.setLength(run.bdevs.get(0).size);
            r.seek(0);
            r.write(head);
            for (Lp.Partition p : run.parts)
                for (Lp.Extent e : p.extents) {
                    long n = Math.min(e.numSectors * 512, Scenario.MIB);
                    r.seek(e.targetData * 512);
                    r.write(s.random((int) n));
                    r.seek((e.targetData + e.numSectors) * 512 - n);
                    r.write(s.random((int) n));
                }
        }
        s.head = head;
        s.table = run;
        s.d.dm.clear();
        s.d.firstStage(run);
    }

    /** the fake with stock running from slot b: slot suffix, the A/B block's two slots swapped, stock mounts of _b */
    static void runOnB(Scenario s) throws Exception {
        s.d.props.put("ro.boot.slot_suffix", "_b");
        s.extCsd(0x10);   // boot area 2 starts the projector: stock runs from slot b
        File mf = s.d.f(s.d.byName("misc"));
        byte[] misc = Files.readAllBytes(mf.toPath());
        Misc.Bcab st = Misc.decode(Arrays.copyOfRange(misc, Misc.BCAB_OFFSET, Misc.BCAB_OFFSET + Misc.BCAB_SIZE));
        Misc.Slot a = st.slots[0];
        st.slots[0] = st.slots[1];
        st.slots[1] = a;
        byte[] enc = Misc.encode(st);
        System.arraycopy(enc, 0, misc, Misc.BCAB_OFFSET, enc.length);
        Files.write(mf.toPath(), misc);
        for (String n : PARTS) {
            String v = s.d.mountDirs.remove(n + "_a");
            if (v != null) s.d.mountDirs.put(n + "_b", v);
        }
        String rv = s.d.running.remove("vendor_a");
        if (rv != null) s.d.running.put("vendor_b", rv);
    }

    /** sha256 of super bytes: every extent of the given partitions of table m, and the given metadata copies */
    static Map<String, String> fingerprint(Scenario s, Lp.Metadata m, List<String> names, int... slots) throws Exception {
        Map<String, String> r = new LinkedHashMap<>();
        Lp.Geometry g = Lp.geometry(s.head);
        try (Blk b = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) {
            for (Lp.Partition p : m.parts) {
                if (!names.contains(p.name)) continue;
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                for (Lp.Extent e : p.extents)
                    for (long o = 0; o < e.numSectors * 512; o += 8 << 20) {
                        int n = (int) Math.min(8 << 20, e.numSectors * 512 - o);
                        md.update(b.read(e.targetData * 512 + o, n));
                    }
                r.put(p.name, Bin.hex(md.digest()));
            }
            for (int sl : slots)
                for (long off : Lp.slotOffsets(g, sl)) r.put("lp" + sl + "@" + off, Bin.hex(Bin.sha256(b.read(off, g.maxSize))));
        }
        return r;
    }

    /** no planned extent overlaps any extent of any metadata copy that is not one of the stale COW partitions */
    static void overlapsOnlyCow(byte[] head, LpPlan lp) throws Exception {
        Lp.Geometry g = Lp.geometry(head);
        for (int sl = 0; sl < g.slotCount; sl++)
            for (int c = 0; c < 2; c++) {
                Lp.Metadata m = Lp.readSlot(head, sl, c == 1);
                for (Lp.Partition q : m.parts) {
                    if (q.group.equals("cow")) continue;
                    for (Lp.Extent e : q.extents)
                        for (Sectors pl : lp.placed.values())
                            assertWithMessage(pl + " overlaps " + q.name + " of metadata slot " + sl).that(pl.start() >= e.targetData + e.numSectors || pl.end() <= e.targetData).isTrue();
                }
            }
    }

    /** the trial image with its hash tree, the files of the stock and what the Z9X shares, from slot {@code s} into slot {@code t} */
    static LpPlan.Spec z9xSpec(String s, String t) {
        LpPlan.Spec sp = new LpPlan.Spec();
        sp.sourceSuffix = s; sp.targetSuffix = t;
        sp.fresh.put(Profile.SYSTEM, 1002541056L);
        sp.fresh.put(Profile.BLOBS, (long) Scenario.Z9X.blobsSize);
        sp.share.addAll(Scenario.Z9X.share);
        sp.drop.addAll(Scenario.Z9X.drop);
        return sp;
    }

    /** a small system for the table of the made-up HB, from slot a into slot b */
    static LpPlan.Spec hbSpec() {
        LpPlan.Spec sp = new LpPlan.Spec();
        sp.fresh.put(Profile.SYSTEM, 8L << 20);
        sp.fresh.put(Profile.BLOBS, (long) Scenario.HB.blobsSize);
        sp.share.addAll(Scenario.HB.share);
        return sp;
    }

    static List<String> cowNames(Lp.Metadata m) {
        List<String> r = new ArrayList<>();
        for (Lp.Partition p : m.parts) if (p.name.endsWith("-cow")) r.add(p.name);
        return r;
    }

    static void noCowIn(Lp.Metadata m) {
        for (Lp.Partition p : m.parts) assertWithMessage("new table keeps " + p.name).that(!p.name.endsWith("-cow") && !p.group.equals("cow")).isTrue();
        for (Lp.Group g : m.groups) assertWithMessage("new table keeps the cow group").that(g.name.equals("cow")).isFalse();
    }

    /** the running table of an HB fake rewritten into every copy (first stage maps it again) */
    static void setTable(Scenario s, Lp.Metadata m) throws Exception {
        s.table = m;
        s.head = SuperHead.of(m, 3, 65536, 4096);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) {
            r.seek(0);
            r.write(s.head);
        }
        s.d.dm.clear();
        s.d.firstStage(m);
    }

    static byte[] b(int... v) {
        byte[] r = new byte[v.length];
        for (int i = 0; i < v.length; i++) r[i] = (byte) v[i];
        return r;
    }

    static void state(Scenario s, byte[] content) throws Exception { s.put("/metadata/ota/state", content); }

    /** the boot HAL's Virtual A/B message in the fake misc (misc+32 KiB): version, magic, merge status m, source slot */
    static void vab(Scenario s, int version, long magic, int m, int source) throws Exception {
        File mf = s.d.f(s.d.byName("misc"));
        byte[] misc = Files.readAllBytes(mf.toPath());
        int o = 32 * 1024;   // literal, as on the stock dumps: the fixture must not move with Misc.VAB_OFFSET
        misc[o] = (byte) version;
        Bin.put32le(misc, o + 1, magic);
        misc[o + 5] = (byte) m;
        misc[o + 6] = (byte) source;
        Files.write(mf.toPath(), misc);
    }

    /** merge status m written from the other slot than the running one, as libsnapshot leaves it after the reboot into an update */
    static void mergeStatus(Scenario s, int m) throws Exception { vab(s, Misc.VAB_VERSION, Misc.VAB_MAGIC, m, "_b".equals(s.d.prop("ro.boot.slot_suffix")) ? 0 : 1); }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.lumen.dsuinstall.DsuTests.QUIET;
import static org.lumen.dsuinstall.DsuTests.check;
import static org.lumen.dsuinstall.DsuTests.checkOk;
import static org.lumen.dsuinstall.DsuTests.eq;
import static org.lumen.dsuinstall.DsuTests.failing;
import static org.lumen.dsuinstall.DsuTests.hb;
import static org.lumen.dsuinstall.DsuTests.plan;
import static org.lumen.dsuinstall.DsuTests.refused;
import static org.lumen.dsuinstall.DsuTests.t;

import org.lumen.snapshot.UpdateState;

/**
 * Stale COW partitions of a FINISHED stock update cleared by the install the way Android does when the next update
 * starts (Snapshots.clearable, Lp.Spec.staleCow / staleOld, Engine's unmap step, WriteGuard.allowUnmap / allowDm),
 * and every guard that keeps the old refusal. Every case name starts with "ota: clear" (tools/devices/test/
 * dsu_ota_mutate.py runs -Donly=ota:).
 *
 * <p>Real super heads (the first MiB of super from our dumps, never committed): -Dcowheads=z9x:PATH,rs30:PATH. The Z9X
 * head (G0082 on 6.15.62, factory layout, stock in slot a) is turned into the layout two merged stock full OTAs leave,
 * by the libsnapshot steps rebuilt below (liblp UpdateMetadataForInPlaceSnapshot, SnapshotMetadataUpdater removing
 * the cow group, UnmapAndDeleteCowPartition, COW partitions in the free space of both tables, the 6.15.58 FULL OTA's
 * estimate_cow per partition, only the target slot's two copies written). The RS30 head (G0155) holds real stale
 * *_b-cow of a merged stock full OTA as the unit wrote them.
 */
final class CowClearTests {
    private CowClearTests() {}

    static final String[] PARTS = {"system", "vendor", "product", "system_ext"};
    /** estimate_cow_size of the official Z9X 6.15.58 FULL OTA per partition (payload manifest, PartitionUpdate field 19) */
    static final long[] COW_61558 = {886689513L, 1427584221L, 131528310L, 34652972L};
    /** the Z9X rc4 trial image with its hash tree (DSU copy size, 2026-11-11) */
    static final long Z9X_IMAGE = 1002541056L;

    static byte[] cowHead(String id) throws IOException {
        for (String h : System.getProperty("cowheads", "").split(",")) {
            String[] kv = h.split(":", 2);
            if (kv.length == 2 && kv[0].equals(id)) return Files.readAllBytes(new File(kv[1]).toPath());
        }
        return null;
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
    static void addCows(Lp.Metadata target, String to, Lp.Metadata current) {
        Lp.Group cg = new Lp.Group();
        cg.name = "cow";
        target.groups.add(cg);
        List<long[]> free = gaps(target.bdevs.get(0), target, current);
        for (int i = 0; i < PARTS.length; i++) {
            long want = COW_61558[i] / 4096 * 8;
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
     * A real factory head (stock in slot a, every metadata slot the same) after n merged stock full OTAs, each with the
     * 6.15.58 COW sizes: per update the running table without its old COW group is copied in place to the other slot
     * with new COW partitions in the free space, only that slot's two copies written, then the unit runs from it.
     */
    static byte[] afterOtas(byte[] factory, int n) throws Exception {
        Lp.Geometry g = Lp.geometry(factory);
        Lp.Metadata[] slot = new Lp.Metadata[g.slotCount];
        for (int i = 0; i < g.slotCount; i++) slot[i] = Lp.readSlot(factory, i, false);
        String[] suf = {"_a", "_b"};
        int cur = 0;
        for (int i = 0; i < n; i++) {
            int tgt = 1 - cur;
            Lp.Metadata current = withoutCow(slot[cur]);
            Lp.Metadata t = inPlace(current, suf[cur], suf[tgt]);
            addCows(t, suf[tgt], current);
            slot[tgt] = t;
            cur = tgt;
        }
        byte[] head = factory.clone();
        for (int i = 0; i < g.slotCount; i++) writeSlot(head, g, i, slot[i], true, true);
        return head;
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
     * The fake projector on a real head: super of the head's size (sparse), stock data (random) at the start and the
     * end of every extent of the running slot's partitions, random bytes in the COW extents, first stage maps the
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
        s.superSize = run.bdevs.get(0).size;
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
    static void overlapsOnlyCow(byte[] head, Lp.Plan lp) throws Exception {
        Lp.Geometry g = Lp.geometry(head);
        for (int sl = 0; sl < g.slotCount; sl++)
            for (int c = 0; c < 2; c++) {
                Lp.Metadata m = Lp.readSlot(head, sl, c == 1);
                for (Lp.Partition q : m.parts) {
                    if (q.group.equals("cow")) continue;
                    for (Lp.Extent e : q.extents)
                        for (Lp.Placement pl : lp.placed.values())
                            check(pl.startSector >= e.targetData + e.numSectors || pl.startSector + pl.numSectors <= e.targetData,
                                    pl.name + " overlaps " + q.name + " of metadata slot " + sl);
                }
            }
    }

    static Lp.Spec z9xSpec(String s, String t) {
        Lp.Spec sp = new Lp.Spec();
        sp.sourceSuffix = s; sp.targetSuffix = t;
        sp.fresh.put(Profile.SYSTEM, Z9X_IMAGE);
        sp.fresh.put(Profile.BLOBS, 4L << 20);
        sp.share.addAll(Profile.Z9X.share);
        sp.drop.addAll(Profile.Z9X.drop);
        return sp;
    }

    static List<String> cowNames(Lp.Metadata m) {
        List<String> r = new ArrayList<>();
        for (Lp.Partition p : m.parts) if (p.name.endsWith("-cow")) r.add(p.name);
        return r;
    }

    static void noCowIn(Lp.Metadata m) {
        for (Lp.Partition p : m.parts) check(!p.name.endsWith("-cow") && !p.group.equals("cow"), "new table keeps " + p.name);
        for (Lp.Group g : m.groups) check(!g.name.equals("cow"), "new table keeps the cow group");
    }

    /** the running table of an HB fake rewritten into every copy (first stage maps it again) */
    static void setTable(Scenario s, Lp.Metadata m) throws Exception {
        s.table = m;
        s.head = Scenario.buildHead(m, 3, 65536, 4096);
        try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) {
            r.seek(0);
            r.write(s.head);
        }
        s.d.dm.clear();
        s.d.firstStage(m);
    }

    /** the HB fake with stale system_a-cow + vendor_a-cow of a finished update (state None, nothing else left) */
    static Scenario stale(String n) throws Exception {
        Scenario s = hb(n);
        s.addCow("system_a-cow", "vendor_a-cow");
        s.put("/metadata/ota/state", new byte[0]);
        return s;
    }

    /** refused as leftover with nothing written: the check names the reason, an install with any id changes nothing */
    static void keepsRefusal(Scenario s, String why) throws Exception {
        refused(s, "leftover", why);
        Engine.Plan p = plan(s);
        check(p.id == null && p.lp == null, "planned: " + p.checks);
        eq(OtaTests.fails(p), 1, "one refusal: " + p.checks);
        Map<String, String> before = s.snapshot();
        byte[] sup = s.superBytes();
        eq(RootMain.run(s.d, "install", "0".repeat(64), QUIET), 1, "install rc");
        eq(s.snapshot(), before, "partitions");
        check(Arrays.equals(s.superBytes(), sup), "super written");
        check(s.d.events.stream().noneMatch(e -> e.startsWith("dmRemove")), "unmapped: " + s.d.events);
    }

    /** dmctl over a fake /sys/block: getpath answers from sysfs unless forced, delete removes dm-N unless told otherwise */
    static final class FakeDmctl implements DmCtl.Exec {
        final File sys;
        final List<String> calls = new ArrayList<>();
        Integer getpathRc;
        String getpathOut;
        int deleteFailures;
        boolean deleteKeeps, deleteRenames, deleteRecreates;

        FakeDmctl(File sys) { this.sys = sys; }

        void add(String node, String name) throws IOException {
            File d = new File(sys, node + "/dm");
            d.mkdirs();
            Files.write(new File(d, "name").toPath(), (name + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }

        String find(String name) {
            String[] all = sys.list();
            if (all != null)
                for (String n : all) {
                    try {
                        if (new String(Files.readAllBytes(new File(sys, n + "/dm/name").toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim().equals(name)) return n;
                    } catch (IOException ignored) {
                    }
                }
            return null;
        }

        @Override public Device.Result run(long seconds, String... cmd) {
            calls.add(cmd[1] + " " + cmd[2]);
            String node = find(cmd[2]);
            if ("getpath".equals(cmd[1])) {
                if (getpathRc != null) return new Device.Result(getpathRc, getpathOut);
                return node == null ? new Device.Result(234, "Could not query path of device \"" + cmd[2] + "\".") : new Device.Result(0, "/dev/block/" + node + "\n");
            }
            if (deleteFailures > 0) { deleteFailures--; return new Device.Result(234, "Failed to delete device: Device or resource busy"); }
            try {
                if (node != null && deleteRecreates) { deleteTree(new File(sys, node)); add(node.replace("dm-", "dm-1"), cmd[2]); }
                else if (node != null && deleteRenames) add(node, "other_device");
                else if (node != null && !deleteKeeps) deleteTree(new File(sys, node));
            } catch (IOException e) {
                return new Device.Result(1, e.getMessage());
            }
            return new Device.Result(0, "");
        }
    }

    static void deleteTree(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteTree(c);
        f.delete();
    }

    static void all() throws Exception {
        // ------------------------------------------------------------------------------------ the fake HB, every rule
        t("ota: clear: stale -cow of a finished update (state none): planned without them, info line, stock table kept", () -> {
            Scenario s = stale("clearok");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            Engine.Check c = OtaTests.line(p, "leftover");
            eq(c.level, Engine.INFO, "leftover line");
            check(c.text.contains("system_a-cow, vendor_a-cow (2 MiB of super)") && c.text.contains("the stock table stays as it is"), c.text);
            eq(p.lp.cleared.toString(), "[system_a-cow, vendor_a-cow]", "cleared");
            noCowIn(p.lp.table);
            eq(p.lp.sourceTableSha256, Lp.readSlot(s.head, 0, false).sha256, "source table");
            check(p.id != null, "no plan id");
            check(OtaTests.line(p, "super").text.contains("without the space of system_a-cow, vendor_a-cow"), OtaTests.line(p, "super").text);
        });

        t("ota: clear: an empty cow group with no COW partition is carried as before; without leftovers the plan id has no cleared line", () -> {
            Scenario s = hb("clearnone");
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan");
            check(p.lp.cleared.isEmpty() && p.lp.freeBytesKept == p.lp.freeBytesBefore, "cleared " + p.lp.cleared);
        });

        t("ota: clear: an update being prepared (initiated) keeps the refusal", () -> {
            Scenario s = stale("clearinit");
            s.put("/metadata/ota/state", OtaTests.b(0x08, UpdateState.INITIATED));
            keepsRefusal(s, "update state is initiated, not none");
        });

        t("ota: clear: state cancelled or undecodable keeps the refusal", () -> {
            Scenario s = stale("clearcanc");
            s.put("/metadata/ota/state", OtaTests.b(0x08, 7));
            keepsRefusal(s, "update state is cancelled, not none");
            s.put("/metadata/ota/state", OtaTests.b(0xff));
            keepsRefusal(s, "update state is unknown");
        });

        t("ota: clear: merge-completed clears like none (libsnapshot's next update acknowledges it); with the boot indicator it stays pending", () -> {
            Scenario s = stale("clearmc");
            s.put("/metadata/ota/state", OtaTests.b(0x08, 0x05));
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            eq(OtaTests.line(p, "leftover").level, Engine.INFO, "leftover line");
            eq(p.lp.cleared.toString(), "[system_a-cow, vendor_a-cow]", "cleared");
            s.put("/metadata/ota/snapshot-boot", "_b".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            refused(s, "ota", "merge-completed");
            check(plan(s).lp == null, "planned with the boot indicator");
        });

        // the paths written out (not Snapshots.UPDATE_FILES): RemoveAllUpdateState's files besides snapshot-boot (that one
        // is pending, OtaTests), the QPR1 names stock 6.15.58 / 6.15.62 update_engine carries and the QPR2 one
        for (String f : new String[] {"/metadata/ota/rollback-indicator", "/metadata/ota/allow-forward-merge",
                "/metadata/ota/old-partition-metadata", "/metadata/ota/snapshot-boot-without-slot-switch"}) {
            t("ota: clear: " + f + " left by an unfinished stock clean-up keeps the refusal", () -> {
                Scenario s = stale("clearmark");
                s.put(f, new byte[0]);
                keepsRefusal(s, f + " is still there");
            });
        }

        t("ota: clear: a marker file seen by only one of exists() and the listing of /metadata/ota (a getattr denial, a file that came after the listing) keeps the refusal", () -> {
            for (int k = 0; k < 2; k++) {
                Scenario s = stale("clearmarkone" + k);
                String f = "/metadata/ota/rollback-indicator";
                s.put(f, new byte[0]);
                (k == 0 ? s.d.statDenied : s.d.unlisted).add(f);
                keepsRefusal(s, f + " is still there");
            }
        });

        t("ota: clear: snapshots/ or a COW device's holders that cannot be read, or /metadata/ota missing: refusal, never read as empty", () -> {
            Scenario s = stale("clearunread");
            s.d.unreadable.add("/metadata/ota/snapshots");
            keepsRefusal(s, "/metadata/ota/snapshots/ cannot be read");
            Scenario s2 = stale("clearnodir");
            deleteTree(s2.d.f("/metadata/ota"));
            keepsRefusal(s2, "/metadata/ota is missing, although an update ran");
        });

        t("ota: clear: AndroidDevice.list: a folder it cannot read throws, a missing one is empty", () -> {
            File w = DsuTests.dir("adlist");
            AndroidDevice ad = new AndroidDevice(new File(w, "work").getPath());
            File ok = new File(w, "ota"), closed = new File(w, "closed");
            new File(ok, "snapshots").mkdirs();
            closed.mkdirs();
            eq(ad.list(ok.getPath()).toString(), "[snapshots]", "readable");
            eq(ad.list(new File(w, "missing").getPath()).toString(), "[]", "missing");
            check(closed.setReadable(false, false), "chmod");
            boolean threw = false;
            try { ad.list(closed.getPath()); } catch (IOException e) { threw = e.getMessage().endsWith("cannot be read"); }
            closed.setReadable(true, false);
            check(threw || "root".equals(System.getProperty("user.name")), "an unreadable folder read as empty");
        });

        t("ota: clear: a snapshot status file of any partition keeps the refusal", () -> {
            Scenario s = stale("clearsnap");
            s.put("/metadata/ota/snapshots/odm_a", OtaTests.b(0x08, 0x01));
            keepsRefusal(s, "snapshot status files are still there: odm_a");
        });

        t("ota: clear: a state file that cannot be read (a folder in its place) keeps the refusal", () -> {
            Scenario s = stale("clearstatedir");
            s.d.f("/metadata/ota/state").delete();
            check(s.d.f("/metadata/ota/state").mkdirs(), "mkdir");
            keepsRefusal(s, "the update state is unknown (unreadable: ");
        });

        t("ota: clear: the running table's backup copy that does not parse keeps the refusal, nothing written", () -> {
            Scenario s = stale("clearbadbackup");
            long off = Lp.slotOffsets(Lp.geometry(s.head), 0)[1];
            s.head[(int) off + 300] ^= 0x01;   // a byte of its partition table: the tables checksum fails
            try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
            boolean bad = false;
            try { Lp.readSlot(s.head, 0, true); } catch (Lp.LpException x) { bad = true; }
            check(bad, "the flipped byte left a valid copy");
            Lp.readSlot(s.head, 0, false);
            keepsRefusal(s, "the backup copy of the running table does not parse");
        });

        t("ota: clear: a COW extent one sector into a running partition is refused, one that only touches it is cleared", () -> {
            Scenario s = stale("clearedge");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            Lp.Extent sx = m.find("system_ext_a").extents.get(0);
            long end = sx.targetData + sx.numSectors;
            m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, end - 1, 0));
            setTable(s, m);
            keepsRefusal(s, "vendor_a-cow overlaps system_ext_a in the running table");
            m = Lp.readSlot(s.head, 0, false);
            m.find("vendor_a-cow").extents.remove(1);
            m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, end, 0));
            setTable(s, m);
            Engine.Plan p = plan(s);
            eq(failing(p), null, "touching: " + p.checks);
            eq(p.lp.cleared.toString(), "[system_a-cow, vendor_a-cow]", "cleared");
        });

        t("ota: clear: COW partitions are found by their -cow name: one alone outside the cow group is a leftover refusal", () -> {
            Scenario s = hb("clearbyname");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.parts.add(Scenario.part("system_a-cow", "default", 400000, 2048));
            setTable(s, m);
            s.put("/metadata/ota/state", new byte[0]);
            keepsRefusal(s, "left system_a-cow (1 MiB of super) in the stock table");
            keepsRefusal(s, "cannot be cleared safely: the cow group is missing");
        });

        t("ota: clear: the *-cow cases shared with the PC installer (tools/devices/test/cow_cases.tsv, java=yes) decided alike", () -> {
            File f = new File(System.getProperty("gsi", ""), "tools/devices/test/cow_cases.tsv");
            check(f.isFile(), "no " + f + " (-Dgsi=the tree)");
            int n = 0;
            for (String l : Files.readAllLines(f.toPath())) {
                if (l.isEmpty() || l.startsWith("#")) continue;
                String[] c = l.split("\t");
                if (!c[4].equals("yes")) continue;
                n++;
                // the HB scenario runs slot a: {s} = _a, {o} = _b
                Scenario s = hb("cases" + n);
                List<String> cows = new ArrayList<>();
                for (String q : c[2].replace("{s}", "_a").replace("{o}", "_b").split(" ")) {
                    if (q.endsWith(UpdateState.COW)) cows.add(q);
                    else check(s.table.find(q) != null && (q.endsWith("_b") || !s.table.find(q).extents.isEmpty()),
                            c[0] + ": " + q + " is not in the HB table as the case has it (mark the row java=no)");
                }
                if (!cows.isEmpty()) s.addCow(cows.toArray(new String[0]));
                s.put("/metadata/ota/state", new byte[0]);
                if (!c[1].equals("none")) OtaTests.mergeStatus(s, c[1].equals("snapshotted") ? 2 : c[1].equals("merging") ? 3 : -1);
                String want = c[3].replace("{s}", "_a").replace("{o}", "_b");
                Engine.Plan p = plan(s);
                if (want.startsWith("stop:")) {
                    String why = failing(p);
                    check(why != null && p.lp == null, c[0] + ": planned " + p.checks);
                    check(why.startsWith("leftover:") || why.startsWith("ota:"), c[0] + ": refused by " + why);
                } else {
                    eq(failing(p), null, c[0] + ": " + p.checks);
                    List<String> got = new ArrayList<>(p.lp.cleared), exp = new ArrayList<>();
                    if (want.startsWith("clear:")) exp.addAll(Arrays.asList(want.substring(6).split(" ")));
                    java.util.Collections.sort(got);
                    java.util.Collections.sort(exp);
                    eq(got, exp, c[0] + ": cleared");
                }
            }
            check(n >= 8, "only " + n + " java=yes cases");
        });

        t("ota: clear: the two copies of the running table differ: refusal", () -> {
            Scenario s = stale("clearcopies");
            Lp.Metadata other = Lp.readSlot(s.head, 0, false);
            other.parts.remove(other.find("vendor_a-cow"));
            Lp.Geometry g = Lp.geometry(s.head);
            writeSlot(s.head, g, 0, other, false, true);
            try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
            keepsRefusal(s, "the two copies of the running table differ");
        });

        t("ota: clear: a cow group with a size limit keeps the refusal", () -> {
            Scenario s = stale("cleargroup");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            for (Lp.Group g : m.groups) if (g.name.equals("cow")) g.maxSize = 1L << 30;
            setTable(s, m);
            keepsRefusal(s, "the cow group is limited to 1073741824 bytes");
        });

        t("ota: clear: a -cow name outside the cow group, or another name inside it: refusal", () -> {
            Scenario s = stale("clearname");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.find("vendor_a-cow").group = "default";
            setTable(s, m);
            keepsRefusal(s, "vendor_a-cow in group default: not a COW partition");
            m.find("vendor_a-cow").group = "cow";
            Lp.Partition x = Scenario.part("odm_a", "cow", 300000, 2048);
            m.parts.add(x);
            setTable(s, m);
            keepsRefusal(s, "odm_a in group cow: not a COW partition");
        });

        t("ota: clear: a COW partition of the other slot or of no partition of the table: refusal", () -> {
            Scenario s = hb("clearslot");
            s.addCow("system_b-cow");
            s.put("/metadata/ota/state", new byte[0]);
            keepsRefusal(s, "system_b-cow is not of the running slot _a");
            Scenario s2 = hb("clearorphan");
            s2.addCow("odm_a-cow");
            s2.put("/metadata/ota/state", new byte[0]);
            keepsRefusal(s2, "odm_a-cow belongs to no partition odm_a");
            Scenario s3 = hb("clearempty");
            Lp.Metadata m = Lp.readSlot(s3.head, 0, false);
            m.parts.add(Scenario.part("odm_a", "group_oem_a", 0, 0));
            setTable(s3, m);
            s3.addCow("odm_a-cow");
            s3.put("/metadata/ota/state", new byte[0]);
            keepsRefusal(s3, "odm_a-cow belongs to no partition odm_a");
        });

        t("ota: clear: a COW extent over a running partition, or not linear: refusal", () -> {
            Scenario s = stale("clearover");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            Lp.Extent e = m.find("system_a").extents.get(0);
            m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, e.targetData + 8, 0));
            setTable(s, m);
            keepsRefusal(s, "vendor_a-cow overlaps system_a in the running table");
            m = Lp.readSlot(s.head, 0, false);
            m.find("vendor_a-cow").extents.remove(1);
            m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 1, 0, 0));   // LP_TARGET_TYPE_ZERO
            setTable(s, m);
            keepsRefusal(s, "vendor_a-cow has an extent that is not linear on super");
            m = Lp.readSlot(s.head, 0, false);
            m.find("vendor_a-cow").extents.remove(1);
            m.find("vendor_a-cow").extents.add(new Lp.Extent(8, 0, 400000, 1));   // on a second block device
            setTable(s, m);
            keepsRefusal(s, "vendor_a-cow has an extent that is not linear on super");
        });

        t("ota: clear: a COW device held by another device or mounted keeps the refusal", () -> {
            Scenario s = stale("clearheld");
            s.d.holders.put("vendor_a-cow", new ArrayList<>(Arrays.asList("dm-42")));
            keepsRefusal(s, "/dev/block/mapper/vendor_a-cow is held by dm-42");
            Scenario s2 = stale("clearmounted");
            s2.d.running.put("system_a-cow", "/mnt/scratch");
            keepsRefusal(s2, "/dev/block/mapper/system_a-cow is mounted at /mnt/scratch");
        });

        t("ota: clear: install unmaps exactly the stale COW devices before the first write; the dry run only says WOULD", () -> {
            Scenario s = stale("clearrun");
            String id = checkOk(s);
            Map<String, String> before = s.snapshot();
            byte[] sup0 = s.superBytes();
            eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
            check(s.d.events.stream().noneMatch(e -> e.startsWith("dmRemove")), "dry unmapped: " + s.d.events);
            check(s.d.events.contains("dmProbe system_a-cow") && s.d.events.contains("dmProbe vendor_a-cow"), "dry run did not ask dmctl: " + s.d.events);
            String dryLog = String.join("\n", s.d.log);
            check(dryLog.contains("WOULD: unmap system_a-cow (/dev/block/mapper/system_a-cow = /dev/block/dm-")
                    && dryLog.contains(", holders: none; left by a finished XGIMI update, its space goes to slot b)"), "dry log " + dryLog);
            eq(s.snapshot(), before, "dry wrote");
            check(Arrays.equals(s.superBytes(), sup0), "dry wrote super");
            s.d.events.clear();
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
            List<String> ev = s.d.events;
            int first = -1;
            for (int i = 0; i < ev.size(); i++) if (ev.get(i).startsWith("hal ") || ev.get(i).startsWith("write-open")) { first = i; break; }
            int a = ev.indexOf("dmRemove system_a-cow"), v = ev.indexOf("dmRemove vendor_a-cow");
            check(a >= 0 && v >= 0 && first > Math.max(a, v), "order: " + ev);
            eq(ev.stream().filter(e -> e.startsWith("dmRemove")).count(), 2L, "unmapped only the two: " + ev);
            check(s.d.dm.containsKey("system_a") && s.d.dm.containsKey("vendor_a") && !s.d.dm.containsKey("system_a-cow"), "dm " + s.d.dm.keySet());
            byte[] sup1 = s.superBytes();
            Lp.Geometry g = Lp.geometry(s.head);
            for (long off : Lp.slotOffsets(g, 0))
                check(Arrays.equals(Arrays.copyOfRange(sup0, (int) off, (int) off + g.maxSize), Arrays.copyOfRange(sup1, (int) off, (int) off + g.maxSize)), "running table copy at " + off);
            Lp.Metadata nt = Lp.readSlot(sup1, 1, false);
            noCowIn(nt);
            for (Lp.Partition q : Lp.readSlot(sup0, 0, false).parts) {
                if (q.name.endsWith("-cow")) continue;
                for (Lp.Extent e : q.extents)
                    check(Arrays.equals(Arrays.copyOfRange(sup0, (int) (e.targetData * 512), (int) ((e.targetData + e.numSectors) * 512)),
                            Arrays.copyOfRange(sup1, (int) (e.targetData * 512), (int) ((e.targetData + e.numSectors) * 512))), q.name + " bytes changed");
            }
        });

        t("ota: clear: a COW device the kernel keeps at install: stops before any write, nothing written", () -> {
            Scenario s = stale("clearkept");
            String id = checkOk(s);
            s.d.dmOpen.add("vendor_a-cow");
            Map<String, String> before = s.snapshot();
            byte[] sup0 = s.superBytes();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "install rc");
            check(s.d.events.contains("dmRemove refused vendor_a-cow"), "events " + s.d.events);
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal ") || e.startsWith("write-open") || e.startsWith("dmCreate")), "wrote: " + s.d.events);
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(s.superBytes(), sup0), "super");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
            String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
            check(rep.contains("FAILED at leftover: /dev/block/mapper/vendor_a-cow is in use and cannot be unmapped"), rep);
        });

        t("ota: clear: dmctl cannot tell for one cleared COW: the dry run and the install stop there, nothing written", () -> {
            Scenario s = stale("cleardmctl");
            String id = checkOk(s);
            s.d.dmctlBroken.add("vendor_a-cow");
            Map<String, String> before = s.snapshot();
            byte[] sup0 = s.superBytes();
            eq(RootMain.run(s.d, "dry", id, QUIET), 1, "dry rc");
            String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), java.nio.charset.StandardCharsets.UTF_8);
            check(rep.contains("FAILED at leftover: cannot tell whether /dev/block/mapper/vendor_a-cow can be unmapped (dmctl getpath vendor_a-cow did not run (rc 127))"), "dry report " + rep);
            s.d.events.clear();
            eq(RootMain.run(s.d, "install", id, QUIET), 1, "install rc");
            check(s.d.events.contains("dmRemove cannot tell vendor_a-cow"), "events " + s.d.events);
            check(s.d.events.stream().noneMatch(e -> e.startsWith("hal ") || e.startsWith("write-open") || e.startsWith("dmCreate")), "wrote: " + s.d.events);
            eq(s.snapshot(), before, "partitions");
            check(Arrays.equals(s.superBytes(), sup0), "super");
            eq(s.d.prop("sys.lumen.dsu.state"), "failed_stock_safe", "state");
        });

        t("ota: clear: dmctl: getpath and sysfs must agree, a dmctl that did not run is never 'removed', delete retried, sysfs decides", () -> {
            File sys = DsuTests.dir("sysblock");
            List<Long> pauses = new ArrayList<>();
            List<String> log = new ArrayList<>();
            FakeDmctl f = new FakeDmctl(sys);
            DmCtl dc = new DmCtl(f, sys, pauses::add);
            // no such device: dmctl says so (rc 234), nothing deleted
            eq(dc.probe("system_a-cow"), "", "absent");
            check(dc.remove("system_a-cow", log::add), "absent removed");
            eq(f.calls.toString(), "[getpath system_a-cow, getpath system_a-cow]", "calls absent");
            // a mapped one: dm-7, deleted once, gone from sysfs
            f.add("dm-7", "system_a-cow");
            f.add("dm-3", "system_a");
            eq(dc.probe("system_a-cow"), "dm-7", "probe");
            f.calls.clear();
            check(dc.remove("system_a-cow", log::add), "removed");
            eq(f.calls.toString(), "[getpath system_a-cow, delete system_a-cow]", "calls");
            check(!new File(sys, "dm-7").exists() && new File(sys, "dm-3").exists(), "sysfs");
            check(log.get(0).equals("dmctl delete system_a-cow (dm-7), try 1: rc 0"), "log " + log);
            // dmctl that cannot tell: never read as no device, never as removed
            Object[][] bad = {{127, "dmctl: not found", true}, {124, "timeout", true}, {127, "dmctl: not found", false}, {124, "timeout", false},
                    {0, "/dev/block/dm-9", true}, {0, "something else", true}, {1, "/dev/block/dm-8", true}, {0, "/dev/block/dm-3", false},
                    {0, "/dev/block/dm-88", true}, {0, "/dev/dm-8", true}};
            for (Object[] b : bad) {
                if ((Boolean) b[2]) f.add("dm-8", "vendor_a-cow"); else deleteTree(new File(sys, "dm-8"));
                f.getpathRc = (Integer) b[0];
                f.getpathOut = (String) b[1];
                f.calls.clear();
                boolean threw = false;
                try { dc.probe("vendor_a-cow"); } catch (IOException e) { threw = true; }
                check(threw, "probe " + Arrays.toString(b));
                threw = false;
                try { dc.remove("vendor_a-cow", log::add); } catch (IOException e) { threw = true; }
                check(threw, "remove " + Arrays.toString(b));
                check(f.calls.stream().noneMatch(c -> c.startsWith("delete")), "deleted " + Arrays.toString(b));
            }
            f.getpathRc = null;
            // EBUSY twice (a probe holding it for a moment), then gone: three deletes, two pauses of 400 ms
            f.add("dm-8", "vendor_a-cow");
            f.deleteFailures = 2;
            f.calls.clear();
            check(dc.remove("vendor_a-cow", log::add), "removed after retries");
            eq(f.calls.stream().filter(c -> c.startsWith("delete")).count(), 3L, "deletes");
            eq(pauses.toString(), "[400, 400]", "pauses");
            // the kernel keeps it although dmctl says 0: five deletes, then false
            f.add("dm-8", "vendor_a-cow");
            f.deleteKeeps = true;
            pauses.clear();
            f.calls.clear();
            check(!dc.remove("vendor_a-cow", log::add), "kept device reported removed");
            eq(f.calls.stream().filter(c -> c.startsWith("delete")).count(), 5L, "deletes");
            eq(pauses.size(), 4, "pauses");
            // gone, and its number taken by another device at once: removed
            f.deleteKeeps = false;
            f.deleteRenames = true;
            check(dc.remove("vendor_a-cow", log::add), "number reused");
            // gone from its node, and the name made again on another one at once: not removed
            f.deleteRenames = false;
            f.add("dm-8", "vendor_a-cow");
            f.deleteRecreates = true;
            check(!dc.remove("vendor_a-cow", log::add), "a name made again on dm-18 read as removed");
            f.deleteRecreates = false;
            // holders by sysfs (dm-N/holders): none, one, the folder unreadable or missing = cannot tell
            deleteTree(sys);
            sys.mkdirs();
            f.add("dm-4", "system_a-cow");
            new File(sys, "dm-4/holders").mkdirs();
            eq(dc.holders("system_a-cow").toString(), "[]", "no holders");
            eq(dc.holders("vendor_a-cow").toString(), "[]", "no device");
            new File(sys, "dm-4/holders/dm-6").mkdirs();
            eq(dc.holders("system_a-cow").toString(), "[dm-6]", "held");
            deleteTree(new File(sys, "dm-4/holders"));
            boolean thr = false;
            try { dc.holders("system_a-cow"); } catch (IOException e) { thr = e.getMessage().endsWith("cannot be read"); }
            check(thr, "a holders folder that cannot be read taken as none");
            deleteTree(new File(sys, "dm-4"));   // dmctl answers from sysfs: the blind probe below must find no device
            // sysfs that cannot be read
            DmCtl blind = new DmCtl(f, new File(sys, "missing"), pauses::add);
            boolean threw = false;
            try { blind.probe("system_a-cow"); } catch (IOException e) { threw = true; }
            check(threw, "unreadable sysfs");
            threw = false;
            try { blind.holders("system_a-cow"); } catch (IOException e) { threw = true; }
            check(threw, "unreadable sysfs: holders");
        });

        t("ota: clear: the write guard unmaps only the plan's stale COW partitions and lets lumen_dsu_system over them only then", () -> {
            Scenario s = stale("clearguard");
            Engine e = new Engine(s.d, null);
            Engine.Plan p = e.check();
            eq(failing(p), null, "plan");
            Engine.WriteGuard w = e.new WriteGuard(p);
            w.allowUnmap("system_a-cow");
            w.allowUnmap("vendor_a-cow");
            for (String bad : new String[] {"system_a", "vendor_a", "system_a-base", "product_a-cow", "lumen_dsu_system"}) {
                boolean refusedIt = false;
                try { w.allowUnmap(bad); } catch (Engine.Failure f) { refusedIt = f.getMessage().contains("refused to unmap"); }
                check(refusedIt, "unmap of " + bad + " allowed");
            }
            // a placement over the stale COW space: allowed with the plan's cleared list, refused without it
            Lp.Partition c = Lp.readSlot(s.head, 0, false).find("system_a-cow");
            Lp.Placement sy = p.lp.placed.get("system_b");
            List<long[]> over = new ArrayList<>();
            over.add(new long[] {c.extents.get(0).targetData, sy.numSectors});
            Lp.Placement moved = new Lp.Placement("system_b", c.extents.get(0).targetData, sy.numSectors);
            p.lp.placed.put("system_b", moved);
            w.allowDm("lumen_dsu_system", over);
            p.lp.cleared.remove("system_a-cow");
            boolean refusedIt = false;
            try { w.allowDm("lumen_dsu_system", over); } catch (Engine.Failure f) { refusedIt = f.getMessage().contains("overlaps system_a-cow"); }
            check(refusedIt, "placement over a COW partition the plan does not clear was allowed");
            refusedIt = false;
            try { w.allowUnmap("system_a-cow"); } catch (Engine.Failure f) { refusedIt = true; }
            check(refusedIt, "unmap of a name the plan does not clear");
            // a placement over stock system_a stays refused with a cleared list; a cleared name outside the cow group too
            Lp.Extent sa = Lp.readSlot(s.head, 0, false).find("system_a").extents.get(0), va = Lp.readSlot(s.head, 0, false).find("vendor_a").extents.get(0);
            for (Lp.Extent e2 : new Lp.Extent[] {sa, va}) {
                p.lp.placed.put("system_b", new Lp.Placement("system_b", e2.targetData, sy.numSectors));
                List<long[]> ex = new ArrayList<>();
                ex.add(new long[] {e2.targetData, sy.numSectors});
                p.lp.cleared.add("vendor_a");
                refusedIt = false;
                try { w.allowDm("lumen_dsu_system", ex); } catch (Engine.Failure f) { refusedIt = f.getMessage().contains("overlaps"); }
                check(refusedIt, "placement over stock at " + e2.targetData + " allowed");
                p.lp.cleared.remove("vendor_a");
            }
            // unmap: a cleared name of the other slot, or one outside the cow group, refused by the running table
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.parts.add(Scenario.part("system_b-cow", "cow", 400000, 2048));
            m.parts.add(Scenario.part("odm_a-cow", "default", 410000, 2048));
            p.head = Scenario.buildHead(m, 3, 65536, 4096);
            for (String bad : new String[] {"system_b-cow", "odm_a-cow"}) {
                p.lp.cleared.add(bad);
                refusedIt = false;
                try { w.allowUnmap(bad); } catch (Engine.Failure f) { refusedIt = f.getMessage().contains("refused to unmap " + bad); }
                check(refusedIt, "unmap of " + bad + " allowed");
            }
        });

        t("ota: clear: the same COW names in another metadata copy (the spare slot) stay taken", () -> {
            Scenario s = stale("clearspare");
            // slot b's old table names system_b-cow at X (old leftovers, counted free there); the spare slot names
            // system_a-cow at X1 and system_b-cow at X2, the first free space: both must stay taken
            Lp.Metadata run = Lp.readSlot(s.head, 0, false);
            long end = 0;
            for (Lp.Partition q : run.parts) for (Lp.Extent e : q.extents) end = Math.max(end, e.targetData + e.numSectors);
            long x1 = (end + 2047) / 2048 * 2048, x2 = x1 + 32768;
            Lp.Metadata tgt = Lp.readSlot(s.head, 1, false);
            tgt.parts.add(Scenario.part("system_b-cow", "cow", x2, 32768));
            Lp.Group cg = new Lp.Group(); cg.name = "cow"; tgt.groups.add(cg);
            Lp.Metadata spare = Lp.readSlot(s.head, 2, false);
            spare.find("system_a-cow").extents.clear();
            spare.find("system_a-cow").extents.add(new Lp.Extent(32768, 0, x1, 0));
            spare.parts.add(Scenario.part("system_b-cow", "cow", x2, 32768));
            Lp.Geometry g = Lp.geometry(s.head);
            writeSlot(s.head, g, 1, tgt, true, true);
            writeSlot(s.head, g, 2, spare, true, true);
            try (RandomAccessFile r = new RandomAccessFile(s.d.f(s.d.byName("super")), "rw")) { r.seek(0); r.write(s.head); }
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            eq(p.lp.ignoredOld.toString(), "[system_b-cow]", "old");
            for (Lp.Placement pl : p.lp.placed.values())
                check(pl.startSector >= x2 + 32768 || pl.startSector + pl.numSectors <= x1, pl.name + " at " + pl.startSector + " over the spare slot's COW names");
        });

        t("ota: clear: an old target-table name outside group cow stays taken in Lp even when named old COW", () -> {
            Scenario s = stale("clearoldgrp");
            Lp.Geometry g = Lp.geometry(s.head);
            List<Lp.Metadata> all = new ArrayList<>();
            for (int sl = 0; sl < g.slotCount; sl++) { all.add(Lp.readSlot(s.head, sl, false)); all.add(Lp.readSlot(s.head, sl, true)); }
            long x = -1;
            for (long[] gap : gaps(all.get(0).bdevs.get(0), all.toArray(new Lp.Metadata[0]))) if (gap[1] - gap[0] >= 65536) { x = gap[0]; break; }
            check(x > 0, "no gap");
            Lp.Metadata tgt = Lp.readSlot(s.head, 1, false);
            tgt.parts.add(Scenario.part("system_b-cow", "default", x, 65536));
            writeSlot(s.head, g, 1, tgt, true, true);
            Lp.Spec sp = z9xSpec("_a", "_b");
            sp.fresh.put(Profile.SYSTEM, 8L << 20);
            sp.share.clear(); sp.share.addAll(Profile.HB.share); sp.drop.clear();
            sp.staleCow.addAll(Arrays.asList("system_a-cow", "vendor_a-cow"));
            sp.staleOld.add("system_b-cow");
            Lp.Plan lp = Lp.planInactive(s.head, sp);
            for (Lp.Placement pl : lp.placed.values())
                check(pl.startSector >= x + 65536 || pl.startSector + pl.numSectors <= x, pl.name + " at " + pl.startSector + " over system_b-cow of group default");
        });

        t("ota: clear: the old target table's COW counts only when it is in group cow and not mapped", () -> {
            Scenario s = stale("clearoldunit");
            Lp.Metadata m = Lp.readSlot(s.head, 1, false);
            m.parts.add(Scenario.part("system_b-cow", "cow", 400000, 2048));
            m.parts.add(Scenario.part("vendor_b-cow", "cow", 402048, 2048));
            m.parts.add(Scenario.part("product_b-cow", "default", 404096, 2048));
            s.d.dm.put("vendor_b-cow", new ArrayList<>());
            eq(Snapshots.staleOld(s.d, m, null).toString(), "[system_b-cow]", "old COW");
        });

        t("ota: clear: Lp refuses stale names that are not -cow partitions of group cow, and old ones without proven stale ones", () -> {
            Scenario s = stale("clearlp");
            for (String bad : new String[] {"system_a", "odm_a-cow"}) {
                Lp.Spec sp = z9xSpec("_a", "_b");
                sp.fresh.put(Profile.SYSTEM, 8L << 20);
                sp.share.clear(); sp.share.addAll(Profile.HB.share); sp.drop.clear();
                sp.staleCow.addAll(Arrays.asList("system_a-cow", "vendor_a-cow", bad));
                boolean refusedIt = false;
                try { Lp.planInactive(s.head, sp); } catch (Lp.LpException x) { refusedIt = x.getMessage().contains("stale COW partition " + bad); }
                check(refusedIt, bad + " accepted as stale");
            }
            // a -cow name outside group cow, or another name inside it, never counts as stale
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.find("vendor_a-cow").group = "default";
            m.parts.add(Scenario.part("odm_a", "cow", 400000, 2048));
            byte[] crafted = Scenario.buildHead(m, 3, 65536, 4096);
            for (String bad : new String[] {"vendor_a-cow", "odm_a"}) {
                Lp.Spec c = z9xSpec("_a", "_b");
                c.fresh.put(Profile.SYSTEM, 8L << 20);
                c.share.clear(); c.share.addAll(Profile.HB.share); c.drop.clear();
                c.staleCow.addAll(Arrays.asList("system_a-cow", "vendor_a-cow", bad));
                boolean r = false;
                try { Lp.planInactive(crafted, c); } catch (Lp.LpException x) { r = x.getMessage().contains("stale COW partition " + bad); }
                check(r, bad + " accepted as stale in a crafted table");
            }
            // an old name that is no -cow partition
            Lp.Spec o = z9xSpec("_a", "_b");
            o.fresh.put(Profile.SYSTEM, 8L << 20);
            o.share.clear(); o.share.addAll(Profile.HB.share); o.drop.clear();
            o.staleCow.addAll(Arrays.asList("system_a-cow", "vendor_a-cow"));
            o.staleOld.add("system_b");
            boolean r2 = false;
            try { Lp.planInactive(s.head, o); } catch (Lp.LpException x) { r2 = x.getMessage().contains("old COW partition system_b"); }
            check(r2, "old name without -cow accepted");
            Lp.Spec sp = z9xSpec("_a", "_b");
            sp.fresh.put(Profile.SYSTEM, 8L << 20);
            sp.share.clear(); sp.share.addAll(Profile.HB.share); sp.drop.clear();
            sp.staleOld.add("system_b-cow");
            boolean refusedIt = false;
            try { Lp.planInactive(hb("clearlp2").head, sp); } catch (Lp.LpException x) { refusedIt = x.getMessage().contains("without proven stale ones"); }
            check(refusedIt, "old COW accepted alone");
        });

        t("ota: clear: a table with update_engine's alignment of 512 and an odd end: every placement still 4 KiB aligned", () -> {
            Scenario s = hb("clearalign");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.bdevs.get(0).alignment = 512;
            Lp.Extent e = m.find("system_ext_a").extents.get(0);
            m.find("system_ext_a").extents.set(0, new Lp.Extent(e.numSectors - 1, 0, e.targetData, 0));
            byte[] head = Scenario.buildHead(m, 3, 65536, 4096);
            Lp.Spec sp = z9xSpec("_a", "_b");
            sp.fresh.put(Profile.SYSTEM, 8L << 20);
            sp.share.clear(); sp.share.addAll(Profile.HB.share); sp.drop.clear();
            Lp.Plan lp = Lp.planInactive(head, sp);
            for (Lp.Placement pl : lp.placed.values()) eq(pl.startSector % 8, 0L, pl.name + " at sector " + pl.startSector);
            eq(lp.placed.get("system_b").startSector, (e.targetData + e.numSectors - 1 + 7) / 8 * 8, "system_b right after the odd end, rounded up to 4 KiB");
        });

        t("ota: clear: a running table an update wrote (READONLY|UPDATED): fresh partitions lose UPDATED, shared ones keep theirs", () -> {
            Scenario s = hb("clearattr");
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            for (Lp.Partition q : m.parts) if (q.name.endsWith("_a")) q.attributes = 5;
            byte[] head = Scenario.buildHead(m, 3, 65536, 4096);
            Lp.Spec sp = z9xSpec("_a", "_b");
            sp.fresh.put(Profile.SYSTEM, 8L << 20);
            sp.share.clear(); sp.share.addAll(Profile.HB.share); sp.drop.clear();
            Lp.Plan lp = Lp.planInactive(head, sp);
            eq(lp.table.find("system_b").attributes, 1, "fresh system_b");
            check(!Profile.HB.share.isEmpty(), "HB shares nothing");
            for (String sh : Profile.HB.share) eq(lp.table.find(sh + "_b").attributes, 5, "shared " + sh + "_b");
        });

        t("ota: clear: a running table a stock update wrote (only its own slot's group, no _b entries): the target group is it renamed, same limit", () -> {
            Scenario s = hb("cleargrp");
            // what an update into slot a leaves (liblp in-place copy): the _a partitions with their data, no _b entries,
            // only group_oem_a
            Lp.Metadata m = Lp.readSlot(s.head, 0, false);
            m.parts.removeIf(q -> q.name.endsWith("_b"));
            m.groups.removeIf(g -> g.name.equals("group_oem_b"));
            eq(m.groups.stream().map(g -> g.name).collect(java.util.stream.Collectors.toList()).toString(), "[default, group_oem_a]", "groups");
            setTable(s, m);
            Engine.Plan p = plan(s);
            eq(failing(p), null, "plan: " + p.checks);
            Lp.Group gb = null;
            for (Lp.Group g : p.lp.table.groups) if (g.name.equals("group_oem_b")) gb = g;
            check(gb != null && gb.maxSize == 400 * Scenario.MIB, "target group " + p.lp.table.groups);
            eq(p.lp.table.find("system_b").group, "group_oem_b", "system_b group");
        });

        // -------------------------------------------------------------------------------------------- real heads
        byte[] z9x = cowHead("z9x"), rs30 = cowHead("rs30");
        // required: without them these cases and the lp_busy_* mutants would not run while the suite still looked green
        t("ota: clear: the real super heads are given (LF_COW_HEADS: a Z9X G0082 and an RS30 G0155 head)", () ->
                check(z9x != null && rs30 != null, "missing real heads: run with LF_COW_HEADS naming the Z9X G0082 and the RS30 G0155 super head"));
        if (z9x != null) {
            t("ota: clear: real Z9X G0082 head after 2 stock full OTAs: 0 MiB free, cleared like libsnapshot the image fits, nothing over stock", () -> {
                byte[] head = afterOtas(z9x, 2);
                Lp.Metadata a = Lp.readSlot(head, 0, false), b = Lp.readSlot(head, 1, false);
                List<String> stale = cowNames(a), old = cowNames(b);
                eq(stale.toString(), "[system_a-cow, vendor_a-cow]", "running COW (the 6.15.58 COW fills super after system and vendor)");
                eq(old.toString(), "[system_b-cow, vendor_b-cow]", "slot b's old COW");
                Lp.BlockDevice bd = a.bdevs.get(0);
                eq(bd.alignment, 512, "the update's table names update_engine's alignment");
                long free0 = Lp.freeBytes(Lp.busy(head, Lp.geometry(head)), bd, 8);
                check(free0 < (16L << 20), "free before: " + (free0 >> 20) + " MiB");
                boolean refusedIt = false;
                try { Lp.planInactive(head, z9xSpec("_a", "_b")); } catch (Lp.LpException x) { refusedIt = x.getMessage().startsWith("source table has -cow partitions"); }
                check(refusedIt, "planned with -cow and no proof");
                Lp.Spec onlyRunning = z9xSpec("_a", "_b");
                onlyRunning.staleCow.addAll(stale);
                refusedIt = false;
                try { Lp.planInactive(head, onlyRunning); } catch (Lp.LpException x) { refusedIt = x.getMessage().contains("no free region"); }
                check(refusedIt, "slot b's old COW (same space, Android ignores that table) must also count as free, else no room");
                Lp.Spec sp = z9xSpec("_a", "_b");
                sp.staleCow.addAll(stale);
                sp.staleOld.addAll(old);
                Lp.Plan lp = Lp.planInactive(head, sp);
                eq(lp.cleared, stale, "cleared");
                eq(lp.ignoredOld, old, "old");
                noCowIn(lp.table);
                overlapsOnlyCow(head, lp);
                check(lp.freeBytesBefore > (1800L << 20) && lp.freeBytesKept < (16L << 20), "free " + (lp.freeBytesBefore >> 20) + " / kept " + (lp.freeBytesKept >> 20));
                eq(lp.table.find("vendor_b").extents.get(0).targetData, a.find("vendor_a").extents.get(0).targetData, "vendor shared in place");
                System.out.println("     Z9X after 2 OTAs: " + (lp.freeBytesKept >> 20) + " MiB free with the leftovers, " + (lp.freeBytesBefore >> 20)
                        + " MiB once cleared; system_b at sector " + lp.placed.get("system_b").startSector + " (" + (lp.placed.get("system_b").bytes() >> 20) + " MiB)");
            });

            t("ota: clear: real Z9X head after 1 stock full OTA (stock in b, slot a factory): cleared, the image fits", () -> {
                byte[] head = afterOtas(z9x, 1);
                Lp.Metadata b = Lp.readSlot(head, 1, false);
                Lp.Spec sp = z9xSpec("_b", "_a");
                sp.staleCow.addAll(cowNames(b));
                Lp.Plan lp = Lp.planInactive(head, sp);
                eq(lp.cleared.toString(), "[system_b-cow, vendor_b-cow]", "cleared");
                eq(lp.table.find("system_a").group, "group_oem_a", "target group renamed from the running table's group_oem_b");
                check(lp.ignoredOld.isEmpty(), "old " + lp.ignoredOld);
                noCowIn(lp.table);
                overlapsOnlyCow(head, lp);
                check(lp.freeBytesBefore > (1800L << 20), "free " + (lp.freeBytesBefore >> 20));
            });

            t("ota: clear: the fake Z9X on the real head after 2 OTAs: check, dry run and install; stock bytes and tables byte-identical", () -> {
                Scenario s = Z9xTests.z9xAt("clearz9x", "6.15.58");
                useHead(s, afterOtas(z9x, 2));
                s.put("/metadata/ota/state", new byte[0]);
                Lp.Metadata run = Lp.readSlot(s.head, 0, false);
                List<String> stock = Arrays.asList("system_a", "vendor_a", "product_a", "system_ext_a");
                Map<String, String> fp0 = fingerprint(s, run, stock, 0, 2);
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.lp.cleared.toString(), "[system_a-cow, vendor_a-cow]", "cleared");
                eq(p.lp.ignoredOld.toString(), "[system_b-cow, vendor_b-cow]", "old");
                eq(RootMain.run(s.d, "dry", id, QUIET), 0, "dry rc");
                eq(fingerprint(s, run, stock, 0, 2), fp0, "dry run changed stock");
                s.d.events.clear();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
                eq(fingerprint(s, run, stock, 0, 2), fp0, "stock extents or the running / spare tables changed");
                eq(s.d.events.stream().filter(e -> e.startsWith("dmRemove")).count(), 2L, "unmapped " + s.d.events);
                byte[] head1;
                try (Blk bk = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) { head1 = bk.read(0, s.head.length); }
                Lp.Metadata nt = Lp.readSlot(head1, 1, false), nb = Lp.readSlot(head1, 1, true);
                eq(nt.sha256, nb.sha256, "both copies of the new table");
                noCowIn(nt);
                for (String n : stock) {
                    Lp.Partition q = run.find(n);
                    for (Lp.Partition np : nt.parts)
                        for (Lp.Extent ne : np.extents)
                            for (Lp.Extent e : q.extents)
                                if (!np.name.equals("vendor_b"))
                                    check(ne.targetData >= e.targetData + e.numSectors || ne.targetData + ne.numSectors <= e.targetData, np.name + " over " + n);
                }
                String log = String.join("\n", s.d.log);
                check(log.contains("unmapped system_a-cow") && log.contains("unmapped vendor_a-cow"), "log");
            });
        }
        if (z9x != null) {
            t("ota: clear: the fake Z9X on the real head after 1 OTA, stock in slot b: install to a; stock _b bytes and slot b's table byte-identical", () -> {
                Scenario s = Z9xTests.z9xAt("clearz9xb", "6.15.58");
                runOnB(s);
                useHead(s, afterOtas(z9x, 1), 1);
                Lp.Metadata run = Lp.readSlot(s.head, 1, false);
                List<String> stock = Arrays.asList("system_b", "vendor_b", "product_b", "system_ext_b");
                Map<String, String> fp0 = fingerprint(s, run, stock, 1, 2);
                String id = checkOk(s);
                Engine.Plan p = plan(s);
                eq(p.lp.cleared.toString(), "[system_b-cow, vendor_b-cow]", "cleared");
                check(p.lp.ignoredOld.isEmpty(), "slot a holds the factory table: " + p.lp.ignoredOld);
                s.d.events.clear();
                eq(RootMain.run(s.d, "install", id, QUIET), 0, "install rc " + s.d.log);
                eq(fingerprint(s, run, stock, 1, 2), fp0, "stock _b extents or slot b's / the spare table changed");
                check(s.d.events.contains("dmRemove system_b-cow") && s.d.events.contains("dmRemove vendor_b-cow"), "events " + s.d.events);
                check(s.d.dm.containsKey("system_b") && s.d.dm.containsKey("vendor_b"), "stock devices unmapped: " + s.d.dm.keySet());
                byte[] head1;
                try (Blk bk = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) { head1 = bk.read(0, s.head.length); }
                Lp.Metadata nt = Lp.readSlot(head1, 0, false);
                noCowIn(nt);
                eq(nt.find("system_a").group, "group_oem_a", "system_a group");
                eq(nt.find("vendor_a").extents.get(0).targetData, run.find("vendor_b").extents.get(0).targetData, "vendor shared");
                eq(s.d.prop("sys.lumen.dsu.state"), "done", "state");
            });
        }
        if (z9x != null) SlotSetTests.realHead(z9x);
        if (z9x != null) retry(z9x);
        if (rs30 != null) {
            t("ota: clear: real RS30 G0155 head with the stale *_b-cow its stock OTA left: planned over them only", () -> {
                Lp.Metadata b = Lp.readSlot(rs30, 1, false);
                List<String> stale = cowNames(b);
                eq(stale.toString(), "[system_b-cow, vendor_b-cow, product_b-cow, system_ext_b-cow]", "the unit's leftovers");
                for (Lp.Partition q : b.parts) if (q.name.endsWith("-cow")) eq(q.group, "cow", q.name + " group");
                Lp.Spec sp = z9xSpec("_b", "_a");
                boolean refusedIt = false;
                try { Lp.planInactive(rs30, sp); } catch (Lp.LpException x) { refusedIt = x.getMessage().startsWith("source table has -cow partitions"); }
                check(refusedIt, "planned without the proof");
                sp.staleCow.addAll(stale);
                Lp.Plan lp = Lp.planInactive(rs30, sp);
                noCowIn(lp.table);
                overlapsOnlyCow(rs30, lp);
                check(lp.freeBytesBefore > lp.freeBytesKept + (1000L << 20), "free " + (lp.freeBytesBefore >> 20) + " / kept " + (lp.freeBytesKept >> 20));
                System.out.println("     RS30: " + (lp.freeBytesKept >> 20) + " MiB free with its leftovers, " + (lp.freeBytesBefore >> 20)
                        + " MiB once cleared; system_a at sector " + lp.placed.get("system_a").startSector);
            });
        }
    }

    /** the Z9X spec of the Live image with Google services: system + blobs + add-on, as on a 1.1.0 beta */
    static Lp.Spec z9xGoogle(long system) {
        Lp.Spec sp = z9xSpec("_a", "_b");
        sp.fresh.put(Profile.SYSTEM, system);
        sp.fresh.put(Google.PART, 431L << 20);
        sp.drop.remove(Google.PART);
        return sp;
    }

    /** head with the plan's new table in its target slot's two copies, as the install's table step leaves it */
    static byte[] withTable(byte[] head, Lp.Plan p) {
        byte[] h = head.clone();
        for (long off : new long[] { p.primaryOffset, p.backupOffset }) {
            Arrays.fill(h, (int) off, (int) off + p.metadataMaxSize, (byte) 0);
            System.arraycopy(p.blob, 0, h, (int) off, p.blob.length);
        }
        return h;
    }

    /**
     * A permanent install into slot b that never started (a user report, a factory-fresh G0082 on 6.15.62): MBoot falls
     * back to stock a, slot b keeps the new table naming system_b, lumen_blobs_b and lumen_gapps_addon_b. The retry from Live
     * must fit into the same space; before, it counted that table as taken and had 415 MiB of 4404 left.
     */
    static void retry(byte[] z9x) {
        t("ota: retry: real Z9X G0082 factory head: the first plan needs no old space; after it the retry plans the same table in slot b's old space", () -> {
            Lp.Spec sp = z9xGoogle(1090953216L);
            Lp.Plan p1 = Lp.planInactive(z9x, sp);
            check(p1.reusedOld.isEmpty(), "first plan reused " + p1.reusedOld);
            byte[] h = withTable(z9x, p1);
            Lp.Geometry g = Lp.geometry(h);
            long freeOld = Lp.freeBytes(Lp.busy(h, g), Lp.readSlot(h, 0, false).bdevs.get(0), 2048);
            check(freeOld < (500L << 20), "the old rule left " + (freeOld >> 20) + " MiB");
            Lp.Plan p2 = Lp.planInactive(h, sp);
            eq(p2.reusedOld.toString(), "[system_b@1, lumen_blobs_b@1, lumen_gapps_addon_b@1]", "reused");
            eq(p2.newTableSha256, p1.newTableSha256, "the retry writes the table of the first plan");
            for (int sl : new int[] { 0, 2 })
                for (int c = 0; c < 2; c++)
                    for (Lp.Partition q : Lp.readSlot(h, sl, c == 1).parts)
                        for (Lp.Extent e : q.extents)
                            for (Lp.Placement pl : p2.placed.values())
                                check(pl.startSector >= e.targetData + e.numSectors || pl.startSector + pl.numSectors <= e.targetData,
                                        pl.name + " over " + q.name + "@" + sl);
            eq(p2.table.find("vendor_b").extents.get(0).targetData, Lp.readSlot(h, 0, false).find("vendor_a").extents.get(0).targetData, "vendor shared");
        });

        t("ota: retry: a layout that fits without the old table's space never touches it (the plan of a working install stays the same)", () -> {
            // slot b's old table names 200 MiB of free space right behind stock, only there; 1891 MiB are free
            Lp.Metadata m = Lp.readSlot(z9x, 1, false);
            long at = 2513L << 11, n = 200L << 11;
            for (Lp.Partition q : m.parts) if (q.name.equals("system_b")) q.extents.add(new Lp.Extent(n, 0, at, 0));
            Lp.Plan old = new Lp.Plan();
            old.blob = Lp.serialize(m); old.primaryOffset = Lp.slotOffsets(Lp.geometry(z9x), 1)[0];
            old.backupOffset = Lp.slotOffsets(Lp.geometry(z9x), 1)[1]; old.metadataMaxSize = Lp.geometry(z9x).maxSize;
            byte[] h = withTable(z9x, old);
            Lp.Plan p = Lp.planInactive(h, z9xGoogle(1002541056L));
            check(p.reusedOld.isEmpty(), "reused " + p.reusedOld);
            for (Lp.Placement pl : p.placed.values()) check(pl.startSector >= at + n, pl.name + " in the old space at " + pl.startSector);
        });

        t("ota: retry: a bigger image than the old one still fits; one that needs more than super has is refused with the old table counted", () -> {
            Lp.Plan p1 = Lp.planInactive(z9x, z9xGoogle(1002541056L));
            byte[] h = withTable(z9x, p1);
            Lp.Plan p2 = Lp.planInactive(h, z9xGoogle(1300L << 20));
            check(p2.reusedOld.contains("system_b@1"), "reused " + p2.reusedOld);
            String why = "";
            try { Lp.planInactive(h, z9xGoogle(1900L << 20)); } catch (Lp.LpException x) { why = x.getMessage(); }
            check(why.contains("no free region") && why.endsWith("slot 1's old table counted as free"), "refusal: " + why);
        });

        t("ota: retry: what the running or the spare table names stays taken, the old table's COW partitions stay taken without proof", () -> {
            Lp.Plan p1 = Lp.planInactive(z9x, z9xGoogle(1090953216L));
            Lp.Metadata m = Lp.parse(p1.blob, 0, p1.blob.length);
            Lp.Placement sy = p1.placed.get("system_b");
            // the same table with its system_b as a COW partition of an update into slot b: not free without staleOld
            for (Lp.Partition q : m.parts) if (q.name.equals("system_b")) { q.name = "system_b-cow"; q.group = "cow"; }
            Lp.Group cow = new Lp.Group(); cow.name = "cow"; m.groups.add(cow);
            Lp.Plan withCow = new Lp.Plan();
            withCow.blob = Lp.serialize(m); withCow.primaryOffset = p1.primaryOffset; withCow.backupOffset = p1.backupOffset;
            withCow.metadataMaxSize = p1.metadataMaxSize;
            byte[] h = withTable(z9x, withCow);
            String why = "";
            try { Lp.planInactive(h, z9xGoogle(1090953216L)); } catch (Lp.LpException x) { why = x.getMessage(); }
            check(why.contains("no free region") && why.contains("system_b-cow@1 " + (sy.startSector * 512 >> 20)), "old COW counted free: " + why);
            // the spare table (metadata slot 2) naming the old space keeps it taken
            byte[] h2 = withTable(z9x, p1);
            long[] off2 = Lp.slotOffsets(Lp.geometry(h2), 2);
            for (long o : off2) {
                Arrays.fill(h2, (int) o, (int) o + p1.metadataMaxSize, (byte) 0);
                System.arraycopy(p1.blob, 0, h2, (int) o, p1.blob.length);
            }
            why = "";
            try { Lp.planInactive(h2, z9xGoogle(1090953216L)); } catch (Lp.LpException x) { why = x.getMessage(); }
            check(why.contains("no free region") && why.contains("system_b@1,2"), "spare table ignored: " + why);
        });

        t("ota: retry: the fake Z9X on the real factory head: install, slot b never starts, the retry from Live installs again; stock and spare table untouched", () -> {
            Scenario s = Z9xTests.z9xAt("retryz9x", "6.15.62");
            useHead(s, z9x);
            String id = checkOk(s);
            eq(RootMain.run(s.d, "install", id, QUIET), 0, "first install rc " + s.d.log);
            byte[] after;
            try (Blk bk = new Blk.Raf(s.d.f(s.d.byName("super")).getPath(), false, 0)) { after = bk.read(0, s.head.length); }
            Lp.Metadata t1 = Lp.readSlot(after, 1, false);
            check(t1.find("system_b") != null && !t1.find("system_b").extents.isEmpty(), "no system_b in slot 1");
            // the fake image is small: the spare table names the free tail behind the old install, so the retry fits
            // only in slot b's old space, as the real 1.1 image with Google services does on the real factory layout
            long tail = 0;
            for (Lp.Partition q : t1.parts) for (Lp.Extent e : q.extents) tail = Math.max(tail, e.targetData + e.numSectors);
            tail = (tail + 2047) / 2048 * 2048;
            Lp.Geometry g = Lp.geometry(after);
            Lp.Metadata spare = Lp.readSlot(after, 2, false);
            spare.parts.add(Scenario.part("lumen_test_fill", "default", tail, spare.bdevs.get(0).size / 512 - tail));
            writeSlot(after, g, 2, spare, true, true);
            Scenario r = Z9xTests.z9xAt("retryz9x2", "6.15.62");
            useHead(r, after);
            Lp.Metadata run = Lp.readSlot(r.head, 0, false);
            List<String> stock = Arrays.asList("system_a", "vendor_a", "product_a", "system_ext_a");
            Map<String, String> fp0 = fingerprint(r, run, stock, 0, 2);
            String id2 = checkOk(r);
            Engine.Plan p = plan(r);
            check(p.lp.reusedOld.contains("system_b@1"), "reused " + p.lp.reusedOld);
            String sup = OtaTests.line(p, "super").text;
            check(sup.contains("in the space of slot b's old system_b@1"), "report line: " + sup);
            eq(RootMain.run(r.d, "install", id2, QUIET), 0, "retry rc " + r.d.log);
            eq(fingerprint(r, run, stock, 0, 2), fp0, "stock extents or the running / spare tables changed");
            eq(r.d.prop("sys.lumen.dsu.state"), "done", "state");
            // two full fake supers with stock data: give the space back at once, the suite runs on builders near full
            DsuTests.deleteTree(s.root);
            DsuTests.deleteTree(r.root);
        });
    }
}

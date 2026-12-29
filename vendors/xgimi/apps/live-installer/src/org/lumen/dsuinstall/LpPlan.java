// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;

/**
 * What the table of the INACTIVE slot is to say, and where in super its new partitions go. {@link #of} makes it out of the head of super
 * and a {@link Spec}, or refuses with a {@link Lp.LpException}. It only reckons: the installer writes {@link #blob} later, to the two copies of the
 * inactive slot, and the running slot's table is read, hashed and never changed.
 */
public final class LpPlan {
    /** What the inactive slot's table must hold. Names are base names (no slot suffix). */
    public static final class Spec {
        public String sourceSuffix = "_a", targetSuffix = "_b";
        /** partitions that get NEW extents in free space, with their size in bytes (rounded up to a block) */
        public LinkedHashMap<String, Long> fresh = new LinkedHashMap<>();
        /** source partitions whose read-only extents the target shares (vendor, and on the HB product/system_ext) */
        public Set<String> share = new TreeSet<>();
        /** source partitions the target leaves out (the Z9X way drops XGIMI's product/system_ext) */
        public Set<String> drop = new TreeSet<>();
        /**
         * COW partitions of a FINISHED stock update in the source table (full names, e.g. system_b-cow), proven stale by
         * Snapshots.clearable: left out of the new table with their "cow" group, and their extents in the source
         * slot's own copies count as free, as libsnapshot / update_engine treat them when the next update is prepared.
         * Empty (always, unless proven): any -cow in the source table stops the plan.
         */
        public Set<String> staleCow = new TreeSet<>();
        /**
         * COW partitions of the same finished update history in the TARGET slot's old table (an earlier update into
         * slot t), not mapped: with no update in use (Snapshots.doubt) no table's COW partition is either, so their extents in the target
         * slot's own copies count as free too (Android ignores that old table entirely).
         */
        public Set<String> staleOld = new TreeSet<>();
    }

    public int sourceSlot, targetSlot;
    public String sourceTableSha256, currentTargetTableSha256, newTableSha256;
    public long primaryOffset, backupOffset;
    public int metadataMaxSize;
    public byte[] blob;
    /** the new partitions, by their name in the target slot */
    public Map<String, Sectors> placed = new LinkedHashMap<>();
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
    public Lp.Metadata table;

    public static LpPlan of(byte[] head, Spec spec) throws Lp.LpException {
        Maker m = new Maker(head, spec);
        if (m.source == m.target) throw new Lp.LpException("source and target slot are the same");
        m.checkRunningTable();
        m.checkLeftovers();
        m.checkProfile();
        List<LpSpace.Taken> taken = m.place();
        m.write(m.newTable(), taken);
        return m.plan;
    }

    /** The free space of super that a plan of this kind may use at most: the old table of its slot counted as free, as {@link Maker#place} does in the end. */
    static long freeFor(byte[] head, Spec spec) throws Lp.LpException {
        Maker m = new Maker(head, spec);
        return m.space(LpSpace.taken(head, m::leftoverOrOld)).freeBytes();
    }

    private static final class Maker {
        final byte[] head;
        final Spec spec;
        final Lp.Geometry geometry;
        final int source, target;
        final Lp.Metadata running;
        final LpPlan plan = new LpPlan();

        Maker(byte[] head, Spec spec) throws Lp.LpException {
            this.head = head;
            this.spec = spec;
            geometry = Lp.geometry(head);
            source = Lp.slotIndex(spec.sourceSuffix);
            target = Lp.slotIndex(spec.targetSuffix);
            running = Lp.readSlot(head, source, false);
        }

        // ---- what the running table must be

        void checkRunningTable() throws Lp.LpException {
            if ((running.flags & Lp.HEADER_FLAG_VIRTUAL_AB) == 0)
                throw new Lp.LpException(String.format("source table is not a virtual A/B table (flags 0x%x)", running.flags));
            for (Lp.Partition p : running.parts)
                if (p.name.endsWith(Snapshots.COW) && !spec.staleCow.contains(p.name))
                    throw new Lp.LpException("source table has -cow partitions: an update or merge is pending or stale");
        }

        /** no name is taken for a leftover that is none, whoever says so */
        void checkLeftovers() throws Lp.LpException {
            for (String c : spec.staleCow) {
                Lp.Partition p = running.find(c);
                if (p == null || !Snapshots.isCow(p))
                    throw new Lp.LpException("stale COW partition " + c + " is not a -cow partition of group cow in the source table");
            }
            for (String c : spec.staleOld)
                if (!c.endsWith(Snapshots.COW)) throw new Lp.LpException("old COW partition " + c + " is not a -cow partition");
            if (running.bdevs.size() != 1) throw new Lp.LpException("expected one block device (super), found " + running.bdevs.size());
        }

        /** the source's slot partitions must all be known: fresh, shared or dropped (anything else: stop) */
        void checkProfile() throws Lp.LpException {
            for (Lp.Partition p : running.parts) {
                if (!p.name.endsWith(spec.sourceSuffix)) continue;
                String base = base(p.name);
                if (!spec.fresh.containsKey(base) && !spec.share.contains(base) && !spec.drop.contains(base))
                    throw new Lp.LpException("source partition " + p.name + " is not in this projector's profile");
            }
            for (String base : spec.share) {
                Lp.Partition p = running.find(base + spec.sourceSuffix);
                if (p == null || p.extents.isEmpty())
                    throw new Lp.LpException("shared partition " + base + spec.sourceSuffix + " missing or empty in the running table");
            }
        }

        private String base(String name) { return name.substring(0, name.length() - spec.sourceSuffix.length()); }

        // ---- where the new partitions go

        /**
         * The extents of the proven leftovers, and only in the table that each was proven for: libsnapshot's UnmapAndDeleteCowPartition removes
         * exactly those from its view of the running table before it looks for free space, and the old table of the target slot is replaced
         * and never read. The same names in any other table stay taken.
         */
        boolean leftover(int slot, Lp.Partition p) {
            return Snapshots.COW_GROUP.equals(p.group)
                    && (slot == source && spec.staleCow.contains(p.name) || slot == target && spec.staleOld.contains(p.name));
        }

        /** With them the other partitions of the target slot's old table. Its COW partitions not: an update into that slot is never assumed finished here. */
        boolean leftoverOrOld(int slot, Lp.Partition p) {
            return leftover(slot, p) || slot == target && !Snapshots.COW_GROUP.equals(p.group) && !p.name.endsWith(Snapshots.COW);
        }

        LpSpace space(List<LpSpace.Taken> taken) {
            Lp.BlockDevice superDevice = running.bdevs.get(0);
            // never finer than the metadata's block: a table update_engine wrote names 512 (the real RS30 post-OTA slot 1)
            return new LpSpace(taken, superDevice, Math.max(superDevice.alignment, geometry.blockSize) / Lp.SECTOR);
        }

        /**
         * Each fresh partition as ONE aligned extent in a gap that no copy of a table names. When that leaves no room, once more with the target
         * slot's old table counted as free: the install makes that slot unbootable before its first write and replaces the table, and an earlier
         * install that never started keeps its system, blobs and Google extents in it. A retry must not need super twice over.
         * Returns what the plan has counted as taken.
         */
        List<LpSpace.Taken> place() throws Lp.LpException {
            List<LpSpace.Taken> taken = LpSpace.taken(head, this::leftover);
            try {
                placeBetween(taken);
            } catch (Lp.LpException first) {
                List<LpSpace.Taken> fewer = LpSpace.taken(head, this::leftoverOrOld);
                if (space(fewer).freeBytes() <= space(taken).freeBytes()) throw first;
                taken = fewer;
                plan.placed.clear();
                try {
                    placeBetween(taken);
                } catch (Lp.LpException again) {
                    throw new Lp.LpException(again.getMessage() + "; slot " + target + "'s old table counted as free");
                }
                nameReused();
            }
            plan.ignoredOld.addAll(spec.staleOld);
            plan.freeBytesBefore = space(taken).freeBytes();
            plan.freeBytesKept = spec.staleCow.isEmpty() && spec.staleOld.isEmpty() ? plan.freeBytesBefore
                    : space(LpSpace.taken(head, (slot, p) -> false)).freeBytes();
            return taken;
        }

        private void placeBetween(List<LpSpace.Taken> taken) throws Lp.LpException {
            LpSpace space = space(taken);
            for (Map.Entry<String, Long> f : spec.fresh.entrySet()) {
                long blocks = (f.getValue() + geometry.blockSize - 1) / geometry.blockSize, bytes = blocks * geometry.blockSize;
                Sectors place = space.firstFit(bytes / Lp.SECTOR);
                if (place == null) throw new Lp.LpException("no free region of " + bytes + " bytes in super for " + f.getKey() + " (" + space.room() + ")");
                String name = f.getKey() + spec.targetSuffix;
                plan.placed.put(name, place);
                space.take(new LpSpace.Taken(place, name, LpSpace.PLANNED));
            }
        }

        private void nameReused() throws Lp.LpException {
            for (LpSpace.Taken old : LpSpace.taken(head, (slot, p) -> slot != target))
                if (!plan.reusedOld.contains(old.who()) && !spec.staleOld.contains(old.name())
                        && plan.placed.values().stream().anyMatch(old.at()::overlaps)) plan.reusedOld.add(old.who());
        }

        // ---- the new table

        /**
         * Groups as in the source; the partitions of the source slot renamed to the target slot (shared or fresh), the entries that were there for
         * it replaced; the stale COW partitions left out.
         */
        Lp.Metadata newTable() throws Lp.LpException {
            Lp.Metadata m = new Lp.Metadata();
            m.major = running.major; m.minor = running.minor; m.headerSize = running.headerSize; m.flags = running.flags; m.rawHeader = running.rawHeader;
            for (Lp.Group g : running.groups) if (!isEmptiedCowGroup(g)) m.groups.add(g.as(g.name));
            m.bdevs.addAll(running.bdevs);
            Map<String, Long> used = new TreeMap<>();
            for (Lp.Partition p : running.parts) {
                if (spec.staleCow.contains(p.name)) plan.cleared.add(p.name);
                else if (p.name.endsWith(spec.targetSuffix)) continue;                  // replaced by one of the source slot
                else if (!p.name.endsWith(spec.sourceSuffix)) m.parts.add(p);           // of no slot: kept as it is
                else if (spec.drop.contains(base(p.name))) plan.dropped.add(base(p.name) + spec.targetSuffix);
                else {
                    Lp.Partition moved = moved(p, m);
                    m.parts.add(moved);
                    used.merge(moved.group, moved.bytes(), Long::sum);
                }
            }
            for (Map.Entry<String, Sectors> placed : plan.placed.entrySet()) if (m.find(placed.getKey()) == null) m.parts.add(added(placed.getKey(), placed.getValue(), m));
            for (Lp.Group g : m.groups) {
                long u = used.getOrDefault(g.name, 0L);
                if (g.maxSize != 0 && u > g.maxSize) throw new Lp.LpException("group " + g.name + " would hold " + u + " bytes > maximum " + g.maxSize);
            }
            return m;
        }

        /** the "cow" group, once it holds nothing without the leftovers (SnapshotMetadataUpdater::Update: RemoveGroupAndPartitions(kCowGroupName)) */
        private boolean isEmptiedCowGroup(Lp.Group g) {
            return !spec.staleCow.isEmpty() && Snapshots.COW_GROUP.equals(g.name)
                    && running.parts.stream().allMatch(p -> !Snapshots.COW_GROUP.equals(p.group) || spec.staleCow.contains(p.name));
        }

        /** a partition of the source slot as the target slot has it: written anew at its place, or the same extents once more */
        private Lp.Partition moved(Lp.Partition p, Lp.Metadata m) throws Lp.LpException {
            Lp.Partition q = new Lp.Partition();
            q.name = base(p.name) + spec.targetSuffix;
            q.group = targetGroup(p, m);
            Sectors place = plan.placed.get(q.name);
            if (place != null) {
                // a fresh partition is written whole: UPDATED cleared, as fastbootd's flash does (commands.cpp)
                q.attributes = p.attributes & ~Lp.ATTR_UPDATED;
                q.extents.add(Lp.Extent.linear(place));
            } else {
                q.attributes = p.attributes;                                            // they stay with its data
                for (Lp.Extent e : p.extents) q.extents.add(e.copy());
                plan.shared.add(q.name);
            }
            return q;
        }

        /**
         * The group of the target slot. A table written by a stock update holds only its own slot's group (liblp UpdateMetadataForInPlaceSnapshot
         * drops the other slot's group and renames its own): then it is the source group renamed the same way, with its size limit
         * (found on the real RS30 table after a merged stock OTA).
         */
        private String targetGroup(Lp.Partition p, Lp.Metadata m) throws Lp.LpException {
            boolean ofSlot = p.group.endsWith(spec.sourceSuffix);
            String name = ofSlot ? base(p.group) + spec.targetSuffix : p.group;
            if (m.group(name) == null) {
                Lp.Group from = running.group(p.group);
                if (from == null || !ofSlot) throw new Lp.LpException("target group " + name + " missing");
                m.groups.add(from.as(name));
            }
            return name;
        }

        /** a partition the stock table never had (lumen_blobs): group "default", no attributes, like fastbootd's create-logical-partition makes them on a computer install */
        private static Lp.Partition added(String name, Sectors place, Lp.Metadata m) throws Lp.LpException {
            if (m.group("default") == null) throw new Lp.LpException("no default group");
            Lp.Partition q = new Lp.Partition();
            q.name = name; q.attributes = Lp.ATTR_NONE; q.group = "default";
            q.extents.add(Lp.Extent.linear(place));
            return q;
        }

        /** the bytes of the table and where they go, after a last look at what they would be written over */
        void write(Lp.Metadata m, List<LpSpace.Taken> taken) throws Lp.LpException {
            plan.blob = Lp.serialize(m);
            if (plan.blob.length > geometry.maxSize) throw new Lp.LpException("new table " + plan.blob.length + " bytes > metadata_max_size");
            plan.table = Lp.parse(plan.blob, 0, plan.blob.length);
            for (Map.Entry<String, Sectors> placed : plan.placed.entrySet())
                for (LpSpace.Taken t : taken)
                    if (t.at().overlaps(placed.getValue())) throw new Lp.LpException("planned " + placed.getKey() + " overlaps " + t.who());
            long[] copies = Lp.slotOffsets(geometry, target);
            plan.primaryOffset = copies[0]; plan.backupOffset = copies[1];
            plan.metadataMaxSize = geometry.maxSize;
            plan.sourceSlot = source; plan.targetSlot = target;
            plan.sourceTableSha256 = running.sha256;
            Lp.Metadata old = Lp.slotOrNull(head, target, false);
            plan.currentTargetTableSha256 = old == null ? "unparseable" : old.sha256;
            plan.newTableSha256 = plan.table.sha256;
        }
    }
}

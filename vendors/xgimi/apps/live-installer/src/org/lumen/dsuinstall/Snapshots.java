// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.lumen.snapshot.UpdateState;

/**
 * What a stock Virtual A/B update left in /metadata/ota (the stock system and the DSU try share /metadata), read the
 * way libsnapshot reads it (system/core/fs_mgr/libsnapshot/snapshot.cpp, Android 14 on the Z9X / X50 / HB stock).
 *
 * <ul>
 * <li>{@code snapshot-boot}, the boot indicator: written by FinishedSnapshotWrites when an update is applied, kept
 * through the whole merge (InitiateMerge needs it to know it runs from the new slot) and removed only by
 * RemoveAllUpdateState, after the merge completed or the update was cancelled;</li>
 * <li>{@code state}: SnapshotUpdateStatus (protobuf, field 1 = UpdateState). UpdateState None is written as an empty
 * file (proto3 default), so empty or absent = no update. Android 10 wrote the state as a word, read as a fallback;</li>
 * <li>{@code snapshots/<name>}: one SnapshotStatus per partition of the update, deleted (DeleteSnapshot) as soon as that
 * partition's merge completed.</li>
 * </ul>
 *
 * <p>The {@code <name>-cow} entries of the update's LP table are NOT removed by a completed merge: libsnapshot drops the
 * cow group only when the NEXT update is created (UnmapAndDeleteCowPartition in CreateUpdateSnapshots). So on a unit
 * that once took a stock OTA, the running stock table keeps stale {@code *-cow} entries until the next one, and on the
 * Z9X a full OTA (6.15.58: estimate_cow 2480455016 bytes, while super has about 1.9 GB free) leaves them over all the
 * free space of super.
 * Waiting on stock never removes them. Only {@link #pending} tells an update that is still being finished.
 */
public final class Snapshots {
    private Snapshots() {}

    static final String DIR = "/metadata/ota";
    static final String BOOT_INDICATOR = DIR + "/" + UpdateState.BOOT_INDICATOR, STATE = DIR + "/state", SNAPSHOTS = DIR + "/snapshots/";
    /**
     * The files libsnapshot's RemoveAllUpdateState deletes before it writes state None (AOSP 14 QPR1, the Z9X stock
     * update_engine carries these very names; QPR2 adds snapshot-boot-without-slot-switch). Any of them still there
     * means a stock clean-up did not finish.
     */
    static final String[] UPDATE_FILES = updateFiles();
    static final String COW_GROUP = UpdateState.COW_GROUP, COW = UpdateState.COW;
    /** what a compressed update writes beside its state while it is prepared (CreateUpdateSnapshots, for snapuserd) */
    static final String OLD_TABLE = DIR + "/old-partition-metadata";

    private static String[] updateFiles() {
        String[] r = new String[UpdateState.MARKERS.length + 1];
        r[0] = BOOT_INDICATOR;
        for (int i = 0; i < UpdateState.MARKERS.length; i++) r[i + 1] = DIR + "/" + UpdateState.MARKERS[i];
        return r;
    }

    /** What /metadata/ota says about the stock update. */
    public static final class Update {
        boolean bootIndicator;
        /** why /metadata/ota cannot be read (it is there and its listing fails), null when it can */
        String unreadable;
        /** the names in /metadata/ota (empty when it is missing) */
        List<String> files = new ArrayList<>();
        /** the boot HAL's merge status for the running slot (Misc.Vab#status): snapshotted or merging = an update in use */
        int hal = Misc.MERGE_NONE;
        /** the UpdateState number, UNKNOWN when the file is there and cannot be read or decoded */
        int state = UpdateState.NONE;
        String stateWhy = "";
        /** snapshot status files or snapshot devices still there for a partition of the table (see {@link #leftovers}) */
        final List<String> busy = new ArrayList<>();

        /** an update applied and not finished: reboot pending, merging, merge to finish or retry */
        boolean pending() { return bootIndicator || UpdateState.pending(state) || !busy.isEmpty() || Misc.mergeInUse(hal); }

        /**
         * An update that was begun and never applied: libsnapshot writes this state before the first byte and leaves it only when the last one
         * is there. A download that stopped, a projector that was restarted meanwhile. The next update cancels it (TryCancelUpdate).
         */
        boolean begun() { return state == UpdateState.INITIATED && !pending(); }

        String stateName() { return UpdateState.name(state); }

        @Override public String toString() {
            StringBuilder b = new StringBuilder("update state ").append(stateName());
            if (!stateWhy.isEmpty()) b.append(" (").append(stateWhy).append(')');
            if (bootIndicator) b.append(", ").append(BOOT_INDICATOR).append(" there");
            if (Misc.mergeInUse(hal)) b.append(", boot HAL merge status ").append(Misc.mergeName(hal));
            if (!busy.isEmpty()) b.append(", still there: ").append(String.join(", ", busy));
            return b.toString();
        }
    }

    /** /metadata/ota, and hal: the boot HAL's merge status for the running slot (Misc.Vab#status) */
    static Update read(Device d, int hal) {
        Update u = new Update();
        u.hal = hal;
        try {
            u.files = d.list(DIR);
        } catch (IOException e) {
            u.unreadable = e.getMessage();
        }
        u.bootIndicator = d.exists(BOOT_INDICATOR) || u.files.contains(UpdateState.BOOT_INDICATOR);
        if (d.exists(STATE) || u.files.contains("state")) {
            try {
                byte[] b = d.readFile(STATE);
                u.state = UpdateState.decode(b);
                if (u.state == UpdateState.UNKNOWN) u.stateWhy = b.length + " bytes not decodable";
            } catch (IOException e) {
                u.state = UpdateState.UNKNOWN;
                u.stateWhy = "unreadable: " + e.getMessage();
            }
        }
        return u;
    }

    /**
     * The stale-or-not test for the {@code -cow} entries of the stock table: a snapshot status file of that partition
     * or a snapshot device stacked for it (dm names libsnapshot gives them: {@code <name>-base}, {@code <name>-src},
     * {@code <name>-cow-img}, {@code <name>-user-cow}, {@code <name>-user-cow-init}) means the update still uses it. Recorded in u.busy.
     */
    static void leftovers(Device d, Update u, List<Lp.Partition> cow) {
        for (Lp.Partition c : cow) {
            String base = c.name.substring(0, c.name.length() - COW.length());
            if (d.exists(SNAPSHOTS + base)) u.busy.add(SNAPSHOTS + base);
            for (String dm : UpdateState.SNAPSHOT_DM)
                if (d.exists(d.mapper(base + dm))) u.busy.add(d.mapper(base + dm));
        }
    }

    /** the {@code *-cow} partitions of a table (group "cow"), the leftovers or the working copies of an update */
    static List<Lp.Partition> cowOf(Lp.Metadata m) {
        List<Lp.Partition> r = new ArrayList<>();
        for (Lp.Partition p : m.parts) if (p.name.endsWith(COW)) r.add(p);
        return r;
    }

    /**
     * May the install clear these leftovers the way Android does? Android drops the COW partitions of a finished
     * update when the next update is prepared, and only then: update_engine first lets libsnapshot cancel or refuse
     * (BeginUpdate / CancelUpdate: nothing to do only in state None), then builds the TARGET slot's table from the
     * running one without the "cow" group (SnapshotMetadataUpdater::Update, and DynamicPartitionControlAndroid::
     * UpdatePartitionMetadata for a write without snapshots, which is what this installer does), treats the space
     * those partitions named as free (UnmapAndDeleteCowPartition, after unmapping each one) and writes only the target
     * slot's table. The running table keeps naming them, as on stock after any update started.
     *
     * <p>Returns null when every condition holds, else why not (the install then refuses as before). Conditions: no
     * update in use ({@link #doubt}); for each COW
     * partition no snapshot device ({@link UpdateState#SNAPSHOT_DM}); every -cow name in group "cow" and only -cow names there;
     * each one {@code <p><running suffix>-cow} of a {@code <p><running suffix>} of the table with extents; its extents
     * apart from every other partition of the running table; both copies of the running table equal; its mapped
     * device held by nothing and mounted nowhere (the install then removes it like libsnapshot's
     * DeleteDeviceIfExists, and uses its space only if that worked).
     */
    static String clearable(Device d, Update u, Lp.Metadata running, Lp.Metadata runningBackup, String suffix, String target) throws IOException {
        List<Lp.Partition> cow = cowOf(running);
        if (cow.isEmpty()) return "no COW partitions";
        String doubt = doubt(d, u, target);
        if (doubt != null) return doubt;
        if (runningBackup == null || !running.sha256.equals(runningBackup.sha256)) return "the two copies of the running table differ";
        Lp.Group cg = null;
        for (Lp.Group g : running.groups) if (COW_GROUP.equals(g.name)) cg = g;
        if (cg == null || cg.maxSize != 0) return "the cow group is " + (cg == null ? "missing" : "limited to " + cg.maxSize + " bytes") + ", not libsnapshot's";
        for (Lp.Partition p : running.parts) {
            boolean named = p.name.endsWith(COW), grouped = COW_GROUP.equals(p.group);
            if (named != grouped) return p.name + " in group " + p.group + ": not a COW partition of libsnapshot";
        }
        for (Lp.Partition c : cow) {
            String base = c.name.substring(0, c.name.length() - COW.length());
            if (!base.endsWith(suffix)) return c.name + " is not of the running slot " + suffix;
            Lp.Partition b = running.find(base);
            if (b == null || b.extents.isEmpty()) return c.name + " belongs to no partition " + base + " of the running table";
            // snapshot devices of base (SNAPSHOT_DM) were looked for by leftovers(): any of them = pending, never here
            for (Lp.Extent e : c.extents) {
                if (e.targetType != 0 || e.targetSource != 0) return c.name + " has an extent that is not linear on super";
                for (Lp.Partition q : running.parts) {
                    if (q.name.endsWith(COW)) continue;
                    for (Lp.Extent f : q.extents)
                        if (e.targetData < f.targetData + f.numSectors && f.targetData < e.targetData + e.numSectors)
                            return c.name + " overlaps " + q.name + " in the running table";
                }
            }
            if (d.exists(d.mapper(c.name))) {
                List<String> h = d.dmHolders(c.name);
                if (!h.isEmpty()) return d.mapper(c.name) + " is held by " + String.join(", ", h);
                String mp = d.runningMountOf(d.mapper(c.name));
                if (mp != null) return d.mapper(c.name) + " is mounted at " + mp;
            }
        }
        return null;
    }

    /**
     * Whether no update of the stock is in use, by what libsnapshot keeps in /metadata/ota: null = none is, else what speaks against it.
     * Either the last one is finished or was cancelled (the state file absent, empty, None or MergeCompleted,
     * {@link UpdateState#finished}, none of the {@link #UPDATE_FILES} and no file in snapshots/), or one was only begun for the slot
     * {@code target} ({@link Update#begun}). That one has status files of partitions of its slot, none of them on a device, and the
     * {@link #OLD_TABLE} of a compressed update, which {@link #ending} names.
     */
    static String doubt(Device d, Update u, String target) throws IOException {
        if (!d.exists(DIR)) return DIR + " is missing, although an update ran";
        List<String> ota = d.list(DIR);
        if (!u.begun() && !UpdateState.finished(u.state))
            return "the update state is " + u.stateName() + (u.stateWhy.isEmpty() ? "" : " (" + u.stateWhy + ")") + ", not none or merge-completed";
        for (String f : UPDATE_FILES)
            if ((d.exists(f) || ota.contains(f.substring(DIR.length() + 1))) && !(u.begun() && f.equals(OLD_TABLE)))
                return f + " is still there (a stock clean-up did not finish)";
        List<String> snaps = d.list(SNAPSHOTS);
        if (!u.begun()) return snaps.isEmpty() ? null : "snapshot status files are still there: " + String.join(", ", snaps);
        for (String n : snaps) {
            if (!n.endsWith(target)) return "the update that was begun has a snapshot of " + n + ", which is not of slot " + target.substring(1);
            for (String dm : UpdateState.SNAPSHOT_DM) if (d.exists(d.mapper(n + dm))) return d.mapper(n + dm) + " of the update that was begun is there";
        }
        return null;
    }

    /**
     * The files that end an update that was only begun, in the order of libsnapshot (RemoveAllUpdateState): the status file of each
     * snapshot, the {@link #OLD_TABLE}, and the state at last, so that a cut leaves an update that is still to be cancelled. Empty without one.
     */
    static List<String> ending(Device d, Update u) throws IOException {
        List<String> r = new ArrayList<>();
        if (!u.begun()) return r;
        for (String n : d.list(SNAPSHOTS)) r.add(SNAPSHOTS + n);
        if (d.exists(OLD_TABLE)) r.add(OLD_TABLE);
        r.add(STATE);
        return r;
    }

    /** Whether {@link #ending} can name this path: the state, the old table, or a status file right in snapshots/. */
    static boolean endable(String path) {
        return path.equals(STATE) || path.equals(OLD_TABLE) || path.startsWith(SNAPSHOTS) && path.length() > SNAPSHOTS.length()
                && path.indexOf('/', SNAPSHOTS.length()) < 0 && !path.endsWith("/..");
    }

    /**
     * The COW partitions (group "cow", -cow names) of the target slot's old table, both copies, that no device maps: of an earlier update
     * into that slot, or of one that was begun and never applied. An update writes this table before its first byte, with every free
     * byte of super given to them, and neither its end nor its cancel takes them out: Android makes the table of the slot anew from the running one
     * and never reads this one. Asked only once {@link #doubt} found no update in use; a mapped one is left out (its space stays taken).
     */
    static java.util.Set<String> staleOld(Device d, Lp.Metadata... copies) {
        java.util.Set<String> r = new java.util.TreeSet<>();
        for (Lp.Metadata m : copies) {
            if (m == null) continue;
            for (Lp.Partition p : m.parts)
                if (p.name.endsWith(COW) && COW_GROUP.equals(p.group) && !d.exists(d.mapper(p.name))) r.add(p.name);
        }
        return r;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.List;

import org.lumen.fwcopy.FwPlan;
import org.lumen.privacy.Choice;

/**
 * The write guard (2026-11-11, Z9X live): every block-device write and every boot HAL change of an install is
 * checked here against the confirmed plan BEFORE anything is opened, in the dry run too, so a wrong profile, a
 * wrong plan or a code path that was never meant to write is refused with nothing written. Allowed, and nothing
 * else: misc bytes 0..2047 (the BCB), the two copies of slot t's LP metadata in super (never a byte of the
 * running slot's metadata), vbmeta_t, the planned copies of the XGIMI set into slot t (vendors/xgimi/modules/lumen-fwcopy:
 * only a partition of this check's plan, inside its size, never a {@link Profile#NEVER_WRITE} name; the first boot
 * stage rom_emmc_boot_t only as the plan's copy of the running vendor's file, its area made writable only through
 * {@link #allowWritable}, never an mmcblk name), the dm-linear devices lumen_dsu_system / _blobs /
 * _gapps over exactly their planned extents in free space (the space of stale COW partitions the plan clears counts
 * as free), vbmeta_s only after slot t read back active (the image's updates go to the stock slot); the boot HAL
 * may mark only slot t unbootable; the only
 * device-mapper device of stock that may be unmapped is a stale COW partition the plan clears (allowUnmap); in /metadata/ota
 * only the files of an update that was begun for slot t and never applied (allowEnding).
 * Anything of the stock slot s, boot / vendor / recovery / mboot / GPT / uenv / calibration / project_id: refused.
 */
final class WriteGuard {
    private final Device d;
    final Plan p;
    /** slot t read back active (install), or the dry run past its WOULD line for the switch */
    boolean switched;

    WriteGuard(Device d, Plan p) { this.d = d; this.p = p; }

    /** null when this write is in the plan, else why not */
    String why(String path, long off, long len) {
        if (p.profile == null || p.lp == null || p.s == null || p.t == null || p.s.equals(p.t)) return "no confirmed plan";
        if (off < 0 || len <= 0) return "odd write " + off + "+" + len;
        String bn = d.byName(""), mp = d.mapper("");
        if (path.startsWith(mp)) {
            String n = path.substring(mp.length());
            return n.equals("lumen_dsu_system") || n.equals("lumen_dsu_blobs") || n.equals("lumen_dsu_gapps") ? null
                    : "device-mapper device " + n + " is not one of the install's own";
        }
        if (!path.startsWith(bn)) return path + " is not a partition by name";
        String name = path.substring(bn.length());
        String base = name.endsWith("_a") || name.endsWith("_b") ? name.substring(0, name.length() - 2) : name;
        if (Profile.NEVER_WRITE.contains(base) || base.startsWith("mmcblk"))
            return name + " is never written by this installer";
        if (name.equals("misc")) return off == 0 && len <= Misc.BCB_SIZE || off == Choice.MISC_OFFSET && len == Choice.MISC_SIZE ? null
                : "misc: only the boot request (bytes 0..2047) and the statistics choice (48 KiB, 64 bytes)";
        if (name.equals("super")) {
            if (p.lp.targetSlot != p.ti || p.lp.sourceSlot != p.si) return "super: the plan's metadata slots are wrong";
            if (len > p.lp.metadataMaxSize) return "super: " + len + " bytes > one metadata copy";
            if (off != p.lp.primaryOffset && off != p.lp.backupOffset) return "super: only slot " + p.lp.targetSlot + "'s LP metadata";
            try {
                Lp.Geometry g = Lp.geometry(p.head);
                for (int sl = 0; sl < g.slotCount; sl++) {
                    if (sl == p.ti) continue;
                    for (long o : Lp.slotOffsets(g, sl)) if (off < o + g.maxSize && o < off + len) return "super: overlaps metadata slot " + sl;
                }
                for (long o : Lp.slotOffsets(g, p.ti)) if (off == o) return null;
            } catch (Lp.LpException e) {
                return "super: " + e.getMessage();
            }
            return "super: not at a metadata copy of slot " + p.ti;
        }
        if (name.equals(Profile.VBMETA + p.t)) return off == 0 ? null : "vbmeta" + p.t + ": only the whole header";
        if (name.equals(Profile.VBMETA + p.s))
            return !switched ? "vbmeta" + p.s + " of stock: only after slot " + p.t.substring(1) + " read back active"
                    : p.vbmetaStockNew == null ? "vbmeta" + p.s + " of stock is not in the plan (flags 3 already)"
                    : off == 0 ? null : "vbmeta" + p.s + ": only the header";
        if (name.endsWith(p.s)) return name + " belongs to the stock slot " + p.s.substring(1);
        if (name.endsWith(p.t) && p.copy.contains(base) && p.fwSet != null && p.fwSet.copy().contains(base)) {
            FwPlan.Part x = p.fw == null || !p.fw.copyNames().contains(base) ? null : p.fw.part(base);
            return x != null && off + len <= x.bytes ? null : name + ": outside the planned copy";
        }
        return name + " is not in the plan";
    }

    void allow(String path, long off, long len) throws Engine.Failure {
        String w = why(path, off, len);
        if (w != null) throw new Engine.Failure("guard", "refused a write outside the plan: " + w, !switched);
    }

    /** dm-linear for writing: one of the install's own names over exactly its planned extent */
    void allowDm(String name, List<long[]> ex) throws Engine.Failure {
        String part = name.equals("lumen_dsu_system") ? Profile.SYSTEM : name.equals("lumen_dsu_blobs") ? Profile.BLOBS
                : name.equals("lumen_dsu_gapps") ? Google.PART : null;
        if (part == null) throw new Engine.Failure("guard", "refused a writable device-mapper device " + name, !switched);
        Lp.Placement pl = p.lp == null ? null : p.lp.placed.get(part + p.t);
        if (pl == null || ex.size() != 1 || ex.get(0)[0] != pl.startSector || ex.get(0)[1] != pl.numSectors)
            throw new Engine.Failure("guard", "refused " + name + ": not exactly the planned extent of " + part + p.t, !switched);
        try {   // never over an extent the running slot's table names (stock system_s, vendor_s, ...)
            Lp.Metadata st = Lp.readSlot(p.head, p.si, false);
            for (Lp.Partition q : st.parts) {
                // a stale COW partition this plan clears (unmapped before any write): its space is the plan's
                if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;
                for (Lp.Extent e : q.extents)
                    if (pl.startSector < e.targetData + e.numSectors && e.targetData < pl.startSector + pl.numSectors)
                        throw new Engine.Failure("guard", "refused " + name + ": overlaps " + q.name + " of the running slot", !switched);
            }
        } catch (Lp.LpException e) {
            throw new Engine.Failure("guard", "refused " + name + ": " + e.getMessage(), !switched);
        }
    }

    /**
     * The only device-mapper change outside the install's own devices: a stale COW partition this plan clears
     * (Lp.Plan.cleared), a -cow partition of the running slot in the running table's cow group, as libsnapshot's
     * UnmapAndDeleteCowPartition unmaps it. Every other name (a stock system_s / vendor_s, a snapshot device) refused.
     */
    void allowUnmap(String name) throws Engine.Failure {
        String why;
        if (p.lp == null || !p.lp.cleared.contains(name)) why = name + " is not a leftover this plan clears";
        else if (!name.endsWith(p.s + Snapshots.COW)) why = name + " is not a COW partition of the stock slot " + p.s.substring(1);
        else {
            try {
                Lp.Partition q = Lp.readSlot(p.head, p.si, false).find(name);
                why = q != null && Snapshots.COW_GROUP.equals(q.group) ? null : name + " is not in the cow group of the running table";
            } catch (Lp.LpException e) {
                why = e.getMessage();
            }
        }
        if (why != null) throw new Engine.Failure("guard", "refused to unmap " + why, true);
    }

    /** /metadata/ota: only the files that end the begun update of this plan ({@link Plan#ending}), of slot t and before the switch */
    void allowEnding(String path) throws Engine.Failure {
        String why = switched ? "the switch is done" : p.update == null || !p.update.begun() || !p.ending.contains(path) ? "is not of an update that this plan ends"
                : !Snapshots.endable(path) ? "is no file of an update" : path.startsWith(Snapshots.SNAPSHOTS) && !path.endsWith(p.t) ? "is not of slot " + p.t.substring(1) : null;
        if (why != null) throw new Engine.Failure("guard", "refused to end " + path + ": " + why, !switched);
    }

    /**
     * force_ro 0 only for the eMMC boot area of slot t that this plan writes the first stage into (a post-install
     * write of the model's data, in the plan's copy), never the running slot's area, never after the switch
     */
    void allowWritable(String node) throws Engine.Failure {
        String why = null;
        if (switched) why = "the switch is done";
        else if (p.fw == null || p.s == null || p.t == null || p.s.equals(p.t)) why = "no confirmed plan";
        else {
            boolean planned = false;
            for (FwPlan.Part x : p.fw.toCopy())
                if (x.post != null && p.copy.contains(x.name) && x.post.node(p.t).equals(node) && !x.post.node(p.s).equals(node)) planned = true;
            if (!planned) why = node + " is not the first-stage area of slot " + p.t.substring(1) + " in this plan";
        }
        if (why != null) throw new Engine.Failure("guard", "refused to make " + node + " writable: " + why, !switched);
    }

    /** the boot HAL may mark only slot t unbootable, never the stock slot */
    void unbootable(int slot) throws Engine.Failure {
        if (slot != p.ti || slot == p.si) throw new Engine.Failure("guard", "refused to mark slot " + slot + " unbootable (the stock slot is " + p.si + ")", true);
    }
}

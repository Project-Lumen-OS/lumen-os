// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.util.List;

import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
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
 * A projector with one half has a list of its own, {@link Spare#why}, and the file of {@link #allowFile}.
 * Anything of the stock slot s, boot / vendor / recovery / mboot / GPT / uenv / calibration / project_id: refused.
 */
final class WriteGuard {
    private final Device d;
    final Plan p;
    /** slot t read back active (install), or the dry run past its WOULD line for the switch */
    boolean switched;

    WriteGuard(Device d, Plan p) { this.d = d; this.p = p; }

    private Engine.Failure refused(String what) { return new Engine.Failure("guard", "refused " + what, !switched); }

    private boolean hasTwoSlots() { return p.s != null && p.t != null && !p.s.equals(p.t); }

    void allow(String path, long off, long len) throws Engine.Failure {
        String why = why(path, off, len);
        if (why != null) throw refused("a write outside the plan: " + why);
    }

    /** null when this write is in the plan, else why not */
    String why(String path, long off, long len) {
        if (p.profile == null || p.spare == null && (p.lp == null || !hasTwoSlots())) return "no confirmed plan";
        if (off < 0 || len <= 0) return "odd write " + off + "+" + len;
        String byName = d.byName(""), mapper = d.mapper("");
        if (p.spare != null) return path.startsWith(byName) ? p.spare.why(path.substring(byName.length()), off, len, switched) : path + " is not a partition by name";
        if (path.startsWith(mapper)) {
            String device = path.substring(mapper.length());
            return OwnDevice.of(device) != null ? null : "device-mapper device " + device + " is not one of the install's own";
        }
        if (!path.startsWith(byName)) return path + " is not a partition by name";
        String name = path.substring(byName.length()), base = name.replaceFirst("_[ab]$", "");
        if (Profile.NEVER_WRITE.contains(base) || base.startsWith("mmcblk")) return name + " is never written by this installer";
        if (name.equals("misc")) return whyMisc(off, len);
        if (name.equals("super")) return whySuper(off, len);
        if (name.equals(Profile.VBMETA + p.t)) return off == 0 ? null : name + ": only the whole header";
        if (name.equals(Profile.VBMETA + p.s)) return whyStockVbmeta(name, off);
        if (name.endsWith(p.s)) return name + " belongs to the stock slot " + p.stockSlot();
        if (name.endsWith(p.t) && p.copy.contains(base) && p.fwSet != null && p.fwSet.copy().contains(base)) return whyCopy(name, base, off, len);
        return name + " is not in the plan";
    }

    private static String whyMisc(long off, long len) {
        boolean bootRequest = off == 0 && len <= Misc.BCB_SIZE;
        return bootRequest || whyStatistics(off, len) == null ? null : "misc: only the boot request (bytes 0..2047) and the statistics choice (48 KiB, 64 bytes)";
    }

    static String whyStatistics(long off, long len) {
        return off == Choice.MISC_OFFSET && len == Choice.MISC_SIZE ? null : "misc: only the statistics choice (48 KiB, 64 bytes)";
    }

    /** the one file outside /data that an install writes: the image beside the stock of a projector with one half */
    void allowFile(String path) throws Engine.Failure {
        if (p.spare == null || switched || !path.equals(p.spare.path())) throw refused("the file " + path);
    }

    /** the two copies of slot t's table: asked of the plan, and once more of the geometry on the projector itself */
    private String whySuper(long off, long len) {
        if (p.lp.targetSlot != p.ti || p.lp.sourceSlot != p.si) return "super: the plan's metadata slots are wrong";
        if (len > p.lp.metadataMaxSize) return "super: " + len + " bytes > one metadata copy";
        if (off != p.lp.primaryOffset && off != p.lp.backupOffset) return "super: only slot " + p.lp.targetSlot + "'s LP metadata";
        try {
            Lp.Geometry g = Lp.geometry(p.head);
            for (int slot = 0; slot < g.slotCount; slot++)
                for (long copy : Lp.slotOffsets(g, slot))
                    if (slot != p.ti && off < copy + g.maxSize && copy < off + len) return "super: overlaps metadata slot " + slot;
            for (long copy : Lp.slotOffsets(g, p.ti)) if (off == copy) return null;
        } catch (Lp.LpException e) {
            return "super: " + e.getMessage();
        }
        return "super: not at a metadata copy of slot " + p.ti;
    }

    private String whyStockVbmeta(String name, long off) {
        if (!switched) return name + " of stock: only after slot " + p.newSlot() + " read back active";
        if (p.vbmetaStockNew == null) return name + " of stock is not in the plan (flags 3 already)";
        return off == 0 ? null : name + ": only the header";
    }

    /** a file of XGIMI in slot t, never past the end of the planned copy */
    private String whyCopy(String name, String base, long off, long len) {
        boolean planned = p.fw != null && p.fw.copyNames().contains(base) && off + len <= p.fw.part(base).bytes;
        return planned ? null : name + ": outside the planned copy";
    }

    /** dm-linear for writing: one of the install's own names over exactly its planned extent */
    void allowDm(String name, List<Sectors> extents) throws Engine.Failure {
        OwnDevice own = OwnDevice.of(name);
        if (own == null) throw refused("a writable device-mapper device " + name);
        String partition = own.partition + p.t;
        Sectors planned = p.lp == null ? null : p.lp.placed.get(partition);
        if (planned == null || !extents.equals(List.of(planned))) throw refused(name + ": not exactly the planned extent of " + partition);
        try {   // never over an extent the running slot's table names (stock system_s, vendor_s, ...)
            for (Lp.Partition q : Lp.readSlot(p.head, p.si, false).parts) {
                // a stale COW partition this plan clears (unmapped before any write): its space is the plan's
                if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;
                if (q.sectors().stream().anyMatch(planned::overlaps)) throw refused(name + ": overlaps " + q.name + " of the running slot");
            }
        } catch (Lp.LpException e) {
            throw refused(name + ": " + e.getMessage());
        }
    }

    /**
     * The only device-mapper change outside the install's own devices: a stale COW partition this plan clears
     * ({@link LpPlan#cleared}), a -cow partition of the running slot in the running table's cow group, as libsnapshot's
     * UnmapAndDeleteCowPartition unmaps it. Every other name (a stock system_s / vendor_s, a snapshot device) refused.
     */
    void allowUnmap(String name) throws Engine.Failure {
        String why = whyUnmap(name);
        if (why != null) throw new Engine.Failure("guard", "refused to unmap " + why, true);
    }

    private String whyUnmap(String name) {
        if (p.lp == null || !p.lp.cleared.contains(name)) return name + " is not a leftover this plan clears";
        if (!name.endsWith(p.s + Snapshots.COW)) return name + " is not a COW partition of the stock slot " + p.stockSlot();
        try {
            Lp.Partition q = Lp.readSlot(p.head, p.si, false).find(name);
            return q != null && Snapshots.COW_GROUP.equals(q.group) ? null : name + " is not in the cow group of the running table";
        } catch (Lp.LpException e) {
            return e.getMessage();
        }
    }

    /** /metadata/ota: only the files that end the begun update of this plan ({@link Plan#ending}), of slot t and before the switch */
    void allowEnding(String path) throws Engine.Failure {
        String why = whyEnding(path);
        if (why != null) throw refused("to end " + path + ": " + why);
    }

    private String whyEnding(String path) {
        if (switched) return "the switch is done";
        if (p.update == null || !p.update.begun() || !p.ending.contains(path)) return "is not of an update that this plan ends";
        if (!Snapshots.endable(path)) return "is no file of an update";
        return path.startsWith(Snapshots.SNAPSHOTS) && !path.endsWith(p.t) ? "is not of slot " + p.newSlot() : null;
    }

    /**
     * force_ro 0 only for the eMMC boot area of slot t that this plan writes the first stage into (a post-install
     * write of the model's data, in the plan's copy), never the running slot's area, never after the switch
     */
    void allowWritable(String node) throws Engine.Failure {
        String why = whyWritable(node);
        if (why != null) throw refused("to make " + node + " writable: " + why);
    }

    private String whyWritable(String node) {
        if (switched) return "the switch is done";
        if (p.fw == null || !hasTwoSlots()) return "no confirmed plan";
        for (FwPlan.Part x : p.fw.toCopy())
            if (x.post != null && p.copy.contains(x.name) && x.post.node(p.t).equals(node) && !x.post.node(p.s).equals(node)) return null;
        return node + " is not the first-stage area of slot " + p.newSlot() + " in this plan";
    }

    /** the boot HAL may mark only slot t unbootable, never the stock slot */
    void unbootable(int slot) throws Engine.Failure {
        if (slot != p.ti || slot == p.si) throw new Engine.Failure("guard", "refused to mark slot " + slot + " unbootable (the stock slot is " + p.si + ")", true);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.SpareTable;

/** The steps of {@link Planner} for a projector with one half: whether the image fits on the partition that the stock hardly uses, and may be started from there. */
final class SpareCheck {
    /** the mounts that the first and the second stage of this image leave out */
    static final String SKIPPED = "/system/system_ext/etc/init/config/skip_mount.cfg";
    /** what stays free on the partition for the stock */
    private static final long MARGIN = 64 << 20;

    private final Device d;
    private final Planner to;
    private final Plan p;

    SpareCheck(Device d, Planner to, Plan p) { this.d = d; this.to = to; this.p = p; }

    boolean run() throws IOException { return oneHalf() && nothingWaits() && table() && to.runningImage() && area() && leftAlone() && data() && to.gsid(); }

    private boolean oneHalf() {
        String slot = d.prop("ro.boot.slot_suffix");
        if (!slot.isEmpty()) return to.fail("ab", "this projector has a second half (slot " + slot + "), and the " + p.profile.name + " has none");
        if (!"true".equals(d.prop("ro.boot.dynamic_partitions"))) return to.fail("ab", "no dynamic partitions");
        // with it the boot loader or the first stage would want a signature of the new system
        if (d.exists(d.byName(Profile.VBMETA))) return to.fail("vbmeta", "there is a partition " + Profile.VBMETA + ", which the " + p.profile.name + " does not have");
        to.ok("ab", "one half: the stock stays in super, Lumen OS goes to " + p.profile.spare);
        return true;
    }

    /** The boot loader does at the next start what stands in misc. The stock loads its update by itself and leaves the order for it there, and it would be written over Lumen OS. */
    private boolean nothingWaits() throws IOException {
        try (Blk b = d.open(d.byName("misc"), false)) {
            String order = Misc.order(b.read(0, Misc.BCB_SIZE));
            if (order != null) return to.fail("ota", order + " waits for the next restart, and it would take Lumen OS away");
        }
        to.ok("ota", "no order for the recovery waits in misc");
        return true;
    }

    /**
     * The first copy of the table that starts, which is the one that counts, and the other table. That one may be of the version before ({@link Spare#older}), and one whole copy of it is enough. What a
     * run that was cut off has left in the second copy does not count ({@link Spare#cutOff}). Both are written first.
     */
    private boolean table() throws IOException {
        try (Blk b = d.open(d.byName("super"), false)) {
            p.head = b.read(0, (int) Lp.metadataAreaBytes(Lp.geometry(b.read(0, Lp.RESERVED + Lp.GEOMETRY_SIZE))));
            Lp.Metadata running = Lp.readSlot(p.head, Spare.TABLE, false);
            String why = SpareTable.refusal(running);
            if (why != null) return to.fail("super", why);
            if (Lp.geometry(p.head).slotCount < 2) return to.fail("super", "one table only: none would keep the stock's");
            if (Lp.slotOrNull(p.head, Spare.KEEPS, false) == null && Lp.slotOrNull(p.head, Spare.KEEPS, true) == null) return to.fail("super", "the table beside the one that starts is damaged");
        } catch (IOException | Lp.LpException e) {
            return to.fail("super", "cannot read the LP metadata of super: " + e.getMessage());
        }
        return true;
    }

    /** the partition is mounted, has the room, and nothing of an earlier try counts */
    private boolean area() throws IOException {
        String device = d.byName(p.profile.spare);
        if (!d.exists(device)) return to.fail("super", "there is no partition " + p.profile.spare);
        String mount = d.runningMountOf(device);
        if (mount == null) return to.fail("super", p.profile.spare + " is not mounted");
        try {
            p.spare = new Spare(p.head, p.profile.spare, mount, d.size(device));
        } catch (Lp.LpException e) {
            return to.fail("super", e.getMessage());
        }
        long there = d.free(mount) + (d.exists(p.spare.path()) ? d.size(p.spare.path()) : 0), need = p.sourceBytes + MARGIN;
        if (there < need) return to.fail("super", "no free region for Lumen OS on " + p.profile.spare + CheckText.needs(need, there));
        to.ok("super", "room on " + p.profile.spare + ": " + Bin.mib(there) + " MiB free, Lumen OS takes " + Bin.mib(p.sourceBytes) + " MiB; the stock in super stays where it is"
                + (p.spare.older ? ", and the older table beside it gets the running one first" : "") + (p.spare.cutOff ? ", and so does the second copy of the table that starts" : ""));
        return true;
    }

    /** Installed, the partition is a part of the system. A mount of it would fail, and the start with it, so the image itself has to leave it out. */
    private boolean leftAlone() {
        String wanted = "/" + p.profile.spare;
        try {
            if (new String(d.readFile(SKIPPED), StandardCharsets.UTF_8).lines().anyMatch(wanted::equals)) return true;
        } catch (IOException e) {
            return to.fail("image", "cannot read which mounts this image leaves out: " + e.getMessage());
        }
        return to.fail("image", "this image would mount " + wanted + ", where the installed system lies");
    }

    private boolean data() throws IOException {
        if (d.exists(d.byName(Spare.DATA)) && d.size(d.byName(Spare.DATA)) > Spare.DATA_HEAD) return true;
        return to.fail("data", "there is no partition " + Spare.DATA);
    }
}

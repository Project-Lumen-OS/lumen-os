// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.util.List;

import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwResult;
import org.lumen.fwcopy.Mode;
import org.lumen.privacy.Choice;
import org.lumen.snapshot.UpdateState;

/**
 * Install Lumen OS from a DSU try into the INACTIVE A/B slot, without a computer. Lumen runs as the DSU on top of
 * the projector's stock system (ro.gsid.image_running=1); the stock slot s stays as it is and remains the fallback.
 *
 * <p>{@link #check} is read-only ({@link Planner}) and returns a {@link Plan} with every check and a plan id. {@link #install} runs that plan only when the caller
 * passes the same plan id (the one the user saw and confirmed) and re-checks everything first. Order of the writes,
 * all on the target slot t, each read back:
 * <ol>
 * <li>slot t is marked unbootable through the boot HAL (a half-written t is never tried by MBOOT),</li>
 * <li>an update of the stock that was begun for slot t and never applied is ended, as Android does it before the next one,</li>
 * <li>backups of what is overwritten go to the DSU's own /data (for a retry; they are lost with the wipe),</li>
 * <li>the XGIMI set (vendors/xgimi/modules/lumen-fwcopy: what XGIMI's own update writes into the other slot) is copied s -> t
 *     where it differs, unchanged, after the user allowed it (2026-11-15; each source read twice, read back),</li>
 * <li>vbmeta_t = vbmeta_s with flags |= 3 (verification off on the target slot only; stock keeps its own),</li>
 * <li>system_t = the running DSU image (with its AVB footer), written through a dm-linear device over the planned
 *     free extent of super, after the image was checked against its own hash tree,</li>
 * <li>lumen_blobs_t = the codec / audio files read from the stock slot, checked against the image's allow-list,</li>
 * <li>LP metadata slot t (primary + backup copy) points at them; read back and re-mapped through the new table,</li>
 * <li>the data wipe request (BCB "boot-recovery --wipe_data") in misc,</li>
 * <li>slot t active through the boot HAL (A/B tries stay: t fails its tries -> MBOOT goes back to stock),</li>
 * <li>vbmeta_s = the same stock vbmeta with flags 3, after the switch read back (every model's image has an updater
 *     whose updates go to the stock slot),</li>
 * <li>the DSU is wiped (gsi_tool wipe; the recovery wipe of /data and /metadata removes it anyway).</li>
 * </ol>
 * Then the user restarts (reboot,recovery): the stock recovery of the shared boot image wipes /data, the projector
 * starts Lumen OS from slot t and its setup.
 */
public final class Engine {
    public interface Listener {
        void step(String id, int n, int total);

        void progress(long done, long total);

        void line(String s);
    }

    /** X50: the last read of the stock eye-protection switch, published by org.lumen.x50.projector ("1" on, "0" off). */
    public static final String EYE_PROP = "sys.lumen.eye";

    public static final class Failure extends Exception {
        public final String step;
        public final boolean stockSafe;

        Failure(String step, String m, boolean stockSafe) { super(m); this.step = step; this.stockSafe = stockSafe; }
    }

    final Device d;
    final Listener l;

    public Engine(Device d, Listener l) {
        this.d = d;
        this.l = new Listener() {                                    // whoever follows the install, and every line also in the log
            @Override public void step(String id, int n, int total) { if (l != null) l.step(id, n, total); }

            @Override public void progress(long done, long total) { if (l != null) l.progress(done, total); }

            @Override public void line(String s) {
                if (l != null) l.line(s);
                d.log(s);
            }
        };
    }

    private void say(String s) { l.line(s); }

    /** The checks of {@link Planner}; its plan is the one to show and to confirm. */
    public Plan check() { return check(false); }

    /**
     * probe=true: the same read-only checks on a system that is NOT a DSU try (the first live step on the HB: the
     * adapters, the live LP table, misc, slots, vbmeta and HAL on the real unit). A probe never yields a plan id, so
     * nothing can be installed from it.
     */
    public Plan check(boolean probe) { return new Planner(d, l, probe).check(); }

    /** The model code of this projector, "" unknown. */
    static String model(Device d) {
        String m = d.prop("ro.boot.xgimi.modelname");
        return m.isEmpty() ? d.prop("ro.xgimi.modelname") : m;
    }

    /**
     * May a real install run on this projector: null = yes, else why not. Only a LIVE row of (model code, stock version) in
     * {@link Revisions} writes; no switch opens the rest.
     */
    public String writeGate(Profile pr) {
        String m = model(d);
        String v = Revisions.stockVersion(d);
        Revisions.Row r = Revisions.lookup(pr.id, m, v);
        if (r == null) return pr.name + ": projector " + m + " is not in its support table";
        if (r.verdict != RevisionVerdict.LIVE)
            return r.label + ": " + m + " on stock " + (v.isEmpty() ? "of unknown version" : v) + " is not cleared for a real install ("
                    + r.note + "); cleared: " + String.join(", ", Revisions.live(pr.id));
        return null;
    }

    /** sys.lumen.dsu.live for the app: a real install of this plan may run (a LIVE row of its projector). */
    public boolean realAllowed(Plan p) { return p.profile != null && writeGate(p.profile) == null; }

    // ===================================================================================== install

    public static final String[] STEPS = {"check", "verify", "unbootable", "backup", "slots", "vbmeta", "system", "blobs",
            "google", "table", "wipe", "activate", "dsu"};

    /**
     * Run the plan the user confirmed. fwConsentId: the plan id the user allowed the copy of the XGIMI files for, carried
     * by the install request itself (FwConsent.request), so no other step can take it away. real=false: every read and
     * check runs, every write is reported as WOULD and skipped (the same path the tests take before the real one).
     * Returns the plan that ran.
     */
    public Plan install(String confirmedId, String fwConsentId, boolean real) throws Failure {
        this.fwConsentId = fwConsentId == null ? "" : fwConsentId;
        int n = 0, total = STEPS.length;
        l.step("check", ++n, total);
        Plan p = check();
        for (Check c : p.checks) say(c.toString());
        if (!p.ok()) throw new Failure("check", "the checks failed; nothing was written", true);
        if (confirmedId == null || !confirmedId.equals(p.id))
            throw new Failure("check", "the projector changed since the plan was shown (plan " + p.shortId() + ", confirmed "
                    + (confirmedId == null ? "none" : confirmedId.substring(0, Math.min(12, confirmedId.length()))) + "); nothing was written", true);
        if (real) {
            String gate = writeGate(p.profile);
            if (gate != null) throw new Failure("check", gate + "; nothing was written", true);
        }
        // the XGIMI files are copied only with the user's consent to exactly this plan (2026-11-15); a dry run
        // only says whether it was given
        if (!p.copy.isEmpty() && !real) say("the copy of the XGIMI files (" + String.join(", ", p.copy) + "): "
                + (fwConsent(p) ? "allowed by the user" : "not allowed yet, a real install stops here"));
        if (!p.copy.isEmpty() && real && !fwConsent(p))
            throw new Failure("check", "the copy of the XGIMI files (" + String.join(", ", p.copy) + ") was not allowed for this plan; nothing was written", true);
        XgimiCopy xgimi = new XgimiCopy(d, l);
        Writer w = new Writer(d, l, real, new WriteGuard(d, p));
        String sup = d.byName("super"), misc = d.byName("misc");
        // keep = slot t may be the active slot now: from then on nothing is taken back, because a half undo (old slot-t
        // table and no wipe request, slot t still active) leaves MBOOT a slot without system_t to boot
        boolean bcbWritten = false, tableWritten = false, keep = false;
        byte[] miscHead;
        try (Blk m = d.open(misc, false)) {
            miscHead = m.read(0, Misc.BCB_SIZE);
        } catch (IOException e) {
            throw new Failure("check", "cannot read misc: " + e.getMessage(), true);
        }
        try {
            // ---- the image as it will be written: its own hash tree, and its sha256
            l.step("verify", ++n, total);
            String srcSha;
            try (Blk src = d.open(p.sourcePath, false)) {
                if (p.hashtree != null) {
                    String[] sha = new String[1];
                    if (!Avb.verifyHashtree(src, p.hashtree, sha, l::progress))
                        throw new Failure("verify", "the running image does not match its AVB hash tree: the DSU copy in /data is damaged", true);
                    say("image matches its hash tree (" + Bin.mib(p.hashtree.imageSize) + " MiB)");
                }
                srcSha = Bin.sha256Of(src, p.sourceBytes);
                say("image sha256 " + srcSha);
            }

            unmapLeftovers(w, p);

            // ---- slot t unbootable first: MBOOT never tries a half-written slot
            l.step("unbootable", ++n, total);
            closeNewSlot(w, p, misc);
            endBegunUpdate(w, p);

            // ---- backups (DSU /data): for a retry after a failure; the wipe deletes them
            l.step("backup", ++n, total);
            File bk = new File(d.workDir(), "backup");
            if (!bk.isDirectory() && !bk.mkdirs()) throw new Failure("backup", "cannot create " + bk, true);
            w.saveFile(new File(bk, "super_metadata.bin"), p.head);
            w.saveFile(new File(bk, "misc_head.bin"), readAll(misc, 4096));
            w.saveFile(new File(bk, "vbmeta" + p.t + ".img"), readAll(d.byName(Profile.VBMETA + p.t), (int) d.size(d.byName(Profile.VBMETA + p.t))));
            for (String c : p.copy) w.savePartition(d.byName(c + p.t), new File(bk, c + p.t + ".img"));

            // ---- the XGIMI set: the shared copy (vendors/xgimi/modules/lumen-fwcopy), only with the user's consent for this plan
            l.step("slots", ++n, total);
            FwResult fr = xgimi.over(w, misc).run(p.fw, w.real ? Mode.REAL : Mode.DRY, !w.real || fwConsent(p));
            if (!fr.verified) throw new Failure("slots", "the XGIMI files: " + fr, true);

            l.step("vbmeta", ++n, total);
            w.put(d.byName(Profile.VBMETA + p.t), 0, p.vbmetaNew, "vbmeta" + p.t + " (flags " + Avb.flags(p.vbmetaNew) + ")");

            // ---- system_t and lumen_blobs_t through dm-linear devices over exactly the planned extents
            l.step("system", ++n, total);
            Lp.Placement sy = p.lp.placed.get("system" + p.t);
            w.viaDm("lumen_dsu_system", sy, p.sourcePath, p.sourceBytes, srcSha, null);
            l.step("blobs", ++n, total);
            Lp.Placement bl = p.lp.placed.get(Profile.BLOBS + p.t);
            w.viaDm("lumen_dsu_blobs", bl, null, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)), p.blobsImage);
            // ---- lumen_gapps_addon_t: the add-on image of the check (its sha256 is in the confirmed plan id)
            l.step("google", ++n, total);
            if (p.gappsFile != null) {
                Lp.Placement gp = p.lp.placed.get(Google.PART + p.t);
                w.viaDmFile("lumen_dsu_gapps", gp, p.gappsFile, p.gappsLayout.bytes(), p.gappsSha);
            } else say("Google services: " + (p.googleOffer != null && p.googleOffer.kind == GoogleKind.BUILT_IN ? "inside the image" : "not chosen"));

            // ---- the new table for metadata slot t, both copies, then the data through the new table
            l.step("table", ++n, total);
            tableWritten = true;
            w.put(sup, p.lp.primaryOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (primary)");
            w.put(sup, p.lp.backupOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (backup)");
            if (w.real) checkNewTable(w, p, sup, srcSha);

            // ---- data wipe request, then slot t active
            l.step("wipe", ++n, total);
            byte[] bcb = Misc.bcbWipe("lumen-dsu-install");
            bcbWritten = true;
            w.put(misc, 0, bcb, "misc: recovery --wipe_data request");

            l.step("activate", ++n, total);
            if (w.real) {
                // slot t becomes usable only with its XGIMI set read equal to the running slot's again
                String fwBad = p.copy.isEmpty() ? null : xgimi.over(w, misc).verifyEqual(p.fw);
                if (fwBad != null) throw new Failure("slots", "the XGIMI files before the switch: " + fwBad, true);
                Misc.Bcab before = bootRecord(d, misc);
                if (!d.hal().setActive(p.ti)) {
                    // a "no" (or a timeout) of the HAL is no proof that nothing changed: make sure
                    boolean back = backToStock(p, misc);
                    if (!back) keep = true;   // slot t may be active: keep its verified table and the wipe request
                    throw new Failure("activate", "the boot HAL refused setActiveBootSlot(" + p.ti + "); stock slot active again: " + back, back);
                }
                Misc.Bcab after = bootRecord(d, misc);
                String bad = Misc.checkSwitched(before, after, p.ti, p.si);
                if (bad != null) {
                    // back to stock: stock active again, slot t unbootable again (the wipe request is taken back by undo)
                    boolean back = backToStock(p, misc);
                    if (!back) keep = true;   // slot t may still be active: keep its verified table and the wipe request
                    throw new Failure("activate", "after the slot switch: " + bad + " (" + after.describe() + "); stock slot active again: " + back, back);
                }
                keep = true;   // slot t active and verified: the install is complete, nothing is taken back after this
                w.g.switched = true;
                say("slot " + p.t.substring(1) + " active: " + after.describe());
                if (p.fw != null) for (FwPlan.Part x : p.fw.parts) if (x.post != null) say(xgimi.bootAreaNow(x.post));
            } else {
                say("WOULD: boot HAL setActiveBootSlot(" + p.ti + "); expected " + Misc.afterSetActive(p.bcab, p.ti, p.si).describe());
                w.g.switched = true;   // the dry run goes on as the install would after a verified switch
            }
            // ---- the statistics choice of the install screen for the installed system's first start (lumen-privacy
            // Choice, misc + 48 KiB): lumen_carry.sh choice reads it there before anything could be sent and zeroes it.
            // Only now (install committed); a failure here is told, never a failed install.
            String stats = d.prop(STATS_CHOICE);
            if ("0".equals(stats) || "1".equals(stats)) {
                try {
                    w.put(misc, Choice.MISC_OFFSET, Choice.miscBlock("1".equals(stats)), "misc: the statistics choice " + stats);
                } catch (Exception e) {
                    say("the statistics choice was not kept: " + e.getMessage());
                }
            }
            // ---- the stock slot's vbmeta with verification off too, only now (install committed): the
            // first update goes to slot s and must boot. Same bytes but the 4 flag bytes; stock starts with it.
            // A failure here leaves a stock vbmeta that verifies (the updater then refuses updates), no undo.
            if (p.vbmetaStockNew != null) {
                try {
                    w.put(d.byName(Profile.VBMETA + p.s), 0, p.vbmetaStockNew, "vbmeta" + p.s + " (flags " + Avb.flags(p.vbmetaStockNew)
                            + ": updates to slot " + p.s.substring(1) + " boot; stock still starts)");
                } catch (IOException | Failure x) {
                    say("WARNING: vbmeta" + p.s + " not changed (" + x.getMessage() + "): Lumen OS runs, updates stay refused"
                            + " until vbmeta" + p.s + " has flags 3");
                }
            }

            // ---- the DSU: wipe it (the data wipe removes it anyway)
            l.step("dsu", ++n, total);
            if (w.real) {
                Device.Result r = d.gsiTool("wipe");
                if (r.rc != 0) {
                    Device.Result r2 = d.gsiTool("disable");
                    say("gsi_tool wipe failed (" + r.rc + "), disable: " + r2.rc + " (the data wipe removes the DSU anyway)");
                } else say("DSU scheduled for removal (gsi_tool wipe)");
            } else say("WOULD: gsi_tool wipe");
            d.sync();
            say(w.real ? "DONE: restart now. The projector wipes its data once and starts Lumen OS from slot " + p.t.substring(1)
                    : "DRY RUN DONE: nothing was written");
            return p;
        } catch (Failure f) {
            boolean undone = undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            if (undone || !f.stockSafe) throw f;
            throw new Failure(f.step, f.getMessage() + "; the wipe request may still be there", false);
        } catch (IOException | RuntimeException e) {
            boolean undone = undo(p, w, misc, sup, miscHead, bcbWritten && !keep, tableWritten && !keep);
            throw new Failure("io", e.getClass().getSimpleName() + ": " + e.getMessage(), !keep && undone);
        } finally {
            d.unmountAll();
            d.dmDelete("lumen_dsu_system");
            d.dmDelete("lumen_dsu_blobs");
            d.dmDelete("lumen_dsu_gapps");
            d.dmDelete("lumen_dsu_check");
        }
    }

    /**
     * stale COW partitions of a finished stock update (Snapshots.clearable): unmapped first, the way
     * libsnapshot's UnmapAndDeleteCowPartition does before it takes their space; a device the kernel keeps, or
     * one dmctl cannot tell, means its space is not free, so the install stops here with nothing written. The
     * dry run asks dmctl and sysfs the same (read only), so the live dry run proves the unmap would work.
     */
    private void unmapLeftovers(Writer w, Plan p) throws Failure {
        for (String c : p.lp.cleared) {
            w.g.allowUnmap(c);
            try {
                if (!w.real) {
                    String node = d.dmProbe(c);
                    List<String> h = d.dmHolders(c);
                    if (!h.isEmpty()) throw new Failure("leftover", d.mapper(c) + " is held by " + String.join(", ", h) + ", so its space stays taken; nothing was written", true);
                    say("WOULD: unmap " + c + " (" + (node.isEmpty() ? "not mapped" : d.mapper(c) + " = /dev/block/" + node + ", holders: none")
                            + "; left by a finished XGIMI update, its space goes to slot " + p.t.substring(1) + ")");
                    continue;
                }
                if (!d.dmRemove(c)) throw new Failure("leftover", d.mapper(c) + " is in use and cannot be unmapped, so its space stays taken; nothing was written", true);
            } catch (IOException e) {
                throw new Failure("leftover", "cannot tell whether " + d.mapper(c) + " can be unmapped (" + e.getMessage() + "); nothing was written", true);
            }
            say("unmapped " + c + " (left by a finished XGIMI update; the stock table still names it and is not written)");
        }
    }

    /**
     * An update of the stock that was begun for slot t and never applied ends here, before its space is written, the way libsnapshot cancels it
     * when the next one begins (TryCancelUpdate, RemoveAllUpdateState). Left alone, its status files would name copies that the new table does
     * not have, and the recovery, which maps every snapshot before it wipes the data, would refuse the wipe (HandleImminentDataWipe). When the install stops
     * after this, the stock starts as before and begins its update anew.
     */
    private void endBegunUpdate(Writer w, Plan p) throws IOException, Failure {
        for (String f : p.ending) {
            w.g.allowEnding(f);
            if (w.real) d.endUpdateFile(f);
        }
        if (p.ending.isEmpty()) return;
        String what = "the XGIMI update that was begun for slot " + p.t.substring(1) + " (" + String.join(", ", p.ending) + ")";
        if (!w.real) { say("WOULD: end " + what); return; }
        d.sync();
        Snapshots.Update now = Snapshots.read(d, p.vab.status(p.si));
        String doubt = now.state != UpdateState.NONE ? "its state is still " + now.stateName() : Snapshots.doubt(d, now, p.t);
        if (doubt != null) throw new Failure("leftover", what + " did not end: " + doubt, true);
        say("ended " + what);
    }

    /** Slot t is marked unbootable through the boot HAL, judged by the A/B block read back; the stock slot stays as it was. */
    private void closeNewSlot(Writer w, Plan p, String misc) throws IOException, Failure {
        w.g.unbootable(p.ti);
        if (w.real) {
            if (!d.hal().setUnbootable(p.ti)) throw new Failure("unbootable", "the boot HAL refused to mark slot " + p.t.substring(1) + " unbootable", true);
            Misc.Bcab now = bootRecord(d, misc);
            Misc.Slot ts = now.slots[p.ti], cs = now.slots[p.si];
            // AOSP libboot_control SetSlotAsUnbootable sets tries 0 + successful 0 and KEEPS the priority; its
            // IsSlotBootable and MBOOT (U-Boot android_ab) judge by tries_remaining, so the priority proves nothing
            boolean bootable = ts.tries > 0 || ts.successful == 1;
            if (bootable) throw new Failure("unbootable", "slot " + p.t.substring(1) + " still bootable after the HAL call (" + ts + ")", true);
            if (!cs.equals(p.bcab.slots[p.si])) throw new Failure("unbootable", "the stock slot changed (" + cs + ")", false);
            say("slot " + p.t.substring(1) + " marked unbootable: " + now.describe());
        } else say("WOULD: boot HAL setSlotAsUnbootable(" + p.ti + ")");
    }

    /** Both copies of the new table read back, the running table as it was, and the written partitions compared through the new table. */
    private void checkNewTable(Writer w, Plan p, String sup, String srcSha) throws IOException, Failure {
        try (Blk b = d.open(sup, false)) {
            byte[] head = b.read(0, p.head.length);
            for (boolean backup : new boolean[] {false, true}) {
                Lp.Metadata nm = Lp.readSlot(head, p.lp.targetSlot, backup);
                if (!nm.sha256.equals(p.lp.newTableSha256)) throw new Failure("table", "the new table reads back differently", true);
                if (!Lp.readSlot(head, p.si, backup).sha256.equals(p.lp.sourceTableSha256)) throw new Failure("table", "the RUNNING table changed", false);
            }
            Lp.Metadata nm = Lp.readSlot(head, p.lp.targetSlot, false);
            w.checkThroughTable(nm, "system" + p.t, p.sourceBytes, srcSha);
            w.checkThroughTable(nm, Profile.BLOBS + p.t, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)));
            if (p.gappsFile != null) w.checkThroughTable(nm, Google.PART + p.t, p.gappsLayout.bytes(), p.gappsSha);
            else if (nm.find(Google.PART + p.t) != null) throw new Failure("table", Google.PART + p.t + " in the new table without Google services", true);
        } catch (Lp.LpException e) {
            throw new Failure("table", "the new table does not parse back: " + e.getMessage(), true);
        }
    }

    /**
     * Stock active again and slot t unbootable, judged by the A/B block read back (the HAL's exit codes are no proof):
     * slot t tries 0 and not successful (MBOOT and AOSP skip it), the stock slot successful with tries left.
     */
    boolean backToStock(Plan p, String misc) {
        if (p.ti == p.si) return false;
        d.hal().setActive(p.si);
        d.hal().setUnbootable(p.ti);
        try {
            Misc.Bcab chk = bootRecord(d, misc);
            Misc.Slot ct = chk.slots[p.ti], cc = chk.slots[p.si];
            return ct.tries == 0 && ct.successful == 0 && cc.successful == 1 && cc.tries > 0 && cc.verityCorrupted == 0;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * After a failure: take the wipe request back, put the old slot-t table back. Slot t stays unbootable. False when the wipe request may
     * still be there: the next start would then erase the data of the stock system, so nobody may call it safe.
     */
    private boolean undo(Plan p, Writer w, String misc, String sup, byte[] miscHead, boolean bcb, boolean table) {
        if (!w.real) return true;
        boolean undone = !bcb;
        for (int i = 0; !undone && i < UNDO_TRIES; i++) {
            try {
                w.put(misc, 0, miscHead, "misc: wipe request taken back");
                undone = true;
            } catch (Exception e) {
                say("UNDO misc failed: " + e.getMessage());
            }
        }
        if (table) {
            try {
                w.put(sup, p.lp.primaryOffset, Bin.slice(p.head, (int) p.lp.primaryOffset, p.lp.metadataMaxSize), "LP slot " + p.lp.targetSlot + " primary restored");
                w.put(sup, p.lp.backupOffset, Bin.slice(p.head, (int) p.lp.backupOffset, p.lp.metadataMaxSize), "LP slot " + p.lp.targetSlot + " backup restored");
            } catch (Exception e) {
                say("UNDO table failed: " + e.getMessage());                  // of the slot that does not start: the stock has its own
            }
        }
        d.sync();
        return undone;
    }

    private static final int UNDO_TRIES = 3;

    /** the A/B block of misc as it is now */
    static Misc.Bcab bootRecord(Device d, String misc) throws IOException {
        try (Blk m = d.open(misc, false)) {
            return Misc.decode(m.read(Misc.BCAB_OFFSET, Misc.BCAB_SIZE));
        } catch (IllegalArgumentException e) {
            throw new IOException("A/B block: " + e.getMessage());
        }
    }

    private byte[] readAll(String path, int n) throws IOException {
        try (Blk b = d.open(path, false)) {
            return b.read(0, n);
        }
    }

    /**
     * The user's consent to the copy of the XGIMI files, for exactly this plan: the app sets it to the plan id with the
     * install request, the root wrapper hands it to RootMain install, a new check keeps it only for the same plan.
     */
    public static final String FW_CONSENT = "sys.lumen.dsu.fwcopy";
    /** the statistics switch of the install screen, 0 or 1 (2026-12-15): kept in misc for the installed system */
    public static final String STATS_CHOICE = "sys.lumen.dsu.stats";
    /** How many XGIMI files the plan copies, for the app's consent dialog (FwConsent: "0" = nothing, no question). */
    public static final String FW_PLAN = "sys.lumen.dsu.fwcopy_plan";

    /** the consent this install was started with (install()) */
    String fwConsentId = "";

    private boolean fwConsent(Plan p) { return p.id != null && p.id.equals(fwConsentId); }

    /** The XGIMI set of this projector and a dry run of its copy ({@link XgimiCopy#dry}). */
    public FwPlan fwDry() throws IOException { return new XgimiCopy(d, l).dry(); }
}

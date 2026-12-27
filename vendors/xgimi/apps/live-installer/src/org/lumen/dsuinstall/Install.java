// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwResult;
import org.lumen.fwcopy.Mode;
import org.lumen.privacy.Choice;
import org.lumen.snapshot.UpdateState;

/**
 * One run of a plan that the user has confirmed and {@link Engine#install} has checked again. {@link #run} is the whole install, step by step in the
 * order of the writes. In a dry run every read and check is made too, and each write is a WOULD line. A step that fails ends it, and
 * {@link #undo} takes back what the stock must not find.
 */
final class Install {
    /** How far the install has come, and so what a failure takes back. */
    private enum Reached {
        /** nothing that the stock would notice */
        NOTHING,
        /** the new table of slot t may be there */
        TABLE,
        /** and the request that erases all data at the next start */
        WIPE_REQUEST,
        /**
         * Slot t may be the active one. From here on nothing is taken back: a half undo (the old table of slot t and no wipe request, slot t
         * still active) leaves MBOOT a slot without system_t to boot.
         */
        SWITCH
    }

    private static final int UNDO_TRIES = 3;

    private final Device d;
    private final Engine.Listener l;
    private final Plan p;
    /** the user has allowed the copy of the XGIMI files for this very plan */
    private final boolean copyAllowed;
    private final Writer w;
    private final XgimiCopy xgimi;
    private final String sup, misc;
    /** the boot request as it was */
    private byte[] miscHead;
    /** of the running image, as it was read before the first write */
    private String imageSha;
    private Reached reached = Reached.NOTHING;

    Install(Device d, Engine.Listener l, Plan p, boolean copyAllowed, boolean real) {
        this.d = d;
        this.l = l;
        this.p = p;
        this.copyAllowed = copyAllowed;
        w = new Writer(d, l, real, new WriteGuard(d, p));
        xgimi = new XgimiCopy(d, l);
        sup = d.byName("super");
        misc = d.byName("misc");
    }

    void run() throws Engine.Failure {
        try {
            miscHead = read(misc, Misc.BCB_SIZE);
        } catch (IOException e) {
            throw new Engine.Failure("check", "cannot read misc: " + e.getMessage(), true);
        }
        try {
            verifyImage();
            unmapLeftovers();
            closeNewSlot();
            endBegunUpdate();
            backUp();
            copyXgimiFiles();
            writeVbmeta();
            writeSystem();
            writeBlobs();
            writeGoogle();
            writeTable();
            askForWipe();
            activate();
            keepStatisticsChoice();
            openStockVbmeta();
            removeTrial();
            say(w.real ? "DONE: restart now. The projector wipes its data once and starts Lumen OS from slot " + p.newSlot()
                    : "DRY RUN DONE: nothing was written");
        } catch (Engine.Failure f) {
            boolean undone = undo();
            if (undone || !f.stockSafe) throw f;
            throw new Engine.Failure(f.step, f.getMessage() + "; the wipe request may still be there", false);
        } catch (IOException | RuntimeException e) {
            boolean undone = undo();
            throw new Engine.Failure("io", e.getClass().getSimpleName() + ": " + e.getMessage(), reached != Reached.SWITCH && undone);
        } finally {
            d.unmountAll();
            for (OwnDevice own : OwnDevice.values()) d.dmDelete(own.device);
            d.dmDelete(Writer.CHECK);
        }
    }

    private void say(String s) { l.line(s); }

    private void step(String id) { l.step(id, Arrays.asList(Engine.STEPS).indexOf(id) + 1, Engine.STEPS.length); }

    private byte[] read(String path, int n) throws IOException {
        try (Blk b = d.open(path, false)) {
            return b.read(0, n);
        }
    }

    // ---- before the first write

    /** the image as it will be written: its own hash tree, and its sha256 */
    private void verifyImage() throws IOException, Engine.Failure {
        step("verify");
        try (Blk image = d.open(p.sourcePath, false)) {
            if (p.hashtree != null) {
                if (!Avb.verifyHashtree(image, p.hashtree, l::progress))
                    throw new Engine.Failure("verify", "the running image does not match its AVB hash tree: the DSU copy in /data is damaged", true);
                say("image matches its hash tree (" + Bin.mib(p.hashtree.imageSize) + " MiB)");
            }
            imageSha = Bin.sha256Of(image, p.sourceBytes);
            say("image sha256 " + imageSha);
        }
    }

    /**
     * stale COW partitions of a finished stock update (Snapshots.clearable): unmapped first, the way
     * libsnapshot's UnmapAndDeleteCowPartition does before it takes their space; a device the kernel keeps, or
     * one dmctl cannot tell, means its space is not free, so the install stops here with nothing written. The
     * dry run asks dmctl and sysfs the same (read only), so the live dry run proves the unmap would work.
     */
    private void unmapLeftovers() throws Engine.Failure {
        for (String c : p.lp.cleared) {
            w.g.allowUnmap(c);
            try {
                if (w.real) {
                    if (!d.dmRemove(c)) throw leftover(d.mapper(c) + " is in use and cannot be unmapped, so its space stays taken; nothing was written");
                    say("unmapped " + c + " (left by a finished XGIMI update; the stock table still names it and is not written)");
                } else {
                    String node = d.dmProbe(c);
                    List<String> holders = d.dmHolders(c);
                    if (!holders.isEmpty()) throw leftover(d.mapper(c) + " is held by " + String.join(", ", holders) + ", so its space stays taken; nothing was written");
                    say("WOULD: unmap " + c + " (" + (node.isEmpty() ? "not mapped" : d.mapper(c) + " = /dev/block/" + node + ", holders: none")
                            + "; left by a finished XGIMI update, its space goes to slot " + p.newSlot() + ")");
                }
            } catch (IOException e) {
                throw leftover("cannot tell whether " + d.mapper(c) + " can be unmapped (" + e.getMessage() + "); nothing was written");
            }
        }
    }

    private static Engine.Failure leftover(String why) { return new Engine.Failure("leftover", why, true); }

    // ---- slot t is closed, then written

    /**
     * Slot t is marked unbootable through the boot HAL, judged by the A/B block read back, so MBOOT never tries a half-written slot; the stock slot
     * stays as it was.
     */
    private void closeNewSlot() throws IOException, Engine.Failure {
        step("unbootable");
        w.g.unbootable(p.ti);
        if (!w.real) { say("WOULD: boot HAL setSlotAsUnbootable(" + p.ti + ")"); return; }
        if (!d.hal().setUnbootable(p.ti)) throw new Engine.Failure("unbootable", "the boot HAL refused to mark slot " + p.newSlot() + " unbootable", true);
        Misc.Bcab now = Misc.bootRecord(d);
        Misc.Slot closed = now.slots[p.ti], stock = now.slots[p.si];
        // AOSP libboot_control SetSlotAsUnbootable sets tries 0 + successful 0 and KEEPS the priority; its
        // IsSlotBootable and MBOOT (U-Boot android_ab) judge by tries_remaining, so the priority proves nothing
        if (closed.tries > 0 || closed.successful == 1) throw new Engine.Failure("unbootable", "slot " + p.newSlot() + " still bootable after the HAL call (" + closed + ")", true);
        if (!stock.equals(p.bcab.slots[p.si])) throw new Engine.Failure("unbootable", "the stock slot changed (" + stock + ")", false);
        say("slot " + p.newSlot() + " marked unbootable: " + now.describe());
    }

    /**
     * An update of the stock that was begun for slot t and never applied ends here, before its space is written, the way libsnapshot cancels it
     * when the next one begins (TryCancelUpdate, RemoveAllUpdateState). Left alone, its status files would name copies that the new table does
     * not have, and the recovery, which maps every snapshot before it wipes the data, would refuse the wipe (HandleImminentDataWipe). When the install stops
     * after this, the stock starts as before and begins its update anew.
     */
    private void endBegunUpdate() throws IOException, Engine.Failure {
        if (p.ending.isEmpty()) return;
        for (String f : p.ending) {
            w.g.allowEnding(f);
            if (w.real) d.endUpdateFile(f);
        }
        String what = "the XGIMI update that was begun for slot " + p.newSlot() + " (" + String.join(", ", p.ending) + ")";
        if (!w.real) { say("WOULD: end " + what); return; }
        d.sync();
        Snapshots.Update now = Snapshots.read(d, p.vab.status(p.si));
        String doubt = now.state != UpdateState.NONE ? "its state is still " + now.stateName() : Snapshots.doubt(d, now, p.t);
        if (doubt != null) throw leftover(what + " did not end: " + doubt);
        say("ended " + what);
    }

    /** what is overwritten goes to the DSU's own /data, for a retry after a failure; the wipe deletes it */
    private void backUp() throws IOException, Engine.Failure {
        step("backup");
        File to = new File(d.workDir(), "backup");
        if (!to.isDirectory() && !to.mkdirs()) throw new Engine.Failure("backup", "cannot create " + to, true);
        String vbmeta = d.byName(Profile.VBMETA + p.t);
        w.saveFile(new File(to, "super_metadata.bin"), p.head);
        w.saveFile(new File(to, "misc_head.bin"), read(misc, 4096));
        w.saveFile(new File(to, "vbmeta" + p.t + ".img"), read(vbmeta, (int) d.size(vbmeta)));
        for (String c : p.copy) w.savePartition(d.byName(c + p.t), new File(to, c + p.t + ".img"));
    }

    /** the shared copy (vendors/xgimi/modules/lumen-fwcopy), only with the user's consent for this plan */
    private void copyXgimiFiles() throws IOException, Engine.Failure {
        step("slots");
        FwResult done = xgimi.over(w).run(p.fw, w.real ? Mode.REAL : Mode.DRY, !w.real || copyAllowed);
        if (!done.verified) throw new Engine.Failure("slots", "the XGIMI files: " + done, true);
    }

    private void writeVbmeta() throws IOException, Engine.Failure {
        step("vbmeta");
        w.put(d.byName(Profile.VBMETA + p.t), 0, p.vbmetaNew, "vbmeta" + p.t + " (flags " + Avb.flags(p.vbmetaNew) + ")");
    }

    private Sectors place(OwnDevice own) { return p.lp.placed.get(own.partition + p.t); }

    private void writeSystem() throws IOException, Engine.Failure {
        step("system");
        w.viaDm(OwnDevice.SYSTEM.device, place(OwnDevice.SYSTEM), p.sourcePath, p.sourceBytes, imageSha, null);
    }

    private void writeBlobs() throws IOException, Engine.Failure {
        step("blobs");
        w.viaDm(OwnDevice.BLOBS.device, place(OwnDevice.BLOBS), null, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)), p.blobsImage);
    }

    /** the add-on image of the check (its sha256 is in the confirmed plan id) */
    private void writeGoogle() throws IOException, Engine.Failure {
        step("google");
        if (p.gappsFile != null) w.viaDmFile(OwnDevice.GOOGLE.device, place(OwnDevice.GOOGLE), p.gappsFile, p.gappsLayout.bytes(), p.gappsSha);
        else say("Google services: " + (p.googleOffer != null && p.googleOffer.kind == GoogleKind.BUILT_IN ? "inside the image" : "not chosen"));
    }

    // ---- the new table, the wipe request and the switch

    /** both copies of the table of slot t, then the data through it */
    private void writeTable() throws IOException, Engine.Failure {
        step("table");
        reached = Reached.TABLE;
        w.put(sup, p.lp.primaryOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (primary)");
        w.put(sup, p.lp.backupOffset, p.lp.blob, "LP metadata slot " + p.lp.targetSlot + " (backup)");
        if (w.real) checkNewTable();
    }

    /** Both copies of the new table read back, the running table as it was, and the written partitions compared through the new table. */
    private void checkNewTable() throws IOException, Engine.Failure {
        byte[] head = read(sup, p.head.length);
        try {
            for (boolean backup : new boolean[] {false, true}) {
                if (!Lp.readSlot(head, p.lp.targetSlot, backup).sha256.equals(p.lp.newTableSha256)) throw new Engine.Failure("table", "the new table reads back differently", true);
                if (!Lp.readSlot(head, p.si, backup).sha256.equals(p.lp.sourceTableSha256)) throw new Engine.Failure("table", "the RUNNING table changed", false);
            }
            Lp.Metadata table = Lp.readSlot(head, p.lp.targetSlot, false);
            w.checkThroughTable(table, "system" + p.t, p.sourceBytes, imageSha);
            w.checkThroughTable(table, Profile.BLOBS + p.t, p.blobsImage.length, Bin.hex(Bin.sha256(p.blobsImage)));
            if (p.gappsFile != null) w.checkThroughTable(table, Google.PART + p.t, p.gappsLayout.bytes(), p.gappsSha);
            else if (table.find(Google.PART + p.t) != null) throw new Engine.Failure("table", Google.PART + p.t + " in the new table without Google services", true);
        } catch (Lp.LpException e) {
            throw new Engine.Failure("table", "the new table does not parse back: " + e.getMessage(), true);
        }
    }

    private void askForWipe() throws IOException, Engine.Failure {
        step("wipe");
        reached = Reached.WIPE_REQUEST;
        w.put(misc, 0, Misc.bcbWipe("lumen-dsu-install"), "misc: recovery --wipe_data request");
    }

    /** Slot t becomes the active one, but only with its XGIMI set read equal to the running slot's again. */
    private void activate() throws IOException, Engine.Failure {
        step("activate");
        if (!w.real) {
            say("WOULD: boot HAL setActiveBootSlot(" + p.ti + "); expected " + Misc.afterSetActive(p.bcab, p.ti, p.si).describe());
            w.g.switched = true;   // the dry run goes on as the install would after a verified switch
            return;
        }
        String differs = p.copy.isEmpty() ? null : xgimi.over(w).verifyEqual(p.fw);
        if (differs != null) throw new Engine.Failure("slots", "the XGIMI files before the switch: " + differs, true);
        Misc.Bcab before = Misc.bootRecord(d);
        if (!d.hal().setActive(p.ti)) throw badSwitch("the boot HAL refused setActiveBootSlot(" + p.ti + ")");
        Misc.Bcab after = Misc.bootRecord(d);
        String bad = Misc.checkSwitched(before, after, p.ti, p.si);
        if (bad != null) throw badSwitch("after the slot switch: " + bad + " (" + after.describe() + ")");
        reached = Reached.SWITCH;   // the install is complete
        w.g.switched = true;
        say("slot " + p.newSlot() + " active: " + after.describe());
        if (p.fw != null) for (FwPlan.Part x : p.fw.parts) if (x.post != null) say(xgimi.bootAreaNow(x.post));
    }

    /** Back to the stock, for a "no" (or a timeout) of the HAL is no proof that nothing changed. If that fails slot t keeps its verified table and the wipe request. */
    private Engine.Failure badSwitch(String what) {
        boolean back = backToStock();
        if (!back) reached = Reached.SWITCH;
        return new Engine.Failure("activate", what + "; stock slot active again: " + back, back);
    }

    /**
     * Stock active again and slot t unbootable, judged by the A/B block read back (the HAL's exit codes are no proof):
     * slot t tries 0 and not successful (MBOOT and AOSP skip it), the stock slot successful with tries left.
     */
    boolean backToStock() {
        if (p.ti == p.si) return false;
        d.hal().setActive(p.si);
        d.hal().setUnbootable(p.ti);
        try {
            Misc.Bcab now = Misc.bootRecord(d);
            Misc.Slot closed = now.slots[p.ti], stock = now.slots[p.si];
            return closed.tries == 0 && closed.successful == 0 && stock.successful == 1 && stock.tries > 0 && stock.verityCorrupted == 0;
        } catch (IOException e) {
            return false;
        }
    }

    // ---- Lumen OS is installed: what follows is told when it fails, and no failed install any more

    /**
     * The choice of the install screen for the installed system's first start (lumen-privacy Choice, misc + 48 KiB): lumen_carry.sh
     * reads it there before anything could be sent and zeroes it.
     */
    private void keepStatisticsChoice() {
        String choice = d.prop(Engine.STATS_CHOICE);
        if (!"0".equals(choice) && !"1".equals(choice)) return;
        try {
            w.put(misc, Choice.MISC_OFFSET, Choice.miscBlock("1".equals(choice)), "misc: the statistics choice " + choice);
        } catch (Exception e) {
            say("the statistics choice was not kept: " + e.getMessage());
        }
    }

    /**
     * The stock slot's vbmeta with verification off too, only now: the first update goes to slot s and must boot. Same bytes but the 4 flag bytes;
     * stock starts with it. A failure here leaves a stock vbmeta that verifies (the updater then refuses updates), no undo.
     */
    private void openStockVbmeta() {
        if (p.vbmetaStockNew == null) return;
        try {
            w.put(d.byName(Profile.VBMETA + p.s), 0, p.vbmetaStockNew, "vbmeta" + p.s + " (flags " + Avb.flags(p.vbmetaStockNew)
                    + ": updates to slot " + p.stockSlot() + " boot; stock still starts)");
        } catch (IOException | Engine.Failure x) {
            say("WARNING: vbmeta" + p.s + " not changed (" + x.getMessage() + "): Lumen OS runs, updates stay refused"
                    + " until vbmeta" + p.s + " has flags 3");
        }
    }

    /** the DSU goes (the data wipe removes it anyway) */
    private void removeTrial() {
        step("dsu");
        if (!w.real) say("WOULD: gsi_tool wipe");
        else {
            Device.Result wipe = d.gsiTool("wipe");
            if (wipe.rc == 0) say("DSU scheduled for removal (gsi_tool wipe)");
            else say("gsi_tool wipe failed (" + wipe.rc + "), disable: " + d.gsiTool("disable").rc + " (the data wipe removes the DSU anyway)");
        }
        d.sync();
    }

    // ---- the way back

    /**
     * After a failure: take the wipe request back, put the old slot-t table back. Slot t stays unbootable. False when the wipe request may
     * still be there: the next start would then erase the data of the stock system, so nobody may call it safe.
     */
    private boolean undo() {
        if (!w.real) return true;
        boolean undone = reached != Reached.WIPE_REQUEST;
        for (int i = 0; !undone && i < UNDO_TRIES; i++) {
            try {
                w.put(misc, 0, miscHead, "misc: wipe request taken back");
                undone = true;
            } catch (Exception e) {
                say("UNDO misc failed: " + e.getMessage());
            }
        }
        if (reached == Reached.TABLE || reached == Reached.WIPE_REQUEST) {
            try {
                restoreTable(p.lp.primaryOffset, "primary");
                restoreTable(p.lp.backupOffset, "backup");
            } catch (Exception e) {
                say("UNDO table failed: " + e.getMessage());                  // of the slot that does not start: the stock has its own
            }
        }
        d.sync();
        return undone;
    }

    private void restoreTable(long offset, String copy) throws IOException, Engine.Failure {
        w.put(sup, offset, Bin.slice(p.head, (int) offset, p.lp.metadataMaxSize), "LP slot " + p.lp.targetSlot + " " + copy + " restored");
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.lumen.areas.AreaNote;
import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SpareFile;

/**
 * The run of a plan on a projector with one half ({@link Spare}). The boot loader knows of no other system here, so everything is written and read
 * back before the one write that decides: the first copy of the table. The first stage reads that copy, and the second one only when it is broken. Cut
 * off before it, the projector starts its stock. Behind it the installed system judges its own first start by the note ({@link AreaNote#first}).
 */
final class SpareInstall extends InstallRun {
    /** How far the install has come, and so what a failure takes back. */
    private enum Reached {
        /** at most the file with the image, the table that nothing starts from, and the note, which without the switch says nothing */
        IMAGE,
        /** the second copy of the table, or the begin of the data */
        PREPARED,
        /** the first copy of the table, read back: installed, nothing is taken back */
        DONE
    }

    private static final int UNDO_TRIES = 3;
    private static final String OLD = " as the stock had it";

    private final Spare spare;
    /** the begin of the stock's data as it was */
    private byte[] dataHead;
    private Reached reached = Reached.IMAGE;

    SpareInstall(Device d, Engine.Listener l, Plan p, boolean real) {
        super(d, l, p, real, Engine.SPARE_STEPS);
        spare = p.spare;
    }

    @Override void run() throws Engine.Failure {
        try {
            verifyImage();
            backUp();
            writeImage();
            prepareTable();
            askForEmptyData();
            activate();
            keepStatisticsChoice();
            removeTrial();
            say(w.real ? "DONE: restart now. The projector empties its data once and starts Lumen OS from " + spare.partition : "DRY RUN DONE: nothing was written");
        } catch (Engine.Failure f) {
            // whether the stock is safe is what was read back after the undo, and not what the step thought
            boolean undone = undo();
            throw new Engine.Failure(f.step, f.getMessage() + (undone ? "" : "; the stock may not start as before"), undone);
        } catch (IOException | RuntimeException e) {
            boolean undone = undo();
            throw new Engine.Failure("io", e.getClass().getSimpleName() + ": " + e.getMessage(), undone);
        }
    }

    private void backUp() throws IOException, Engine.Failure {
        File to = backupFolder();
        dataHead = read(d.byName(Spare.DATA), Spare.DATA_HEAD);
        w.saveFile(new File(to, "super_metadata.bin"), p.head);
        w.saveFile(new File(to, "data_head.bin"), dataHead);
    }

    /** the image as a file, then where the file lies, then the image once more from there */
    private void writeImage() throws IOException, Engine.Failure {
        step("system");
        w.intoFile(spare.path(), p.sourcePath, p.sourceBytes, imageSha);
        if (!w.real) return;
        String partition = d.byName(spare.partition);
        // let go of it whatever happens, also after a hold that failed: everything that writes there would wait for ever
        try {
            d.hold(spare.mount, true);
            try (Blk raw = d.open(partition, false)) {
                spare.image(p.head, SpareFile.places(raw, SpareFile.IMAGE, p.sourceBytes), p.sourceBytes);
            }
        } catch (IOException | Lp.LpException e) {
            throw new Engine.Failure("system", "the image on " + spare.partition + ": " + e.getMessage(), true);
        } finally {
            d.hold(spare.mount, false);
        }
        d.forget(partition);
        try (Blk raw = d.open(partition, false)) {
            if (!shaOf(raw, spare.places()).equals(imageSha)) throw new Engine.Failure("system", "read-back from " + spare.partition + " differs", true);
        }
        say("checked on the partition: " + spare.partition + ", " + spare.places().size() + " pieces");
    }

    private String shaOf(Blk raw, List<Sectors> places) throws IOException {
        java.security.MessageDigest md = Bin.sha256();
        byte[] buf = new byte[1 << 20];
        long read = 0;
        for (Sectors s : places)
            for (long at = 0; at < s.bytes(); ) {
                int k = (int) Math.min(buf.length, s.bytes() - at);
                raw.readFully(s.offsetBytes() + at, buf, 0, k);
                md.update(buf, 0, k);
                at += k; read += k;
                l.progress(read, p.sourceBytes);
            }
        return Bin.hex(md.digest());
    }

    /**
     * What nobody reads as long as the first copy of the table that starts is whole. An older table beside it becomes the running one, which is the way back of the installed
     * system, then the note about it (release/ota/image/lumen_ota_hal.sh, "One half"), and at last the second copy.
     */
    private void prepareTable() throws IOException, Engine.Failure {
        step("table");
        if (!w.real) {
            if (spare.older) say("WOULD: write the running table over the older one beside it");
            if (spare.cutOff) say("WOULD: write the running table over its second copy, which is another one");
            say("WOULD: write the note that the new system is on trial");
            say("WOULD: write the new table of super, " + Profile.SYSTEM + " on " + spare.partition);
            return;
        }
        if (spare.older) {
            w.put(sup, spare.kept[1], spare.running, "LP metadata of the stock, beside the one that starts (backup)");
            w.put(sup, spare.kept[0], spare.running, "LP metadata of the stock, beside the one that starts (primary)");
        }
        if (spare.cutOff) w.put(sup, spare.copies[1], spare.running, "LP metadata of the stock (backup)");
        w.put(misc, AreaNote.OFFSET, spare.note(p.head).bytes(), "misc: the new system is on trial");
        reached = Reached.PREPARED;
        w.put(sup, spare.copies[1], spare.blob(), "LP metadata (backup)");
    }

    /** The data of the stock are no data for Lumen OS. Before the switch: cut off between the two, the stock starts, with empty data. */
    private void askForEmptyData() throws IOException, Engine.Failure {
        step("wipe");
        if (!w.real) { say("WOULD: zero the first " + Spare.DATA_HEAD + " bytes of " + Spare.DATA); return; }
        w.put(d.byName(Spare.DATA), 0, new byte[Spare.DATA_HEAD], Spare.DATA + ": its first " + Spare.DATA_HEAD + " bytes, so that Android formats it");
    }

    private void activate() throws IOException, Engine.Failure {
        step("activate");
        if (!w.real) { say("WOULD: write the first copy of the table"); return; }
        w.put(sup, spare.copies[0], spare.blob(), "LP metadata (primary)");
        d.sync();
        d.forget(sup);
        byte[] head = read(sup, p.head.length);
        try {
            String want = Lp.parse(spare.blob(), 0, spare.blob().length).sha256;
            for (boolean backup : new boolean[] {false, true}) {
                if (!Lp.readSlot(head, Spare.TABLE, backup).sha256.equals(want)) throw new Engine.Failure("activate", "the new table reads back differently", true);
                if (!Lp.readSlot(head, Spare.KEEPS, backup).sha256.equals(spare.tableSha)) throw new Engine.Failure("activate", "the table that keeps the stock changed", true);
            }
        } catch (Lp.LpException e) {
            throw new Engine.Failure("activate", "the new table does not parse back: " + e.getMessage(), true);
        }
        reached = Reached.DONE;
        w.g.switched = true;
        say("Lumen OS starts from " + spare.partition);
    }

    // ---- the way back

    /** After a failure: the first copy of the table, the data, the second copy, the file. False when the stock may not start as before. */
    private boolean undo() {
        if (!w.real) return true;
        if (reached == Reached.DONE) return false;
        boolean undone = true;
        if (reached == Reached.PREPARED) {
            undone = restore(sup, spare.copies[0], spare.stock(p.head, 0), "LP metadata (primary)")
                    & restore(d.byName(Spare.DATA), 0, dataHead, Spare.DATA)
                    & restore(sup, spare.copies[1], spare.stock(p.head, 1), "LP metadata (backup)");
        }
        // a table that may still name the file needs it
        if (undone && !d.file(spare.path()).delete() && d.exists(spare.path())) say("the image stays in " + spare.path());
        d.sync();
        return undone;
    }

    /** true once these bytes stand there again, or never went away */
    private boolean restore(String path, long off, byte[] was, String what) {
        for (int i = 0; i < UNDO_TRIES; i++) {
            try {
                w.put(path, off, was, what + OLD);
                return true;
            } catch (Exception e) {
                say("UNDO " + what + " failed: " + e.getMessage());
            }
        }
        try (Blk b = d.open(path, false)) {
            return Arrays.equals(b.read(off, was.length), was);
        } catch (IOException e) {
            return false;
        }
    }
}

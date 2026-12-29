// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * An update of a projector with one half. Two areas have a system each: a place in super, and a file on a partition that the maker hardly uses. One of them runs, and
 * the update goes into the other. On a projector whose Lumen OS was installed beside the stock the first one takes the place of the stock's system.
 *
 * The boot loader knows of one system, and the first stage maps the one that the first table of super names: its first copy, and the second one only if the
 * first is damaged. So nothing of the running system and of that table is touched until the image was written, read back from the disk, mounted by the new table and
 * asked ({@link AreaImage}). Then the second table gets the running one, {@link AreaNote} says that the new one is on trial, and one write decides, that of the
 * first copy. Cut off before it the running version starts, and cut off in it or behind it the new one. From there the new version judges itself:
 * release/ota/image/lumen_ota.sh counts its starts and puts the second table back when none of them completes.
 *
 * The file is written through its file system and not over its old places. The area that is written never runs, so nothing holds that partition: a mount works, an
 * image may be larger than the one before, and whoever mounts the partition later finds a sound file system in which the image is a file.
 */
public final class AreaUpdate {
    public interface Listener {
        /** 0 to 100 of the whole */
        void progress(int percent);

        void line(String said);

        /** the user does not want it any more. It is not asked behind the first write of a table */
        boolean stopped();
    }

    /** what stays free on the other partition */
    static final long MARGIN = 64L << 20;
    /** the device through which the new system is asked */
    static final String CHECK = "lumen_area_check";
    private static final int PIECE = 1 << 20, UNDO_TRIES = 3;
    /** how often somebody is asked whether to go on, in pieces */
    private static final int ASK = 16;

    private final AreaHost d;
    private final Listener l;
    private final String sup;

    /** the begin of super as the running system has left it, and the running table as it lies there */
    private byte[] head, running;
    private Lp.Geometry geometry;
    /** the partition that the running system lies on */
    private String on;
    private AreaGuard guard;
    /** the table that starts is touched */
    private boolean switching;

    public AreaUpdate(AreaHost d, Listener l) {
        this.d = d;
        this.l = l;
        sup = d.byName(SpareTable.SUPER);
    }

    // ---- an update

    public void run(AreaOrder o) throws AreaFailure {
        try {
            look();
            List<Sectors> at = on.equals(SpareTable.SUPER) ? intoFile(o) : intoSuper(o);
            byte[] next = table(o, at);
            ask(o, next);
            turn(next);
            l.progress(100);
            l.line("the next start is " + o.build() + ", on " + (on.equals(SpareTable.SUPER) ? o.spare() : SpareTable.SUPER));
        } catch (AreaFailure f) {
            throw undone(f);
        } catch (IOException | Lp.LpException | RuntimeException e) {
            throw undone(new AreaFailure(AreaFailure.Why.DISK, e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    /** What runs, by the table that has started it and by the kernel. Both have to say the same, else a restart waits or this is another projector. */
    private void look() throws AreaFailure, IOException, Lp.LpException {
        if (!d.prop("ro.boot.slot_suffix").isEmpty()) throw state("this projector has a second half");
        if ("1".equals(d.prop("ro.gsid.image_running"))) throw state("Lumen OS Live is updated by the system of the maker");
        try (Blk b = d.open(sup, false)) {
            geometry = Lp.geometry(b.read(0, Lp.RESERVED + Lp.GEOMETRY_SIZE));
            head = b.read(0, (int) Lp.metadataAreaBytes(geometry));
        }
        if (geometry.slotCount != 2) throw state(geometry.slotCount + " tables, not two");
        Lp.Metadata m = Lp.slotOrNull(head, SpareTable.STARTS, false);
        boolean second = m == null;
        if (second) m = Lp.readSlot(head, SpareTable.STARTS, true);
        running = copy(head, SpareTable.STARTS, second ? 1 : 0);
        Lp.Partition system = m.find(SpareTable.SYSTEM);
        if (system == null || system.extents.isEmpty()) throw state("the table names no " + SpareTable.SYSTEM);
        int device = system.extents.get(0).targetSource;
        if (system.extents.stream().anyMatch(e -> e.targetSource != device || e.targetType != 0)) throw state("the running system lies on two partitions");
        if (!m.bdevs.get(0).name.equals(SpareTable.SUPER) || m.bdevs.size() > 2) throw state("a table over " + m.bdevs.size() + " partitions");
        on = m.bdevs.get(device).name;
        List<String> under = d.under(SpareTable.SYSTEM);
        if (!under.equals(List.of(new File(d.realPath(d.byName(on))).getName()))) throw state("the running system does not lie on " + on + " but on " + under + ": a restart waits");
        AreaNote note = note();
        if (note != null && note.state().equals(AreaNote.TRY) && note.next().equals(sum(running))) throw state("the running version has not proven itself yet");
        l.line("Lumen OS runs from " + on);
    }

    private static AreaFailure state(String why) { return new AreaFailure(AreaFailure.Why.STATE, why); }

    // ---- the image

    /** the first place of super that no other partition has: there the system of the maker lay */
    private List<Sectors> intoSuper(AreaOrder o) throws AreaFailure, IOException, Lp.LpException {
        if (!on.equals(o.spare())) throw state("the running system lies on " + on + ", and the other place is " + o.spare());
        Sectors at = SpareTable.room(Lp.parse(running, 0, running.length), o.size());
        if (at == null) throw new AreaFailure(AreaFailure.Why.ROOM, "super has no place of " + Bin.mib(o.size()) + " MiB");
        List<Sectors> room = List.of(at);
        guard = new AreaGuard(geometry, room);
        try (Blk to = d.open(sup, true)) {
            pour(o, (off, b, n) -> {
                allow(SpareTable.SUPER, at.offsetBytes() + off, n);
                to.write(at.offsetBytes() + off, b, 0, n);
            });
            to.sync();
        }
        readBack(SpareTable.SUPER, room, o);
        return room;
    }

    /** a file of the other partition, which nobody holds while the system runs from super */
    private List<Sectors> intoFile(AreaOrder o) throws AreaFailure, IOException, Lp.LpException {
        guard = new AreaGuard(geometry, List.of());
        String partition = d.byName(o.spare());
        if (!d.exists(partition)) throw state("there is no partition " + o.spare());
        String folder = d.mountRw(o.spare());
        File file = new File(folder + SpareFile.IMAGE);
        boolean whole = false;
        try {
            if (file.exists() && !file.delete()) throw new IOException("cannot replace " + file.getName());
            if (d.free(folder) < o.size() + MARGIN) throw new AreaFailure(AreaFailure.Why.ROOM, o.spare() + " has " + Bin.mib(d.free(folder)) + " MiB free, " + Bin.mib(o.size() + MARGIN) + " are needed");
            if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) throw new IOException("cannot create " + file.getParentFile().getName());
            try (Blk to = new Blk.Raf(file.getPath(), true, o.size())) {
                pour(o, (off, b, n) -> to.write(off, b, 0, n));
                to.sync();
            }
            whole = true;
        } finally {
            if (!whole) file.delete();
            d.unmountRw(folder);
        }
        d.forget(partition);
        List<Sectors> at;
        try (Blk raw = d.open(partition, false)) {
            at = SpareFile.places(raw, SpareFile.IMAGE, o.size());
        }
        readBack(o.spare(), at, o);
        return at;
    }

    private interface Sink { void take(long off, byte[] b, int n) throws IOException, AreaFailure; }

    /** the image out of the package, held to its length and its digest */
    private void pour(AreaOrder o, Sink to) throws IOException, AreaFailure {
        try (ZipFile zip = new ZipFile(d.file(o.pack()))) {
            ZipEntry entry = zip.getEntry(AreaOrder.ENTRY);
            if (entry == null || entry.getSize() != o.size()) throw new AreaFailure(AreaFailure.Why.PACKAGE, "the package has no " + AreaOrder.ENTRY + " of " + o.size() + " bytes");
            MessageDigest md = Bin.sha256();
            byte[] buf = new byte[PIECE];
            long at = 0;
            try (InputStream in = zip.getInputStream(entry)) {
                for (int n; (n = in.readNBytes(buf, 0, buf.length)) > 0; at += n) {
                    if (at + n > o.size()) throw new AreaFailure(AreaFailure.Why.PACKAGE, "the image is longer than " + o.size() + " bytes");
                    if (at / PIECE % ASK == 0) goOn();
                    md.update(buf, 0, n);
                    to.take(at, buf, n);
                    l.progress((int) (70 * (at + n) / o.size()));
                }
            }
            if (at != o.size() || !Bin.hex(md.digest()).equals(o.sha256())) throw new AreaFailure(AreaFailure.Why.PACKAGE, "the image is not that of the manifest");
        }
    }

    private void goOn() throws AreaFailure { if (l.stopped()) throw new AreaFailure(AreaFailure.Why.STOPPED, "stopped by the user"); }

    private void readBack(String partition, List<Sectors> at, AreaOrder o) throws IOException, AreaFailure {
        d.forget(d.byName(partition));
        MessageDigest md = Bin.sha256();
        byte[] buf = new byte[PIECE];
        long read = 0;
        try (Blk raw = d.open(d.byName(partition), false)) {
            for (Sectors s : at)
                for (long k = 0; k < s.bytes(); ) {
                    int n = (int) Math.min(buf.length, s.bytes() - k);
                    raw.readFully(s.offsetBytes() + k, buf, 0, n);
                    md.update(buf, 0, n);
                    k += n; read += n;
                    l.progress((int) (70 + 25 * read / o.size()));
                }
        }
        if (!Bin.hex(md.digest()).equals(o.sha256())) throw new AreaFailure(AreaFailure.Why.DISK, partition + " reads back differently");
        l.line("written and read back: " + partition + ", " + at.size() + " pieces");
    }

    // ---- the tables

    /** a whole copy of the new table, as long as a copy is on the disk */
    private byte[] table(AreaOrder o, List<Sectors> at) throws IOException, Lp.LpException {
        Lp.Metadata m = Lp.parse(running, 0, running.length);
        byte[] made = on.equals(SpareTable.SUPER) ? SpareTable.with(m, o.spare(), d.size(d.byName(o.spare())), at, o.size()) : SpareTable.inSuper(m, at.get(0));
        if (made.length > geometry.maxSize) throw new Lp.LpException("a table of " + made.length + " bytes");
        return Arrays.copyOf(made, geometry.maxSize);
    }

    /** What the first stage will do with this table: the pieces as one device, and its file system mounted by this kernel. Then the system in it is asked. */
    private void ask(AreaOrder o, byte[] next) throws AreaFailure, IOException, Lp.LpException {
        goOn();
        Lp.Metadata m = Lp.parse(next, 0, next.length);
        Lp.Partition system = m.find(SpareTable.SYSTEM);
        String device = d.dmOver(CHECK, m.bdevs.get(system.extents.get(0).targetSource).name, system.sectors());
        try {
            String why = new AreaImage(d, d.mountRo(device, "system")).why(o);
            if (why != null) throw new AreaFailure(AreaFailure.Why.IMAGE, why);
        } finally {
            d.unmountAll();
            d.dmDelete(CHECK);
        }
        l.line("the new system was mounted and asked");
        goOn();
    }

    /** The way back first, then the note, then the second copy of the table that starts, and the first copy at last. */
    private void turn(byte[] next) throws AreaFailure, IOException, Lp.LpException {
        long[] starts = Lp.slotOffsets(geometry, SpareTable.STARTS), before = Lp.slotOffsets(geometry, SpareTable.BEFORE);
        guard.stage = AreaGuard.Stage.BEFORE;
        put(SpareTable.SUPER, before[1], running, "the table before, second copy");
        put(SpareTable.SUPER, before[0], running, "the table before");
        put(AreaNote.PARTITION, AreaNote.OFFSET, new AreaNote(AreaNote.TRY, 0, sum(next), sum(running)).bytes(), "the note");
        byte[] now = readHead();
        for (int copy = 0; copy < 2; copy++) {
            if (!Arrays.equals(copy(now, SpareTable.BEFORE, copy), running)) throw new AreaFailure(AreaFailure.Why.DISK, "the table before reads back differently");
            if (!Arrays.equals(copy(now, SpareTable.STARTS, copy), copy(head, SpareTable.STARTS, copy))) throw new AreaFailure(AreaFailure.Why.DISK, "the table that starts has changed by itself");
        }
        guard.stage = AreaGuard.Stage.SWITCH;
        switching = true;
        put(SpareTable.SUPER, starts[1], next, "the table, second copy");
        put(SpareTable.SUPER, starts[0], next, "the table");
        now = readHead();
        for (int copy = 0; copy < 2; copy++) if (!Arrays.equals(copy(now, SpareTable.STARTS, copy), next)) throw new AreaFailure(AreaFailure.Why.DISK, "the new table reads back differently");
        d.sync();
        switching = false;
    }

    private byte[] readHead() throws IOException {
        d.forget(sup);
        try (Blk b = d.open(sup, false)) {
            return b.read(0, head.length);
        }
    }

    /** the bytes of a copy of a table as they lie there */
    private byte[] copy(byte[] of, int slot, int copy) throws Lp.LpException { return Bin.slice(of, (int) Lp.slotOffsets(geometry, slot)[copy], geometry.maxSize); }

    static String sum(byte[] copy) { return Bin.hex(Bin.sha256(copy)); }

    private AreaNote note() throws IOException {
        try (Blk b = d.open(d.byName(AreaNote.PARTITION), false)) {
            return AreaNote.read(b.read(AreaNote.OFFSET, AreaNote.SIZE));
        }
    }

    private void allow(String partition, long off, long len) throws AreaFailure {
        String why = guard.why(partition, off, len);
        if (why != null) throw new AreaFailure(AreaFailure.Why.STATE, "refused a write outside the plan: " + why);
    }

    private void put(String partition, long off, byte[] bytes, String what) throws IOException, AreaFailure {
        allow(partition, off, bytes.length);
        String path = d.byName(partition);
        try (Blk b = d.open(path, true)) {
            b.write(off, bytes, 0, bytes.length);
            b.sync();
        }
        d.forget(path);
        try (Blk b = d.open(path, false)) {
            if (!Arrays.equals(b.read(off, bytes.length), bytes)) throw new AreaFailure(AreaFailure.Why.DISK, what + " reads back differently");
        }
        l.line("written: " + what);
    }

    // ---- the way back before a restart

    /** After a failure: the running version is the one that starts, or it is said that nobody knows. */
    private AreaFailure undone(AreaFailure f) {
        if (!switching) return f;
        try {
            if (back(running)) return f;
        } catch (IOException | Lp.LpException | RuntimeException e) {
            l.line("cannot put the table back: " + e.getMessage());
        }
        return new AreaFailure(AreaFailure.Why.HALF, f.getMessage() + "; the table that starts could not be put back");
    }

    /** The second copy, then the first one: as long as the first one is whole nobody reads the second. True when a start reads {@code was} now. */
    private boolean back(byte[] was) throws IOException, Lp.LpException {
        long[] starts = Lp.slotOffsets(geometry, SpareTable.STARTS);
        for (int copy : new int[] {1, 0})
            for (int i = 0; i < UNDO_TRIES; i++) {
                try {
                    put(SpareTable.SUPER, starts[copy], was, "the running table, " + (copy == 0 ? "first" : "second") + " copy");
                    break;
                } catch (IOException | AreaFailure e) {
                    l.line("the running table: " + e.getMessage());
                }
            }
        byte[] now = readHead();
        // the first stage reads the second copy when the first one is damaged
        Lp.Metadata first = Lp.slotOrNull(now, SpareTable.STARTS, false);
        boolean back = Arrays.equals(copy(now, SpareTable.STARTS, first == null ? 1 : 0), was);
        if (back) kept();
        return back;
    }

    /** Nothing is on trial any more. The version that runs finds that out by itself when this cannot be written. */
    private void kept() {
        try {
            AreaNote note = note();
            if (note != null) put(AreaNote.PARTITION, AreaNote.OFFSET, new AreaNote(AreaNote.KEPT, 0, note.next(), note.before()).bytes(), "the note");
        } catch (IOException | AreaFailure e) {
            l.line("the note: " + e.getMessage());
        }
    }

    /** The user does not want the finished update: the running version is the one that starts again. Nothing to do when it is that already. */
    public void undo() throws AreaFailure {
        try (Blk b = d.open(sup, false)) {
            geometry = Lp.geometry(b.read(0, Lp.RESERVED + Lp.GEOMETRY_SIZE));
            head = b.read(0, (int) Lp.metadataAreaBytes(geometry));
            if (geometry.slotCount != 2) throw state(geometry.slotCount + " tables, not two");
            AreaNote note = note();
            if (note == null || !note.state().equals(AreaNote.TRY)) return;
            byte[] starts = copy(head, SpareTable.STARTS, Lp.slotOrNull(head, SpareTable.STARTS, false) == null ? 1 : 0);
            if (sum(starts).equals(note.before())) return;
            byte[] was = null;
            for (int copy = 0; copy < 2 && was == null; copy++) if (sum(copy(head, SpareTable.BEFORE, copy)).equals(note.before())) was = copy(head, SpareTable.BEFORE, copy);
            if (was == null || !sum(starts).equals(note.next())) throw state("the tables are not those of the note");
            Lp.Metadata m = Lp.parse(was, 0, was.length);
            String lies = m.bdevs.get(m.find(SpareTable.SYSTEM).extents.get(0).targetSource).name;
            // asked on the new version this would leave it, and nobody has asked for that
            if (!d.under(SpareTable.SYSTEM).equals(List.of(new File(d.realPath(d.byName(lies))).getName()))) throw state("the new version runs already");
            guard = new AreaGuard(geometry, List.of());
            guard.stage = AreaGuard.Stage.SWITCH;
            if (!back(was)) throw new AreaFailure(AreaFailure.Why.HALF, "the table that starts could not be put back");
        } catch (IOException | Lp.LpException | RuntimeException e) {
            throw new AreaFailure(AreaFailure.Why.DISK, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}

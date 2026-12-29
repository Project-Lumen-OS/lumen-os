// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;

/** Every write: real -> write, sync, read back and compare; dry -> one WOULD line. The guard checks both first. */
final class Writer {
    /** the device through which a new partition is read once more, by the new table */
    static final String CHECK = "lumen_dsu_check";
    private static final int PIECE = 1 << 20;

    private final Device d;
    private final Engine.Listener l;
    final boolean real;
    final WriteGuard g;

    Writer(Device d, Engine.Listener l, boolean real, WriteGuard g) { this.d = d; this.l = l; this.real = real; this.g = g; }

    void put(String path, long off, byte[] data, String what) throws IOException, Engine.Failure {
        g.allow(path, off, data.length);
        if (!real) { l.line("WOULD: write " + what + " (" + data.length + " bytes at " + off + " of " + path + ")"); return; }
        try (Blk b = d.open(path, true)) {
            b.write(off, data, 0, data.length);
            b.sync();
        }
        try (Blk b = d.open(path, false)) {
            if (!Arrays.equals(b.read(off, data.length), data)) throw new Engine.Failure("write", what + ": read-back differs", false);
        }
        l.line("written: " + what);
    }

    // ---- backups

    void saveFile(File f, byte[] data) throws IOException { save(f, o -> o.write(data)); }

    void savePartition(String path, File f) throws IOException {
        save(f, o -> {
            long n = d.size(path);
            byte[] buf = new byte[PIECE];
            try (Blk b = d.open(path, false)) {
                for (long at = 0; at < n; ) {
                    int k = (int) Math.min(buf.length, n - at);
                    b.readFully(at, buf, 0, k);
                    o.write(buf, 0, k);
                    at += k;
                }
            }
        });
    }

    private interface Saved { void into(FileOutputStream o) throws IOException; }

    private void save(File f, Saved content) throws IOException {
        if (!real) { l.line("WOULD: back up " + f.getName()); return; }
        try (FileOutputStream o = new FileOutputStream(f)) {
            content.into(o);
            o.getFD().sync();
        }
    }

    // ---- the new partitions, each through a dm-linear device over its planned place

    /** Write n bytes (from a device, or data) into a dm-linear device over this place only, then read it back. */
    void viaDm(String name, Sectors place, String from, long n, String wantSha, byte[] data) throws IOException, Engine.Failure {
        fits(name, place, n);
        over(name, place, n, wantSha, dev -> {
            if (data != null) {
                try (Blk b = d.open(dev, true)) {
                    b.write(0, data, 0, data.length);
                    b.sync();
                }
                return;
            }
            try (Blk source = d.open(from, false)) {
                if (!stream(source, dev, n).equals(wantSha)) throw new Engine.Failure("system", "the running image changed while copying", true);
            }
        });
    }

    /** The same with the n bytes of a file of the DSU's /data (the add-on image). */
    void viaDmFile(String name, Sectors place, File from, long n, String wantSha) throws IOException, Engine.Failure {
        if (place == null) throw new Engine.Failure("plan", name + ": no planned extent", true);
        fits(name, place, n);
        if (from.length() != n) throw new Engine.Failure("google", name + ": the add-on image has " + from.length() + " bytes, planned " + n, true);
        over(name, place, n, wantSha, dev -> {
            try (Blk source = new Blk.Raf(from.getPath(), false, 0)) {
                if (!stream(source, dev, n).equals(wantSha)) throw new Engine.Failure("google", "the add-on image changed after the check", true);
            }
        });
    }

    /** The first n bytes of a device as a file of the running system, for a projector with one half. */
    void intoFile(String path, String from, long n, String wantSha) throws IOException, Engine.Failure {
        g.allowFile(path);
        if (!real) { l.line("WOULD: write " + Bin.mib(n) + " MiB to " + path); return; }
        File to = d.file(path);
        if (!to.getParentFile().isDirectory() && !to.getParentFile().mkdirs()) throw new Engine.Failure("system", "cannot create " + to.getParent(), true);
        if (d.exists(path) && !to.delete()) throw new Engine.Failure("system", "cannot replace " + path, true);
        try (Blk source = d.open(from, false); Blk file = new Blk.Raf(to.getPath(), true, n)) {
            if (!stream(source, file, n).equals(wantSha)) throw new Engine.Failure("system", "the running image changed while copying", true);
        }
        l.line("written: " + path + " (" + Bin.mib(n) + " MiB)");
    }

    private static void fits(String name, Sectors place, long n) throws Engine.Failure {
        if (n > place.bytes()) throw new Engine.Failure("plan", name + ": " + n + " bytes do not fit the planned " + place.bytes(), true);
    }

    private interface Content { void into(String device) throws IOException, Engine.Failure; }

    /** the device over this place, the content, and the n bytes read back; the device is gone at the end */
    private void over(String name, Sectors place, long n, String wantSha, Content content) throws IOException, Engine.Failure {
        g.allowDm(name, List.of(place));
        g.allow(d.mapper(name), 0, n);
        if (!real) { l.line("WOULD: dm-linear " + name + " = super sectors " + place.start() + "+" + place.count() + ", write " + Bin.mib(n) + " MiB"); return; }
        String dev = d.dmCreate(name, List.of(place), false);
        try {
            if (d.size(dev) != place.bytes()) throw new Engine.Failure("plan", name + " is " + d.size(dev) + " bytes, planned " + place.bytes(), true);
            content.into(dev);
            try (Blk b = d.open(dev, false)) {
                if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Engine.Failure(name, "read-back differs", true);
            }
            l.line("written: " + name + " (" + Bin.mib(n) + " MiB at sector " + place.start() + ")");
        } finally {
            d.dmDelete(name);
        }
    }

    /** Copy n bytes to the device there; returns the sha256 of what was read. */
    String stream(Blk from, String to, long n) throws IOException, Engine.Failure {
        g.allow(to, 0, n);
        try (Blk b = d.open(to, true)) {
            return stream(from, b, n);
        }
    }

    private String stream(Blk from, Blk to, long n) throws IOException {
        MessageDigest md = Bin.sha256();
        byte[] buf = new byte[PIECE];
        for (long at = 0; at < n; ) {
            int k = (int) Math.min(buf.length, n - at);
            from.readFully(at, buf, 0, k);
            md.update(buf, 0, k);
            to.write(at, buf, 0, k);
            at += k;
            l.progress(at, n);
        }
        to.sync();
        return Bin.hex(md.digest());
    }

    /** Map a partition through the table just written (read-only) and compare its content once more. */
    void checkThroughTable(Lp.Metadata nm, String part, long n, String wantSha) throws IOException, Engine.Failure {
        Lp.Partition q = nm.find(part);
        if (q == null) throw new Engine.Failure("table", part + " missing from the new table", true);
        String dev = d.dmCreate(CHECK, q.sectors(), true);
        try (Blk b = d.open(dev, false)) {
            if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Engine.Failure("table", part + " through the new table differs", true);
        } finally {
            d.dmDelete(CHECK);
        }
        l.line("checked through the new table: " + part);
    }
}

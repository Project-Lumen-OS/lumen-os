// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Every write: real -> write, sync, read back and compare; dry -> one WOULD line. The guard checks both first. */
final class Writer {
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

    void saveFile(File f, byte[] data) throws IOException {
        if (!real) { l.line("WOULD: back up " + f.getName()); return; }
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(data);
            o.getFD().sync();
        }
    }

    void savePartition(String path, File f) throws IOException {
        if (!real) { l.line("WOULD: back up " + f.getName()); return; }
        long n = d.size(path);
        try (Blk b = d.open(path, false); FileOutputStream o = new FileOutputStream(f)) {
            byte[] buf = new byte[1 << 20];
            for (long off = 0; off < n; ) {
                int k = (int) Math.min(buf.length, n - off);
                b.readFully(off, buf, 0, k);
                o.write(buf, 0, k);
                off += k;
            }
            o.getFD().sync();
        }
    }

    /** Write n bytes (from a device, or data) into a dm-linear device over pl only, then read it back. */
    void viaDm(String name, Lp.Placement pl, String from, long n, String wantSha, byte[] data) throws IOException, Engine.Failure {
        if (n > pl.bytes()) throw new Engine.Failure("plan", name + ": " + n + " bytes do not fit the planned " + pl.bytes(), true);
        List<long[]> ex = new ArrayList<>();
        ex.add(new long[] {pl.startSector, pl.numSectors});
        g.allowDm(name, ex);
        g.allow(d.mapper(name), 0, n);
        if (!real) { l.line("WOULD: dm-linear " + name + " = super sectors " + pl.startSector + "+" + pl.numSectors + ", write " + Bin.mib(n) + " MiB"); return; }
        String dev = d.dmCreate(name, ex, false);
        try {
            if (d.size(dev) != pl.bytes()) throw new Engine.Failure("plan", name + " is " + d.size(dev) + " bytes, planned " + pl.bytes(), true);
            if (data != null) {
                try (Blk b = d.open(dev, true)) {
                    b.write(0, data, 0, data.length);
                    b.sync();
                }
            } else {
                String got = stream(from, dev, 0, n, l::progress);
                if (!got.equals(wantSha)) throw new Engine.Failure("system", "the running image changed while copying", true);
            }
            try (Blk b = d.open(dev, false)) {
                if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Engine.Failure(name, "read-back differs", true);
            }
            l.line("written: " + name + " (" + Bin.mib(n) + " MiB at sector " + pl.startSector + ")");
        } finally {
            d.dmDelete(name);
        }
    }

    /** Write the n bytes of a file of the DSU's /data (the add-on image) into a dm-linear device over pl, read back. */
    void viaDmFile(String name, Lp.Placement pl, File from, long n, String wantSha) throws IOException, Engine.Failure {
        if (pl == null) throw new Engine.Failure("plan", name + ": no planned extent", true);
        if (n > pl.bytes()) throw new Engine.Failure("plan", name + ": " + n + " bytes do not fit the planned " + pl.bytes(), true);
        if (from.length() != n) throw new Engine.Failure("google", name + ": the add-on image has " + from.length() + " bytes, planned " + n, true);
        List<long[]> ex = new ArrayList<>();
        ex.add(new long[] {pl.startSector, pl.numSectors});
        g.allowDm(name, ex);
        g.allow(d.mapper(name), 0, n);
        if (!real) { l.line("WOULD: dm-linear " + name + " = super sectors " + pl.startSector + "+" + pl.numSectors + ", write " + Bin.mib(n) + " MiB"); return; }
        String dev = d.dmCreate(name, ex, false);
        try {
            if (d.size(dev) != pl.bytes()) throw new Engine.Failure("plan", name + " is " + d.size(dev) + " bytes, planned " + pl.bytes(), true);
            MessageDigest md = Bin.sha256();
            byte[] buf = new byte[1 << 20];
            try (Blk a = new Blk.Raf(from.getPath(), false, 0); Blk b = d.open(dev, true)) {
                for (long o = 0; o < n; ) {
                    int k = (int) Math.min(buf.length, n - o);
                    a.readFully(o, buf, 0, k);
                    md.update(buf, 0, k);
                    b.write(o, buf, 0, k);
                    o += k;
                    l.progress(o, n);
                }
                b.sync();
            }
            if (!Bin.hex(md.digest()).equals(wantSha)) throw new Engine.Failure("google", "the add-on image changed after the check", true);
            try (Blk b = d.open(dev, false)) {
                if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Engine.Failure(name, "read-back differs", true);
            }
            l.line("written: " + name + " (" + Bin.mib(n) + " MiB at sector " + pl.startSector + ")");
        } finally {
            d.dmDelete(name);
        }
    }

    /** Map a partition through the table just written (read-only) and compare its content once more. */
    void checkThroughTable(Lp.Metadata nm, String part, long n, String wantSha) throws IOException, Engine.Failure {
        Lp.Partition q = nm.find(part);
        if (q == null) throw new Engine.Failure("table", part + " missing from the new table", true);
        List<long[]> ex = new ArrayList<>();
        for (Lp.Extent e : q.extents) ex.add(new long[] {e.targetData, e.numSectors});
        String dev = d.dmCreate("lumen_dsu_check", ex, true);
        try (Blk b = d.open(dev, false)) {
            if (!Bin.sha256Of(b, n).equals(wantSha)) throw new Engine.Failure("table", part + " through the new table differs", true);
        } finally {
            d.dmDelete("lumen_dsu_check");
        }
        l.line("checked through the new table: " + part);
    }

    /** Copy n bytes; returns the sha256 of what was read. */
    String stream(String from, String to, long off, long n, Avb.Progress pr) throws IOException, Engine.Failure {
        g.allow(to, 0, n);
        MessageDigest md = Bin.sha256();
        byte[] buf = new byte[1 << 20];
        try (Blk a = d.open(from, false); Blk b = d.open(to, true)) {
            for (long o = 0; o < n; ) {
                int k = (int) Math.min(buf.length, n - o);
                a.readFully(off + o, buf, 0, k);
                md.update(buf, 0, k);
                b.write(o, buf, 0, k);
                o += k;
                if (pr != null) pr.at(o, n);
            }
            b.sync();
        }
        return Bin.hex(md.digest());
    }
}

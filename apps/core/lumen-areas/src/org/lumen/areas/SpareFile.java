// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Where a file lies on its ext4 partition, read from the partition itself. The file system has to be held or unmounted, else the disk may not know it yet. */
public final class SpareFile {
    /** the file with a system on the partition that the maker hardly uses, seen from the root of that partition */
    public static final String IMAGE = "/lumen/system.img";

    private SpareFile() {}

    /** the pieces of the partition that hold the {@code size} bytes of the file at this path of the file system, in their order */
    public static List<Sectors> places(Blk partition, String path, long size) throws IOException {
        Ext4 fs = Ext4.open(Ext4.of(partition), 0, partition.size());
        Ext4.Inode at = fs.root();
        for (String name : path.substring(1).split("/")) {
            Long child = fs.child(at, name);
            if (child == null) throw new IOException("no " + path + " on the disk");
            at = fs.inode(child);
        }
        if (!at.isFile() || at.size != size) throw new IOException(path + " has " + at.size + " bytes on the disk, not " + size);
        if (size % fs.blockSize != 0) throw new IOException(path + ": " + size + " bytes are no whole blocks");
        long unit = fs.blockSize / Lp.SECTOR, next = 0;
        List<Sectors> out = new ArrayList<>();
        for (long[] run : fs.runs(at)) {
            if (run[0] != next || run[3] != 0) throw new IOException(path + " has a hole at block " + next);
            next += run[2];
            Sectors s = new Sectors(run[1] * unit, run[2] * unit), last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.end() == s.start()) out.set(out.size() - 1, new Sectors(last.start(), last.count() + s.count()));
            else out.add(s);
        }
        if (next * fs.blockSize != size) throw new IOException(path + " has " + next + " blocks on the disk for " + size + " bytes");
        return out;
    }
}

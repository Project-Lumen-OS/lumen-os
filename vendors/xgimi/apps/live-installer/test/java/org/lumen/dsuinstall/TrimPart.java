// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.areas.Ext4;

/**
 * Cuts a real ext4 partition image (tvconfig, tvservice, bootdata of a unit or an OTA) down to the bytes the slot
 * mark reader touches: superblock, group descriptors, the inodes and directory blocks on the way, the mark file's
 * data, plus the first 4 KiB and the AVB footer. Everything else is a hole, so the fixture keeps the real layout at a
 * fraction of the size. Such fixtures stay out of git (XGIMI files); RealStockTest reads them with the real
 * whole-partition sha256 as the hash reference.
 *   java -cp classes org.lumen.dsuinstall.TrimPart IN OUT PART        prints its line of parts.txt for RealStockTest
 */
public final class TrimPart {
    private TrimPart() {}

    public static void main(String[] a) throws Exception {
        File in = new File(a[0]), out = new File(a[1]);
        String part = a[2];
        SlotMark mark = null;
        for (SlotMark m : Scenario.Z9X.marks) if (m.part.equals(part) && m.kind == MarkKind.EXT4_SHA256) mark = m;
        if (mark == null) throw new IOException("no ext4 mark for " + part);
        long size = in.length();
        Ext4.Src real = Ext4.of(in);
        List<long[]> used = new ArrayList<>();
        Ext4.Src rec = new Ext4.Src() {
            @Override public long length() throws IOException { return real.length(); }

            @Override public void read(long at, byte[] b, int o, int n) throws IOException {
                used.add(new long[] {at, n});
                real.read(at, b, o, n);
            }
        };
        String value = SlotSet.ext4Sha256(rec, size, mark.key);
        used.add(new long[] {0, Math.min(SlotPart.HEAD, size)});
        used.add(new long[] {size - Avb.FOOTER_SIZE, Avb.FOOTER_SIZE});
        long kept = 0;
        try (RandomAccessFile w = new RandomAccessFile(out, "rw")) {
            w.setLength(0);
            w.setLength(size);
            for (long[] u : used) {
                byte[] b = new byte[(int) u[1]];
                real.read(u[0], b, 0, b.length);
                w.seek(u[0]);
                w.write(b);
                kept += b.length;
            }
        }
        String whole;
        try (Blk b = new Blk.Raf(in.getPath(), false, 0)) { whole = Bin.sha256Of(b, size); }
        System.err.println(out.getName() + ": " + used.size() + " reads, " + kept + " bytes kept of " + size);
        System.out.println(out.getName() + " " + size + " " + whole + " " + value);
    }
}

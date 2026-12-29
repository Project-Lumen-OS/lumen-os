// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only reader of an ext4 file system that sits inside a file (the apex_payload.img of a stock APEX), in plain
 * Java: no loop device, no mount. Live Z9X 2026-11-11: the in-trial check found no stock VNDK file
 * (/apex/com.android.vndk.v34/lib/libstagefright_foundation.so) because the stock APEX was only reachable through
 * losetup + mount of its payload, which the trial did not manage; the payload of the stock 6.15.58 VNDK APEX is ext4
 * at offset 4096 of /system/apex/com.android.vndk.current.apex, and this reader takes the files straight out of it.
 *
 * It reads what mke2fs / e2fsdroid build for APEX payloads: extents of any depth and classic block maps (direct,
 * single, double, triple indirect), 32 and 64 bit group descriptors, 1 to 64 KiB blocks, hashed directories (read
 * linearly: the index blocks look like empty entries), fast and slow symbolic links. It refuses what it cannot read
 * correctly (compression, meta_bg, a journal to replay, inline data, encrypted files) with an exception, never a guess.
 * Every block it touches is checked against the file system size and the payload size. The caller still checks the
 * sha256 of every file it takes (Blobs.collect).
 */
public final class Ext4 {
    public static final int S_IFMT = 0xF000, S_IFREG = 0x8000, S_IFDIR = 0x4000, S_IFLNK = 0xA000;
    public static final int MAGIC = 0xEF53;
    static final long INCOMPAT_COMPRESSION = 0x1, INCOMPAT_FILETYPE = 0x2, INCOMPAT_RECOVER = 0x4,
            INCOMPAT_JOURNAL_DEV = 0x8, INCOMPAT_META_BG = 0x10, INCOMPAT_EXTENTS = 0x40, INCOMPAT_64BIT = 0x80,
            INCOMPAT_MMP = 0x100, INCOMPAT_FLEX_BG = 0x200, INCOMPAT_EA_INODE = 0x400, INCOMPAT_DIRDATA = 0x1000,
            INCOMPAT_CSUM_SEED = 0x2000, INCOMPAT_LARGEDIR = 0x4000, INCOMPAT_INLINE_DATA = 0x8000,
            INCOMPAT_ENCRYPT = 0x10000, INCOMPAT_CASEFOLD = 0x20000;
    /** incompat features this reader understands (any other bit: refused) */
    static final long INCOMPAT_OK = INCOMPAT_FILETYPE | INCOMPAT_EXTENTS | INCOMPAT_64BIT | INCOMPAT_MMP | INCOMPAT_FLEX_BG
            | INCOMPAT_EA_INODE | INCOMPAT_CSUM_SEED | INCOMPAT_LARGEDIR | INCOMPAT_INLINE_DATA | INCOMPAT_ENCRYPT
            | INCOMPAT_CASEFOLD;
    static final long FL_ENCRYPT = 0x800, FL_EXTENTS = 0x80000, FL_INLINE_DATA = 0x10000000;
    static final int EXTENT_MAGIC = 0xF30A, MAX_EXTENT_DEPTH = 5;

    final Src src;
    final long base, len;
    public final int blockSize;
    final int inodeSize, inodesPerGroup, descSize;
    final long blocksCount, inodesCount, firstDataBlock, groupCount, incompat;

    public static final class Inode {
        public final long ino, size;
        public final int mode;
        final long flags;
        final byte[] block;   // i_block, 60 bytes
        Inode(long ino, int mode, long size, long flags, byte[] block) {
            this.ino = ino; this.mode = mode; this.size = size; this.flags = flags; this.block = block;
        }
        public boolean isDir() { return (mode & S_IFMT) == S_IFDIR; }
        public boolean isFile() { return (mode & S_IFMT) == S_IFREG; }
        public boolean isLink() { return (mode & S_IFMT) == S_IFLNK; }
    }

    private Ext4(Src src, long base, long len, byte[] sb) throws IOException {
        this.src = src; this.base = base; this.len = len;
        if (Bin.u16le(sb, 0x38) != MAGIC) throw new IOException("not ext4 (no superblock magic)");
        long logBs = Bin.u32le(sb, 0x18);
        if (logBs > 6) throw new IOException("ext4: block size 1024 << " + logBs);
        blockSize = 1024 << (int) logBs;
        inodesCount = Bin.u32le(sb, 0x00);
        firstDataBlock = Bin.u32le(sb, 0x14);
        long bpg = Bin.u32le(sb, 0x20);
        inodesPerGroup = (int) Bin.u32le(sb, 0x28);
        long rev = Bin.u32le(sb, 0x4C);
        incompat = rev == 0 ? 0 : Bin.u32le(sb, 0x60);
        if ((incompat & ~INCOMPAT_OK) != 0)
            throw new IOException("ext4: features this reader does not support (incompat 0x" + Long.toHexString(incompat & ~INCOMPAT_OK) + ")");
        inodeSize = rev == 0 ? 128 : Bin.u16le(sb, 0x58);
        if (inodeSize < 128 || inodeSize > blockSize || (inodeSize & (inodeSize - 1)) != 0) throw new IOException("ext4: inode size " + inodeSize);
        boolean b64 = (incompat & INCOMPAT_64BIT) != 0;
        descSize = b64 ? Bin.u16le(sb, 0xFE) : 32;
        if (descSize < 32 || descSize > 1024 || (b64 && descSize < 64)) throw new IOException("ext4: group descriptor size " + descSize);
        blocksCount = Bin.u32le(sb, 0x04) | (b64 ? Bin.u32le(sb, 0x150) << 32 : 0);
        if (bpg == 0 || inodesPerGroup == 0 || blocksCount <= firstDataBlock) throw new IOException("ext4: bad geometry");
        if (blocksCount * blockSize > len) throw new IOException("ext4: " + blocksCount + " blocks of " + blockSize + " do not fit in " + len + " bytes");
        groupCount = (blocksCount - firstDataBlock + bpg - 1) / bpg;
        if ((long) inodesPerGroup * groupCount < inodesCount) throw new IOException("ext4: inode count " + inodesCount);
    }

    /**
     * Where the file system's bytes are: positioned reads and the length of what holds them. Android's
     * RandomAccessFile.length() is fstat's st_size, 0 for a block device, so a partition comes in as the {@link Blk}
     * its device opened with the size the device gave (live Z9X 2026-11-13: tvconfig_b of the running stock read as
     * "no ext4 filesystem" although it is ext4 from byte 0).
     */
    public interface Src {
        long length() throws IOException;

        void read(long at, byte[] b, int o, int n) throws IOException;
    }

    /** a plain file (an APEX payload), whose length Java reports right */
    public static Src of(File f) {
        return new Src() {
            @Override public long length() throws IOException {
                try (RandomAccessFile r = new RandomAccessFile(f, "r")) { return r.length(); }
            }

            @Override public void read(long at, byte[] b, int o, int n) throws IOException { Ext4.read(f, at, b, o, n); }

            @Override public String toString() { return f.toString(); }
        };
    }

    /** a partition (or any device) opened by the caller: its size is the one the device gave */
    public static Src of(Blk k) {
        return new Src() {
            @Override public long length() throws IOException { return k.size(); }

            @Override public void read(long at, byte[] b, int o, int n) throws IOException { k.readFully(at, b, o, n); }

            @Override public String toString() { return "the partition"; }
        };
    }

    /** True when the region holds an ext4 superblock (the APEX payload type; erofs payloads go another way). */
    public static boolean isExt4(File f, long off, long size) throws IOException { return isExt4(of(f), off, size); }

    public static boolean isExt4(Src s, long off, long size) throws IOException {
        if (size < 2048) return false;
        if (off + 1024 + 0x3A > s.length()) return false;
        byte[] m = new byte[2];
        s.read(off + 1024 + 0x38, m, 0, 2);
        return Bin.u16le(m, 0) == MAGIC;
    }

    public static Ext4 open(File f, long off, long size) throws IOException { return open(of(f), off, size); }

    public static Ext4 open(Src s, long off, long size) throws IOException {
        if (off < 0 || size < 2048 || off + size > s.length()) throw new IOException("ext4: region " + off + "+" + size + " outside " + s);
        byte[] sb = new byte[1024];
        s.read(off + 1024, sb, 0, sb.length);
        return new Ext4(s, off, size, sb);
    }

    static void read(File f, long at, byte[] b, int o, int n) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(at);
            r.readFully(b, o, n);
        }
    }

    /** n bytes at a byte offset of the file system, checked against its size */
    byte[] bytes(long at, int n) throws IOException {
        if (at < 0 || n < 0 || at + n > blocksCount * blockSize || at + n > len) throw new IOException("ext4: read at " + at + "+" + n + " outside the file system");
        byte[] b = new byte[n];
        src.read(base + at, b, 0, n);
        return b;
    }

    byte[] block(long nr) throws IOException {
        if (nr <= 0 || nr >= blocksCount) throw new IOException("ext4: block " + nr + " outside the file system");
        return bytes(nr * blockSize, blockSize);
    }

    public Inode root() throws IOException { return inode(2); }

    public Inode inode(long ino) throws IOException {
        if (ino < 1 || ino > inodesCount) throw new IOException("ext4: inode " + ino + " out of range");
        long g = (ino - 1) / inodesPerGroup, idx = (ino - 1) % inodesPerGroup;
        if (g >= groupCount) throw new IOException("ext4: inode " + ino + " in group " + g + " of " + groupCount);
        long gdt = (firstDataBlock + 1) * blockSize + g * descSize;
        byte[] gd = bytes(gdt, descSize);
        long table = Bin.u32le(gd, 0x8) | (descSize >= 64 ? Bin.u32le(gd, 0x28) << 32 : 0);
        byte[] in = bytes(table * blockSize + idx * inodeSize, 128);
        int mode = Bin.u16le(in, 0);
        long size = Bin.u32le(in, 0x4);
        if ((mode & S_IFMT) == S_IFREG || (incompat & INCOMPAT_LARGEDIR) != 0) size |= Bin.u32le(in, 0x6C) << 32;
        long flags = Bin.u32le(in, 0x20);
        return new Inode(ino, mode, size, flags, Bin.slice(in, 0x28, 60));
    }

    /** Runs {logical block, physical block, count, 1 = unwritten} of an inode, sorted as stored. */
    public List<long[]> runs(Inode in) throws IOException {
        if ((in.flags & FL_INLINE_DATA) != 0) throw new IOException("ext4: inode " + in.ino + " keeps its data inline (not supported)");
        if ((in.flags & FL_ENCRYPT) != 0) throw new IOException("ext4: inode " + in.ino + " is encrypted");
        List<long[]> out = new ArrayList<>();
        long need = (in.size + blockSize - 1) / blockSize;
        if ((in.flags & FL_EXTENTS) != 0) extents(in.block, 0, -1, 0, out);
        else {
            long[] next = {0};
            for (int i = 0; i < 12 && next[0] < need; i++) { mapped(Bin.u32le(in.block, i * 4), 0, next, need, out); }
            for (int lvl = 1; lvl <= 3 && next[0] < need; lvl++) mapped(Bin.u32le(in.block, (11 + lvl) * 4), lvl, next, need, out);
        }
        return out;
    }

    /** an extent node (the 60-byte i_block or a tree block): header, then leaves or index entries */
    void extents(byte[] b, int o, int wantDepth, int level, List<long[]> out) throws IOException {
        if (level > MAX_EXTENT_DEPTH) throw new IOException("ext4: extent tree deeper than " + MAX_EXTENT_DEPTH);
        if (Bin.u16le(b, o) != EXTENT_MAGIC) throw new IOException("ext4: bad extent header");
        int entries = Bin.u16le(b, o + 2), max = Bin.u16le(b, o + 4), depth = Bin.u16le(b, o + 6);
        if (entries > max || o + 12 + 12L * max > b.length) throw new IOException("ext4: extent node with " + entries + " of " + max);
        if (wantDepth >= 0 && depth != wantDepth) throw new IOException("ext4: extent depth " + depth + ", want " + wantDepth);
        if (depth > MAX_EXTENT_DEPTH) throw new IOException("ext4: extent depth " + depth);
        for (int i = 0; i < entries; i++) {
            int e = o + 12 + 12 * i;
            if (depth == 0) {
                long lblk = Bin.u32le(b, e);
                int n = Bin.u16le(b, e + 4);
                boolean unwritten = n > 32768;
                if (unwritten) n -= 32768;
                long phys = (long) Bin.u16le(b, e + 6) << 32 | Bin.u32le(b, e + 8);
                if (n == 0) continue;
                if (phys <= 0 || phys + n > blocksCount) throw new IOException("ext4: extent " + phys + "+" + n + " outside the file system");
                out.add(new long[] {lblk, phys, n, unwritten ? 1 : 0});
            } else {
                long leaf = (long) Bin.u16le(b, e + 8) << 32 | Bin.u32le(b, e + 4);
                extents(block(leaf), 0, depth - 1, level + 1, out);
            }
        }
    }

    /** a classic block map pointer: level 0 = a data block, 1..3 = indirect blocks */
    void mapped(long ptr, int level, long[] next, long need, List<long[]> out) throws IOException {
        long per = blockSize / 4, span = 1;
        for (int i = 0; i < level; i++) span *= per;
        if (ptr == 0) { next[0] += span; return; }   // a hole: zeros
        if (ptr >= blocksCount) throw new IOException("ext4: block " + ptr + " outside the file system");
        if (level == 0) {
            long[] last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last[3] == 0 && last[0] + last[2] == next[0] && last[1] + last[2] == ptr) last[2]++;
            else out.add(new long[] {next[0], ptr, 1, 0});
            next[0]++;
            return;
        }
        byte[] ind = block(ptr);
        for (int i = 0; i < per && next[0] < need; i++) mapped(Bin.u32le(ind, i * 4), level - 1, next, need, out);
    }

    /** The whole content of a regular file, directory or slow symbolic link (at most max bytes). */
    public byte[] read(Inode in, long max) throws IOException {
        if (in.size > max) throw new IOException("ext4: inode " + in.ino + " has " + in.size + " bytes, more than " + max);
        byte[] data = new byte[(int) in.size];
        for (long[] r : runs(in)) {
            if (r[3] == 1) continue;   // unwritten extent: zeros
            for (long k = 0; k < r[2]; k++) {
                long at = (r[0] + k) * blockSize;
                if (at >= data.length) break;
                int n = (int) Math.min(blockSize, data.length - at);
                byte[] b = bytes((r[1] + k) * blockSize, n);
                System.arraycopy(b, 0, data, (int) at, n);
            }
        }
        return data;
    }

    /** name -> inode number of a directory (entries with inode 0, the checksum tail and the hash index are skipped) */
    public Map<String, Long> list(Inode dir) throws IOException {
        if (!dir.isDir()) throw new IOException("ext4: inode " + dir.ino + " is not a directory");
        byte[] d = read(dir, 64L << 20);
        Map<String, Long> out = new LinkedHashMap<>();
        boolean ft = (incompat & INCOMPAT_FILETYPE) != 0;
        for (int blk = 0; blk < d.length; blk += blockSize) {
            int end = Math.min(blk + blockSize, d.length), p = blk;
            while (p + 8 <= end) {
                long ino = Bin.u32le(d, p);
                int rec = Bin.u16le(d, p + 4);
                if (blockSize == 65536 && (rec == 0 || rec == 65535)) rec = 65536;
                int nl = ft ? d[p + 6] & 0xff : Bin.u16le(d, p + 6);
                if (rec < 8 || (rec & 3) != 0 || p + rec > end) throw new IOException("ext4: bad directory entry in inode " + dir.ino + " at " + p);
                if (ino != 0 && nl > 0) {
                    if (8 + nl > rec) throw new IOException("ext4: directory entry name longer than its record in inode " + dir.ino);
                    if (ino > inodesCount) throw new IOException("ext4: directory entry to inode " + ino);
                    out.put(new String(d, p + 8, nl, StandardCharsets.UTF_8), ino);
                }
                p += rec;
            }
        }
        return out;
    }

    /** the inode number of name in dir, or null */
    public Long child(Inode dir, String name) throws IOException { return list(dir).get(name); }

    /** the target of a symbolic link (fast: in i_block; slow: in a data block) */
    public String linkTarget(Inode in) throws IOException {
        if (!in.isLink()) throw new IOException("ext4: inode " + in.ino + " is not a link");
        if (in.size > 4096) throw new IOException("ext4: link target of " + in.size + " bytes");
        byte[] t;
        if ((in.flags & (FL_EXTENTS | FL_INLINE_DATA)) == 0 && in.size < 60) t = Bin.slice(in.block, 0, (int) in.size);
        else t = read(in, 4096);
        return new String(t, StandardCharsets.UTF_8);
    }
}

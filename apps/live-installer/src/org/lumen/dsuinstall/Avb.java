// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * AVB (libavb / avbtool 1.3) pieces the installer needs, read-only except {@link #withFlags}:
 * <ul>
 * <li>the 64-byte "AVBf" footer at the end of the running system image (the DSU image carries one: stock vbmeta
 *     accepts the DSU only with it, see gsi-stock analysis) and the "AVB0" vbmeta it points at,</li>
 * <li>its hashtree descriptor and a full dm-verity tree recomputation ({@link #verifyHashtree}): proves the bytes
 *     copied into the new slot are the ones the footer describes (no corruption of the file in /data),</li>
 * <li>the vbmeta header flags at offset 120 (big endian): the target slot's vbmeta gets HASHTREE_DISABLED (1) and
 *     VERIFICATION_DISABLED (2), the same 3 that `fastboot --disable-verity --disable-verification flash vbmeta`
 *     leaves, which the Z9X and HB install guides use.</li>
 * </ul>
 */
public final class Avb {
    private Avb() {}

    public static final int FOOTER_SIZE = 64, HEADER_SIZE = 256;
    public static final long FLAG_HASHTREE_DISABLED = 1, FLAG_VERIFICATION_DISABLED = 2;

    public static final class Footer {
        public long originalImageSize, vbmetaOffset, vbmetaSize, imageSize;
        public String version;
    }

    public static final class Hashtree {
        public String partition, algorithm;
        public long imageSize, treeOffset, treeSize;
        public int dataBlockSize, hashBlockSize, flags;
        public byte[] salt, rootDigest;
    }

    public static final class VbMeta {
        public long authSize, auxSize, flags, rollbackIndex;
        public int algorithm;
        public List<Hashtree> hashtrees = new ArrayList<>();
        public List<String> hashes = new ArrayList<>();
        /** property descriptors (key -> value), e.g. com.android.build.boot.fingerprint in a boot image's footer */
        public java.util.Map<String, String> props = new java.util.LinkedHashMap<>();
    }

    public static Footer footer(Blk img) throws IOException {
        long size = img.size();
        if (size < FOOTER_SIZE) return null;
        byte[] t = img.read(size - FOOTER_SIZE, FOOTER_SIZE);
        if (t[0] != 'A' || t[1] != 'V' || t[2] != 'B' || t[3] != 'f') return null;
        Footer f = new Footer();
        f.version = Bin.u32be(t, 4) + "." + Bin.u32be(t, 8);
        f.originalImageSize = Bin.u64be(t, 12);
        f.vbmetaOffset = Bin.u64be(t, 20);
        f.vbmetaSize = Bin.u64be(t, 28);
        f.imageSize = size;
        if (f.originalImageSize <= 0 || f.originalImageSize > size || f.vbmetaOffset + f.vbmetaSize > size || f.vbmetaSize < HEADER_SIZE)
            throw new IOException("AVB footer out of range");
        return f;
    }

    public static boolean isVbmeta(byte[] h) {
        return h.length >= HEADER_SIZE && h[0] == 'A' && h[1] == 'V' && h[2] == 'B' && h[3] == '0';
    }

    /** Parse a vbmeta struct (header, then auth and aux blocks). */
    public static VbMeta vbmeta(byte[] b) throws IOException {
        if (!isVbmeta(b)) throw new IOException("no AVB0 vbmeta header");
        VbMeta v = new VbMeta();
        v.authSize = Bin.u64be(b, 12);
        v.auxSize = Bin.u64be(b, 20);
        v.algorithm = (int) Bin.u32be(b, 28);
        long descOff = Bin.u64be(b, 96), descSize = Bin.u64be(b, 104);
        v.rollbackIndex = Bin.u64be(b, 112);
        v.flags = Bin.u32be(b, 120);
        long auxStart = HEADER_SIZE + v.authSize;
        if (auxStart + v.auxSize > b.length || descOff + descSize > v.auxSize) throw new IOException("vbmeta blocks out of range");
        int pos = (int) (auxStart + descOff), end = (int) (auxStart + descOff + descSize);
        while (pos + 16 <= end) {
            long tag = Bin.u64be(b, pos), nbf = Bin.u64be(b, pos + 8);
            int body = pos + 16;
            if (body + nbf > end) throw new IOException("descriptor out of range");
            if (tag == 0 && nbf >= 16) {          // AvbPropertyDescriptor: key and value, each NUL-terminated
                long kn = Bin.u64be(b, body), vn = Bin.u64be(b, body + 8);
                if (kn < 0 || vn < 0 || 16 + kn + 1 + vn + 1 > nbf) throw new IOException("property descriptor out of range");
                String k = new String(b, body + 16, (int) kn, java.nio.charset.StandardCharsets.UTF_8);
                v.props.put(k, new String(b, body + 16 + (int) kn + 1, (int) vn, java.nio.charset.StandardCharsets.UTF_8));
            } else if (tag == 1 && nbf >= 164) {  // AvbHashtreeDescriptor
                Hashtree h = new Hashtree();
                h.imageSize = Bin.u64be(b, body + 4);
                h.treeOffset = Bin.u64be(b, body + 12);
                h.treeSize = Bin.u64be(b, body + 20);
                h.dataBlockSize = (int) Bin.u32be(b, body + 28);
                h.hashBlockSize = (int) Bin.u32be(b, body + 32);
                h.algorithm = Bin.cstr(b, body + 56, 32);
                int nameLen = (int) Bin.u32be(b, body + 88), saltLen = (int) Bin.u32be(b, body + 92), rootLen = (int) Bin.u32be(b, body + 96);
                h.flags = (int) Bin.u32be(b, body + 100);
                int p = body + 164;
                if (p + nameLen + saltLen + rootLen > body + nbf) throw new IOException("hashtree descriptor out of range");
                h.partition = new String(b, p, nameLen, java.nio.charset.StandardCharsets.US_ASCII);
                h.salt = Bin.slice(b, p + nameLen, saltLen);
                h.rootDigest = Bin.slice(b, p + nameLen + saltLen, rootLen);
                v.hashtrees.add(h);
            } else if (tag == 2 && nbf >= 116) {  // AvbHashDescriptor
                int nameLen = (int) Bin.u32be(b, body + 40);
                v.hashes.add(new String(b, body + 116, Math.min(nameLen, (int) nbf - 116), java.nio.charset.StandardCharsets.US_ASCII));
            }
            pos = body + (int) nbf;
        }
        return v;
    }

    public static VbMeta footerVbmeta(Blk img, Footer f) throws IOException {
        return vbmeta(img.read(f.vbmetaOffset, (int) f.vbmetaSize));
    }

    public static long flags(byte[] vbmetaHeader) { return Bin.u32be(vbmetaHeader, 120); }

    /** A copy of a vbmeta partition image with flags |= or (only the 4 flag bytes change). */
    public static byte[] withFlags(byte[] vbmetaPartition, long or) throws IOException {
        if (!isVbmeta(vbmetaPartition)) throw new IOException("no AVB0 vbmeta header");
        byte[] c = vbmetaPartition.clone();
        Bin.put32be(c, 120, flags(c) | or);
        return c;
    }

    /**
     * Recompute the dm-verity hash tree of the first {@code h.imageSize} bytes of {@code img} exactly like avbtool's
     * generate_hash_tree and compare its top hash with the descriptor's root digest. Also returns the sha256 of those
     * bytes in the same pass (out[0]) so the caller gets both from one read of the image.
     */
    public static boolean verifyHashtree(Blk img, Hashtree h, String[] sha256Out, Progress p) throws IOException {
        if (!"sha256".equals(h.algorithm)) throw new IOException("hashtree algorithm " + h.algorithm + " not supported");
        if (h.dataBlockSize != h.hashBlockSize || h.dataBlockSize <= 0) throw new IOException("odd hashtree block sizes");
        int bs = h.dataBlockSize;
        MessageDigest whole = Bin.sha256();
        MessageDigest d = Bin.sha256();
        long n = h.imageSize;
        if (n % bs != 0) throw new IOException("image size not a multiple of the block size");
        // level 0, straight from the image, 1 MiB reads
        java.io.ByteArrayOutputStream level = new java.io.ByteArrayOutputStream((int) Math.min(Integer.MAX_VALUE, n / bs * 32 + bs));
        byte[] buf = new byte[1 << 20];
        long off = 0;
        while (off < n) {
            int k = (int) Math.min(buf.length, n - off);
            img.readFully(off, buf, 0, k);
            whole.update(buf, 0, k);
            for (int o = 0; o < k; o += bs) {
                d.reset();
                d.update(h.salt);
                d.update(buf, o, bs);
                level.write(d.digest());
            }
            off += k;
            if (p != null) p.at(off, n);
        }
        if (sha256Out != null) sha256Out[0] = Bin.hex(whole.digest());
        if (n == bs) {   // one block: the top hash is the block's own hash (avbtool: hash_src_size == block_size)
            byte[] lv = level.toByteArray();
            return java.util.Arrays.equals(Bin.slice(lv, 0, 32), h.rootDigest);
        }
        byte[] lv = pad(level.toByteArray(), bs);
        while (lv.length > bs) {
            java.io.ByteArrayOutputStream next = new java.io.ByteArrayOutputStream(lv.length / bs * 32 + bs);
            for (int o = 0; o < lv.length; o += bs) {
                d.reset();
                d.update(h.salt);
                d.update(lv, o, bs);
                next.write(d.digest());
            }
            lv = pad(next.toByteArray(), bs);
        }
        d.reset();
        d.update(h.salt);
        d.update(lv);
        return java.util.Arrays.equals(d.digest(), h.rootDigest);
    }

    static byte[] pad(byte[] b, int bs) {
        int r = (b.length + bs - 1) / bs * bs;
        if (r == b.length) return b;
        return java.util.Arrays.copyOf(b, r);
    }

    public interface Progress {
        void at(long done, long total);
    }
}

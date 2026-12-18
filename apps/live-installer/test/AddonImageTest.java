// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * The Google services add-on image of the install from Lumen OS Live (Erofs.java), read the way the projectors' stock
 * kernels read an erofs superblock (fs/erofs/super.c erofs_read_superblock + check_layout_compatibility of ACK
 * android11-5.4, android13-5.15 and android14-6.1): the magic, 4 KiB blocks, no compat feature (SB_CHKSUM would need
 * a crc), no incompat feature (each kernel refuses every bit it does not know), the volume name inside its 16 bytes
 * with a NUL left, the rest of the 128-byte superblock zero. The rename to lumen_gapps_addon made the 17-byte name run
 * into feature_incompat (0x6e: bad:mount on every unit installed with Google services from then on); fsck.erofs
 * 1.9.4 accepts such an image (dump.erofs only says it needs Linux 6.4), which is why this test reads the bytes
 * itself. Quick (no zip, no erofs-utils): test/details_tests.sh runs it, details_mutate.py has its mutants. It also
 * holds the two heads of release/ota/test/gapps_heads to this writer and to those kernels (heads()): the boot reader's
 * repair of the add-ons the writer of the rename built goes by them (release/ota/test/gapps.sh).
 *   java -cp CLASSES org.lumen.dsuinstall.AddonImageTest release/ota/test/gapps_heads
 */
public final class AddonImageTest {
    private static int fails, oks;

    /** EROFS_ALL_FEATURE_INCOMPAT of the stock kernels of the add-on families (ACK fs/erofs/erofs_fs.h) */
    static final long[][] KERNELS = {{504, 0x1}, {515, 0xf}, {601, 0x3f}};
    static final int SB = 1024;

    private static void ok(String what, boolean v) {
        if (v) oks++;
        else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** a small add-on: MANIFEST, one streamed member and two fixed files in the add-on trees */
    static byte[] image(File dir) throws Exception {
        byte[] apk = "not really an apk".getBytes(StandardCharsets.UTF_8);
        List<Erofs.Item> items = Arrays.asList(
                Erofs.Item.fixed("MANIFEST", "zip=0 test.zip\n".getBytes(StandardCharsets.UTF_8)),
                Erofs.Item.fromZip("product/priv-app/A/A.apk", apk.length, Bin.hex(Bin.sha256(apk)), "system/product/priv-app/A/A.apk"),
                Erofs.Item.fixed("system/etc/permissions/a.xml", "<permissions/>\n".getBytes(StandardCharsets.UTF_8)),
                Erofs.Item.fixed("system_ext/priv-app/B/B.apk", new byte[5000]));
        Erofs.Layout L = Erofs.layout(items);
        File out = new File(dir, "addon.img");
        Erofs.build(L, m -> new ByteArrayInputStream(apk), out, null);
        byte[] b = Files.readAllBytes(out.toPath());
        ok("image size = layout bytes", b.length == L.bytes());
        return b;
    }

    static boolean refused(String volume) {
        try {
            Erofs.volume(volume);
            return false;
        } catch (IllegalStateException e) {
            return true;
        }
    }

    /**
     * Why a stock kernel that knows the incompat bits KNOWN refuses the erofs superblock of an image starting with H
     * (fs/erofs/super.c erofs_read_superblock): the magic, the superblock checksum when feature_compat asks for one
     * (crc32c from ~0 over the block from the superblock on, the checksum field 0, stored without the final
     * inversion), 4 KiB blocks, no extension slots beyond the block, every incompat bit known; null = it mounts.
     */
    static String refusal(byte[] h, long known) {
        if (Bin.u32le(h, SB) != 0xE0F5E1E2L) return "magic";
        if ((Bin.u32le(h, SB + 8) & 1) != 0) {
            byte[] s = Arrays.copyOfRange(h, SB, Erofs.BLK);
            Arrays.fill(s, 4, 8, (byte) 0);
            java.util.zip.CRC32C c = new java.util.zip.CRC32C();
            c.update(s);
            if ((~c.getValue() & 0xffffffffL) != Bin.u32le(h, SB + 4)) return "checksum";
        }
        if (h[SB + 12] != 12) return "block size";
        if (128 + 16 * (h[SB + 13] & 0xff) > Erofs.BLK - SB) return "extension slots";
        long incompat = Bin.u32le(h, SB + 80);
        if ((incompat & ~known) != 0) return "unidentified incompatible feature 0x" + Long.toHexString(incompat & ~known);
        return null;
    }

    /** A 4 KiB head of release/ota/test/gapps_heads (hex, 32 bytes a line, # notes). */
    static byte[] hexHead(File f) throws Exception {
        StringBuilder s = new StringBuilder();
        for (String l : Files.readAllLines(f.toPath(), StandardCharsets.US_ASCII)) if (!l.startsWith("#")) s.append(l.trim());
        byte[] h = new byte[s.length() / 2];
        for (int i = 0; i < h.length; i++) h[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        ok(f.getName() + ": 4096 bytes", h.length == Erofs.BLK && s.length() == 2 * Erofs.BLK);
        return h;
    }

    /**
     * The two heads the boot reader's repair goes by (release/ota/image/lumen_gapps_addon.sh sbfix, its host test
     * release/ota/test/gapps.sh turns broken.hex into fixed.hex): fixed.hex is what this tree's writer builds (b), every
     * kernel mounts it; broken.hex, what the writer of the rename built, differs from it only in the 17-byte name copied
     * over feature_incompat, and every kernel refuses it.
     */
    static void heads(byte[] b, String dir) throws Exception {
        if (dir == null) { ok("the folder release/ota/test/gapps_heads is given", false); return; }
        byte[] fixed = hexHead(new File(dir, "fixed.hex")), broken = hexHead(new File(dir, "broken.hex"));
        ok("fixed.hex is the head this tree's writer builds", Arrays.equals(fixed, Arrays.copyOf(b, Erofs.BLK)));
        byte[] old = Arrays.copyOf(fixed, fixed.length);
        Arrays.fill(old, SB + 64, SB + 84, (byte) 0);
        System.arraycopy("lumen_gapps_addon".getBytes(StandardCharsets.US_ASCII), 0, old, SB + 64, 17);
        ok("broken.hex = fixed.hex with the 17-byte volume name over feature_incompat", Arrays.equals(broken, old));
        ok("broken.hex: feature_incompat 0x6e", Bin.u32le(broken, SB + 80) == 0x6e);
        for (long[] k : KERNELS) {
            String v = "kernel " + k[0] / 100 + "." + k[0] % 100;
            ok(v + " mounts fixed.hex (" + refusal(fixed, k[1]) + ")", refusal(fixed, k[1]) == null);
            ok(v + " refuses broken.hex", refusal(broken, k[1]) != null && refusal(broken, k[1]).startsWith("unidentified"));
        }
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("addon_image").toFile();
        try {
            byte[] b = image(dir);
            for (long[] k : KERNELS)
                ok("kernel " + k[0] / 100 + "." + k[0] % 100 + " mounts the add-on (" + refusal(b, k[1]) + ")", refusal(b, k[1]) == null);
            ok("erofs magic", Bin.u32le(b, SB) == 0xE0F5E1E2L);
            ok("feature_compat 0 (no superblock checksum to keep)", Bin.u32le(b, SB + 8) == 0);
            ok("4 KiB blocks (blkszbits 12)", b[SB + 12] == 12);
            ok("no superblock extension slots", b[SB + 13] == 0);
            long incompat = Bin.u32le(b, SB + 80);
            ok("feature_incompat 0, not 0x" + Long.toHexString(incompat), incompat == 0);
            for (long[] k : KERNELS)
                ok("kernel " + k[0] / 100 + "." + k[0] % 100 + " knows every incompat bit (0x" + Long.toHexString(incompat) + ")",
                        (incompat & ~k[1]) == 0);
            int nul = -1;
            for (int i = 0; i < 16 && nul < 0; i++) if (b[SB + 64 + i] == 0) nul = i;
            ok("the volume name ends inside its 16 bytes", nul >= 0 && nul <= Erofs.VOLUME_MAX);
            ok("the volume name is VOLUME", new String(b, SB + 64, Math.max(nul, 0), StandardCharsets.US_ASCII).equals(Erofs.VOLUME));
            boolean zero = true;
            for (int i = SB + 64 + Math.max(nul, 0); i < SB + 128; i++) zero &= b[i] == 0;
            ok("the rest of the superblock after the name is zero", zero);
            ok("a 17-byte volume name is refused", refused("lumen_gapps_addon"));
            ok("a 16-byte volume name is refused (no NUL left)", refused("lumen_gapps_addo"));
            ok("a 15-byte volume name is taken", !refused("lumen_gapps_add"));
            heads(b, a.length > 0 ? a[0] : null);
        } finally {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        }
        System.out.println("AddonImageTest: " + oks + " ok, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}

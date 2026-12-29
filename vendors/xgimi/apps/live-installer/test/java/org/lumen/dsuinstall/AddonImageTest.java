// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32C;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;

/**
 * The image of Google services, read as the stock kernels read the superblock of an erofs (fs/erofs/super.c of ACK android11-5.4,
 * android13-5.15 and android14-6.1): magic, checksum, block size, no feature that the kernel does not know. A name of 17 bytes once ran
 * over feature_incompat, and no projector mounted the image, while fsck.erofs accepted it. So this test reads the bytes itself.
 */
@ExtendWith(FreshFolder.class)
final class AddonImageTest {
    /** version, EROFS_ALL_FEATURE_INCOMPAT (fs/erofs/erofs_fs.h) */
    private static final long[][] KERNELS = {{504, 0x1}, {515, 0xf}, {601, 0x3f}};
    private static final int SB = 1024;

    /** a MANIFEST, a member of the package and two files of the installer */
    private static byte[] image() throws Exception {
        byte[] apk = "not really an apk".getBytes(StandardCharsets.UTF_8);
        Erofs.Layout l = Erofs.layout(Arrays.asList(
                Erofs.Item.fixed("MANIFEST", "zip=0 test.zip\n".getBytes(StandardCharsets.UTF_8)),
                Erofs.Item.fromZip("product/priv-app/A/A.apk", apk.length, Bin.hex(Bin.sha256(apk)), "system/product/priv-app/A/A.apk"),
                Erofs.Item.fixed("system/etc/permissions/a.xml", "<permissions/>\n".getBytes(StandardCharsets.UTF_8)),
                Erofs.Item.fixed("system_ext/priv-app/B/B.apk", new byte[5000])));
        File out = new File(Installs.dir(), "addon.img");
        Erofs.build(l, m -> new ByteArrayInputStream(apk), out, null);
        byte[] b = Files.readAllBytes(out.toPath());
        assertThat((long) b.length).isEqualTo(l.bytes());
        return b;
    }

    /** why a kernel that knows these features refuses the image, null when it mounts it */
    private static String refusal(byte[] h, long known) {
        if (Bin.u32le(h, SB) != 0xE0F5E1E2L) return "magic";
        if ((Bin.u32le(h, SB + 8) & 1) != 0) {
            byte[] s = Arrays.copyOfRange(h, SB, Erofs.BLK);
            Arrays.fill(s, 4, 8, (byte) 0);
            CRC32C c = new CRC32C();
            c.update(s);
            if ((~c.getValue() & 0xffffffffL) != Bin.u32le(h, SB + 4)) return "checksum";
        }
        if (h[SB + 12] != 12) return "block size";
        if (128 + 16 * (h[SB + 13] & 0xff) > Erofs.BLK - SB) return "extension slots";
        long unknown = Bin.u32le(h, SB + 80) & ~known;
        return unknown != 0 ? "unidentified incompatible feature 0x" + Long.toHexString(unknown) : null;
    }

    @Test
    void everyKernelMountsIt() throws Exception {
        byte[] b = image();
        for (long[] k : KERNELS) assertWithMessage("kernel " + k[0]).that(refusal(b, k[1])).isNull();
    }

    /** no feature, no checksum to keep, no extension, and nothing after the name */
    @Test
    void theSuperblockHasOnlyAName() throws Exception {
        byte[] b = image();
        assertThat(Bin.u32le(b, SB + 8)).isEqualTo(0);
        assertThat(Bin.u32le(b, SB + 80)).isEqualTo(0);
        assertThat(b[SB + 13]).isEqualTo((byte) 0);
        byte[] name = Arrays.copyOf(Erofs.VOLUME.getBytes(StandardCharsets.US_ASCII), 64);
        assertThat(Arrays.copyOfRange(b, SB + 64, SB + 128)).isEqualTo(name);
    }

    /**
     * The kernel of the Z9X (5.15, fs/erofs/data.c "inline data cross block boundary") refuses a file whose data begin behind its inode and end in the next block, and fsck.erofs does not. The
     * writer never puts data there, not even those of a folder. Lumen OS 1.0 had four such links, and the projector died in the first seconds of every start.
     */
    @Test
    void noDataLieBehindAnInode() throws Exception {
        byte[] b = image();
        long meta = Bin.u32le(b, SB + 40) * Erofs.BLK;
        ArrayDeque<Long> left = new ArrayDeque<>(List.of((long) Bin.u16le(b, SB + 14)));
        Set<Long> seen = new HashSet<>();
        while (!left.isEmpty()) {
            long nid = left.pop();
            if (!seen.add(nid)) continue;
            int at = (int) (meta + 32 * nid);
            assertWithMessage("the layout of inode " + nid).that(Bin.u16le(b, at) >> 1 & 7).isEqualTo(0);
            if ((Bin.u16le(b, at + 4) & 0170000) != 0040000) continue;
            int data = (int) Bin.u32le(b, at + 16) * Erofs.BLK, end = data + (int) Bin.u32le(b, at + 8);
            for (; data < end; data += Erofs.BLK) for (int entry = 0; entry < Bin.u16le(b, data + 8); entry += 12) left.push(Bin.u32le(b, data + entry));
        }
        // four files, the root and the nine folders on the way to them
        assertThat(seen).hasSize(4 + 1 + 9);
    }

    @Test
    void aNameNeedsRoomForItsEnd() {
        for (String tooLong : new String[] {"lumen_gapps_addon", "lumen_gapps_addo"}) assertThrows(IllegalStateException.class, () -> Erofs.volume(tooLong));
        assertThat(Erofs.volume("lumen_gapps_add")).isNotNull();
    }

    /**
     * The two heads by which the image's own reader repairs an add-on of the earlier writer (release/ota/image/lumen_gapps_addon.sh sbfix): the
     * repaired one is what this writer makes, and the broken one differs only in the name over feature_incompat.
     */
    @Test
    void theHeadsOfTheRepair() throws Exception {
        byte[] fixed = head("fixed.hex"), broken = head("broken.hex");
        assertThat(fixed).isEqualTo(Arrays.copyOf(image(), Erofs.BLK));
        byte[] old = fixed.clone();
        Arrays.fill(old, SB + 64, SB + 84, (byte) 0);
        System.arraycopy("lumen_gapps_addon".getBytes(StandardCharsets.US_ASCII), 0, old, SB + 64, 17);
        assertThat(broken).isEqualTo(old);
        for (long[] k : KERNELS) {
            assertThat(refusal(fixed, k[1])).isNull();
            assertThat(refusal(broken, k[1])).startsWith("unidentified");
        }
    }

    private static byte[] head(String name) throws Exception {
        List<String> lines = Files.readAllLines(new File(System.getProperty("lumen.root"), "release/ota/image/test/gapps_heads/" + name).toPath());
        lines.removeIf(l -> l.startsWith("#"));
        return HexFormat.of().parseHex(String.join("", lines).replace(" ", ""));
    }
}

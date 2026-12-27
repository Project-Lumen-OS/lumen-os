// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * EdidDolby against EDIDs laid out like the stock inputs (EdidAudioTest.stockLike plus a Dolby Vision VSVDB before the
 * DTDs, as the edid14_N / edid20_non_hrr_N files of the families with Dolby Vision carry it), checked by EdidAudioTest's
 * independent walk of the CTA block. The real stock files are checked too when LUMEN_EDID_STOCK_ROOTS names the
 * vendor's config folders of stock firmware trees (colon separated, MODEL/tv/edid*_N.bin below each; vendor files
 * never enter the tree: run on a build host with the stock trees, the run prints the result: 237 files with the
 * block, each 2 bytes without it, 4 with 7.1 PCM too).
 */
class EdidDolbyTest {
    /** A Dolby Vision VSVDB (v2 layout): extended tag 1, OUI 00-D0-46, seven bytes of the display's DV caps. */
    static final int[] VSVDB = {0xEB, 0x01, 0x46, 0xD0, 0x00, 0x48, 0x03, 0x76, 0x82, 0x5E, 0x6D, 0x95};

    /** stockLike with the Dolby block right before the DTDs (the DTDs move back, the offset follows). */
    static byte[] dvLike() {
        byte[] e = EdidAudioTest.stockLike();
        int dtd = e[130] & 0xFF;
        System.arraycopy(e, 128 + dtd, e, 128 + dtd + VSVDB.length, 18);
        for (int k = 0; k < VSVDB.length; k++) e[128 + dtd + k] = (byte) VSVDB[k];
        e[130] = (byte) (dtd + VSVDB.length);
        EdidAudio.fixChecksum(e, 128);
        return e;
    }

    static List<Integer> diff(byte[] a, byte[] b) {
        List<Integer> d = new ArrayList<>();
        for (int k = 0; k < a.length; k++) if (a[k] != b[k]) d.add(k);
        return d;
    }

    /** The Dolby block as the independent walk sees it, or null. */
    static EdidAudioTest.Block dolbyBlock(byte[] e) {
        for (EdidAudioTest.Block b : EdidAudioTest.walk(e)) {
            if (b.tag == 7 && b.payload.length >= 4 && (b.payload[0] & 0xFF) == 1 && (b.payload[2] & 0xFF) == 0xD0) return b;
        }
        return null;
    }

    @Test void theBlockIsFoundWhereTheIndependentWalkSeesIt() {
        byte[] e = dvLike();
        assertThat(EdidAudio.checksumsOk(e)).isTrue();
        EdidAudioTest.Block b = dolbyBlock(e);
        assertThat(b).isNotNull();
        assertThat(EdidDolby.oui(e)).isEqualTo(b.at + 2);
        assertThat(e[EdidDolby.oui(e)] & 0xFF).isEqualTo(0x46);
        assertThat(EdidDolby.hasDv(e)).isTrue();
        assertThat(EdidDolby.oui(EdidAudioTest.stockLike())).isEqualTo(-1);
        assertThat(EdidDolby.hasDv(EdidAudioTest.stockLike())).isFalse();
        assertThat(EdidDolby.hasDv(new byte[256])).isFalse();
        assertThat(EdidDolby.hasDv(null)).isFalse();
        // the audio of the file is where it was: the walk and EdidAudio agree
        assertThat(EdidAudio.parse(e).channels).isEqualTo(2);
    }

    @Test void aBlockOfAnotherVendorOrTooShortIsNotDolby() {
        byte[] e = dvLike();
        int at = EdidDolby.oui(e);
        byte[] hdr10plus = e.clone();
        hdr10plus[at] = (byte) 0x8B;                                   // 90-84-8B: HDR10+ (another OUI)
        hdr10plus[at + 1] = (byte) 0x84;
        hdr10plus[at + 2] = (byte) 0x90;
        EdidAudio.fixChecksum(hdr10plus, 128);
        assertThat(EdidDolby.oui(hdr10plus)).isEqualTo(-1);
        byte[] notVsvdb = e.clone();
        notVsvdb[at - 1] = 0x02;                                        // extended tag 2 (VESA), same OUI bytes
        EdidAudio.fixChecksum(notVsvdb, 128);
        assertThat(EdidDolby.oui(notVsvdb)).isEqualTo(-1);
        byte[] shortBlock = EdidAudioTest.stockLike();
        int dtd = shortBlock[130] & 0xFF;
        System.arraycopy(shortBlock, 128 + dtd, shortBlock, 128 + dtd + 4, 18);
        int[] three = {0xE3, 0x01, 0x46, 0xD0};                         // length 3: no room for the whole OUI
        for (int k = 0; k < 4; k++) shortBlock[128 + dtd + k] = (byte) three[k];
        shortBlock[130] = (byte) (dtd + 4);
        EdidAudio.fixChecksum(shortBlock, 128);
        assertThat(EdidDolby.oui(shortBlock)).isEqualTo(-1);
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.oui(new byte[256]));
    }

    @Test void withoutDvChangesTheOuiByteAndTheChecksumOnly() {
        byte[] e = dvLike();
        int at = EdidDolby.oui(e);
        byte[] c = EdidDolby.withoutDv(e);
        assertThat(diff(e, c)).containsExactly(at, 255).inOrder();
        assertThat(c[at]).isEqualTo((byte) 0);
        assertThat(EdidAudio.checksumsOk(c)).isTrue();
        assertThat(EdidDolby.hasDv(c)).isFalse();
        EdidAudioTest.Block b = dolbyBlock(c);                           // the block stays, of a vendor nobody knows
        assertThat(b).isNotNull();
        assertThat(Arrays.copyOfRange(b.payload, 1, 4)).isEqualTo(new byte[] {0, (byte) 0xD0, 0});
        assertThat(EdidAudioTest.walk(c).size()).isEqualTo(EdidAudioTest.walk(e).size());
        assertThat(e[at] & 0xFF).isEqualTo(0x46);                       // the stock array is untouched
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.withoutDv(EdidAudioTest.stockLike()));
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.withoutDv(c));
    }

    @Test void composeTakesBothLayersAndLeavesAnUnchangedFileAlone() {
        byte[] dv = dvLike(), plain = EdidAudioTest.stockLike();
        assertThat(EdidDolby.compose(dv, 0, false, -1)).isSameInstanceAs(dv);
        assertThat(EdidDolby.compose(plain, 0, true, -1)).isSameInstanceAs(plain);
        assertThat(EdidDolby.compose(dv, 0, true, -1)).isEqualTo(EdidDolby.withoutDv(dv));
        assertThat(EdidDolby.compose(dv, 6, false, -1)).isEqualTo(EdidAudio.withPcm(dv, 6, 0));
        byte[] both = EdidDolby.compose(dv, 8, true, -1);
        EdidAudio.Info i = EdidAudio.parse(dv);
        assertThat(diff(dv, both)).containsExactly(i.lpcm, i.spk, EdidDolby.oui(dv), 255).inOrder();
        assertThat(EdidAudio.parse(both).channels).isEqualTo(8);
        assertThat(EdidDolby.hasDv(both)).isFalse();
        assertThat(EdidDolby.compose(plain, 8, true, -1)).isEqualTo(EdidAudio.withPcm(plain, 8, 0));
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.compose(dv, 5, true, -1));
    }

    @Test void theGateTakesTheLayersAndNothingElse() {
        byte[] dv = dvLike();
        int at = EdidDolby.oui(dv);
        EdidAudio.Info i = EdidAudio.parse(dv);
        for (int ch : new int[] {0, 6, 8}) {
            for (boolean off : new boolean[] {false, true}) {
                assertThat(EdidDolby.allowed(dv, EdidDolby.compose(dv, ch, off, -1))).isTrue();
            }
        }
        assertThat(EdidDolby.allowed(dv, dv.clone())).isTrue();
        // the OUI byte only to 0x00, never to another vendor
        byte[] other = dv.clone();
        other[at] = 0x47;
        EdidAudio.fixChecksum(other, 128);
        assertThat(EdidDolby.allowed(dv, other)).isFalse();
        // another byte of the block, a base block byte, a bad checksum, another size, nothing
        byte[] d0 = EdidDolby.withoutDv(dv);
        d0[at + 1] = 0;
        EdidAudio.fixChecksum(d0, 128);
        assertThat(EdidDolby.allowed(dv, d0)).isFalse();
        byte[] base = EdidDolby.withoutDv(dv);
        base[20] ^= 1;
        EdidAudio.fixChecksum(base, 0);
        assertThat(EdidDolby.allowed(dv, base)).isFalse();
        byte[] sum = EdidDolby.withoutDv(dv);
        sum[255]++;
        assertThat(EdidDolby.allowed(dv, sum)).isFalse();
        assertThat(EdidDolby.allowed(dv, Arrays.copyOf(dv, 384))).isFalse();
        assertThat(EdidDolby.allowed(null, dv)).isFalse();
        assertThat(EdidDolby.allowed(dv, null)).isFalse();
        assertThat(EdidDolby.allowed(new byte[256], new byte[256])).isFalse();
        // an audio change EdidAudio refuses (LPCM made AC-3) stays refused with Dolby Vision off
        byte[] ac3 = EdidDolby.withoutDv(dv);
        ac3[i.lpcm] = (byte) ((2 << 3) | 5);
        EdidAudio.fixChecksum(ac3, 128);
        assertThat(EdidDolby.allowed(dv, ac3)).isFalse();
        // the bridge's limit: five changed bytes pass, six never
        byte[] five = EdidDolby.withoutDv(EdidAudio.withPcm(dv, 8, 0x0F));
        assertThat(diff(dv, five)).hasSize(5);
        assertThat(EdidDolby.allowed(dv, five)).isTrue();
        byte[] six = five.clone();
        six[i.spk + 1] = 0x01;
        EdidAudio.fixChecksum(six, 128);
        assertThat(diff(dv, six)).hasSize(6);
        assertThat(EdidDolby.allowed(dv, six)).isFalse();
        assertThat(EdidDolby.MAX_DIFF).isEqualTo(5);
    }

    /**
     * The real stock files of every model folder under LUMEN_EDID_STOCK_ROOTS: each file with the Dolby block loses it
     * in two bytes, with 6 or 8 PCM channels too in at most the bridge's five, and passes the gate; every other file is
     * left alone.
     */
    @Test void realStockTreesWhenGiven() throws Exception {
        String roots = System.getenv("LUMEN_EDID_STOCK_ROOTS");
        Assumptions.assumeTrue(roots != null && !roots.isEmpty());
        int dv = 0, other = 0, most = 0, floored = 0;
        for (String root : roots.split(":")) {
            File[] models = new File(root).listFiles(File::isDirectory);
            Assumptions.assumeTrue(models != null);
            Arrays.sort(models);
            for (File m : models) {
                File[] fs = new File(m, "tv").listFiles((d, n) -> EdidCap.port(n) > 0);
                if (fs == null) continue;
                Arrays.sort(fs);
                for (File f : fs) {
                    Path real;
                    try {
                        real = f.toPath().toRealPath();
                    } catch (java.io.IOException gone) {
                        continue;                                       // a link into the unit's own partitions
                    }
                    byte[] stock = Files.readAllBytes(real);
                    if (!EdidAudio.checksumsOk(stock)) continue;
                    if (!EdidDolby.hasDv(stock)) {
                        assertThat(EdidDolby.compose(stock, 0, true, -1)).isSameInstanceAs(stock);
                        other++;
                        continue;
                    }
                    dv++;
                    byte[] off = EdidDolby.withoutDv(stock);
                    assertThat(diff(stock, off)).hasSize(2);
                    assertThat(EdidDolby.allowed(stock, off)).isTrue();
                    for (int ch : new int[] {6, 8}) {
                        byte[] both = EdidDolby.compose(stock, ch, true, -1);
                        int n = diff(stock, both).size();
                        most = Math.max(most, n);
                        assertThat(n).isAtMost(EdidDolby.MAX_DIFF);
                        assertThat(EdidDolby.allowed(stock, both)).isTrue();
                        assertThat(EdidDolby.hasDv(both)).isFalse();
                        assertThat(EdidAudio.parse(both).channels).isEqualTo(ch);
                    }
                    // dv_black's floor (Core API 11): the stock Target Min PQ 240 (code 12) down to the corrected 3,
                    // two bytes alone, at most five with PCM, the block still there; Dolby Vision off wins over it
                    int floor = DvTarget.vsvdbMin(DvTarget.CORRECTED);
                    if (EdidDolby.targetMin(stock) > floor) {
                        floored++;
                        byte[] fl = EdidDolby.compose(stock, 0, false, floor);
                        assertThat(diff(stock, fl)).hasSize(2);
                        assertThat(EdidDolby.targetMin(fl)).isEqualTo(floor);
                        assertThat(EdidDolby.allowed(stock, fl)).isTrue();
                        assertThat(EdidDolby.hasDv(fl)).isTrue();
                        for (int ch : new int[] {6, 8}) {
                            byte[] both = EdidDolby.compose(stock, ch, false, floor);
                            int n = diff(stock, both).size();
                            most = Math.max(most, n);
                            assertThat(n).isAtMost(EdidDolby.MAX_DIFF);
                            assertThat(EdidDolby.allowed(stock, both)).isTrue();
                            assertThat(EdidDolby.targetMin(both)).isEqualTo(floor);
                        }
                        assertThat(EdidDolby.compose(stock, 8, true, floor)).isEqualTo(EdidDolby.compose(stock, 8, true, -1));
                    }
                    System.out.println("dv " + root.replaceAll(".*/devices/", "") + " " + m.getName() + " " + f.getName()
                            + " oui@0x" + Integer.toHexString(EdidDolby.oui(stock)) + " off=2 pcm+off=" + diff(stock,
                            EdidDolby.compose(stock, 8, true, -1)).size() + " min=" + EdidDolby.targetMin(stock) + " pcm+floor="
                            + diff(stock, EdidDolby.compose(stock, 8, false, floor)).size());
                }
            }
        }
        System.out.println("stock EDID files with the Dolby block " + dv + " (floor lowered " + floored + "), without "
                + other + ", most bytes changed " + most);
        assertThat(dv).isGreaterThan(0);
        assertThat(floored).isEqualTo(dv);
        String want = System.getenv("LUMEN_EDID_DV_FILES");
        if (want != null) assertThat(dv).isEqualTo(Integer.parseInt(want));
    }

    /** The OUI alone is a Dolby block; whoever reads on into the timings behind the blocks would find one there too. */
    @Test void theBlockEndsWithTheDataBlocks() {
        byte[] bare = EdidAudioTest.blocks(new int[] {0xE4, 0x01, 0x46, 0xD0, 0x00});
        assertThat(EdidDolby.oui(bare)).isEqualTo(134);
        assertThat(EdidDolby.minByte(bare)).isEqualTo(-1);
        assertThat(EdidDolby.hasDv(EdidDolby.withoutDv(bare))).isFalse();
        assertThat(EdidDolby.oui(EdidAudioTest.blocks(new int[] {0x41, 0x61}, VSVDB))).isEqualTo(-1);
    }

    /** A version 2 block says its floor in its second own byte: with less it has none. */
    @Test void theShortestBlockWithAFloor() {
        byte[] six = EdidAudioTest.blocks(new int[] {0xE6, 0x01, 0x46, 0xD0, 0x00, 0x48, 0x63});
        assertThat(EdidDolby.targetMin(six)).isEqualTo(12);
        assertThat(EdidDolby.targetMin(EdidAudioTest.blocks(new int[] {0xE5, 0x01, 0x46, 0xD0, 0x00, 0x48, 0x20}))).isEqualTo(-1);
    }

    /** A file without LPCM has no audio to change, but its Dolby block may go. */
    @Test void theGateOfAFileWithoutAudio() {
        byte[] video = EdidAudioTest.blocks(VSVDB);
        assertThat(EdidDolby.allowed(video, EdidDolby.withoutDv(video))).isTrue();
        assertThat(EdidDolby.allowed(new byte[256], video)).isFalse();        // a stock file that is no EDID
        byte[] near = video.clone();
        near[128] = 0x10;                                                      // ... though the copy is one, two bytes from it
        EdidAudio.fixChecksum(near, 128);
        assertThat(EdidDolby.allowed(near, video)).isFalse();
    }

    /** Which extension has the data blocks is no audio change, however few bytes it takes. */
    @Test void theGateHoldsTheCtaBlockInItsPlace() {
        byte[] stock = Arrays.copyOf(dvLike(), 384);
        System.arraycopy(stock, 128, stock, 256, 128);
        stock[128] = 0x10;                                                     // block 1 is another extension with the same bytes
        EdidAudio.fixChecksum(stock, 128);
        assertThat(EdidAudio.parse(stock).cta).isEqualTo(256);
        byte[] copy = stock.clone();
        copy[128] = 0x02;
        EdidAudio.fixChecksum(copy, 128);
        assertThat(EdidAudio.parse(copy).cta).isEqualTo(128);
        assertThat(EdidDolby.allowed(stock, copy)).isFalse();
        assertThat(EdidDolby.allowed(copy, stock)).isFalse();
    }
}

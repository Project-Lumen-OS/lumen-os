// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * EdidAudio against EDIDs laid out like the stock inputs of the X50 / TITAN line (v1.3.38 edid20_non_hrr: base block,
 * one CTA-861 block with video, audio (LPCM 2ch 32-192 kHz 16/20/24 bit, AC-3 6ch, DTS 6ch, DTS-HD 8ch, E-AC-3, MAT),
 * speaker allocation FL/FR, HDMI and HDMI Forum VSDBs, colorimetry, HDR static metadata, DTDs), checked by an
 * independent walk of the CTA block written here (not EdidAudio's own parser). The real stock files are checked too
 * when LUMEN_EDID_STOCK_DIR names a folder of them (vendor files never enter the tree: run on a build host with a
 * stock copy, the run prints the result).
 */
class EdidAudioTest {
    /** A stock-like input EDID: 256 bytes, CTA rev 3, the audio block at its usual place. */
    static byte[] stockLike() {
        byte[] e = new byte[256];
        int[] base = {0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00, 0x1E, 0x6D, 0x01, 0x00, 0x01, 0x01, 0x01, 0x01,
                0x01, 0x20, 0x01, 0x03, 0x80, 0xA0, 0x5A, 0x78, 0x0A, 0xEE, 0x91, 0xA3, 0x54, 0x4C, 0x99, 0x26,
                0x0F, 0x50, 0x54, 0x21, 0x08, 0x00, 0x71, 0x40, 0x81, 0xC0, 0x81, 0x00, 0x95, 0x00, 0xA9, 0xC0,
                0xB3, 0x00, 0xD1, 0xC0, 0x01, 0x01, 0x08, 0xE8, 0x00, 0x30, 0xF2, 0x70, 0x5A, 0x80, 0xB0, 0x58,
                0x8A, 0x00, 0x40, 0x84, 0x63, 0x00, 0x00, 0x1E};
        for (int k = 0; k < base.length; k++) e[k] = (byte) base[k];
        e[126] = 1;
        EdidAudio.fixChecksum(e, 0);
        int[] cta = {0x02, 0x03, 0x00, 0xF1,
                0x45, 0x61, 0x60, 0x10, 0x04, 0x1F,                                   // video: 4K60, 1080p60 ...
                0x32, 0x09, 0x7F, 0x07, 0x15, 0x07, 0x50, 0x3D, 0x07, 0xC0,            // audio: LPCM 2ch, AC-3 6ch, DTS 6ch
                0x5F, 0x7E, 0x01, 0x57, 0x06, 0x00, 0x67, 0x54, 0x03,                  //        DTS-HD 8ch, E-AC-3, MAT 8ch
                0x83, 0x01, 0x00, 0x00,                                                // speaker allocation FL/FR
                0x6B, 0x03, 0x0C, 0x00, 0x10, 0x00, 0xB8, 0x3C, 0x20, 0x00, 0x60, 0x01, // HDMI VSDB
                0x67, 0xD8, 0x5D, 0xC4, 0x01, 0x78, 0x80, 0x03,                        // HDMI Forum VSDB
                0xE3, 0x05, 0xC3, 0x01,                                                // colorimetry
                0xE3, 0x06, 0x0D, 0x01};                                               // HDR static: SDR, PQ, HLG
        for (int k = 0; k < cta.length; k++) e[128 + k] = (byte) cta[k];
        int dtd = cta.length;
        e[128 + 2] = (byte) dtd;
        int[] d = {0x08, 0xE8, 0x00, 0x30, 0xF2, 0x70, 0x5A, 0x80, 0xB0, 0x58, 0x8A, 0x00, 0x40, 0x84, 0x63, 0x00,
                0x00, 0x1E};
        for (int k = 0; k < d.length; k++) e[128 + dtd + k] = (byte) d[k];
        EdidAudio.fixChecksum(e, 128);
        return e;
    }

    /** One data block of the CTA block as an independent walk sees it. */
    static final class Block {
        final int tag;
        final int at;
        final byte[] payload;

        Block(int tag, int at, byte[] payload) {
            this.tag = tag;
            this.at = at;
            this.payload = payload;
        }
    }

    /** Independent walk of the first extension block (block 1): its data blocks in order. */
    static List<Block> walk(byte[] e) {
        List<Block> out = new ArrayList<>();
        int dtd = 128 + (e[130] & 0xFF);
        int p = 132;
        while (p < dtd) {
            int n = e[p] & 0x1F;
            out.add(new Block((e[p] & 0xFF) >>> 5, p, Arrays.copyOfRange(e, p + 1, p + 1 + n)));
            p += n + 1;
        }
        assertThat(p).isEqualTo(dtd);
        return out;
    }

    static Block first(List<Block> bs, int tag) {
        for (Block b : bs) if (b.tag == tag) return b;
        return null;
    }

    static int sum(byte[] e, int from) {
        int s = 0;
        for (int k = from; k < from + 128; k++) s += e[k] & 0xFF;
        return s & 0xFF;
    }

    @Test void stockLikeParsesAsTheStockInputs() {
        byte[] e = stockLike();
        EdidAudio.Info i = EdidAudio.parse(e);
        assertThat(EdidAudio.checksumsOk(e)).isTrue();
        assertThat(i.cta).isEqualTo(128);
        assertThat(i.lpcm).isEqualTo(128 + 11);
        assertThat(i.channels).isEqualTo(2);
        assertThat(i.rates).isEqualTo(0x7F);
        assertThat(i.sizes).isEqualTo(0x07);
        assertThat(i.spk).isEqualTo(128 + 30);
        assertThat(i.speakers).isEqualTo(EdidAudio.SPK_2_0);
        assertThat(i.sads).isEqualTo(6);
    }

    @Test void fiveOneChangesOnlyTheLpcmDescriptorTheSpeakersAndTheChecksum() {
        byte[] stock = stockLike();
        byte[] e = EdidAudio.withPcm(stock, 6, 0);
        assertThat(sum(e, 0)).isEqualTo(0);
        assertThat(sum(e, 128)).isEqualTo(0);
        List<Block> bs = walk(e), ss = walk(stock);
        assertThat(bs.size()).isEqualTo(ss.size());
        Block audio = first(bs, 1);
        assertThat(audio.payload.length).isEqualTo(18);
        assertThat(audio.payload[0] & 0xFF).isEqualTo(0x0D);                 // LPCM, 6 channels
        assertThat(audio.payload[1] & 0xFF).isEqualTo(0x7F);                 // the stock rates kept
        assertThat(audio.payload[2] & 0xFF).isEqualTo(0x07);
        assertThat(Arrays.copyOfRange(audio.payload, 3, 18)).isEqualTo(Arrays.copyOfRange(first(ss, 1).payload, 3, 18));
        Block spk = first(bs, 4);
        assertThat(spk.payload).isEqualTo(new byte[] {0x0F, 0x00, 0x00});    // FL/FR LFE FC BL/BR
        for (int k = 0; k < bs.size(); k++) {
            if (bs.get(k).tag == 1 || bs.get(k).tag == 4) continue;
            assertThat(bs.get(k).payload).isEqualTo(ss.get(k).payload);
        }
        int diff = 0;
        for (int k = 0; k < 256; k++) if (e[k] != stock[k]) diff++;
        assertThat(diff).isEqualTo(3);                                        // LPCM byte, speaker byte, checksum
        assertThat(Arrays.copyOfRange(e, 0, 128)).isEqualTo(Arrays.copyOfRange(stock, 0, 128));
        assertThat(EdidAudio.onlyAudioChanged(stock, e)).isTrue();
        EdidAudio.Info i = EdidAudio.parse(e);
        assertThat(i.channels).isEqualTo(6);
        assertThat(i.speakers).isEqualTo(0x0F);
    }

    @Test void sevenOneSaysEightChannelsAndTheRearCentres() {
        byte[] stock = stockLike();
        byte[] e = EdidAudio.withPcm(stock, 8, 0);
        assertThat(e[128 + 11] & 0xFF).isEqualTo(0x0F);
        assertThat(e[128 + 30] & 0xFF).isEqualTo(0x4F);
        assertThat(EdidAudio.parse(e).channels).isEqualTo(8);
        assertThat(EdidAudio.onlyAudioChanged(stock, e)).isTrue();
        assertThat(stock[128 + 11]).isEqualTo((byte) 0x09);                  // the stock bytes are a copy's, never written
    }

    @Test void ratesCanBeNarrowedAndAreChecked() {
        byte[] e = EdidAudio.withPcm(stockLike(), 6, 0x07);
        assertThat(e[128 + 12] & 0xFF).isEqualTo(0x07);
        assertThat(EdidAudio.onlyAudioChanged(stockLike(), e)).isTrue();
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.withPcm(stockLike(), 6, 0x80));
        assertThat(EdidAudio.withPcm(stockLike(), 6, EdidAudio.RATES_ALL)[128 + 12] & 0xFF).isEqualTo(0x7F);
    }

    @Test void onlyTwoFiveOneAndSevenOne() {
        assertThat(EdidAudio.speakersFor(2)).isEqualTo(0x01);
        assertThat(EdidAudio.speakersFor(6)).isEqualTo(0x0F);
        assertThat(EdidAudio.speakersFor(8)).isEqualTo(0x4F);
        for (int c : new int[] {0, 1, 3, 4, 5, 7, 9}) {
            assertThat(EdidAudio.speakersFor(c)).isEqualTo(-1);
            assertThrows(IllegalArgumentException.class, () -> EdidAudio.withPcm(stockLike(), c, 0));
        }
        byte[] two = EdidAudio.withPcm(EdidAudio.withPcm(stockLike(), 8, 0), 2, 0);
        assertThat(two).isEqualTo(stockLike());                               // back to 2.0 = the stock bytes
    }

    @Test void theGateRefusesEveryOtherChange() {
        byte[] stock = stockLike();
        byte[] e = EdidAudio.withPcm(stock, 6, 0);
        for (int k = 0; k < 256; k++) {
            if (k == 127 || k == 128 + 11 || k == 128 + 12 || k == 128 + 30 || k == 128 + 31 || k == 255) continue;
            byte[] x = e.clone();
            x[k] ^= 0x01;
            EdidAudio.fixChecksum(x, 0);
            EdidAudio.fixChecksum(x, 128);
            assertThat(EdidAudio.onlyAudioChanged(stock, x)).isFalse();
        }
        byte[] bad = e.clone();
        bad[255] ^= 1;                                                        // checksum wrong
        assertThat(EdidAudio.onlyAudioChanged(stock, bad)).isFalse();
        byte[] notPcm = e.clone();
        notPcm[128 + 11] = (byte) 0x15;                                       // the LPCM slot made AC-3
        EdidAudio.fixChecksum(notPcm, 128);
        assertThat(EdidAudio.onlyAudioChanged(stock, notPcm)).isFalse();
        byte[] noFront = e.clone();
        noFront[128 + 30] = 0x0E;                                             // no FL/FR
        EdidAudio.fixChecksum(noFront, 128);
        assertThat(EdidAudio.onlyAudioChanged(stock, noFront)).isFalse();
        byte[] mono = e.clone();
        mono[128 + 11] = 0x08;                                                // LPCM 1 channel
        EdidAudio.fixChecksum(mono, 128);
        assertThat(EdidAudio.onlyAudioChanged(stock, mono)).isFalse();
        byte[] high = e.clone();
        high[128 + 11] = (byte) 0x8D;                                         // reserved bit 7
        EdidAudio.fixChecksum(high, 128);
        assertThat(EdidAudio.onlyAudioChanged(stock, high)).isFalse();
        assertThat(EdidAudio.onlyAudioChanged(stock, Arrays.copyOf(e, 384))).isFalse();
        assertThat(EdidAudio.onlyAudioChanged(null, e)).isFalse();
        assertThat(EdidAudio.onlyAudioChanged(stock, null)).isFalse();
        assertThat(EdidAudio.onlyAudioChanged(stock, stock)).isTrue();
    }

    @Test void whatIsNoEdidIsRefused() {
        assertThat(EdidAudio.checksumsOk(null)).isFalse();
        assertThat(EdidAudio.checksumsOk(new byte[128])).isFalse();
        assertThat(EdidAudio.checksumsOk(new byte[300])).isFalse();
        byte[] e = stockLike();
        e[3] = 0;
        assertThat(EdidAudio.checksumsOk(e)).isFalse();
        byte[] f = stockLike();
        f[7] = 1;
        EdidAudio.fixChecksum(f, 0);
        assertThat(EdidAudio.checksumsOk(f)).isFalse();
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(e));
        byte[] noCta = stockLike();
        noCta[128] = 0x10;
        EdidAudio.fixChecksum(noCta, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(noCta));
        byte[] rev2 = stockLike();
        rev2[129] = 2;
        EdidAudio.fixChecksum(rev2, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(rev2));
        byte[] past = stockLike();
        past[128 + 10] = 0x3F;                                                // audio block runs into the DTDs
        EdidAudio.fixChecksum(past, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(past));
        byte[] odd = stockLike();
        odd[128 + 2] = 3;
        EdidAudio.fixChecksum(odd, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(odd));
        byte[] big = stockLike();
        big[128 + 2] = (byte) 128;
        EdidAudio.fixChecksum(big, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(big));
        byte[] sads = stockLike();
        sads[128 + 10] = 0x31;                                                // 17 bytes: not whole descriptors
        sads[128 + 28] = 0x00;
        EdidAudio.fixChecksum(sads, 128);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(sads));
    }

    @Test void aFileWithoutLpcmOrSpeakersIsNotChanged() {
        byte[] noSpk = stockLike();
        noSpk[128 + 29] = (byte) 0xE3;                                        // the speaker block made an extended one
        EdidAudio.fixChecksum(noSpk, 128);
        assertThat(EdidAudio.parse(noSpk).spk).isEqualTo(-1);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.withPcm(noSpk, 6, 0));
        assertThat(EdidAudio.onlyAudioChanged(noSpk, noSpk)).isFalse();
        byte[] noLpcm = stockLike();
        noLpcm[128 + 11] = 0x15;                                              // the LPCM descriptor made AC-3
        EdidAudio.fixChecksum(noLpcm, 128);
        assertThat(EdidAudio.parse(noLpcm).lpcm).isEqualTo(-1);
        assertThrows(IllegalArgumentException.class, () -> EdidAudio.withPcm(noLpcm, 6, 0));
        byte[] noBlocks = stockLike();
        noBlocks[128 + 2] = 0;                                                // no data blocks, no DTDs
        EdidAudio.fixChecksum(noBlocks, 128);
        assertThat(EdidAudio.parse(noBlocks).sads).isEqualTo(0);
        assertThat(EdidAudio.parse(noBlocks).lpcm).isEqualTo(-1);
    }

    @Test void theCtaBlockMayBeTheSecondExtension() {
        byte[] three = Arrays.copyOf(stockLike(), 384);
        System.arraycopy(three, 128, three, 256, 128);                        // block 1 = another tag, block 2 = CTA
        Arrays.fill(three, 128, 256, (byte) 0);
        three[128] = (byte) 0xF0;
        EdidAudio.fixChecksum(three, 128);
        three[126] = 2;
        EdidAudio.fixChecksum(three, 0);
        EdidAudio.Info i = EdidAudio.parse(three);
        assertThat(i.cta).isEqualTo(256);
        byte[] e = EdidAudio.withPcm(three, 8, 0);
        assertThat(EdidAudio.onlyAudioChanged(three, e)).isTrue();
        assertThat(e[256 + 127]).isNotEqualTo(three[256 + 127]);
        assertThat(sum(e, 256)).isEqualTo(0);
    }

    /** The real stock files of a unit (LUMEN_EDID_STOCK_DIR): every one changes the same way and passes the gate. */
    @Test void realStockFilesWhenGiven() throws Exception {
        String dir = System.getenv("LUMEN_EDID_STOCK_DIR");
        Assumptions.assumeTrue(dir != null && new File(dir).isDirectory());
        File[] fs = new File(dir).listFiles((d, n) -> HdmiAudioCap.port(n) > 0);
        Assumptions.assumeTrue(fs != null && fs.length > 0);
        Arrays.sort(fs);
        for (File f : fs) {
            byte[] stock = Files.readAllBytes(f.toPath());
            EdidAudio.Info i = EdidAudio.parse(stock);
            System.out.println("stock " + f.getName() + " size " + stock.length + " lpcm ch " + i.channels + " rates 0x"
                    + Integer.toHexString(i.rates) + " sizes 0x" + Integer.toHexString(i.sizes) + " speakers 0x"
                    + Integer.toHexString(i.speakers) + " sads " + i.sads);
            assertThat(i.channels).isEqualTo(2);
            assertThat(i.speakers & 0xFF).isEqualTo(EdidAudio.SPK_2_0);
            for (int ch : new int[] {6, 8}) {
                byte[] e = EdidAudio.withPcm(stock, ch, 0);
                assertThat(EdidAudio.onlyAudioChanged(stock, e)).isTrue();
                assertThat(EdidAudio.parse(e).channels).isEqualTo(ch);
                String out = System.getenv("LUMEN_EDID_OUT_DIR");
                if (out != null) Files.write(new File(out, ch + "ch_" + f.getName()).toPath(), e);
            }
        }
    }

    /** The stock-like file with these data blocks (header and payload) in place of its own, and what stands right behind them. */
    static byte[] blocks(int[] blocks, int... behind) {
        byte[] e = stockLike();
        Arrays.fill(e, 132, 256, (byte) 0);
        for (int k = 0; k < blocks.length; k++) e[132 + k] = (byte) blocks[k];
        for (int k = 0; k < behind.length; k++) e[132 + blocks.length + k] = (byte) behind[k];
        e[130] = (byte) (4 + blocks.length);
        EdidAudio.fixChecksum(e, 128);
        return e;
    }

    @Test void theDescriptorsAreReadBitByBit() {
        EdidAudio.Info i = EdidAudio.parse(blocks(new int[] {0x23, 0x0D, 0x07, 0x05, 0x83, 0x4F, 0x01, 0x00}));
        assertThat(new int[] {i.lpcm, i.channels, i.rates, i.sizes}).isEqualTo(new int[] {133, 6, 0x07, 0x05});
        assertThat(new int[] {i.spk, i.speakers}).isEqualTo(new int[] {137, 0x014F});
        assertThat(new int[] {i.cta, i.end}).isEqualTo(new int[] {128, 140});
    }

    /** The first LPCM descriptor and the first speaker block count, as for a source. */
    @Test void aSecondDescriptorIsNotTheOne() {
        EdidAudio.Info i = EdidAudio.parse(blocks(new int[] {0x26, 0x09, 0x7F, 0x07, 0x0F, 0x07, 0x01, 0x83, 0x01, 0, 0, 0x83, 0x4F, 0, 0}));
        assertThat(new int[] {i.lpcm, i.channels, i.sads, i.spk, i.speakers}).isEqualTo(new int[] {133, 2, 2, 140, 1});
        i = EdidAudio.parse(blocks(new int[] {0x82, 0x01, 0x00, 0x83, 0x0F, 0, 0}));      // too short to be a speaker block
        assertThat(new int[] {i.lpcm, i.spk, i.speakers}).isEqualTo(new int[] {-1, 136, 0x0F});
    }

    @Test void aSpeakerOfTheSecondByteGoesWithTheOthers() {
        byte[] stock = blocks(new int[] {0x23, 0x09, 0x7F, 0x07, 0x83, 0x01, 0x05, 0x00});
        byte[] e = EdidAudio.withPcm(stock, 6, 0);
        assertThat(EdidAudio.parse(e).speakers).isEqualTo(EdidAudio.SPK_5_1);
        assertThat(EdidAudio.onlyAudioChanged(stock, e)).isTrue();
    }

    /** The data blocks may be none, or fill the whole block up to its checksum; not one byte may run over. */
    @Test void theDataBlocksUpToTheirEnd() {
        assertThat(EdidAudio.parse(blocks(new int[0])).sads).isEqualTo(0);
        int[] full = new int[123];
        for (int p = 0; p < 96; p += 32) full[p] = 0x7F;                      // three blocks of 31 bytes and one of 26
        full[96] = 0x7A;
        byte[] e = blocks(full);
        assertThat(e[130]).isEqualTo((byte) 127);
        assertThat(EdidAudio.parse(e).end).isEqualTo(255);
        full[96] = 0x7B;
        IllegalArgumentException x = assertThrows(IllegalArgumentException.class, () -> EdidAudio.parse(blocks(full)));
        assertThat(x).hasMessageThat().isEqualTo("data block past the DTDs at 100");
    }
}

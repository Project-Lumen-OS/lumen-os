// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * The sound part of an HDMI input's EDID (CTA-861 extension): what the projector tells a source it may send as plain
 * PCM. Every stock input EDID of every projector family Lumen supports says "LPCM, at most 2 channels" (Short Audio Descriptor of format 1)
 * and "speakers FL/FR" (Speaker Allocation Data Block), so a Nintendo Switch 2 or a media player mixes 5.1 and 7.1 down
 * itself (the working notes). The vendor's own rewrite of the inputs' audio block (xcker
 * CalculateEdidBySadInfo, from the eARC capabilities or the soundbar's CEC answer) only moves AC-3 / E-AC-3 / MAT in
 * Passthrough and never touches the LPCM descriptor nor the speaker allocation, so a copy of the stock file with those
 * two changed survives every vendor load.
 *
 * <p>{@link #withPcm} changes exactly four bytes of the first CTA block (LPCM channels, LPCM rates, the two speaker
 * bytes) and its checksum; nothing is inserted or moved. {@link #onlyAudioChanged} is the gate Core runs on every copy
 * before it is bound: same size, same base block, every other byte equal, every checksum right. Plain Java.
 */
public final class EdidAudio {
    /** Audio format code of LPCM in a Short Audio Descriptor. */
    public static final int FORMAT_LPCM = 1;
    /** Speaker Allocation payload byte 0 bits (CTA-861): FL/FR, LFE1, FC, BL/BR, BC, FLC/FRC, BLC/BRC, FLW/FRW. */
    public static final int SPK_FL_FR = 0x01, SPK_LFE = 0x02, SPK_FC = 0x04, SPK_BL_BR = 0x08, SPK_BLC_BRC = 0x40;
    /** 2.0, 5.1 (FL FR LFE FC BL BR) and 7.1 (5.1 + BLC BRC, CTA channel allocation 0x13). */
    public static final int SPK_2_0 = SPK_FL_FR, SPK_5_1 = SPK_FL_FR | SPK_LFE | SPK_FC | SPK_BL_BR,
            SPK_7_1 = SPK_5_1 | SPK_BLC_BRC;
    /** LPCM sample rates byte: 32, 44.1, 48, 88.2, 96, 176.4, 192 kHz (bits 0..6). */
    public static final int RATES_ALL = 0x7F;
    static final int BLOCK = 128;
    private static final byte[] HEADER = {0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
            (byte) 0xFF, 0};

    private EdidAudio() {}

    /** Where the audio of one EDID sits and what it says. Offsets are absolute in the file, -1 = not there. */
    public static final class Info {
        /** The first CTA-861 extension block, and the end of its data blocks (its first DTD). */
        public final int cta, end;
        /** The LPCM Short Audio Descriptor (3 bytes) of the Audio Data Block. */
        public final int lpcm;
        /** LPCM: channels (1..8), rates byte, sample sizes byte. */
        public final int channels, rates, sizes;
        /** The Speaker Allocation Data Block's payload (3 bytes). */
        public final int spk;
        /** Its payload bytes 0 and 1 (byte 1 in bits 8..15). */
        public final int speakers;
        /** Short Audio Descriptors of the Audio Data Block. */
        public final int sads;

        Info(int cta, int end, int lpcm, int channels, int rates, int sizes, int spk, int speakers, int sads) {
            this.cta = cta;
            this.end = end;
            this.lpcm = lpcm;
            this.channels = channels;
            this.rates = rates;
            this.sizes = sizes;
            this.spk = spk;
            this.speakers = speakers;
            this.sads = sads;
        }
    }

    /** True when the size is whole blocks, the base header is there and every block's checksum is right. */
    public static boolean checksumsOk(byte[] e) {
        if (e == null || e.length < 2 * BLOCK || e.length % BLOCK != 0) return false;
        for (int k = 0; k < HEADER.length; k++) if (e[k] != HEADER[k]) return false;
        for (int b = 0; b < e.length; b += BLOCK) if (e[b + BLOCK - 1] != checksum(e, b)) return false;
        return true;
    }

    /** What the last byte of a block has to be, so that the block's bytes sum up to 0. */
    private static byte checksum(byte[] e, int block) {
        int s = 0;
        for (int k = 0; k < BLOCK - 1; k++) s += e[block + k];
        return (byte) -s;
    }

    /** The first CTA-861 extension (rev 3+). */
    private static int cta(byte[] e) {
        for (int b = BLOCK; b < e.length; b += BLOCK) if (e[b] == 0x02 && (e[b + 1] & 0xFF) >= 3) return b;
        throw new IllegalArgumentException("no CTA-861 extension");
    }

    /** The audio of {@code e}; IllegalArgumentException when it is no EDID with a CTA-861 (rev 3+) extension. */
    public static Info parse(byte[] e) {
        if (!checksumsOk(e)) throw new IllegalArgumentException("not an EDID with right checksums");
        int cta = cta(e);
        int dtd = e[cta + 2] & 0xFF;
        if (dtd != 0 && (dtd < 4 || dtd > BLOCK - 1)) throw new IllegalArgumentException("DTD offset " + dtd);
        int end = cta + (dtd == 0 ? 4 : dtd);
        int lpcm = -1, channels = 0, rates = 0, sizes = 0, spk = -1, speakers = 0, sads = 0;
        for (int p = cta + 4; p < end; ) {
            int h = e[p] & 0xFF, tag = h >> 5, len = h & 0x1F, next = p + 1 + len;
            if (next > end) throw new IllegalArgumentException("data block past the DTDs at " + (p - cta));
            if (tag == 1) {
                if (len % 3 != 0) throw new IllegalArgumentException("audio block length " + len);
                for (int s = p + 1; s < next; s += 3) {
                    sads++;
                    int format = (e[s] >> 3) & 0x0F;
                    if (format == FORMAT_LPCM && lpcm == -1) {
                        lpcm = s;
                        channels = (e[s] & 0x07) + 1;
                        rates = e[s + 1] & 0x7F;
                        sizes = e[s + 2] & 0x07;
                    }
                }
            } else if (tag == 4 && len >= 3 && spk == -1) {
                spk = p + 1;
                speakers = (e[spk] & 0xFF) | (e[spk + 1] & 0xFF) << 8;
            }
            p = next;
        }
        return new Info(cta, end, lpcm, channels, rates, sizes, spk, speakers, sads);
    }

    /** The speaker layout that goes with {@code channels} of LPCM: 2.0, 5.1 or 7.1; -1 for any other count. */
    public static int speakersFor(int channels) {
        switch (channels) {
            case 2: return SPK_2_0;
            case 6: return SPK_5_1;
            case 8: return SPK_7_1;
            default: return -1;
        }
    }

    /**
     * A copy of the stock EDID {@code stock} that says LPCM up to {@code channels} (2, 6 or 8) with the speakers of
     * that layout; {@code rates} 0 keeps the stock rates, else the rates byte (only 32..192 kHz bits). Only the LPCM
     * descriptor, the speaker bytes and the CTA checksum change. IllegalArgumentException when the stock file has no
     * LPCM descriptor or no Speaker Allocation block (then there is nothing to change in place: Core binds nothing).
     */
    public static byte[] withPcm(byte[] stock, int channels, int rates) {
        int speakers = speakersFor(channels);
        if (speakers == -1) throw new IllegalArgumentException("channels " + channels);
        if ((rates & ~RATES_ALL) != 0) throw new IllegalArgumentException("rates " + rates);
        Info i = parse(stock);
        if (i.lpcm == -1) throw new IllegalArgumentException("no LPCM descriptor");
        if (i.spk == -1) throw new IllegalArgumentException("no speaker allocation block");
        byte[] e = stock.clone();
        e[i.lpcm] = (byte) ((FORMAT_LPCM << 3) | (channels - 1));
        if (rates != 0) e[i.lpcm + 1] = (byte) rates;
        e[i.spk] = (byte) speakers;
        e[i.spk + 1] = 0;                                 // no layout of these has a speaker of the second byte
        fixChecksum(e, i.cta);
        return e;
    }

    /**
     * The gate before a copy is bound: both parse, same size, the copy's checksums right, the base block and every
     * byte outside the LPCM descriptor's first two bytes, the speaker bytes 0..1 and the CTA checksum equal to stock,
     * the LPCM descriptor still LPCM with 2..8 channels.
     */
    public static boolean onlyAudioChanged(byte[] stock, byte[] copy) {
        try {
            if (stock == null || copy == null || stock.length != copy.length) return false;
            Info s = parse(stock), c = parse(copy);
            if (s.lpcm == -1 || s.spk == -1 || c.lpcm != s.lpcm || c.spk != s.spk || c.cta != s.cta) return false;
            if (((copy[c.lpcm] >> 3) & 0x0F) != FORMAT_LPCM || (copy[c.lpcm] & 0x80) != 0) return false;
            if (c.channels < 2 || c.sads != s.sads || (c.speakers & SPK_FL_FR) == 0) return false;
            for (int k = 0; k < stock.length; k++) {
                if (stock[k] == copy[k]) continue;
                if (k == s.lpcm || k == s.lpcm + 1 || k == s.spk || k == s.spk + 1 || k == s.cta + BLOCK - 1) continue;
                return false;
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static void fixChecksum(byte[] e, int block) { e[block + BLOCK - 1] = checksum(e, block); }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * The Dolby Vision part of an HDMI input's EDID (CTA-861 extension): the Dolby Vendor-Specific Video Data Block
 * (extended tag 0x01, IEEE OUI 00-D0-46, bytes 46 D0 00 in the file) that tells a source the input takes Dolby Vision.
 * Where a family's stock input files carry it (its edid14_N and edid20_non_hrr_N files, Target Min PQ 240 = 0.0865
 * nit; its game files edid21* do not), the vendor's DV path maps to a display Tmin of 0.1 nit, which greys the blacks
 * of films whose L2 trims lift them (a scan of every stock tree's input EDIDs and of the DV path's bytes).
 *
 * <p>{@link #withoutDv} makes the OUI's first byte 0x00 (OUI 00-D0-00, a vendor no source knows) and fixes the CTA
 * checksum: two bytes, nothing inserted or moved, so the source ignores the block and sends HDR10 instead. Together
 * with hdmi_audio's multichannel PCM ({@link EdidAudio#withPcm}, rates kept) a copy changes at most four bytes, below
 * the EDID bridge's limit of {@link #MAX_DIFF}. {@link #allowed} is the gate Core runs on every copy of the shared copy
 * set (HdmiAudioCap) before it is bound: only the audio bytes, the OUI byte (to 0x00) and the CTA checksum may differ,
 * at most {@link #MAX_DIFF} of them, and the audio part must still pass {@link EdidAudio#onlyAudioChanged}. Plain Java.
 */
public final class EdidDolby {
    /** The bytes of the Dolby OUI as the block carries them (little endian 00-D0-46). */
    public static final int OUI_0 = 0x46, OUI_1 = 0xD0, OUI_2 = 0x00;
    /** The OUI byte of a copy without Dolby Vision. */
    public static final int OUI_OFF = 0x00;
    /** CTA-861 extended tag (data block tag 7) of a Vendor-Specific Video Data Block. */
    static final int TAG_EXTENDED = 7, EXT_VSVDB = 0x01;
    /** The EDID bridge's own limit on changed bytes per file (MAX_DIFF of the image's bridge script lumen_edid.sh). */
    public static final int MAX_DIFF = 5;
    static final int BLOCK = 128;

    private EdidDolby() {}

    /**
     * The absolute offset of the Dolby OUI's first byte (0x46) in {@code e}, -1 when its first CTA-861 extension has no
     * Dolby VSVDB. IllegalArgumentException when it is no EDID with a CTA-861 (rev 3+) extension (EdidAudio.parse).
     */
    public static int oui(byte[] e) {
        int cta = EdidAudio.parse(e).cta;
        int dtd = e[cta + 2] & 0xFF;
        int end = cta + (dtd == 0 ? 4 : dtd);
        for (int p = cta + 4; p < end; ) {
            int h = e[p] & 0xFF, tag = h >> 5, len = h & 0x1F;
            if (tag == TAG_EXTENDED && len >= 4 && (e[p + 1] & 0xFF) == EXT_VSVDB && (e[p + 2] & 0xFF) == OUI_0
                    && (e[p + 3] & 0xFF) == OUI_1 && (e[p + 4] & 0xFF) == OUI_2) {
                return p + 2;
            }
            p += 1 + len;
        }
        return -1;
    }

    /** True when {@code e} is an EDID whose CTA block offers Dolby Vision; false for anything else. */
    public static boolean hasDv(byte[] e) {
        try {
            return oui(e) >= 0;
        } catch (IllegalArgumentException x) {
            return false;
        }
    }

    /**
     * A copy of {@code e} without Dolby Vision: the OUI's first byte 0x00 and the CTA checksum fixed. The copy's other
     * bytes are {@code e}'s (an earlier PCM change stays). IllegalArgumentException when {@code e} has no Dolby block.
     */
    public static byte[] withoutDv(byte[] e) {
        int at = oui(e);
        if (at < 0) throw new IllegalArgumentException("no Dolby Vision block");
        byte[] c = e.clone();
        c[at] = (byte) OUI_OFF;
        EdidAudio.fixChecksum(c, EdidAudio.parse(e).cta);
        return c;
    }

    /**
     * The copy of the stock file {@code stock} that the layers ask for: {@code channels} 6 or 8 = hdmi_audio's PCM (0 =
     * the stock audio), {@code dvOff} = without Dolby Vision (a file with no Dolby block stays as it is). Returns
     * {@code stock} itself when nothing changes. IllegalArgumentException as EdidAudio.withPcm.
     */
    public static byte[] compose(byte[] stock, int channels, boolean dvOff) {
        return compose(stock, channels, dvOff, -1);
    }

    /**
     * {@link #compose(byte[], int, boolean)} with dv_black's floor (Core API 11): {@code floor} >= 0 = the Target Min PQ
     * code of a version 2 Dolby block where it is lower than the stock one (-1, or a file without such a block or with
     * Dolby Vision off: as it is).
     */
    public static byte[] compose(byte[] stock, int channels, boolean dvOff, int floor) {
        byte[] e = channels > 0 ? EdidAudio.withPcm(stock, channels, 0) : stock;
        if (dvOff && hasDv(e)) e = withoutDv(e);
        else if (floor >= 0 && minByte(e) >= 0 && floor < targetMin(e)) e = withTargetMin(e, floor);
        return e;
    }

    /**
     * The absolute offset of the byte that holds Target_min_PQ_v2 (bits 7..3; PQ = 20 x code) of a version 2 Dolby
     * block, -1 when the file has no Dolby block or another version. The block: header, extended tag 0x01, the OUI,
     * then PB0 (version in bits 7..5) and PB1 (Target Min in bits 7..3, global dimming and the backlight minimum below).
     */
    public static int minByte(byte[] e) {
        int at;
        try {
            at = oui(e);
        } catch (IllegalArgumentException x) {
            return -1;
        }
        if (at < 0 || (e[at - 2] & 0x1F) < 6) return -1;
        return ((e[at + 3] & 0xFF) >> 5) == 2 ? at + 4 : -1;
    }

    /** The Target Min PQ code (0..31) of the version 2 Dolby block, -1 when none. */
    public static int targetMin(byte[] e) {
        int b = minByte(e);
        return b < 0 ? -1 : (e[b] & 0xFF) >> 3;
    }

    /**
     * A copy of {@code e} whose Dolby block says Target Min PQ {@code code} (bits 2..0 of that byte kept), the CTA
     * checksum fixed: two bytes. IllegalArgumentException without a version 2 block, or for a code above the file's own
     * (a floor only goes down).
     */
    public static byte[] withTargetMin(byte[] e, int code) {
        int b = minByte(e);
        if (b < 0) throw new IllegalArgumentException("no version 2 Dolby block");
        if (code < 0 || code > targetMin(e)) throw new IllegalArgumentException("Target Min code " + code);
        byte[] c = e.clone();
        c[b] = (byte) ((code << 3) | (c[b] & 0x07));
        EdidAudio.fixChecksum(c, EdidAudio.parse(e).cta);
        return c;
    }

    /**
     * The gate before a copy of the shared copy set is bound: same size, both parse, the copy's checksums right, at most
     * {@link #MAX_DIFF} bytes changed and each of them the stock Dolby OUI byte (now 0x00), the CTA checksum or one of
     * the audio bytes, whose change {@link EdidAudio#onlyAudioChanged} accepts on its own (the copy with the OUI byte
     * put back). A copy equal to stock passes.
     */
    public static boolean allowed(byte[] stock, byte[] copy) {
        try {
            if (stock == null || copy == null || stock.length != copy.length) return false;
            if (!EdidAudio.checksumsOk(copy)) return false;
            EdidAudio.Info s = EdidAudio.parse(stock);
            if (EdidAudio.parse(copy).cta != s.cta) return false;
            int at = oui(stock), mb = minByte(stock), changed = 0;
            boolean audio = false;
            for (int k = 0; k < stock.length; k++) {
                if (stock[k] == copy[k]) continue;
                changed++;
                if (k == at && at >= 0) {
                    if ((copy[k] & 0xFF) != OUI_OFF) return false;
                } else if (k == mb && mb >= 0) {
                    if (((copy[k] ^ stock[k]) & 0x07) != 0) return false;                   // only the Target Min bits
                    if ((copy[k] & 0xFF) >> 3 > (stock[k] & 0xFF) >> 3) return false;      // a floor only goes down
                } else if (k != s.cta + BLOCK - 1) {
                    audio = true;                       // any other byte: EdidAudio's gate decides below
                }
            }
            if (changed > MAX_DIFF) return false;
            if (!audio) return true;
            byte[] pcm = copy.clone();
            if (at >= 0) pcm[at] = stock[at];
            if (mb >= 0) pcm[mb] = stock[mb];
            if (at >= 0 || mb >= 0) EdidAudio.fixChecksum(pcm, s.cta);
            return EdidAudio.onlyAudioChanged(stock, pcm);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

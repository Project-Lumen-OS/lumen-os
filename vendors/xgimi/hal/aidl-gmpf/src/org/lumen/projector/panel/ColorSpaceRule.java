// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * The colour space of the Z9X HB (stock picture_gamut_athenaultra of the dapengse / dapenghm / dapengfhm trees). The stock binds
 * the row with no HDR condition (newsettings PictureFactory), so it stays while an HDR10 / HLG / Dolby Vision source plays (a
 * tester on HDMI 2 forced to 4K 60 Hz HDR10 found it missing). It is away only in the AI picture modes 10..17, where the vendor
 * refuses 102 ("cs not support change for 0-0-16-0", device log) and the row would jump back after every choice. While HDR plays
 * and the read-back after a write disagrees, the row says why (the stock picture_gamut_athenaultra_mutex case). Plain Java.
 */
public final class ColorSpaceRule {
    private static final int AI_FIRST = 10, AI_LAST = 17;

    private ColorSpaceRule() {}

    /** The vendor changes no colour space in this picture mode; a mode that was not read is none of them. */
    public static boolean aiMode(Integer pictureMode) {
        return pictureMode != null && pictureMode >= AI_FIRST && pictureMode <= AI_LAST;
    }

    /** A write the vendor did not keep while an HDR signal plays: the row tells the user, the read-back stays. */
    public static boolean hdrRefused(boolean hdr, int wanted, Integer readBack) {
        return hdr && readBack != null && readBack != wanted;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.ParcelWords;
import org.lumen.projector.picture.ColorHal;

/**
 * The int32 words of the gmpf calls that carry a parcelable, a byte array or a string, laid out as the stock AIDL Java
 * proxies write them (stable AIDL, VINTF parcelables; the working notes "Wire format"),
 * and the words of their replies read back. Plain Java, host-tested word for word (ColorPagesTest); Gmpf writes these words
 * with writeInt one at a time, so the bytes equal the stock ones (the parcel keeps int32 little endian, as it packs a
 * byte[]). An {@code in} parcelable is the non-null marker 1, then SIZE (counting itself) and the fields in declaration
 * order; an {@code out} one comes back as the return value, the marker, then SIZE and the fields.
 */
public final class GmpfParcels {
    private GmpfParcels() {}

    /** writeTypedObject's non-null marker. */
    static final int NON_NULL = 1;
    /** stOneOfMultiPointWB: SIZE, per_gain, red, green, blue = 20 bytes. */
    static final int WB_POINT_SIZE = 20;
    /** stScreenMeta: SIZE, version, target, gain_value, screen_diag, gain_factor, screen_scale, reverd (54 bytes) = 88. */
    static final int SCREEN_META_SIZE = 88;
    static final int SCREEN_RESERVED = 54;
    /** The HSY arrays: one byte per colour (red, green, blue, cyan, magenta, yellow, skin). */
    static final int HSY_BYTES = 7;
    /** Reply words read back: 166 (return, marker, the 5 fields), 118 (return, the array), 186 (return, marker, 22). */
    static final int WB_POINT_REPLY = 7, HSY_REPLY = 1 + 1 + (HSY_BYTES + 3) / 4, SCREEN_REPLY = 2 + SCREEN_META_SIZE / 4;
    /** The key of the stock auto mode switch read (GmTvManager 163 getExtDecInfo). */
    static final String AUTO_SWITCH_KEY = "function&auto_switcher";
    /** The keys of the signal panel's reads (the same call): IMAX Enhanced and Filmmaker Mode content, 1 = yes. */
    public static final String IMAX_KEY = "format&isimax", FILMMAKER_KEY = "format&isfmm";
    /** stHdmiHwCfg (GmTvManager 153): hwPortId, cecEnable, arcEnable, physicalAddr, after the marker and SIZE. */
    static final int HDMI_HW_FIELDS = 4;

    /** GmTvManager 165 setOneOfMultiPointWB(level, {per_gain = level, red, green, blue}) as stock sends it. */
    static int[] wbPoint(int level, int red, int green, int blue) {
        return new int[] {level, NON_NULL, WB_POINT_SIZE, level, red, green, blue};
    }

    /** {red, green, blue} of a 166 reply (return, marker, SIZE, per_gain, red, green, blue), null when not filled. */
    static int[] wbPointRead(int[] w) {
        if (w == null || w.length < WB_POINT_REPLY || w[0] == 0 || w[1] == 0 || w[2] != WB_POINT_SIZE) return null;
        return new int[] {w[4], w[5], w[6]};
    }

    /** GmTvManager 117 setHsyColorModel(0, type, values): the window, the type, then the array. */
    static int[] hsySet(int type, byte[] values) {
        return ParcelWords.concat(new int[] {ColorHal.WINDOW, type}, ParcelWords.byteArray(values));
    }

    /** GmTvManager 118 getHsyColorModel(0, type, out byte[7]): the out array goes as its length only. */
    static int[] hsyGet(int type) {
        return new int[] {ColorHal.WINDOW, type, HSY_BYTES};
    }

    /** The seven values of a 118 reply (return, the array), null when the call failed or the length differs. */
    static byte[] hsyRead(int[] w) {
        if (w == null || w.length < HSY_REPLY || w[0] == 0) return null;
        byte[] b = ParcelWords.bytes(w, 1);
        return b != null && b.length == HSY_BYTES ? b : null;
    }

    /** GmTvManager 185 SetScreenMetaData(ScreenMeta(0, 0, gain, size, 0, 0, new byte[54])), as stock always sends it. */
    static int[] screenMeta(int gain, int size) {
        int[] head = {NON_NULL, SCREEN_META_SIZE, 0, 0, gain, size, 0, 0};
        return ParcelWords.concat(head, ParcelWords.byteArray(new byte[SCREEN_RESERVED]));
    }

    /** {gain, size} of a 186 reply (return, marker, the 88 bytes), null when not filled. */
    static int[] screenRead(int[] w) {
        if (w == null || w.length < SCREEN_REPLY || w[1] == 0 || w[2] != SCREEN_META_SIZE) return null;
        return new int[] {w[5], w[6]};
    }

    /** UserLumensLvlCfg_st: SIZE, the UserLevel_st (1, its 52 bytes), 3 booleans, adjTime, reserved = 80 bytes. */
    static final int USER_LUMENS_CFG_SIZE = 80;
    /** UserLevel_st: SIZE, s16SysSettingLevel, s16AllLevelBy1000, the XGIMI_RGB_LED (1, its 36 bytes) = 52. */
    static final int USER_LEVEL_SIZE = 52;
    /** XGIMI_RGB_LED: SIZE, s16R, s16G, s16B, s16C, s16R_2nd, s16G_2nd, s16B_2nd, s16C_2nd = 36 bytes. */
    static final int RGB_LED_SIZE = 36;

    /**
     * DisplayManager 116 setUserLumensModeAndLevel(mode, cfg) as the stock AIDL proxy writes it (IDisplayManager
     * transact 116, UserLumensLvlCfg_st / UserLevel_st / XGIMI_RGB_LED writeToParcel): {@code sys} -1 with {@code all}
     * 0..1000 = the light at all/1000, or {@code sys} 0..10 = the user's level; the 8 colour levels -1 (unset, as the
     * vendor's own ReCoverLumensMode sends them: 0 is read as explicit levels and pins the light to the level 0 floor),
     * bIgnoreWhiteBalance 0, bIgnoreLowPowerCfg 0, bSave 0 (runtime only), adjTime 0, reserved 0.
     */
    static int[] userLight(int mode, int sys, int all) {
        return new int[] {mode, NON_NULL, USER_LUMENS_CFG_SIZE, NON_NULL, USER_LEVEL_SIZE, sys, all, NON_NULL,
                RGB_LED_SIZE, -1, -1, -1, -1, -1, -1, -1, -1, 0, 0, 0, 0, 0};
    }

    /** A String argument (writeString: String16). */
    static int[] string(String s) {
        return ParcelWords.string16(s);
    }
}

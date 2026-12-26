// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The two picture modes that a film in Dolby Vision has in place of all others (stock image_mode_picture_dolby_bright and _soft, the same on every model that
 * has them): the one that is on, and the call that changes it, setDolbyVisionPicMode(0 or 1). They are no number of getPictureMode. Plain Java.
 */
public final class DolbyMode {
    /** The vendor calls of the two. */
    public interface Port {
        /** getDolbyVisionPicMode(). */
        int dvMode() throws Exception;

        /** setDolbyVisionPicMode(mode), one of the two. */
        boolean dvModeSet(int mode) throws Exception;
    }

    public static final int BRIGHT = 0, DARK = 1;
    /** The options of the row picture.mode, each at its number. */
    private static final String[] TOKENS = {"dv_bright", "dv_dark"};

    private DolbyMode() {}

    public static boolean isMode(int mode) { return mode == BRIGHT || mode == DARK; }

    /** The option of a vendor value, null for one that is none of the two. */
    public static String token(int mode) { return isMode(mode) ? TOKENS[mode] : null; }

    /** The vendor value of an option, -1 for every other picture mode. */
    public static int mode(String token) {
        for (int i = 0; i < TOKENS.length; i++) if (TOKENS[i].equals(token)) return i;
        return -1;
    }

    /** Another one of the two. True when the vendor has it afterwards. */
    public static boolean set(Port p, int mode) throws Exception {
        if (!isMode(mode)) throw new IllegalArgumentException("Dolby Vision mode " + mode);
        p.dvModeSet(mode);
        return p.dvMode() == mode;
    }
}

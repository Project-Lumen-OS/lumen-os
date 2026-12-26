// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The switch with which the vendor changes the picture mode by itself for a film in IMAX Enhanced, HDR Vivid or Filmmaker (stock
 * image_set_mode_auto_switch, the same on every model): toggleAutoMode(0, on), then getExtDecInfo of {@link #KEY}. Plain Java.
 */
public final class AutoSwitch {
    /** What getExtDecInfo is asked, and its answer while the switch is on. */
    public static final String KEY = "function&auto_switcher";
    public static final int ON = 1;
    /** The list support of the node: IMAX Enhanced, HDR Vivid, Filmmaker, by the vendor's number of the picture mode. */
    private static final int[] MODES = {StyleFilter.MODE_IMAX, 26, 27};

    private AutoSwitch() {}

    /**
     * The row belongs to these three picture modes, as on the stock. In any other mode it is there while the switch is on, so that it can be
     * turned off, and never while Dolby Vision plays, which is not in the list.
     */
    public static boolean shown(int pictureMode, boolean on, int hdrType) {
        if (DolbyScreen.shown(hdrType)) return false;
        if (on) return true;
        for (int m : MODES) if (m == pictureMode) return true;
        return false;
    }
}

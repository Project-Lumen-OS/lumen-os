// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

/**
 * The answer of GmTvManager 38 getHdmiInfo as the client reads it: {width, height, interlace, HDMI mode, frame rate}. Whether an input is HDMI or DVI comes from here and
 * never from the bHdmiOrDvi of 122 getVideoInfo, which says 0 for an HDMI box at 3840 x 2160 and 60 Hz while 38 says HDMI. Plain Java.
 */
public final class HdmiInfo {
    public static final int WIDTH = 0, HEIGHT = 1, INTERLACE = 2, MODE = 3, RATE = 4, FIELDS = 5;

    private HdmiInfo() {}

    /** True = DVI (no sound on the link), false = HDMI, null when the struct was not read. */
    public static Boolean dvi(int[] info) {
        if (info == null || info.length < FIELDS) return null;
        return info[MODE] == 0;
    }

    /** The frame rate field (1/100 Hz), 0 when the struct was not read. */
    public static int rate(int[] info) {
        return info == null || info.length < FIELDS ? 0 : info[RATE];
    }
}

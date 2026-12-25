// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

/**
 * GmTvManager 38 getHdmiInfo's stHdmiInfo as Gmpf reads it: {width, height, interlace, HDMI mode, frame rate}. Pure,
 * host tested. HDMI or DVI comes from here, never from 122 getVideoInfo's bHdmiOrDvi: on a G0111 with an HDMI box at
 * 3840x2160 60 Hz (live read 2026-11-19) 38 reported HDMI mode 1 while 122 reported bHdmiOrDvi 0, and the signal
 * panel said "DVI, no sound".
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

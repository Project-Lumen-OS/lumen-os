// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

/**
 * Frame packing told by timing alone: an HDMI 1.4 frame-packed signal carries both eyes in one tall active area
 * (left eye, an active space of blank lines, right eye), so its active height is unique. Values from HDMI 1.4b
 * section 8.2.3.2 (1080p: 1080 + 45 + 1080 = 2205; 720p: 720 + 30 + 720 = 1470; 1080i: 540 + 23 + 540 + 22 + 540
 * + 23 + 540 = 2228; 480p: 480 + 45 + 480 = 1005; 576p: 576 + 49 + 576 = 1201). A stock TV input service names
 * the HDMI resolution "1080P 3D FRAME PACKING" from the vendor HAL's HDMI info at exactly
 * 1920x2205, 1280x1470, 720x1201 and 720x1005, so the cheap HAL read reports these sizes too.
 */
public final class FramePackTiming {
    private static final int[][] FP = {
            {1920, 2205, 0}, {1280, 1470, 0}, {1920, 2228, 1}, {720, 1005, 0}, {720, 1201, 0},
    };

    private FramePackTiming() {}

    /**
     * True when {@code width} x {@code height} is a frame-packed timing. {@code interlaced}: null = unknown (the HAL
     * size alone); the 1080i size needs interlace when it is known.
     */
    public static boolean is(int width, int height, Boolean interlaced) {
        for (int[] f : FP) {
            if (f[0] != width || f[1] != height) continue;
            if (f[2] == 1 && Boolean.FALSE.equals(interlaced)) continue;
            return true;
        }
        return false;
    }

    /** The per-eye picture height of a frame-packed timing, 0 when it is none. */
    public static int eyeHeight(int height) {
        switch (height) {
            case 2205: return 1080;
            case 2228: return 1080;
            case 1470: return 720;
            case 1201: return 576;
            case 1005: return 480;
            default: return 0;
        }
    }
}

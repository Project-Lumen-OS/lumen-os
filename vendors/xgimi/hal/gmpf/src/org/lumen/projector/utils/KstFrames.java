// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.utils;

import org.lumen.projector.hal.KstPoint;

/** Keystone corner checks shared by the Z9X and HB menus. */
public final class KstFrames {
    /** Panel px a corner may be off and still count as the full frame. */
    private static final int FULL_FRAME_TOLERANCE = 4;

    private KstFrames() {}

    /** 186 corners within a few panel px of the full frame. */
    public static boolean isFullFrame(KstPoint p) {
        return p != null && p.near(KstPoint.fullFrame(), FULL_FRAME_TOLERANCE);
    }
}

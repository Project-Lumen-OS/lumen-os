// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Wire;

/** The features that the call layer of the Z9X HB asks for, all on or all off, and written down when they are asked. Which projector has which: AidlFeaturesTest. */
public final class AidlFeatures {
    public enum State { ON, OFF }

    public enum F {
        AUTO_KEYSTONE, BOOST, COLOR_SPACE, COLOR_TEMP, CURTAIN_FIT, DIGITAL_ZOOM, DYNAMIC_BLACK, GAME_HFR, KEYSTONE_4K, KEYSTONE_RESET, LIGHT_LEVEL, MANUAL_KEYSTONE, MOTION, OBSTACLE_AVOID, OFFICE_MODE, OPTICAL_ZOOM, ROTATION, ZOOM_SHIFT
    }

    static boolean allOn = true;

    private AidlFeatures() {}

    public static State state(F f) { return allOn ? State.ON : State.OFF; }

    /** The size of the panel is no gate: with all gates shut the corners still count on it. */
    public static boolean on(F f) { return allOn || f == F.KEYSTONE_4K; }

    static void require(F f, String what) throws NotOnHbException {
        Wire.log("GATE " + f + " " + what);
        if (!allOn) throw new NotOnHbException(what + " (" + f + " is OFF)");
    }
}

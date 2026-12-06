// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.Context;

/** Test door into the package: what ClockDream and the dreaming broadcast do to DreamLamp. */
public final class DreamDrive {
    private DreamDrive() {}

    /** A screensaver starts and asks for its light, as ClockDream does. */
    public static void start(Context c) {
        DreamLamp.install(c);
        DreamLamp.onDreamStarted("test");
        DreamLamp.dimForDream(c, null);
    }

    public static void end(Context c) { DreamLamp.onDreamEnded(c, "test"); }

    /** A dim is still on its way to the HAL. */
    public static boolean inFlight() { return DreamLamp.dimInFlight(); }
}

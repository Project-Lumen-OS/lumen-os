// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;
import android.os.Handler;
import org.lumen.cec.CecWakeFlag;
import parity.World;

/**
 * The Z9X / HB power policy as the page sees it: its worker thread, install, and the family's vendor wake flag it
 * registers there (CecPolicy.install: Family.cecVendorWake, here the parity world's vendor HAL, World.hal).
 */
public final class CecPolicy {
    private static final Handler WORKER = new Handler("worker");
    private CecPolicy() { }

    public static void install(Context c) {
        World.event("CecPolicy.install");
        CecSettings.useVendorWake(VENDOR);
    }

    static Handler worker() { return WORKER; }

    /** The vendor flag as GmpfCecWake reaches it: getCecWakeUpState / setCecWakeUp, logged, state in World.hal. */
    private static final CecWakeFlag.Vendor VENDOR = new CecWakeFlag.Vendor() {
        @Override public boolean read() throws Exception {
            Boolean v = World.halCall("getCecWakeUpState", null);
            if (v == null) throw new Exception("getCecWakeUpState failed");
            return v;
        }

        @Override public void write(boolean on) throws Exception {
            if (World.halCall("setCecWakeUp", on) == null) throw new Exception("setCecWakeUp failed");
            World.hal.put("getCecWakeUpState", on);
        }
    };
}

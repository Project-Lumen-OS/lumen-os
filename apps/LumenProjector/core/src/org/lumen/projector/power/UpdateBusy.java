// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.os.SystemProperties;
import android.util.Log;

/**
 * Whether an update of the system is at work, from its download to its last write. The updater says so in a property, and once
 * more in a request ({@link OtaStateReceiver}) for the images whose rules keep it from the property. Any thread.
 */
public final class UpdateBusy {
    static final String PROP = "sys.lumen.ota.busy";
    private static volatile boolean sTold;

    private UpdateBusy() {}

    public static boolean now() { return sTold || "1".equals(SystemProperties.get(PROP, "")); }

    static void tell(boolean busy) {
        if (sTold != busy) Log.i("LumenPower", "an update is " + (busy ? "at work" : "over"));
        sTold = busy;
    }
}

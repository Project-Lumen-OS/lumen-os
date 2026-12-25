// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.SystemProperties;

import org.lumen.hal.GmpfModel;

/** The projector that this app runs on. Any thread. */
final class Unit {
    /** The log tag of the family's part of the app. */
    static final String TAG = "LumenProj";

    private Unit() {}

    /** ro.boot.xgimi.modelname (G0111 X50 Ultra, G0100 X50 Ultra Max, ...): the key of every table of the models. */
    static String model() { return SystemProperties.get("ro.boot.xgimi.modelname", ""); }

    /** The image, the bootloader and the vendor name the same MT9681 projector. Else no call goes to the vendor. */
    static boolean known() {
        return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""), model(), SystemProperties.get("ro.xgimi.modelname", "")) != null;
    }
}

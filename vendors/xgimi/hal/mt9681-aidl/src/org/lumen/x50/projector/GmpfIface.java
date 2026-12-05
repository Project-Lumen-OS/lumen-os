// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * GmpfIface: the vendor interfaces of X50Projector (Gmpf.java), a top-level type since the HAL codes became HalCodes constants
 * (devices/g0111/hal/codes.tsv). The transport keeps the binder and guard state it always had.
 */
package org.lumen.x50.projector;

import org.lumen.hal.AidlTransport;


enum GmpfIface implements AidlTransport.Service {
    DISPLAY("xgimi.hardware.gmpf.IDisplayManager"),
    FOCUS("xgimi.hardware.gmpf.IProjectorFocusManager"),
    MOTION("xgimi.hardware.gmpf.IMotionDetectionManager"),
    FACTORY("xgimi.hardware.gmpf.IGmFactoryManager"),
    TV("xgimi.hardware.gmpf.IGmTvManager"),
    AUDIO("xgimi.hardware.gmpf.IGmAudioManager"),
    SYSTEM("xgimi.hardware.gmpf.ISystemManager"),
    POWER("xgimi.hardware.gmpf.IPowerManager"),
    TEMPERATURE("xgimi.hardware.gmpf.ITemperatureManager");

    final String descriptor;

    GmpfIface(String d) {
        descriptor = d;
    }

    @Override public String descriptor() { return descriptor; }
}

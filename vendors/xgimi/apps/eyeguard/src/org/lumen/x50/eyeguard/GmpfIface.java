// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import org.lumen.hal.AidlTransport;

/** The services of the vendor that the calls of {@link GmpfCall} belong to. */
enum GmpfIface implements AidlTransport.Service {
    DISPLAY("xgimi.hardware.gmpf.IDisplayManager"),
    SYSTEM("xgimi.hardware.gmpf.ISystemManager"),
    POWER("xgimi.hardware.gmpf.IPowerManager");

    final String descriptor;

    GmpfIface(String d) {
        descriptor = d;
    }

    @Override public String descriptor() { return descriptor; }
}

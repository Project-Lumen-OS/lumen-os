// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * GmpfIface: the vendor interfaces of LumenProjector (Gmpf.java), a top-level type since the HAL codes became HalCodes constants
 * (devices/g0111/hal/codes.tsv). The transport keeps the binder and guard state it always had.
 */
package org.lumen.projector.hal;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.HashRule;


public enum GmpfIface implements AidlTransport.Service {
    DISPLAY("xgimi.hardware.gmpf.IDisplayManager"),
    FOCUS("xgimi.hardware.gmpf.IProjectorFocusManager"),
    MOTION("xgimi.hardware.gmpf.IMotionDetectionManager"),
    FACTORY("xgimi.hardware.gmpf.IGmFactoryManager"),
    TV("xgimi.hardware.gmpf.IGmTvManager"),
    AUDIO("xgimi.hardware.gmpf.IGmAudioManager"),
    SYSTEM("xgimi.hardware.gmpf.ISystemManager"),
    POWER("xgimi.hardware.gmpf.IPowerManager"),
    TEMPERATURE("xgimi.hardware.gmpf.ITemperatureManager"),
    /**
     * MediaTek's stock frame capture service (VSS) of every MT9681 line, no gmpf interface: its own guard, stable AIDL V1
     * and the interface hash of the stock vendor.mediatek.tv.mtkvsscapture-V1-ndk.so (the same on X50 / TITAN v1.3.38,
     * RS30 v1.2.27, G0169 / G0170 v1.1.66, G0171 v1.2.11, MIRA v1.3.1; codes in
     * vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv).
     */
    MTK_VSS("vendor.mediatek.tv.mtkvsscapture.IMtkVssCapture");

    /** The guard of {@link #MTK_VSS}: version 1, the stock V1 hash on every firmware. */
    private static final AidlTransport.Guard VSS_GUARD =
            new AidlTransport.Guard(1, new HashRule("54aac0d19bbd5023d286347396c1febb6b404864"));

    final String descriptor;

    GmpfIface(String d) {
        descriptor = d;
    }

    @Override public String descriptor() { return descriptor; }

    /** MTK_VSS answers to its own guard, every gmpf interface to the model's (Gmpf: GmpfModel.VERSION, its hash rule). */
    @Override public AidlTransport.Guard guard() { return this == MTK_VSS ? VSS_GUARD : null; }
}

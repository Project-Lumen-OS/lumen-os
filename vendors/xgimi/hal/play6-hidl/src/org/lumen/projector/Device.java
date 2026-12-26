// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.system.UnitModel;

/**
 * Device identity and capabilities of the Play 6 build of org.lumen.projector.
 *
 * {@link #isPlay6()} guards every Lumen module of this app that talks to the vendor HAL: all three
 * properties must say Play 6 (the vendor's model property G0058 from the bootloader, ro.board.platform
 * mt5889 from the vendor, ro.lumen.device play6 from our own image). If this APK ever ran on another
 * projector (rule S1 broken, plan 2.1), Play6Modules starts nothing and the Hal facade stays closed. The
 * stock boot handshake (org.lumen.play6.BootHandshake) is not covered by this guard and may not
 * change (check K). Any thread; the properties are read once.
 */
public final class Device {
    private static final String TAG = "LumenHal";
    static final String MODEL = "G0058";
    static final String PLATFORM = "mt5889";
    static final String LUMEN_DEVICE = "play6";

    private static volatile Boolean sPlay6;

    private Device() {}

    /** True on the Play 6 with a Lumen Play 6 image (all three properties). */
    public static boolean isPlay6() {
        Boolean v = sPlay6;
        if (v == null) {
            String model = UnitModel.code();
            String platform = prop("ro.board.platform");
            String lumen = prop("ro.lumen.device");
            v = MODEL.equals(model) && PLATFORM.equals(platform) && LUMEN_DEVICE.equals(lumen);
            if (!v) Log.w(TAG, "not a Play 6 (modelname=" + model + " platform=" + platform + " lumen=" + lumen + ")");
            sPlay6 = v;
        }
        return v;
    }

    /**
     * The G0058 has an internal battery (G58 feature_2.xml support_battery=true, plan 3.4); Diagnostics
     * cross-checks it against support_battery of IGmpf 404 getAllFeatureList.
     */
    public static boolean hasBattery() {
        return isPlay6();
    }

    /** A Play 6 test build (ro.lumen.version play6-t...): Diagnostics, the probe and the test hooks exist only here. */
    public static boolean isTestBuild() {
        return prop("ro.lumen.version").startsWith("play6-t");
    }

    /**
     * Eye protection can be offered: while the image's NUI fifo reader is up (lumen_nui_fifo, sys.lumen.nui_fifo=ready;
     * stock parity 2026-10-21). The stock Play 6 supports it (stock analysis 4), IGmpf 152
     * is sent only with that reader, and on the Play 6 nothing unsupported is shown, not even disabled: without
     * the reader the menu builds no Eye protection tile or page.
     */
    public static boolean hasEyeProtection() {
        return Family.nuiReaderReady();
    }

    private static String prop(String name) {
        try {
            return SystemProperties.get(name, "").trim();
        } catch (Throwable t) {
            return "";
        }
    }
}

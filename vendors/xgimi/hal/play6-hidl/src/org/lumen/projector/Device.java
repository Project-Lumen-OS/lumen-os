// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemProperties;
import android.util.Log;

import org.lumen.about.XgimiFacts;
import org.lumen.menu.StockFeature;
import org.lumen.system.UnitModel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Device identity and capabilities of the Play 6 build of org.lumen.projector.
 *
 * {@link #isPlay6()} guards every Lumen module of this app that talks to the vendor HAL: the vendor
 * (ro.board.platform mt5889) and our own image (ro.lumen.device play6) must say Play 6, and the model code of
 * the bootloader must be one of those that the image is for (ro.lumen.models). If this APK ever ran on another
 * projector (the package belongs to this image alone), Play6Modules starts nothing and the Hal facade stays closed. The
 * stock boot handshake (org.lumen.play6.BootHandshake) is not covered by this guard and may not
 * change. Any thread; the properties are read once.
 */
public final class Device {
    private static final String TAG = "LumenHal";
    static final String PLATFORM = "mt5889";
    static final String LUMEN_DEVICE = "play6";

    private static volatile Boolean sPlay6, sBattery;

    private Device() {}

    /** True on a Play 6 of any code with a Lumen image for it. */
    public static boolean isPlay6() {
        Boolean v = sPlay6;
        if (v == null) {
            String model = UnitModel.code();
            String platform = prop("ro.board.platform");
            String lumen = prop("ro.lumen.device");
            v = !model.isEmpty() && Arrays.asList(prop("ro.lumen.models").split(" ")).contains(model) && PLATFORM.equals(platform) && LUMEN_DEVICE.equals(lumen);
            if (!v) Log.w(TAG, "not a Play 6 (modelname=" + model + " platform=" + platform + " lumen=" + lumen + ")");
            sPlay6 = v;
        }
        return v;
    }

    /**
     * Whether this projector has an internal battery, as its stock decides it: support_battery in the feature list of
     * its model code. The Play 6 has the line, the Play 6e has none. A list that cannot be read counts as one with a
     * battery. Diagnostics cross-checks it against support_battery of IGmpf 404 getAllFeatureList. Read once.
     */
    public static boolean hasBattery() {
        if (!isPlay6()) return false;
        Boolean v = sBattery;
        if (v == null) sBattery = v = battery(features());
        return v;
    }

    static boolean battery(String features) {
        return features == null || "true".equals(StockFeature.value(features, "support_battery", "false").trim());
    }

    private static String features() {
        try {
            return new String(Files.readAllBytes(Path.of(XgimiFacts.CONFIG_ROOT, UnitModel.code(), "feature/feature_2.xml")), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "no feature list: " + e);
            return null;
        }
    }

    /** A Play 6 test build (ro.lumen.version play6-t...): Diagnostics, the probe and the test hooks exist only here. */
    public static boolean isTestBuild() {
        return prop("ro.lumen.version").startsWith("play6-t");
    }

    /**
     * Eye protection can be offered: while the image's NUI fifo reader is up (lumen_nui_fifo, sys.lumen.nui_fifo=ready).
     * The stock Play 6 supports it, IGmpf 152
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

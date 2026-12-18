// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.os.SystemProperties;

/**
 * "Install Lumen OS on this projector", the first row of the language step on every model (was the HB layer
 * apps/LumenSetup until 2026-11-18). Shown only while Lumen OS runs as a DSU try on the stock system
 * (ro.gsid.image_running=1), the kill switch ro.lumen.dsu_install=0 is not set and the image carries the installer
 * org.lumen.dsuinstall (apps/live-installer). Its texts come from that app, so they are translated in one place.
 */
public final class InstallOffer {
    private InstallOffer() {}

    public static final String PKG = "org.lumen.dsuinstall";
    public static final String ACTION = "org.lumen.dsuinstall.action.INSTALL";

    /** The prop gate alone (host tests): a try is running and the kill switch is not set. */
    public static boolean gate(String imageRunning, String killSwitch) {
        return "1".equals(imageRunning) && !"0".equals(killSwitch);
    }

    public static boolean available(Context c) {
        if (!gate(SystemProperties.get("ro.gsid.image_running", ""), SystemProperties.get("ro.lumen.dsu_install", ""))) {
            return false;
        }
        try {
            return c.getPackageManager().resolveActivity(intent(), 0) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static Intent intent() {
        return new Intent(ACTION).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    public static String text(Context c, String name, String fallback) {
        try {
            Resources r = c.getPackageManager().getResourcesForApplication(PKG);
            int id = r.getIdentifier(name, "string", PKG);
            return id != 0 ? r.getString(id) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }
}

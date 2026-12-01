// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.content.Intent;
import android.os.SystemProperties;

/**
 * Lumen OS running as a DSU try on the stock system (ro.gsid.image_running=1): no update work at all (an OTA would
 * target the stock slots); the updater screen checks for a newer version (LiveScreen) and offers "Install Lumen OS
 * permanently" (the app org.lumen.dsuinstall, apps/LumenDsuInstall) when that app is in the image and the kill switch
 * ro.lumen.dsu_install=0 is not set. Inert on every normal boot.
 */
public final class Dsu {
    private Dsu() {}

    static final String ACTION = "org.lumen.dsuinstall.action.INSTALL", PKG = "org.lumen.dsuinstall";

    public static boolean running() { return "1".equals(SystemProperties.get("ro.gsid.image_running", "")); }

    /** the install screen can be opened: the app is in the image and the kill switch is not set */
    public static boolean installer(Context c) {
        if ("0".equals(SystemProperties.get("ro.lumen.dsu_install", ""))) return false;
        try {
            return c.getPackageManager().resolveActivity(intent(), 0) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** true when the install screen was opened */
    public static boolean openInstaller(Context c) {
        if (!installer(c)) return false;
        try {
            c.startActivity(intent());
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Intent intent() { return new Intent(ACTION).setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }
}

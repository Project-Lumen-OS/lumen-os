// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemProperties;

/**
 * The home-screen offer of an image without a Setup / Updater hook (the X50: its Setup is the Z9X base APK, signed
 * with the base's platform key, and it has no updater). The launcher entry {@code .Offer} (an alias of
 * InstallActivity, disabled in the manifest) is switched on at boot only while Lumen OS runs as a DSU try
 * (ro.gsid.image_running=1) and the kill switch ro.lumen.dsu_install is not 0; on every other boot it is switched
 * off again. A real install wipes /data, so the installed system starts with the manifest default: off. It never becomes
 * a try, a try has a /data of its own, so this receiver switches itself off there and the app is not started at every boot.
 */
public final class OfferReceiver extends BroadcastReceiver {
    private static boolean trial() { return "1".equals(SystemProperties.get("ro.gsid.image_running", "")); }

    public static boolean offered() {
        return trial() && !"0".equals(SystemProperties.get("ro.lumen.dsu_install", ""));
    }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a)) return;
        PackageManager pm = c.getPackageManager();
        set(pm, new ComponentName(c, "org.lumen.dsuinstall.Offer"), offered());
        if (!trial()) set(pm, new ComponentName(c, OfferReceiver.class), false);
    }

    static void set(PackageManager pm, ComponentName n, boolean on) {
        int want = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (pm.getComponentEnabledSetting(n) != want) pm.setComponentEnabledSetting(n, want, PackageManager.DONT_KILL_APP);
    }
}

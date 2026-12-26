// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemProperties;

/** Small system helpers: package presence, image props. */
public final class Sys {
    public static final String PKG_GMS = "com.google.android.gms";
    public static final String PKG_SETUPWRAITH = "com.google.android.tungsten.setupwraith";
    public static final String PKG_TVSETTINGS = "com.android.tv.settings";

    public static final ComponentName SETUPWRAITH_MAIN =
            new ComponentName(PKG_SETUPWRAITH, "com.google.android.tungsten.setupwraith.MainActivity");

    private Sys() {}

    /** Installed at all (also when disabled: the inactive launcher set is disabled at package level). */
    public static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg,
                    PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Installed and enabled (package level). */
    public static boolean enabled(Context c, String pkg) {
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
            return ai.enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static String prop(String key, String def) {
        try {
            String v = SystemProperties.get(key, def);
            return v == null || v.isEmpty() ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    /** userdebug/eng build (Build.TYPE is public; ro.debuggable may be unreadable by SELinux). */
    public static boolean debuggable() {
        return "1".equals(prop("ro.debuggable", "0"))
                || "userdebug".equals(android.os.Build.TYPE) || "eng".equals(android.os.Build.TYPE);
    }

    /** Lumen OS version for the footer. */
    public static String osVersion() { return prop("ro.lumen.version", "1.0"); }
}

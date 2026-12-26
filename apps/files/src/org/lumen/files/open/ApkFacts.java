// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.File;

/** What the file of an app says of itself: its name, package and version, and whether that app is on the projector already. */
public final class ApkFacts {
    private static final String TAG = "LumenFiles";

    public final String label, pkg, version;
    public final boolean installed;

    private ApkFacts(String label, String pkg, String version, boolean installed) {
        this.label = label;
        this.pkg = pkg;
        this.version = version;
        this.installed = installed;
    }

    /** Null for a file that Android cannot read as an app. */
    public static ApkFacts read(PackageManager pm, File apk) {
        try {
            PackageInfo p = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (p == null || p.applicationInfo == null) {
                Log.i(TAG, "not an APK Android can read: " + apk);
                return null;
            }
            ApplicationInfo a = p.applicationInfo;
            a.sourceDir = a.publicSourceDir = apk.getAbsolutePath();       // its label is read out of the file
            CharSequence l = a.loadLabel(pm);
            return new ApkFacts(l == null || l.length() == 0 ? p.packageName : l.toString(), p.packageName, p.versionName == null ? "" : p.versionName, there(pm, p.packageName));
        } catch (Throwable t) {
            Log.w(TAG, "read " + apk + ": " + t);
            return null;
        }
    }

    private static boolean there(PackageManager pm, String pkg) {
        try {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}

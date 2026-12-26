// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * The two home screens of a projector and the one that the user chose. The projector app switches them (its LauncherSwitcher), Lumen
 * Setup and Lumen Home ask for it; what they call a home screen between them is {@link #id}.
 */
public enum HomeApp {
    LUMEN("z9x", "org.lumen.home"),
    /** Android TV's own, there with the Google add-on. */
    CLASSIC("classic", "com.google.android.tvlauncher");

    /** Settings.Secure: the choice of the user, an {@link #id}. The name is older than Lumen OS and stays for the installed systems. */
    public static final String SETTING = "z9x_launcher";

    public final String id, pkg;

    HomeApp(String id, String pkg) {
        this.id = id;
        this.pkg = pkg;
    }

    /** Null for a word that names none. */
    public static HomeApp of(String id) {
        for (HomeApp h : values()) if (h.id.equals(id)) return h;
        return null;
    }

    /** The one that is this app, null for any other app. */
    public static HomeApp ofPackage(String pkg) {
        for (HomeApp h : values()) if (h.pkg.equals(pkg)) return h;
        return null;
    }

    /** In the image, turned off or not: the one that is not in use is off. */
    public boolean installed(Context c) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Both are there, so there is something to choose. */
    public static boolean choice(Context c) { return LUMEN.installed(c) && CLASSIC.installed(c); }

    /** The one for who has not chosen: Lumen Home, else what is there, else null. */
    public static HomeApp first(Context c) {
        for (HomeApp h : values()) if (h.installed(c)) return h;
        return null;
    }

    /** What the user chose, null while nobody has or when Android does not say it. */
    public static HomeApp chosen(Context c) {
        try {
            return of(Settings.Secure.getString(c.getContentResolver(), SETTING));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Writes the choice down, null takes it back. */
    public static void choose(Context c, HomeApp h) { Settings.Secure.putString(c.getContentResolver(), SETTING, h == null ? null : h.id); }
}

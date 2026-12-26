// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * The first setup of Lumen OS (apps/setup) and its end. Its one activity is the home screen until it turns itself off; the flags that
 * {@link FirstSetup} reads are written here and nowhere else. Any thread.
 */
public final class SetupWizard {
    /** HOME priority 10, no SETUP_WIZARD category. */
    public static final ComponentName ACTIVITY = new ComponentName("org.lumen.setup", "org.lumen.setup.SetupActivity");

    /** Turned off or not, and before the unlock too: a locked user's lookup finds no activity that is not direct boot aware. */
    private static final int MATCH_ANY = PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
            | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

    private SetupWizard() {}

    /** It is in the image and has not turned itself off. When Android cannot say it, the setup is left to it: true. */
    public static boolean on(Context c) {
        PackageManager pm = c.getPackageManager();
        try {
            ActivityInfo a = pm.getActivityInfo(ACTIVITY, MATCH_ANY);
            int set = pm.getComponentEnabledSetting(ACTIVITY);
            if (set != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return set == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            return a.enabled && a.applicationInfo != null && a.applicationInfo.enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Turns the wizard off for good, but never before the setup is over. True: it is off. */
    public static boolean off(Context c) {
        if (!FirstSetup.done(c)) return false;
        try {
            c.getPackageManager().setComponentEnabledSetting(ACTIVITY, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (RuntimeException e) {
            return false;
        }
        return !on(c);
    }

    /**
     * Writes that the setup is over, what of it is not written yet, and reads it back: Android keeps HOME and the app keys blocked without
     * the first flag, {@link FirstSetup} waits for the other two. False: it is not over, and nothing may go on as if it were.
     */
    public static boolean end(Context c) {
        try {
            ContentResolver cr = c.getContentResolver();
            if (!device(cr)) Settings.Global.putInt(cr, Settings.Global.DEVICE_PROVISIONED, 1);
            for (String flag : new String[] {Settings.Secure.TV_USER_SETUP_COMPLETE, Settings.Secure.USER_SETUP_COMPLETE}) {
                if (Settings.Secure.getInt(cr, flag, 0) != 1) Settings.Secure.putInt(cr, flag, 1);
            }
            return device(cr) && FirstSetup.done(c);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean device(ContentResolver cr) { return Settings.Global.getInt(cr, Settings.Global.DEVICE_PROVISIONED, 0) == 1; }
}

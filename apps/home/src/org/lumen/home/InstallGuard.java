// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.app.Activity;
import android.content.Intent;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.system.FinalInstall;

/**
 * While the final install of Lumen OS writes ({@link FinalInstall}), the remote must not leave the installer's screen by
 * accident. The installer locks its screen (lock task mode), so Home normally never comes to the front then. If it does
 * anyway, Home takes no key and hands the screen straight back to the installer's progress (at most once a second), so
 * nothing on Home can be opened over or instead of it.
 */
public final class InstallGuard {
    /** The installer's own entry (exported, InstallActivity): it shows the running install on its locked screen. */
    static final String INSTALLER = "org.lumen.dsuinstall";
    static final String ACTION_INSTALL = "org.lumen.dsuinstall.action.INSTALL";
    static final long BACK_GAP_MS = 1000;
    /** App.TAG (not referenced: the host test compiles this class alone). */
    private static final String TAG = "LumenHome";

    private static long sLastBack = -1;

    private InstallGuard() {}

    /** The final install writes right now. Any thread, cheap (two property reads); false when unreadable. */
    public static boolean active() {
        try {
            return FinalInstall.writes(k -> SystemProperties.get(k, ""));
        } catch (Throwable t) {
            return false;
        }
    }

    /** At most one hand-back per {@link #BACK_GAP_MS} (a key's DOWN, repeats and UP, onResume right after). */
    static boolean mayHandBack(long now, long last) {
        return last < 0 || now - last >= BACK_GAP_MS;
    }

    static Intent installerIntent() {
        return new Intent(ACTION_INSTALL).setPackage(INSTALLER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Main thread: Home came to the front or got a key while the install writes. */
    public static void handBack(Activity a) {
        long now = SystemClock.uptimeMillis();
        if (!mayHandBack(now, sLastBack)) return;
        sLastBack = now;
        try {
            Log.i(TAG, "installing Lumen OS: back to the installer");
            a.startActivity(installerIntent());
        } catch (Throwable t) {
            Log.w(TAG, "installer: " + t);
        }
    }
}

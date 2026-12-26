// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.SystemProperties;
import android.util.Log;

/**
 * The final install on a screen of its own in lock task mode (2026-11-11). The manifest gives it its own task
 * and android:lockTaskMode="always", which Android honours for privileged apps only (this APK is in
 * /system/priv-app): the system locks the task as soon as this screen starts, with no device owner, no allow-list
 * and no confirm dialog. While it is locked the system itself refuses Home, the recent apps and every other app;
 * Back and the other keys are eaten by InstallActivity's key rule (InstallLock.eats), the global keys by the Z9X
 * projector app and Lumen Home (their own check of the writing state). The error screen ends the lock (unlock in
 * showFailed); the success screen keeps it, its only way on is Restart. Started only by InstallActivity
 * (toWriteScreen), never exported.
 */
public final class WriteActivity extends InstallActivity {
    @Override void first() {
        String st = SystemProperties.get(P + "state", "");
        if (InstallLock.WRITING.equals(st)) showProgress();
        else if (InstallLock.DONE.equals(st)) showDone();
        else if (st.startsWith("failed") || "blocked".equals(st)) showFailed("failed_stock_safe".equals(st) || "blocked".equals(st));
        else {
            // nothing of an install to show (a late start): never a locked screen without a way out
            unlock();
            finish();
        }
    }

    /** Started again while it shows (singleTask): the screen it shows stays. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        ActivityManager am = getSystemService(ActivityManager.class);
        Log.i(TAG, "install screen " + screen + ", lock task mode " + (am == null ? -1 : am.getLockTaskModeState())
                + " (1 = locked)");
    }
}

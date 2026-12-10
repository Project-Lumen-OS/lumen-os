// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;

/**
 * PackageInstaller results of Lumen Store's sessions. A session that would need the user's confirmation is never shown
 * (the Store installs silently or not at all): it counts as failed.
 */
public final class InstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String pkg = i.getStringExtra(Installer.EXTRA_PKG), op = i.getStringExtra(Installer.EXTRA_OP);
        int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Log.i(Installer.TAG, op + " " + pkg + ": status " + st + (msg != null ? " " + msg : ""));
        Engine.get(c).onSessionResult(pkg, op, st == PackageInstaller.STATUS_SUCCESS);
    }
}

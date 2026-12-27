// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * PackageInstaller sessions of Lumen Store (from the earlier Store app): one verified APK per session, silent
 * (INSTALL_PACKAGES), the result back through InstallReceiver. Removal the same way
 * (DELETE_PACKAGES).
 */
final class Installer {
    static final String TAG = "LumenStore";
    static final String ACTION = "org.lumen.store.INSTALL_RESULT";
    static final String EXTRA_PKG = "pkg", EXTRA_OP = "op";
    static final String OP_INSTALL = "install", OP_REMOVE = "remove", OP_STAGE = "stage";

    private Installer() {}

    static void install(Context c, String pkg, File apk) throws IOException {
        commit(c, pkg, apk, false);
    }

    /**
     * Lumen Core (kind core): the update of a persistent system app. Android 14 takes it only as a staged install
     * (InstallPackageHelper: "Persistent apps are not updateable" without INSTALL_STAGED), checked now and applied at
     * the next restart; the Store must be the image's whitelisted staged installer (platform/image/etc/sysconfig-nogms.xml).
     * The image's watchdog (lumen_core_watch) takes the update back when it does not come up healthy.
     */
    static void stage(Context c, String pkg, File apk) throws IOException {
        commit(c, pkg, apk, true);
    }

    private static void commit(Context c, String pkg, File apk, boolean staged) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(pkg);
        sp.setSize(apk.length());
        sp.setInstallReason(PackageManager.INSTALL_REASON_USER);
        sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        sp.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE);
        sp.setApplicationEnabledSettingPersistent();          // else an update switches on again what the user has switched off
        if (staged) sp.setStaged();
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                in.transferTo(out);
                s.fsync(out);
            }
            s.commit(sender(c, pkg, staged ? OP_STAGE : OP_INSTALL, id));
        } catch (IOException | RuntimeException e) {
            try {
                pi.abandonSession(id);
            } catch (RuntimeException ignored) {
                // gone already
            }
            throw e;
        }
        Log.i(TAG, (staged ? "staged" : "install") + " session " + id + " committed for " + pkg);
    }

    static void uninstall(Context c, String pkg) {
        c.getPackageManager().getPackageInstaller().uninstall(pkg, sender(c, pkg, OP_REMOVE, pkg.hashCode()));
    }

    private static IntentSender sender(Context c, String pkg, String op, int code) {
        Intent i = new Intent(ACTION).setClass(c, InstallReceiver.class).putExtra(EXTRA_PKG, pkg).putExtra(EXTRA_OP, op);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE)
                .getIntentSender();
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import android.os.PowerManager;

import java.io.File;

/**
 * Parity probe stand-in: the files folder is the probe's temp folder, getSystemService(PowerManager) gives the
 * probe's thermal state (null when THERMAL &lt; 0), the sticky battery broadcast is BATTERY (null = none), and no
 * content resolver (org.lumen.privacy.NoContact reads its setting through one; Http asks it only once the app set its
 * context, which no probe does, and a setting it cannot read counts as No contact on).
 */
public class Context {
    public static File DIR = new File(".");
    public static int THERMAL = -1;
    public static Intent BATTERY;

    public Context createDeviceProtectedStorageContext() { return this; }
    public File getNoBackupFilesDir() { return DIR; }
    public File getFilesDir() { return DIR; }
    public android.content.ContentResolver getContentResolver() { return null; }

    @SuppressWarnings("unchecked")
    public <T> T getSystemService(Class<T> c) {
        if (c == PowerManager.class && THERMAL >= 0) return (T) new PowerManager(THERMAL);
        return null;
    }

    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) {
        return f != null && Intent.ACTION_BATTERY_CHANGED.equals(f.action) ? BATTERY : null;
    }

    /** No projector app here: lumen-system ProjectorApp finds nobody to ask. */
    public android.content.pm.PackageManager getPackageManager() { return null; }
    public int checkSelfPermission(String permission) { return -1; }
    public void sendBroadcast(Intent i) {}
    public void sendBroadcast(Intent i, String perm) {}
    public String getString(int id) { return "#" + id; }
}

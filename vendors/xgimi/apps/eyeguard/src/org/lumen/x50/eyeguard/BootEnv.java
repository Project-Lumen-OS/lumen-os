// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.UserManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;

/** {@link Handshake.Env} on the X50: the shared {@link Gmpf}, system properties, device protected storage. */
final class BootEnv implements Handshake.Env {
    private static final String TAG = "LumenBoot";

    private final Context app;
    private final Gmpf gmpf;
    private final SharedPreferences sp;

    BootEnv(Context app, Gmpf gmpf) {
        this.app = app;
        this.gmpf = gmpf;
        this.sp = app.createDeviceProtectedStorageContext().getSharedPreferences("boot", Context.MODE_PRIVATE);
    }

    @Override public boolean connect() { return gmpf.connect(); }

    @Override public boolean refused() { return gmpf.refused(); }

    @Override public boolean bootanimRunning() {
        return "running".equals(SystemProperties.get("init.svc.bootanim", ""));
    }

    @Override public boolean userUnlocked() {
        UserManager um = app.getSystemService(UserManager.class);
        return um == null || um.isUserUnlocked();
    }

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public void sleep(long ms) { SystemClock.sleep(ms); }

    @Override public String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String s = r.readLine();
            return s == null || s.trim().isEmpty() ? null : s.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override public String stored(String key) { return sp.getString(key, null); }

    @Override public void store(String key, String value) { sp.edit().putString(key, value).commit(); }

    @Override public String vendorPid() { return SystemProperties.get("init.svc_debug_pid.xgimi_middle", ""); }

    @Override public void log(String msg) {
        Log.i(TAG, "[" + SystemClock.elapsedRealtime() / 1000.0 + " s] " + msg);
    }

    @Override public int bootAnimState() throws Exception { return gmpf.bootAnimState(); }

    @Override public void bootAnimRunning() throws Exception { gmpf.bootAnimRunning(); }

    @Override public void systemUiReady() throws Exception { gmpf.systemUiReady(); }

    @Override public boolean bootCompletedEarly() throws Exception { return gmpf.bootCompletedEarly(); }

    @Override public void bootAnimStopped() throws Exception { gmpf.bootAnimStopped(); }

    @Override public boolean bootCompletedLate() throws Exception { return gmpf.bootCompletedLate(); }
}

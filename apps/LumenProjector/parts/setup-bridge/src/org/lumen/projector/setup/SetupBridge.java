// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import org.lumen.privacy.StatisticsConsent;
import org.lumen.projector.CallProvider;
import org.lumen.projector.home.LauncherSwitcher;
import org.lumen.stats.Ping;
import org.lumen.stats.StatsJob;
import org.lumen.system.HomeApp;

import java.util.List;

/**
 * Lumen OS 1.0 SetupBridge (setup/bridge_api.md): Lumen Setup (org.lumen.setup) and Lumen Home
 * ask the persistent projector app to do hardware work. This app stays the only one that talks to the
 * HAL and to Bluetooth bonding; every existing gate and whitelist stays where it is (the family's HAL gates and
 * call list, RemotePairing).
 *
 * <b>Transport</b>: authority {@value #AUTHORITY}, exported, permission {@value #PERMISSION}
 * (signature, defined here); only {@link #call} is used and it checks the permission itself (the
 * framework enforces a provider's permission only for query / insert / update / delete). The reply always
 * has {@code ok}; on failure {@code err} = not_ready | busy | feature_off | unsupported | denied.
 * The hardware methods are the subclass of the adapter ({@code hardware}): it runs them on its own threads, user actions on
 * the main thread (as from a key), while the binder thread waits briefly. Log: one line per call, the subclass's tag,
 * {@code <caller> <method> -> <ok|err> <ms>} (the 1-2 Hz state polls only when they fail).
 *
 * <b>Methods</b>: ping, remote_state, hal_state, af_run, kst_auto, kst_fit, kst_manual, focus_manual,
 * toggles_get, toggle_set, set_device_name, set_launcher, feature, stats, setup_over. Deliberately NOT offered: any generic
 * HAL code / transact, calibration, factory or gyro calls, manual focus motor runs from another
 * process (manual focus stays inside ManualFocusWindow with its watchdog), Bluetooth bond / unbond.
 */
public abstract class SetupBridge extends CallProvider {
    public static final String AUTHORITY = "org.lumen.projector.setupbridge";
    public static final String PERMISSION = "org.lumen.projector.permission.SETUP_BRIDGE";
    public static final int API_VERSION = 1;

    /** The home screen changes with an answer of Android's role service; Lumen Setup waits a little longer than this. */
    private static final long LAUNCHER_WAIT_MS = 5_500;

    private final String tag;

    protected SetupBridge(String tag) {
        this.tag = tag;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null) return null;
        if (ctx.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("needs " + PERMISSION);
        }
        final long t0 = SystemClock.uptimeMillis();
        String caller;
        try {
            caller = getCallingPackage();
        } catch (Throwable t) {
            caller = "?";
        }
        Bundle r;
        try {
            r = dispatch(ctx.getApplicationContext(), method == null ? "" : method, arg, extras == null ? new Bundle() : extras);
        } catch (Throwable t) {
            Log.w(tag, caller + " " + method + ": " + t);
            r = err("not_ready");
        }
        boolean ok = r.getBoolean("ok", false);
        boolean poll = "hal_state".equals(method) || "remote_state".equals(method) || "ping".equals(method);
        if (!poll || !ok) {
            Log.i(tag, caller + " " + method + " -> " + (ok ? "ok" : r.getString("err", "?")) + " "
                    + (SystemClock.uptimeMillis() - t0));
        }
        return r;
    }

    private Bundle dispatch(Context app, String method, String arg, Bundle x) throws Exception {
        Bundle r = hardware(app, method, arg, x);
        if (r != null) return r;
        return switch (method) {
            case "ping" -> ping(app);
            case "set_device_name" -> setDeviceName(app, x.getString("name"));
            case "set_launcher" -> {
                HomeApp target = HomeApp.of(x.getString("target"));
                yield target == null ? err("denied") : LauncherSwitcher.applySync(app, target, "setup bridge", LAUNCHER_WAIT_MS);
            }
            case "feature" -> {
                Bundle b = ok();
                b.putBoolean("enabled", false);                            // none of those that the first setup may ask for ("alice") is there yet
                yield b;
            }
            case "stats" -> statistics(app);
            // nothing is sent before that, and the job of this start has run already
            case "setup_over" -> {
                StatsJob.schedule(app);
                yield ok();
            }
            default -> err("unsupported");
        };
    }

    private Bundle ping(Context app) {
        Bundle b = ok();
        b.putInt("version", API_VERSION);
        b.putBoolean("picture", placesPicture());
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            b.putString("projectorVersion", pi.versionName);
            b.putLong("projectorVersionCode", pi.getLongVersionCode());
        } catch (PackageManager.NameNotFoundException e) {
            // this app is always installed
        }
        return b;
    }

    /** Lumen can put the picture in its place here: autofocus and keystone, the step "Picture" of the setup. False hides that step. */
    protected boolean placesPicture() { return true; }

    /**
     * The family's methods (remote_state, hal_state, af_run, kst_auto, kst_fit, kst_manual, focus_manual, toggles_get,
     * toggle_set): the reply, or null for a method this family leaves to the shared part.
     */
    protected abstract Bundle hardware(Context app, String method, String arg, Bundle x) throws Exception;

    /**
     * Settings.Global device_name (read by Chromecast built-in and the framework; LumenAirPlay 1.0 follows it
     * through a ContentObserver unless the user saved an AirPlay-only name) and the Bluetooth adapter name
     * (BLUETOOTH_CONNECT, held). 1..32 printable characters after trimming.
     */
    private Bundle setDeviceName(Context app, String raw) {
        if (raw == null) return err("denied");
        String n = raw.replaceAll("[\\p{Cntrl}]", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty() || n.length() > 32) return err("denied");
        try {
            if (!Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, n)) return err("not_ready");
        } catch (Throwable t) {
            Log.w(tag, "device_name: " + t);
            return err("not_ready");
        }
        try {
            BluetoothManager bm = app.getSystemService(BluetoothManager.class);
            BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a != null && a.isEnabled()) a.setName(n);
        } catch (Throwable t) {
            Log.w(tag, "bluetooth name: " + t);       // device_name is set; BT follows at its next start
        }
        Log.i(tag, "device name set (" + n.length() + " chars)");
        return ok();
    }

    /**
     * The question of the setup: {@code on}, what it shows, and {@code available}, false where this app may never send and an answer would change
     * nothing. Lumen Setup stores the answer itself.
     */
    private static Bundle statistics(Context app) {
        List<String> apps = StatisticsConsent.apps();
        Bundle b = ok();
        b.putBoolean("available", Ping.configured() && apps != null && apps.contains(app.getPackageName()));
        b.putBoolean("on", StatisticsConsent.offered(app));
        return b;
    }

    // ------------------------------------------------------------------ replies

    protected static Bundle ok() {
        Bundle b = new Bundle();
        b.putBoolean("ok", true);
        return b;
    }

    protected static Bundle err(String e) {
        Bundle b = new Bundle();
        b.putBoolean("ok", false);
        b.putString("err", e);
        return b;
    }
}

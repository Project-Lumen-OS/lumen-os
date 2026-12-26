// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.proj;

import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.system.ProjectorApp;

/**
 * Lumen Home's only links to the projector app ({@link ProjectorApp}) and org.lumen.updater. Every call is an explicit,
 * signature-permission protected broadcast or provider call; Lumen Home itself never talks to any HAL
 * (all hardware work, its whitelists and safety gates stay inside the projector).
 *
 * Contracts (8.1, 15):
 *  - org.lumen.projector.action.SHOW_PANEL (perm SHOW_PANEL): the quick menu. What a projector has is in its menu alone, so Home
 *    names no row or page of it.
 *  - org.lumen.projector.action.SET_LAUNCHER (perm SET_LAUNCHER): extra "mode" (and "target") = z9x | classic.
 *  - content://org.lumen.updater/state (perm org.lumen.updater.permission.OTA_STATE): call("state"), field "state".
 *  - Optional: content://org.lumen.projector.device (read only, no permission), only on a projector with a battery of its own.
 *    call("battery") -> {level int 0..100 (-1 while present is false), adapter, charging, full, present, eco}; notifyChange on
 *    content://org.lumen.projector.device/battery at every change. Used only when the authority belongs to an app of the
 *    image (any app could declare it); without it Home looks it up once and changes nothing.
 */
public final class ProjectorBridge {
    private ProjectorBridge() {}

    public static final String UPDATER = "org.lumen.updater";
    private static final Uri UPDATER_URI = Uri.parse("content://org.lumen.updater/state");

    /** Opens the quick menu of the projector, or for "miracast" the page of the screen mirroring. */
    public static void showPanel(Context c, String target) {
        if ("miracast".equals(target)) {
            try {
                c.startActivity(new Intent("org.lumen.miracast.SETTINGS").setPackage("org.lumen.miracast")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Log.w(App.TAG, "screen mirroring settings: " + e);
            }
            return;
        }
        if (!ProjectorApp.show(c, null)) Log.w(App.TAG, "quick menu: nobody answers");
    }

    public static void setLauncher(Context c, String mode) {
        boolean sent = ProjectorApp.send(c, new Intent(ProjectorApp.SET_LAUNCHER).putExtra("mode", mode).putExtra("target", mode));
        Log.i(App.TAG, "set-launcher mode=" + mode + (sent ? "" : ": nobody answers"));
    }

    public static void openAndroidSettings(Context c) {
        try {
            c.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Log.w(App.TAG, "settings: " + t);
        }
    }

    /**
     * The updater's state and the version it offers, {state, version} (io thread): the update chip of Home's corner
     * (UpdateOffer). null when the updater is missing or refuses (no OTA_STATE permission).
     */
    public static String[] updateState(Context c) {
        try (ContentProviderClient cl = c.getContentResolver().acquireUnstableContentProviderClient(UPDATER_URI)) {
            if (cl == null) return null;
            Bundle b = cl.call("state", null, null);
            if (b == null) return null;
            return new String[] {b.getString("state"), b.getString("version", "")};
        } catch (Throwable t) {
            return null;
        }
    }

    /** The updater says its state changed (a nudge only: Home reads the state again from the provider). */
    public static final String ACTION_UPDATE_STATE = "org.lumen.updater.action.OTA_STATE";

    public static void openUpdater(Context c) {
        try {
            c.startActivity(new Intent("android.settings.SYSTEM_UPDATE_SETTINGS").setPackage(UPDATER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Log.w(App.TAG, "updater: " + t);
        }
    }

    // ------------------------------------------------------------------ device state (optional provider)

    public static final String DEVICE_AUTHORITY = "org.lumen.projector.device";
    /** Notified by the projector app whenever one of the battery values changes. */
    public static final Uri DEVICE_BATTERY_URI = Uri.parse("content://" + DEVICE_AUTHORITY + "/battery");
    private static volatile Boolean sDevice;   // null = not looked up yet

    /** The internal battery as the projector app reports it. Immutable. */
    public static final class Battery {
        public final int level;            // 0..100
        public final boolean adapter;      // the power adapter is in
        public final boolean charging;     // adapter in and not full yet

        Battery(int level, boolean adapter, boolean charging) {
            this.level = level;
            this.adapter = adapter;
            this.charging = charging;
        }
    }

    /**
     * True when an app of the image has the device-state provider. A PackageManager lookup only (no provider start, no
     * "failed to find provider" log), once per process: the provider comes with the image, and the lookup also sees one
     * that waits for the first unlock. A failed lookup is not remembered.
     */
    public static boolean hasDeviceState(Context c) {
        Boolean there = sDevice;
        if (there != null) return there;
        try {
            there = c.getPackageManager().resolveContentProvider(DEVICE_AUTHORITY, PackageManager.MATCH_SYSTEM_ONLY
                    | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE) != null;
            sDevice = there;
            return there;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * The internal battery (io thread). Null without the provider, while it reports none (present false)
     * and on any failure (projector app restarting, an exception, a permission refused): no battery mark.
     */
    public static Battery battery(Context c) {
        if (!hasDeviceState(c)) return null;
        try (ContentProviderClient cl = c.getContentResolver().acquireUnstableContentProviderClient(DEVICE_AUTHORITY)) {
            if (cl == null) return null;
            Bundle b = cl.call("battery", null, null);
            if (b == null || !b.getBoolean("present", false)) return null;
            int level = b.getInt("level", -1);
            if (level < 0) return null;
            return new Battery(Math.min(100, level), b.getBoolean("adapter", false), b.getBoolean("charging", false));
        } catch (Throwable t) {
            return null;
        }
    }
}

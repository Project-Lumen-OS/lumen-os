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

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Lumen Home's only links to the projector app ({@link ProjectorApp}) and org.lumen.updater. Every call is an explicit,
 * signature-permission protected broadcast or provider call; Lumen Home itself never talks to any HAL
 * (all hardware work, its whitelists and safety gates stay inside the projector).
 *
 * Contracts (8.1, 15):
 *  - org.lumen.projector.action.SHOW_PANEL (perm SHOW_PANEL): extra "section" = QuickPanel.SECTION_*,
 *    or extra "action" = autofocus | lamp_standby | sleep_timer; no extra = the quick panel grid.
 *  - org.lumen.projector.action.SET_LAUNCHER (perm SET_LAUNCHER): extra "mode" (and "target") = z9x | classic.
 *  - content://org.lumen.updater/state (perm org.lumen.updater.permission.OTA_STATE): call("state"), field "state".
 *  - Optional: content://org.lumen.projector.device (read only, no permission),
 *    only on projectors whose projector app has it (one with an internal battery or with Projector row
 *    tiles it cannot serve). call("battery") -> {level int 0..100 (-1 while present is false), adapter,
 *    charging, full, present, eco}; notifyChange on content://org.lumen.projector.device/battery at every
 *    change. call("caps") -> {unsupported: String[]} = tile intents of data/InputSource.tiles to hide.
 *    Used only when the authority belongs to an app of the image (any app could declare it);
 *    without it (the Z9X) Home looks it up once and changes nothing.
 */
public final class ProjectorBridge {
    private ProjectorBridge() {}

    public static final String UPDATER = "org.lumen.updater";
    private static final Uri UPDATER_URI = Uri.parse("content://org.lumen.updater/state");

    /** "section:x", "action:x", "settings", "miracast" or "" (the grid). */
    public static void showPanel(Context c, String target) {
        if ("settings".equals(target)) {
            openAndroidSettings(c);
            return;
        }
        if ("miracast".equals(target)) {
            try {
                c.startActivity(new Intent("org.lumen.miracast.SETTINGS").setPackage("org.lumen.miracast")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Log.w(App.TAG, "screen mirroring settings: " + e);
            }
            return;
        }
        Intent i = new Intent(ProjectorApp.SHOW_PANEL);
        if (target != null && target.startsWith("section:")) i.putExtra(ProjectorApp.SECTION, target.substring(8));
        else if (target != null && target.startsWith("action:")) i.putExtra("action", target.substring(7));
        boolean sent = ProjectorApp.send(c, i);
        Log.i(App.TAG, "projector panel " + (target == null || target.isEmpty() ? "grid" : target) + (sent ? "" : ": nobody answers"));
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
     * True when this image has a projector app that opens its menu for Home. False on an image whose projector app has no
     * such menu: Home then offers no tile that nobody would answer.
     */
    public static boolean hasProjectorApp(Context c) {
        return ProjectorApp.answers(c, ProjectorApp.SHOW_PANEL);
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

    /**
     * Tiles of Home's Projector row (shown from Customize) this projector does not support (io thread), by tile
     * intent ("section:eye", ...) as data/InputSource.tiles names them. Empty without the provider and on any failure: every tile.
     */
    public static Set<String> unsupportedTiles(Context c) {
        if (!hasDeviceState(c)) return Collections.emptySet();
        try (ContentProviderClient cl = c.getContentResolver().acquireUnstableContentProviderClient(DEVICE_AUTHORITY)) {
            if (cl == null) return Collections.emptySet();
            Bundle b = cl.call("caps", null, null);
            String[] a = b != null ? b.getStringArray("unsupported") : null;
            if (a == null || a.length == 0) return Collections.emptySet();
            HashSet<String> out = new HashSet<>();
            for (String s : a) if (s != null && !s.isEmpty()) out.add(s);
            return out;
        } catch (Throwable t) {
            return Collections.emptySet();
        }
    }
}

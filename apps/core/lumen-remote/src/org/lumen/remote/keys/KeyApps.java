// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.app.DreamManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.parental.Door;
import org.lumen.parental.ParentalClient;
import org.lumen.projector.R;
import org.lumen.ui.TvFocus;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** The apps that a key and a tile of the quick menu can open: what is installed and launchable, its name and icon, and the launch itself. */
public final class KeyApps {
    /** Lumen Home answers for the child lock, so the main thread does not wait for it. */
    static Executor door = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-keys"));

    private KeyApps() {}

    /** Installed apps with a TV (Leanback) or normal launcher entry, by name in the current language; this app left out. */
    public static List<KeyApp> launchable(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, String> byPkg = new LinkedHashMap<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            try {
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
                for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                    String p = ri.activityInfo.packageName;
                    if (p.equals(c.getPackageName()) || byPkg.containsKey(p)) continue;
                    byPkg.put(p, label(pm, ri.activityInfo));  // the one that launchIntent gives
                }
            } catch (Throwable t) {
                Log.w(KeyBinds.TAG, "apps " + cat + ": " + t);
            }
        }
        List<KeyApp> out = new ArrayList<>();
        for (Map.Entry<String, String> e : byPkg.entrySet()) out.add(new KeyApp(e.getKey(), e.getValue()));
        Collator by = Collator.getInstance(c.getResources().getConfiguration().getLocales().get(0));
        out.sort((a, b) -> by.compare(a.label, b.label));
        return out;
    }

    /** TV launch entry first, then the normal one; null when the app is gone or has none. */
    static Intent launchIntent(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            return i != null ? i : pm.getLaunchIntentForPackage(pkg);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean installed(Context c, String pkg) {
        return pkg != null && launchIntent(c, pkg) != null;
    }

    /** The name that Lumen Home shows: that of the screen which the launch opens. An app without one has its own. */
    public static String label(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            Intent i = launchIntent(c, pkg);
            ComponentName opens = i == null ? null : i.getComponent();
            if (opens != null) return label(pm, pm.getActivityInfo(opens, 0));
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    private static String label(PackageManager pm, ActivityInfo a) {
        CharSequence l = a.loadLabel(pm);
        return l == null ? a.packageName : l.toString().trim();
    }

    public static Drawable icon(Context c, String pkg) {
        try {
            return c.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Starts the app over whatever is in front (a running screen saver ends first), once the child lock lets it; false when there is none to start. */
    public static boolean launch(Context c, String pkg) {
        Intent i = launchIntent(c, pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        door.execute(() -> start(c, pkg, i));
        return true;
    }

    private static void start(Context c, String pkg, Intent i) {
        try {
            Door answer = ParentalClient.door(c, pkg, i);
            Log.i(KeyBinds.TAG, "open " + pkg + ": " + answer);
            if (answer == Door.UNKNOWN) {
                TvFocus.toast(c, R.string.lumen_remote_keys_later, true);
                return;
            }
            endScreensaver(c);
            if (answer == Door.OPEN) c.startActivity(i);                // ASKED: the password screen starts it
        } catch (RuntimeException e) {
            Log.w(KeyBinds.TAG, "open " + pkg + ": " + e);
        }
    }

    /** The launcher's app list, as Android opens it for KEYCODE_ALL_APPS (the home app's ACTION_ALL_APPS). */
    static void allApps(Context c) {
        Intent i = new Intent(Intent.ACTION_ALL_APPS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ResolveInfo home = c.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_SYSTEM_ONLY);
            if (home != null && home.activityInfo != null) i.setPackage(home.activityInfo.packageName);
            endScreensaver(c);
            c.startActivity(i);
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "app list: " + t);
        }
    }

    /** Only a screen saver on a lit screen; a doze dream with the screen off stays. */
    private static void endScreensaver(Context c) {
        try {
            PowerManager pm = c.getSystemService(PowerManager.class);
            if (pm != null && !pm.isInteractive()) return;
            DreamManager dm = c.getSystemService(DreamManager.class);
            if (dm != null && dm.isDreaming()) dm.stopDream();
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "screen saver: " + t);
        }
    }
}

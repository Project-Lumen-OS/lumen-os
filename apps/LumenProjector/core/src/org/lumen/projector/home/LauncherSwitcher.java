// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.Notify;
import org.lumen.system.FirstSetup;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The one launcher switch. Lives here because this app is
 * persistent, platform-signed and always enabled, so switching back works from either launcher.
 *
 * <b>Entry points</b>: the SetupBridge call {@code set_launcher} (synchronous, {ok, holder}),
 * the {@code SET_LAUNCHER} broadcast (Lumen Home Customize; perm SET_LAUNCHER), the quick panel's
 * "Home screen" row and Projector settings; plus {@link #ensure} at boot.
 *
 * <b>Sets</b>:
 * <ul>
 * <li>classic (package level): com.google.android.tvlauncher (+ tvrecommendations, org.lineageos.tvcustomizer
 *     when installed);</li>
 * <li>Lumen Home (component level, NEVER the package: its search must stay for the mic key): every
 *     activity, activity-alias, receiver and service of org.lumen.home except the {@code .search.}
 *     subpackage and components marked {@code <meta-data android:name="org.lumen.keep_in_classic"
 *     android:value="true"/>}. Providers are never touched.</li>
 * </ul>
 * Backdrop is not launcher-linked (0 RAM unless it is the screensaver).
 *
 * <b>Apply</b> (worker "lumen-launcher"): read the choice that is there ({@link HomeChoice}; nothing happens when that fails);
 * write the new one down ({@link HomeApp#choose}); enable the target set (DEFAULT);
 * RoleManager.addRoleHolderAsUser(ROLE_HOME, target); only after the role callback said yes, disable the
 * other set (DISABLED, which also kills it), so HOME never resolves to nothing; optionally start HOME
 * (user-initiated switches outside the first-run setup). A refused role keeps the old state (the setting
 * is put back) and shows a card.
 *
 * <b>ensure()</b> at boot: a no-op until the first setup is over ({@link FirstSetup}: it must never take HOME from
 * the wizard); a missing setting means "undecided" and nothing happens, a wizard that is still on may ask then. With
 * both the wizard has nothing left but to turn itself off ({@link FirstSetupRescue}), and is not waited for; otherwise the role holder and the enabled states are repaired silently (a Play
 * update re-enabling tvlauncher, an image update), never starting HOME.
 *
 * HOME priorities: LumenSetup 10 (priv-app), Lumen Home 3, tvlauncher 2, so the fallback holder is
 * deterministic. Log tag LumenLauncher: {@code apply mode=... role=ok disabled=[...] ms=...}.
 */
public final class LauncherSwitcher {
    private static final String TAG = "LumenLauncher";

    private static final String HOME_PKG = HomeApp.LUMEN.pkg;
    private static final String[] CLASSIC_PKGS = {
            HomeApp.CLASSIC.pkg, "com.google.android.tvrecommendations", "org.lineageos.tvcustomizer"};
    private static final String KEEP_META = "org.lumen.keep_in_classic";
    private static final long ROLE_TIMEOUT_MS = 5_000;
    private static final int MATCH_ALL = PackageManager.MATCH_DISABLED_COMPONENTS
            | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS;

    /** Result of an apply: ok, the ROLE_HOME holder afterwards (may be null), err when !ok. */
    public interface Result { void done(boolean ok, String holder, String err); }

    private static SafeHandler sWorker;
    private static final AtomicBoolean sBusy = new AtomicBoolean();

    private LauncherSwitcher() {}

    private static synchronized SafeHandler worker() {
        if (sWorker == null) sWorker = SafeHandler.newThread("lumen-launcher");
        return sWorker;
    }

    // ================================================================== queries

    static boolean installed(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, MATCH_ALL);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The home screen in charge: the holder of Android's HOME role, else the choice of the user. Null: neither says one of the two. */
    public static HomeApp current(Context ctx) {
        HomeApp h = HomeApp.ofPackage(homeHolder(ctx));
        return h != null ? h : HomeChoice.read(ctx).app();
    }

    static String homeHolder(Context ctx) {
        try {
            RoleManager rm = ctx.getSystemService(RoleManager.class);
            List<String> l = rm == null ? null : rm.getRoleHolders(RoleManager.ROLE_HOME);
            return l == null || l.isEmpty() ? null : l.get(0);
        } catch (Throwable t) {
            Log.w(TAG, "role holders: " + t);
            return null;
        }
    }

    private static boolean packageEnabled(Context ctx, String pkg) {
        try {
            int st = ctx.getPackageManager().getApplicationEnabledSetting(pkg);
            if (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, MATCH_ALL);
                return ai.enabled;
            }
            return st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (Throwable t) {
            return false;
        }
    }

    // ================================================================== apply

    /**
     * Switches the launcher on the worker thread; {@code cb} (may be null) runs on the main thread.
     * startHome: bring the new home to the front (user switches; never at boot or from the setup, which
     * starts HOME itself after Finish).
     */
    public static void apply(Context ctx, HomeApp mode, boolean startHome, String why, Result cb) {
        final Context app = ctx.getApplicationContext();
        worker().post(() -> {
            Bundle r = applyNow(app, mode, startHome, why);
            if (cb != null) {
                final boolean ok = r.getBoolean("ok");
                final String holder = r.getString("holder");
                final String err = r.getString("err");
                Ui.main().post(() -> {
                    try { cb.done(ok, holder, err); } catch (Throwable t) { Log.w(TAG, "callback: " + t); }
                });
            }
        });
    }

    /**
     * Synchronous switch for the SetupBridge (binder thread, never the main thread): runs on the worker
     * and waits at most {@code waitMs}. On a timeout the switch goes on in the background and the reply is
     * ok=true, pending=true.
     */
    public static Bundle applySync(Context ctx, HomeApp mode, String why, long waitMs) {
        final Context app = ctx.getApplicationContext();
        final AtomicReference<Bundle> out = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        boolean posted = worker().post(() -> {
            out.set(applyNow(app, mode, false, why));
            done.countDown();
        });
        if (!posted) return reply(false, null, "not_ready");
        try {
            if (!done.await(waitMs, TimeUnit.MILLISECONDS)) {
                Bundle b = reply(true, null, null);
                b.putBoolean("pending", true);
                return b;
            }
        } catch (InterruptedException e) {
            return reply(false, null, "busy");
        }
        Bundle b = out.get();
        return b != null ? b : reply(false, null, "not_ready");
    }

    private static Bundle reply(boolean ok, String holder, String err) {
        Bundle b = new Bundle();
        b.putBoolean("ok", ok);
        if (holder != null) b.putString("holder", holder);
        if (!ok && err != null) b.putString("err", err);
        return b;
    }

    /** Worker thread only. */
    private static Bundle applyNow(Context app, HomeApp mode, boolean startHome, String why) {
        long t0 = SystemClock.uptimeMillis();
        boolean lumen = mode == HomeApp.LUMEN;
        String target = mode.pkg;
        if (!mode.installed(app)) {
            Log.w(TAG, "apply mode=" + mode.id + " (" + why + "): " + target + " is not installed");
            return reply(false, homeHolder(app), "unsupported");
        }
        if (!sBusy.compareAndSet(false, true)) return reply(false, homeHolder(app), "busy");
        // what a refused role puts back. Without it a refusal would take the choice of the user away, so nothing is begun
        final HomeChoice before = HomeChoice.read(app);
        try {
            if (!before.read) {
                Log.w(TAG, "apply mode=" + mode.id + " (" + why + "): the choice there cannot be read, nothing is changed");
                Ui.main().post(() -> Notify.show(app, app.getString(R.string.launcher_switch_failed)));
                return reply(false, homeHolder(app), "not_ready");
            }
            write(() -> HomeApp.choose(app, mode));
            // 1. the target set first, so HOME never resolves to nothing
            List<String> enabled = lumen ? setLumenComponents(app, true) : setClassicPackages(app, true);
            // 2. the role
            boolean role = addHomeRole(app, target) && target.equals(homeHolder(app));
            if (!role) {
                Log.w(TAG, "apply mode=" + mode.id + " (" + why + "): role=refused, old state kept");
                write(() -> before.putBack(app));
                Ui.main().post(() -> Notify.show(app, app.getString(R.string.launcher_switch_failed)));
                return reply(false, homeHolder(app), "denied");
            }
            // 3. only now the other set goes (DISABLED also kills its process)
            List<String> disabled = lumen ? setClassicPackages(app, false) : setLumenComponents(app, false);
            String holder = homeHolder(app);
            Log.i(TAG, "apply mode=" + mode.id + " (" + why + ") role=ok holder=" + holder + " enabled=" + enabled
                    + " disabled=" + disabled + " ms=" + (SystemClock.uptimeMillis() - t0));
            if (startHome) startHome(app);
            return reply(true, holder, null);
        } catch (Throwable t) {
            Log.e(TAG, "apply mode=" + mode.id + " (" + why + ") failed", t);
            // the next start would switch to a home screen that the user was told he did not get
            if (!target.equals(homeHolder(app))) write(() -> before.putBack(app));
            Ui.main().post(() -> Notify.show(app, app.getString(R.string.launcher_switch_failed)));
            return reply(false, homeHolder(app), "not_ready");
        } finally {
            sBusy.set(false);
        }
    }

    private static void write(Runnable setting) {
        try {
            setting.run();
        } catch (RuntimeException e) {
            Log.w(TAG, "setting: " + e);
        }
    }

    /** RoleManager (MANAGE_ROLE_HOLDERS, platform signature); waits for its callback. Worker thread. */
    private static boolean addHomeRole(Context app, String pkg) {
        if (pkg.equals(homeHolder(app))) return true;
        RoleManager rm = app.getSystemService(RoleManager.class);
        if (rm == null) return false;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean();
        try {
            rm.addRoleHolderAsUser(RoleManager.ROLE_HOME, pkg, 0, Process.myUserHandle(), Runnable::run, r -> {
                ok.set(Boolean.TRUE.equals(r));
                latch.countDown();
            });
            if (!latch.await(ROLE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "ROLE_HOME " + pkg + ": no answer in " + ROLE_TIMEOUT_MS + " ms");
                return pkg.equals(homeHolder(app));
            }
        } catch (Throwable t) {
            Log.w(TAG, "ROLE_HOME " + pkg + ": " + t);
            return false;
        }
        return ok.get();
    }

    /** Classic packages that are installed: enable (DEFAULT) or disable (DISABLED). Returns those changed. */
    private static List<String> setClassicPackages(Context app, boolean on) {
        List<String> changed = new ArrayList<>();
        PackageManager pm = app.getPackageManager();
        for (String p : CLASSIC_PKGS) {
            if (!installed(app, p)) continue;
            try {
                int st = pm.getApplicationEnabledSetting(p);
                if (on) {
                    if (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                            || st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) continue;
                    pm.setApplicationEnabledSetting(p, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0);
                } else {
                    if (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) continue;
                    pm.setApplicationEnabledSetting(p, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
                }
                changed.add(p);
            } catch (Throwable t) {
                Log.w(TAG, (on ? "enable " : "disable ") + p + ": " + t);
            }
        }
        return changed;
    }

    /** Lumen Home's launcher components (class comment): enable (DEFAULT) or disable. Returns those changed. */
    private static List<String> setLumenComponents(Context app, boolean on) {
        List<String> changed = new ArrayList<>();
        PackageManager pm = app.getPackageManager();
        if (on && !packageEnabled(app, HOME_PKG)) {
            // a whole-package disable (an older switch, a user) would also hide search: undo it
            try {
                pm.setApplicationEnabledSetting(HOME_PKG, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0);
                changed.add(HOME_PKG);
            } catch (Throwable t) {
                Log.w(TAG, "enable " + HOME_PKG + ": " + t);
            }
        }
        for (ComponentName cn : lumenLauncherComponents(app)) {
            try {
                int st = pm.getComponentEnabledSetting(cn);
                if (on) {
                    if (st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) continue;
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                            PackageManager.DONT_KILL_APP);
                } else {
                    if (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) continue;
                    // no DONT_KILL_APP: Lumen Home's process goes (search starts it again when used)
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
                }
                changed.add(cn.getShortClassName());
            } catch (Throwable t) {
                Log.w(TAG, (on ? "enable " : "disable ") + cn.flattenToShortString() + ": " + t);
            }
        }
        return changed;
    }

    /** Every launcher-linked component of org.lumen.home (class comment), read from its manifest. */
    static List<ComponentName> lumenLauncherComponents(Context app) {
        List<ComponentName> out = new ArrayList<>();
        PackageInfo pi;
        try {
            pi = app.getPackageManager().getPackageInfo(HOME_PKG, MATCH_ALL | PackageManager.GET_ACTIVITIES
                    | PackageManager.GET_RECEIVERS | PackageManager.GET_SERVICES | PackageManager.GET_META_DATA);
        } catch (Throwable t) {
            return out;
        }
        addAll(out, pi.activities);
        addAll(out, pi.receivers);
        if (pi.services != null) {
            for (ServiceInfo s : pi.services) add(out, s);
        }
        return out;
    }

    private static void addAll(List<ComponentName> out, ActivityInfo[] list) {
        if (list == null) return;
        for (ActivityInfo a : list) add(out, a);
    }

    private static void add(List<ComponentName> out, ComponentInfo ci) {
        if (ci == null || ci.name == null) return;
        if (ci.name.startsWith(HOME_PKG + ".search.")) return;      // the mic key's search stays
        if (ci.metaData != null && ci.metaData.getBoolean(KEEP_META, false)) return;
        out.add(new ComponentName(HOME_PKG, ci.name));
    }

    private static void startHome(Context app) {
        Ui.main().post(() -> {
            try {
                app.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            } catch (Throwable t) {
                Log.w(TAG, "start HOME: " + t);
            }
        });
    }

    // ================================================================== boot

    /** BOOT_COMPLETED: repairs the chosen launcher silently (class comment). Any thread. */
    public static void ensure(Context ctx) {
        final Context app = ctx.getApplicationContext();
        worker().post(() -> {
            try {
                ensureNow(app);
            } catch (Throwable t) {
                Log.w(TAG, "ensure: " + t);
            }
        });
    }

    private static void ensureNow(Context app) {
        if (!FirstSetup.done(app)) {
            Log.i(TAG, "ensure: the first setup is not over, the home screen is its choice");
            return;
        }
        HomeChoice choice = HomeChoice.read(app);
        if (!choice.read) {
            Log.w(TAG, "ensure: " + HomeApp.SETTING + " cannot be read, untouched until the next start");
            return;
        }
        HomeApp mode = choice.app();
        if (mode == null) {
            Log.i(TAG, "ensure: launcher undecided (no " + HomeApp.SETTING + "), untouched");
            return;
        }
        HomeApp there = HomeApp.first(app);
        if (!mode.installed(app) && there != null) mode = there;
        String why = consistent(app, mode);
        if (why == null) {
            Log.i(TAG, "ensure: mode=" + mode.id + " consistent");
            return;
        }
        Log.i(TAG, "ensure: mode=" + mode.id + " needs repair (" + why + ")");
        applyNow(app, mode, false, "boot repair");
    }

    /** Null when the role holder and the enabled sets match {@code mode}, else what differs. */
    private static String consistent(Context app, HomeApp mode) {
        boolean lumen = mode == HomeApp.LUMEN;
        String holder = homeHolder(app);
        if (!mode.pkg.equals(holder)) return "holder " + holder;
        PackageManager pm = app.getPackageManager();
        for (ComponentName cn : lumenLauncherComponents(app)) {
            try {
                boolean off = pm.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
                if (lumen == off) return cn.getShortClassName() + (off ? " disabled" : " enabled");
            } catch (Throwable ignored) {
                // a component that is gone needs no repair
            }
        }
        for (String p : CLASSIC_PKGS) {
            if (!installed(app, p)) continue;
            boolean on = packageEnabled(app, p);
            if (lumen == on) return p + (on ? " enabled" : " disabled");
        }
        return null;
    }
}

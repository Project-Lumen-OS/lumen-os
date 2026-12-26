// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import org.lumen.core.CoreCalls;
import org.lumen.core.LightGovernor;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The Store modules that run ("Modules that run"): a module whose {@code run} row
 * is on (ModuleRows; a module that runs is on from its install) gets its service of the action
 * CoreProtocol.ACTION_RUN bound by Core while Android is awake (ModuleMenuPlan.runs decides), so its process lives
 * exactly that long, at the projector app's priority, without a notification; the module's algorithm then calls Core
 * (frames, light) from its process. On every family: Core binds, the family only hands over its light.
 *
 * <p>The kill switch: unbinding (the row off, the module removed) or the module's process dying gives back at once
 * what it held (CoreCalls.clientGone). A sleep parks the family's light for the standby, the wake gives it back, a
 * source change gives it back and tells the modules (their rules start over). Calls on the family's HAL thread when it
 * gave one ({@link #lightThread}). Main thread for {@link #apply}.
 */
final class ModuleRuns {
    private static final String TAG = "LumenCore";

    private volatile Context app;
    private final Map<String, Conn> bound = new HashMap<>();
    private volatile Executor hal = Runnable::run;

    /** Core's start: the app that binds (a family may hand over its light thread before). */
    void attach(Context c) {
        app = c.getApplicationContext();
    }

    /** The family's HAL thread: the light's sleep, wake and restore run there. */
    void lightThread(Executor e) {
        if (e != null) hal = e;
    }

    /** Binds the packages of {@code want}, unbinds the others (their light back at once). */
    synchronized void apply(Set<String> want) {
        for (String pkg : new java.util.ArrayList<>(bound.keySet())) if (!want.contains(pkg)) stop(pkg, true);
        for (String pkg : want) if (!bound.containsKey(pkg)) start(pkg);
    }

    /** True while {@code pkg} is bound. */
    synchronized boolean running(String pkg) {
        return bound.containsKey(pkg);
    }

    /** Android sleeps: every run ends, a light a module left off or dimmed stays marked for the wake. */
    void sleep() {
        LightGovernor l = light();
        if (l != null) l.sleep();                           // first: what a module says at its end is no light for the standby
        synchronized (this) {
            for (String pkg : new java.util.ArrayList<>(bound.keySet())) stop(pkg, false);
        }
    }

    /** Android woke: the marked light back on the HAL thread (the runs start again from ModuleMenu). */
    void wake() {
        LightGovernor l = light();
        if (l != null) hal.execute(l.waking());
    }

    /** A source change: every module's light back now, modules hear it as an event (their rules start over). */
    void release(String why) {
        LightGovernor l = light();
        if (l != null) l.release(why);
        LumenCore.event(CoreProtocol.EV_SOURCE, why);
    }

    /** The app start: what a module left in this boot comes back ({@code boot}: the first start of a boot, light on). */
    void restore(boolean boot) {
        LightGovernor l = light();
        if (l != null) hal.execute(() -> l.restore(boot));
    }

    private static LightGovernor light() {
        CoreCalls.Capability c = CoreHolder.CAPABILITIES.get(CoreProtocol.CAP_LIGHT);
        return c instanceof LightGovernor ? (LightGovernor) c : null;
    }

    private void start(String pkg) {
        if (app == null) return;
        Conn c = new Conn(pkg, uid(pkg));
        try {
            Intent i = new Intent(CoreProtocol.ACTION_RUN).setPackage(pkg);
            if (!app.bindService(i, c, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT)) {
                Log.w(TAG, pkg + " has no run service");
                app.unbindService(c);
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "bind " + pkg + ": " + e);
            return;
        }
        bound.put(pkg, c);
        Log.i(TAG, "runs " + pkg);
    }

    /** Ends a run; {@code relight}: what it held comes back now (the row off, the module gone), not at a sleep. */
    private void stop(String pkg, boolean relight) {
        Conn c = bound.remove(pkg);
        if (c == null) return;
        if (relight) CoreHolder.calls().clientGone(c.module());
        try {
            app.unbindService(c);
        } catch (RuntimeException ignored) {
            // unbound already
        }
        Log.i(TAG, "stops " + pkg);
    }

    private int uid(String pkg) {
        try {
            ApplicationInfo ai = app.getPackageManager().getApplicationInfo(pkg, 0);
            return ai.uid;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    private final class Conn implements ServiceConnection {
        final String pkg;
        final int uid;

        Conn(String pkg, int uid) {
            this.pkg = pkg;
            this.uid = uid;
        }

        CoreCalls.Caller module() { return CoreCalls.Caller.of(uid, pkg); }

        @Override public void onServiceConnected(ComponentName n, IBinder b) {}

        /** The module's process died: the kill switch now; Android binds it again by itself (BIND_AUTO_CREATE). */
        @Override public void onServiceDisconnected(ComponentName n) {
            Log.w(TAG, pkg + " died, what it held back");
            CoreHolder.sessions().serviceDied(module());
        }

        @Override public void onBindingDied(ComponentName n) {
            CoreHolder.sessions().serviceDied(module());
            synchronized (ModuleRuns.this) {
                if (bound.get(pkg) != this) return;
                bound.remove(pkg);
                try {
                    app.unbindService(this);
                } catch (RuntimeException ignored) {
                    // gone
                }
                start(pkg);                                   // a module updated meanwhile: bind the new build
            }
        }
    }
}

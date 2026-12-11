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

import org.lumen.core.CoreCalls;
import org.lumen.core.LightGovernor;
import org.lumen.moduleapi.CoreProtocol;

/**
 * A module that runs while its served row is on ("Modules that run"): the family
 * keeps the row and the user's stored choice; Core binds the module's service (action CoreProtocol.ACTION_RUN) while the
 * choice is on and Android is awake, so the module's process lives exactly that long, at the projector app's priority,
 * without a notification. The module's algorithm then calls Core (frames, light) from its process.
 *
 * <p>The kill switch: unbinding (the option off, the module removed) or the module's process dying gives back at once
 * what it held ({@link #stop}: on the caller's thread; a death: onServiceDisconnected, then Android binds it again and
 * its algorithm starts over from the user's light). A sleep parks the light for the standby ({@link #sleep}); the wake
 * gives it back ({@link #wake}). The family adapters name it as lumen-core's plain ModuleSession.
 */
public final class ModuleRun implements org.lumen.core.ModuleSession {
    private static final String TAG = "LumenCore";

    private final Context app;
    private final String feature;
    private final LightGovernor light;
    private Conn conn;

    /**
     * @param feature the menu feature the module serves (ModuleRows serves): the package is the one serving it now
     * @param light   the family's light under Core (null on a family without one)
     */
    public ModuleRun(Context app, String feature, LightGovernor light) {
        this.app = app.getApplicationContext();
        this.feature = feature;
        this.light = light;
    }

    /** Binds the serving module's run service (nothing when it is bound or no module serves the feature). */
    @Override public synchronized void start() {
        if (conn != null) return;
        String pkg = LumenCore.served(feature);
        if (pkg == null) return;
        Conn c = new Conn(pkg, uid(pkg));
        try {
            Intent i = new Intent(CoreProtocol.ACTION_RUN).setPackage(pkg);
            if (!app.bindService(i, c, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT)) {
                Log.w(TAG, feature + ": " + pkg + " has no run service");
                app.unbindService(c);
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, feature + ": bind " + pkg + ": " + e);
            return;
        }
        conn = c;
        Log.i(TAG, feature + ": runs " + pkg);
    }

    /**
     * Ends the module's run. {@code relight}: what it holds comes back now on this thread (the option off, the module
     * gone); false at a sleep, where the standby owns the light and {@link #wake} gives it back.
     */
    @Override public void stop(boolean relight) {
        Conn c;
        synchronized (this) {
            c = conn;
            conn = null;
        }
        if (!relight) sleep();
        if (c != null) {
            if (relight) gone(c);
            try {
                app.unbindService(c);
            } catch (RuntimeException ignored) {
                // unbound already
            }
        }
    }

    @Override public synchronized boolean running() { return conn != null; }

    /** The row's value changed: modules hear it as an event (CoreProtocol.EV_FEATURE, "ID=VALUE"). */
    @Override public void changed(String value) {
        CoreHolder.SERVED.put(feature, value);
        LumenCore.event(CoreProtocol.EV_FEATURE, feature + "=" + value);
    }

    /** Android sleeps: the light any module holds is parked for the standby. */
    public void sleep() {
        if (light != null) light.sleep();
    }

    /** Android woke: a light a module left off or dimmed comes back. */
    @Override public void wake() {
        if (light != null) light.wake();
    }

    /** A source change: every module's light back now, modules hear it as an event. */
    @Override public void release(String why) {
        if (light != null) light.release(why);
        LumenCore.event(CoreProtocol.EV_SOURCE, feature + "=" + why);   // the module's rule starts over
    }

    /** The app start: what a module left in this boot comes back ({@code boot}: the first start of a boot, light on). */
    @Override public void restore(boolean boot) {
        if (light != null) light.restore(boot);
    }

    private void gone(Conn c) {
        CoreHolder.calls().clientGone(CoreCalls.Caller.of(c.uid, c.pkg));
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

        @Override public void onServiceConnected(ComponentName n, IBinder b) {}

        /** The module's process died: the kill switch now; Android binds it again by itself (BIND_AUTO_CREATE). */
        @Override public void onServiceDisconnected(ComponentName n) {
            Log.w(TAG, feature + ": " + pkg + " died, its light back");
            gone(this);
        }

        @Override public void onBindingDied(ComponentName n) {
            gone(this);
            synchronized (ModuleRun.this) {
                if (conn != this) return;
                conn = null;
            }
            try {
                app.unbindService(this);
            } catch (RuntimeException ignored) {
                // gone
            }
            start();                                         // a module updated meanwhile: bind the new build
        }
    }
}

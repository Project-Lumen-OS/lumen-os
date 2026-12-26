// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Looper;
import android.os.UserManager;
import android.util.Log;

import org.lumen.core.android.RollbackWatch;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.home.FailedStart;
import org.lumen.projector.host.ModuleStep;
import org.lumen.projector.host.PartsStart;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.mem.MemoryGuard;
import org.lumen.projector.panel.ProjectorMenu;

import java.util.ArrayList;
import java.util.List;

/**
 * The persistent process of every projector app. What runs in it is the family's ({@link ProjectorModules}): this class knows
 * no vendor and calls none. Everything is a step of its own ({@link ModuleStep}), because a crash here would restart the
 * process over and over.
 *
 * <p>The order: the family's tables before the providers of the app, the vendor's start, the names of old preference files, the
 * family's own start of the process, then its parts as soon as they may start (at once, after the unlock of the user, or behind
 * a gate of the family), one message each ({@link PartsStart}). A Lumen Core from the Store that keeps failing starts nothing but the vendor, and waits for the
 * watchdog of the image.
 */
public final class App extends Application {
    private static final String TAG = "LumenProjector";

    /** The family's parts: only after RollbackWatch, which must outlive whatever fails in them. */
    private ProjectorModules modules;
    /** This process only waits for the watchdog. */
    private boolean quiet;
    private boolean started, listens;
    /** What waits for the unlock of the user. */
    private Runnable atUnlock;
    /** The languages of the texts that were built. */
    private LocaleList locales;

    /** Before the providers of the app and everything else that can fail. */
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        quiet = RollbackWatch.first(this);
        modules = Family.modules();
        ModuleStep.run("tables", () -> modules.tables(this));
    }

    @Override public void onCreate() {
        super.onCreate();
        ModuleStep.run("vendor start", () -> modules.vendorStart(this));
        if (quiet) return;
        ModuleStep.run("old preferences", () -> modules.oldPreferences(this));
        if (!modules.ours(this)) {
            Log.w(TAG, "this is no projector of this app: idle");
            return;
        }
        locales = getResources().getConfiguration().getLocales();
        Ui.main();
        if (!modules.keysBeforeParts()) PartsStart.expected();
        ModuleStep.run("unlock receiver", this::listenToUnlock);
        ModuleStep.run("process start", () -> modules.processStart(this));
        ModuleStep.run("start gate", () -> modules.whenReady(this, this::startModules));
    }

    /** Once, on the thread of the family's gate. */
    private void startModules() {
        synchronized (this) {
            if (started) return;
            started = true;
        }
        List<ModuleStep> all = new ArrayList<>();
        ModuleStep.run("parts", () -> all.addAll(modules.steps(this)));
        all.add(ModuleStep.of("FailedStart", () -> FailedStart.install(this)));
        all.add(ModuleStep.of("screen receiver", this::listenToScreen));
        all.add(ModuleStep.of("after the start", () -> modules.started(this)));
        all.add(ModuleStep.of("what waited for the parts", PartsStart::over));
        PartsStart.run(new Handler(Looper.myLooper()), all);
    }

    // ------------------------------------------------------------------ for the families
    /** The user has unlocked the projector: preferences and activities work. */
    public boolean unlocked() {
        UserManager um = getSystemService(UserManager.class);
        return um == null || um.isUserUnlocked();
    }

    /** {@code start} as soon as the user has unlocked the projector. Main thread. */
    public void atUnlock(Runnable start) {
        Log.i(TAG, "user locked: the modules start at the unlock");
        atUnlock = start;
    }

    /**
     * From now on the family hears that the display goes off and on. The app does it itself once every step ran; a family whose
     * power key works before its gate opens asks for it earlier.
     */
    public synchronized void listenToScreen() {
        if (listens) return;
        listens = true;
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) ModuleStep.run("screen off", () -> modules.screenOff(c));
                else if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) ModuleStep.run("screen on", () -> modules.screenOn(c));
            }
        }, f, Context.RECEIVER_EXPORTED);
    }

    // ------------------------------------------------------------------ Android
    /** Android loads the recent apps of the last boot at the unlock, so they are emptied here, once per boot (sys.AndroidBoot too). */
    private void listenToUnlock() {
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                Runnable start = atUnlock;
                atUnlock = null;
                if (start != null) ModuleStep.run("start at the unlock", start::run);
                ModuleStep.run("recent apps", () -> MemoryGuard.onBoot(c, "user unlocked"));
            }
        }, new IntentFilter(Intent.ACTION_USER_UNLOCKED), Context.RECEIVER_EXPORTED);
    }

    /** The process outlives a change of the language: what was built with its texts is built again. Main thread. */
    @Override public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        if (locales == null || now.getLocales().equals(locales)) return;
        Log.i(TAG, "language " + locales + " -> " + now.getLocales());
        locales = now.getLocales();
        ModuleStep.run("menu language", ProjectorMenu::onLocaleChanged);
        ModuleStep.run("auto keystone language", AkOverlay::onLocaleChanged);
    }
}

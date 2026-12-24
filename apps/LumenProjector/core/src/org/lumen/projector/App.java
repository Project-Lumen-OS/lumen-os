// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.LocaleList;
import android.os.UserManager;
import android.util.Log;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.panel.QuickPanel;

/**
 * Persistent process entry. Everything is wrapped: a crash here would restart the persistent
 * process in a tight loop. No HAL call happens here: HalController only starts its worker
 * threads, and the handshake itself waits for sys.boot_completed=1 and the lamp.
 *
 * The family (org.lumen.projector.Family) decides what differs: a direct boot aware family (Family.DIRECT_BOOT, the
 * Z9X HB) starts before the user unlocks, so onCreate starts only the
 * family's tables (Family.init) and HalController, and the modules (startModules) run once the user is unlocked
 * (isUserUnlocked, or ACTION_USER_UNLOCKED); every other family starts them at once. The family's own modules
 * (Family.installCec, onScreenOn), its stock rule sets (useStockRules) and its feature gates (gameMode,
 * uiResolution, STR_NOTICE) are asked where they apply.
 *
 * The modules themselves (overlay windows, power policy, remote pairing, eye guard ...) and what they do at
 * SCREEN_OFF / SCREEN_ON are the family's list (Family.startModules, screenOff, screenOn): the core starts the process
 * and names no vendor. Each install is isolated: one failing module never
 * stops the others.
 */
public final class App extends Application implements org.lumen.about.AboutHost {

    private static final String TAG = "LumenProjector";

    /** startModules ran (main thread). */
    private boolean modulesStarted;

    /** Locales at the last onCreate / configuration change (main thread). */
    private LocaleList mLocales;

    /** The About FPGA row's light engine line (lumen-about AboutHost): no such HAL read on these families. */
    @Override public String dlpImageLine() { return null; }

    /** The About projector hours and light source hours (lumen-about AboutHost): the family's HAL reads. */
    @Override public org.lumen.about.UsageHours usageHours() { return Family.usageHours(this); }

    /** A Lumen Core from the Store that keeps failing starts nothing here and waits for the watchdog. */
    private boolean mQuiet;

    /** Before the providers of the app and everything else that can fail. */
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        mQuiet = org.lumen.core.android.RollbackWatch.first(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (mQuiet) return;
        // the preferences files of images before the round 2 rename move to their names (LegacyPrefs)
        org.lumen.system.LegacyPrefs.migrate(this);
        try { mLocales = getResources().getConfiguration().getLocales(); } catch (Throwable ignored) { }
        try { Ui.main(); } catch (Throwable t) { Log.e(TAG, "Ui.main", t); }
        try { Family.init(this, UnitModel.read(this)); } catch (Throwable t) { Log.e(TAG, "family init", t); }
        HalController hal = null;
        try {
            hal = HalController.get(this);
            hal.start();
        } catch (Throwable t) {
            Log.e(TAG, "HalController start", t);
        }
        boolean unlocked = false;
        try {
            UserManager um = getSystemService(UserManager.class);
            unlocked = !Family.DIRECT_BOOT || um == null || um.isUserUnlocked();
        } catch (Throwable t) {
            Log.w(TAG, "isUserUnlocked: " + t);
        }
        if (unlocked) {
            startModules(hal);
        } else {
            Log.i(TAG, "user locked: handshake only, the modules start at unlock");
            try { registerUnlockReceiver(hal); } catch (Throwable t) { Log.e(TAG, "unlock receiver", t); }
        }
    }

    /** The onCreate body after HalController.start (main thread, once, after the user unlocked). */
    private void startModules(HalController hal) {
        if (modulesStarted) return;
        modulesStarted = true;
        // the family's modules in their start order: its vendor layer holds the list (Family.startModules)
        Family.startModules(this);
        // Lumen Core, the door of Lumen Store modules (apps/core/lumen-core): the menu's engine the network API drives
        try {
            org.lumen.core.android.LumenCore.start(this, () -> org.lumen.projector.panel.ProjectorMenu.get(this).remote(),
                    org.lumen.projector.panel.ProjectorMenu::built);
        } catch (Throwable t) { Log.e(TAG, "LumenCore.start", t); }
        // a family that is not direct boot aware starts after the unlock: its receiver serves the Recents boot-clean
        if (!Family.DIRECT_BOOT) {
            try { registerUnlockReceiver(hal); } catch (Throwable t) { Log.e(TAG, "unlock receiver", t); }
        }
        try {
            registerScreenReceiver(hal);
        } catch (Throwable t) {
            Log.e(TAG, "screen receiver", t);
        }
        // 2026-11-04, hb-t7: the HAL is often connected before the modules start (a restart within a boot, the direct
        // boot split), so the connect hooks they just added (DreamLamp / TimerLamp marker recovery, zoom / keystone
        // session clean-up) run now, once (HalController.lateStart)
        try { if (hal != null) hal.runLateConnectHooks(); } catch (Throwable t) { Log.e(TAG, "late connect hooks", t); }
    }

    /**
     * ACTION_USER_UNLOCKED is a registered-only broadcast: the modules start then (direct boot), and, as on the
     * Z9X, RecentTasks loads the persisted tasks at unlock, so the Recents boot-clean (MemoryGuard P3) also runs
     * then (once per boot). Registered while the user is locked at process start (direct boot), else once the
     * modules started (startModules runs only once).
     */
    private void registerUnlockReceiver(final HalController hal) {
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                try {
                    if (i != null && Intent.ACTION_USER_UNLOCKED.equals(i.getAction())) {
                        startModules(hal);
                        org.lumen.projector.mem.MemoryGuard.onBoot(c, "user unlocked");
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "unlock: " + t);
                }
            }
        };
        registerReceiver(r, new IntentFilter(Intent.ACTION_USER_UNLOCKED), Context.RECEIVER_EXPORTED);
    }

    /**
     * The persistent process is not restarted on a language change, so the overlays that build
     * their labels once (quick panel rows, AK captions) are rebuilt here: the panel is closed and
     * rebuilt with the new language on the next gear press. Main thread.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        try {
            LocaleList now = newConfig.getLocales();
            if (now == null || now.equals(mLocales)) return;
            Log.i(TAG, "locale changed " + mLocales + " -> " + now + ": rebuilding overlays");
            mLocales = now;
            try { QuickPanel.onLocaleChanged(this); } catch (Throwable t) { Log.w(TAG, "QuickPanel locale: " + t); }
            try { AkOverlay.onLocaleChanged(); } catch (Throwable t) { Log.w(TAG, "AkOverlay locale: " + t); }
        } catch (Throwable t) {
            Log.e(TAG, "onConfigurationChanged", t);
        }
    }

    /** SCREEN_OFF / SCREEN_ON to the family's modules (Family.screenOff, Family.screenOn). Main thread. */
    private void registerScreenReceiver(final HalController hal) {
        BroadcastReceiver screen = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i == null ? null : i.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    Family.screenOff(c, hal);
                } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                    Family.screenOn(c);
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY - 1);
        registerReceiver(screen, f, Context.RECEIVER_EXPORTED);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.app.Application;
import android.util.Log;

/**
 * Persistent process (android:persistent="true", /system/app): ActivityManagerService starts it
 * after user unlock and restarts it immediately if it dies. Nothing here talks to a HAL: the
 * watcher only registers passive callbacks with system_server (TvInputManager, HdmiControlManager).
 */
public class Z9xTvInputApp extends Application {

    private static final String TAG = "LumenHdmiApp";

    @Override
    public void onCreate() {
        super.onCreate();
        // first: the preferences files of images before the round 2 rename move to their names (LegacyPrefs)
        org.lumen.system.LegacyPrefs.migrate(this);
        Safe.run(TAG, "CrashGuard.install", () -> CrashGuard.install(this));
        HdmiStateProvider.announceShown(this);
        boolean safeMode = false;
        try {
            safeMode = CrashGuard.checkSafeMode(this);
        } catch (Throwable t) {
            Log.w(TAG, "crash log check failed: " + t);
        }
        if (safeMode) {
            Log.e(TAG, "safe mode: HdmiWatcher not started");
            return;
        }
        Safe.run(TAG, "HdmiWatcher.start", () -> HdmiWatcher.start(this));
    }
}

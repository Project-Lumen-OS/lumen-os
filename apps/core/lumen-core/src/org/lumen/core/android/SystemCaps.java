// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.lumen.core.SystemCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.remote.keys.KeyApps;
import org.lumen.sensors.SystemLoad;
import org.lumen.system.ServiceDump;

/** Core's capability "system" on a unit: what Android says of its memory and of its apps. Every family has the permissions (DUMP, PACKAGE_USAGE_STATS, QUERY_ALL_PACKAGES). */
final class SystemCaps implements SystemCap.Unit {
    private final Context app;
    private final Map<Integer, String> names = new HashMap<>();
    private Locale language;

    private SystemCaps(Context app) { this.app = app; }

    static void install(Context app) {
        LumenCore.capability(CoreProtocol.CAP_SYSTEM, new SystemCap(SystemLoad.HERE, SystemLoad.KERNEL, new SystemCaps(app), SystemClock::uptimeMillis));
    }

    @Override public boolean lowMemory() {
        ActivityManager.MemoryInfo now = new ActivityManager.MemoryInfo();
        app.getSystemService(ActivityManager.class).getMemoryInfo(now);
        return now.lowMemory;
    }

    @Override public String processes() { return ServiceDump.read("activity", "oom"); }

    @Override public String name(int uid) {
        Locale now = app.getResources().getConfiguration().getLocales().get(0);
        if (!now.equals(language)) names.clear();
        language = now;
        return names.computeIfAbsent(uid, this::label);
    }

    /** Several packages may share one user id: the one that the user can open gives the name. */
    private String label(int uid) {
        String[] packages = app.getPackageManager().getPackagesForUid(uid);
        if (packages == null || packages.length == 0) return null;
        return KeyApps.label(app, Arrays.stream(packages).filter(p -> KeyApps.installed(app, p)).findFirst().orElse(packages[0]));
    }
}

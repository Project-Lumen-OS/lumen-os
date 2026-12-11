// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import org.lumen.core.CoreCalls;
import org.lumen.core.LightGovernor;
import org.lumen.core.ModuleSettings;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;
import org.lumen.netapi.Projector;
import org.lumen.projector.panel.MenuController;
import org.lumen.stats.Device;

/**
 * Lumen Core in the projector app: the one place Store modules reach the projector.
 * The projector app starts it once, next to the network API, with the same menu engine ({@link Projector}, lumen-menu
 * MenuRemote) and the menu it builds; a family adds what only it has with {@link #capability}. Then it serves the
 * provider (LumenCoreProvider) and shows the installed modules' menu rows (ModuleMenu). Main thread for start.
 */
public final class LumenCore {
    private static final String TAG = "LumenCore";

    private static Context sApp;
    private static Supplier<MenuController> sMenu;

    private LumenCore() {}

    /**
     * App start: how to reach the menu engine (built only when first asked) and the menu built now (null before its
     * first build), the same suppliers the network API and the family menu use.
     */
    public static synchronized void start(Context c, Supplier<Projector> projector, Supplier<MenuController> builtMenu) {
        try {
            sApp = c.getApplicationContext();
            CoreHolder.projector = projector;
            CoreHolder.serialSha256 = LumenCore::serialSha256;
            CoreHolder.lumenCode = () -> (long) Device.release().versionCode;
            sMenu = builtMenu;
            CoreHolder.settings = new PrefsSettings(sApp);
            CoreHolder.calls();                                  // Core's own capabilities (session, settings, events)
            ReadingCaps.install();                               // signal and sensors: the family's panel readers
            org.lumen.projector.panel.FeatureWatch.listen((id, value) -> {   // every row written: an event for modules
                event(CoreProtocol.EV_FEATURE, id + "=" + value);
                if (org.lumen.menu.FeatureId.PICTURE_MODE.id.equals(id)) event(CoreProtocol.EV_PICTURE_MODE, value);
            });
            ModuleMenu.start(sApp);
            IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            screen.addAction(Intent.ACTION_SCREEN_ON);
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    event(CoreProtocol.EV_SCREEN, Intent.ACTION_SCREEN_ON.equals(i.getAction()) ? "on" : "off");
                }
            }, screen, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.e(TAG, "start", t);
        }
    }

    /**
     * The family's light under Core (capability "light", LightGovernor): its stock calls, its per model limits and the
     * RAM marks of what modules hold. The lease watchdog runs every quarter lease; the crash handler gives the light
     * back before the system's. Returns the governor (the family's session, ModuleRun, and its frames use it).
     */
    public static LightGovernor light(LightGovernor.Hal hal, LightGovernor.Limits limits, LightGovernor.Journal journal) {
        LightGovernor g = new LightGovernor(hal, limits, journal, android.os.SystemClock::uptimeMillis, CoreHolder.EVENTS);
        CoreHolder.capability(CoreProtocol.CAP_LIGHT, g);
        long every = Math.max(100L, limits.leaseMs / 4);
        new java.util.Timer("LumenCoreLight", true).schedule(new java.util.TimerTask() {
            @Override public void run() { g.tick(); }
        }, every, every);
        Thread.setDefaultUncaughtExceptionHandler(g.onCrash(Thread.getDefaultUncaughtExceptionHandler()));
        return g;
    }

    /** An event for modules (CoreProtocol.EV_*): Android asleep or awake, a source change, a feature changed. */
    public static void event(String name, String value) {
        CoreHolder.EVENTS.post(name, value);
    }

    /** A module of a served feature that runs while the row is on (ModuleRun: Core binds it). */
    public static ModuleRun run(Context c, String featureId, LightGovernor light) {
        return new ModuleRun(c, featureId, light);
    }

    /** The modules' settings, one SharedPreferences file per module package in the projector app's data. */
    private static final class PrefsSettings implements ModuleSettings.Store {
        private final Context app;

        PrefsSettings(Context app) { this.app = app; }

        private android.content.SharedPreferences prefs(String pkg) {
            return app.getSharedPreferences("lumen_module_" + pkg.replaceAll("[^A-Za-z0-9_.]", "_"), Context.MODE_PRIVATE);
        }

        @Override public java.util.Map<String, String> all(String pkg) {
            java.util.Map<String, String> m = new java.util.HashMap<>();
            for (java.util.Map.Entry<String, ?> e : prefs(pkg).getAll().entrySet()) {
                if (e.getValue() instanceof String) m.put(e.getKey(), (String) e.getValue());
            }
            return m;
        }

        @Override public boolean put(String pkg, String key, String value) { return prefs(pkg).edit().putString(key, value).commit(); }

        @Override public boolean remove(String pkg, String key) { return prefs(pkg).edit().remove(key).commit(); }
    }

    /** A family's capability ("light", "frames"): its verbs become the Core operations NAME.VERB. */
    public static void capability(String name, CoreCalls.Capability c) {
        CoreHolder.capability(name, c);
    }

    /** The menu built now, or null. */
    static MenuController builtMenu() {
        Supplier<MenuController> m = sMenu;
        try {
            return m == null ? null : m.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The installed module that implements a feature of this model's menu profile ({@code serves} in its rows), or
     * null: the family's row shows and works only while it is there, in its own place, with the family's own value
     * (Dynamic laser: org.lumen.module.dynamiclight, X50DynamicLight).
     */
    public static String served(String featureId) {
        return ModuleMenu.served(featureId);
    }

    /** {@code w} runs on the main thread at once and whenever the features served by modules change. */
    public static void onServed(Runnable w) {
        try {
            ModuleMenu.watchServed(w);
        } catch (Throwable t) {
            Log.e(TAG, "onServed", t);
        }
    }

    /**
     * The unit's serial as the catalog's tester rows name it: sha256 of "lumen-store:" + serial (the catalog never
     * carries a serial in clear), "" when the serial is unknown.
     */
    static String serialSha256() {
        String s = Device.serial();
        return s.isEmpty() ? "" : Signers.sha256Hex(("lumen-store:" + s).getBytes(StandardCharsets.UTF_8));
    }
}

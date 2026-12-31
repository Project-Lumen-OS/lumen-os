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
import org.lumen.control.Projector;
import org.lumen.projector.panel.MenuController;
import org.lumen.stats.Device;
import org.lumen.system.Reboot;

/**
 * Lumen Core in the projector app: the one place Store modules reach the projector.
 * The projector app starts it once with its menu engine ({@link Projector}, lumen-menu MenuRemote; the network API app
 * reaches the same engine through Core) and the menu it builds; a family adds what only it has with {@link #capability}.
 * Then it serves the provider (LumenCoreProvider) and shows the installed modules' menu rows (ModuleMenu). Main thread
 * for start.
 */
public final class LumenCore {
    private static final String TAG = "LumenCore";

    private static Context sApp;
    private static Supplier<MenuController> sMenu;
    /** The Store modules that run while their run row is on (every family). */
    private static volatile ModuleRuns sRuns;
    /** The family's light under Core ({@link #light}), null on a family without one: the HUD's line shows it. */
    private static volatile LightGovernor sLight;

    private LumenCore() {}

    /**
     * App start: how to reach the menu engine (the store of the values, no view is built for it) and the menu built now (null
     * while there is none).
     */
    public static synchronized void start(Context c, Supplier<Projector> projector, Supplier<MenuController> builtMenu) {
        try {
            sApp = c.getApplicationContext();
            runs().attach(sApp);
            CoreHolder.projector = projector;
            CoreHolder.serialSha256 = LumenCore::serialSha256;
            CoreHolder.lumenCode = () -> (long) Device.release().versionCode;
            // OP_INFO unit: one scrypt run per process (about a second), made now off the main thread and kept
            CoreHolder.unit = Device::unit;
            CoreHolder.stock = LumenCore::stock;
            Thread warm = new Thread(Device::unit, "lumen-core-unit");
            warm.setDaemon(true);
            warm.start();
            sMenu = builtMenu;
            CoreHolder.settings = new PrefsSettings(sApp);
            CoreHolder.calls();                                  // Core's own capabilities (session, settings, events)
            netApiHandover(sApp);                                // the network API's switch and clients, once
            hudHandover(sApp);                                   // the menu's old Picture HUD row, once
            OlderUpdater.start(sApp);                            // an image from before the common statistics choice
            ReadingCaps.install();                               // signal and sensors: what the two panels show
            SystemCaps.install(sApp);                            // how busy the projector is and who takes the most
            OverlayCaps.install(sApp, runs());                   // level 9: the overlay host and the line of the HUD
            org.lumen.projector.panel.FeatureWatch.listen((id, value) -> {   // every row written: an event for modules
                event(CoreProtocol.EV_FEATURE, id + "=" + value);
                if (org.lumen.menu.FeatureId.PICTURE_MODE.id.equals(id)) event(CoreProtocol.EV_PICTURE_MODE, value);
                if (StereoCaps.FEATURE.equals(id)) StereoCaps.menuChanged(value);   // the user's 3D row
            });
            CoreHolder.rowsOf = ModuleMenu::rowsOf;
            CoreHolder.noteChanged = ModuleMenu::noteChanged;    // a running module's live line under its row
            CoreHolder.ROWS.onModuleWrite(ModuleMenu::changed);  // rows.set (level 6): the menu and the runs follow
            ModuleMenu.start(sApp, CoreHolder.ROWS, runs());   // the rows Store modules declare, their runs
            StereoCaps.install();                                // 3D: the family's own path, else the menu's 3D row
            ColorSpaceCaps.install(sApp);                        // Auto colour space: the signal's label and the colour space row
            KernelModulesCaps.install(sApp);                     // Store modules' kernel modules (the image's loader)
            CecCaps.install(sApp);                               // the HDMI-CEC bus, where the framework runs a CEC TV
            IntentFilter screen = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            screen.addAction(Intent.ACTION_SCREEN_ON);
            screen.addAction(Intent.ACTION_SHUTDOWN);
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    boolean on = Intent.ACTION_SCREEN_ON.equals(i.getAction());
                    if (Intent.ACTION_SHUTDOWN.equals(i.getAction())) {
                        if (org.lumen.core.CoreHealth.proves(Reboot.requested(), sSettled)) worked();
                        return;
                    }
                    if (!on && sSettled) worked();
                    ModuleMenu.screen(sApp, on);                     // modules that run stop for the sleep, start on wake
                    event(CoreProtocol.EV_SCREEN, on ? "on" : "off");
                }
            }, screen, Context.RECEIVER_NOT_EXPORTED);
            reportHealth(sApp);                                  // the image's Core watchdog: this Core started
        } catch (Throwable t) {
            Log.e(TAG, "start", t);
        }
    }

    /**
     * The health line of the image's Core watchdog (org.lumen.core.CoreHealth, platform/image/lumen_core_watch.sh): set
     * only when the start above went through, so a Store update of Core that cannot start is taken away.
     */
    private static void reportHealth(Context c) {
        try {
            long vc = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
            String line = org.lumen.core.CoreHealth.line(c.getPackageName(), vc);
            if (!line.isEmpty()) android.os.SystemProperties.set(org.lumen.core.CoreHealth.PROP, line);
            Log.i(TAG, "healthy: " + line);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> sSettled = true, org.lumen.core.CoreHealth.SETTLED_MS);
            sHealth = line;
        } catch (Throwable t) {
            Log.w(TAG, "health line: " + t);
        }
    }

    /** The health line of this Core, null before it is healthy, and whether it has run for {@code SETTLED_MS} since. */
    private static volatile String sHealth;
    private static volatile boolean sSettled;

    /** The user turns the projector off or restarts it: the boots that the watchdog has counted so far were good ones. */
    private static void worked() {
        String line = sHealth;
        if (line == null) return;
        try {
            String prop = org.lumen.core.CoreHealth.PROP_TRIAL;
            if (org.lumen.core.CoreHealth.counts(android.os.SystemProperties.get(prop, ""), line)) android.os.SystemProperties.set(prop, "");
        } catch (Throwable t) {
            Log.w(TAG, "boots of the update: " + t);
        }
    }

    /**
     * The network API ran in this app until it became an app of its own (lumen-netapi Projector.MODULE): its switch
     * and paired clients move once from this app's preferences into that app's store in Core (NetApiHandover), before
     * the first module scan binds it.
     */
    private static void netApiHandover(Context app) {
        android.content.SharedPreferences old = app.getSharedPreferences(Projector.OLD_PREFS, Context.MODE_PRIVATE);
        if (org.lumen.core.NetApiHandover.move(old.getAll(), CoreHolder.STORE)) old.edit().clear().commit();
    }

    /**
     * Picture HUD was a row of the menu until it became a Store module: its switch moves once from this app's
     * preferences into that module's store in Core (HudHandover), before the first module scan.
     */
    private static void hudHandover(Context app) {
        android.content.SharedPreferences old = app.createDeviceProtectedStorageContext()
                .getSharedPreferences(org.lumen.core.HudHandover.OLD_PREFS, Context.MODE_PRIVATE);
        if (org.lumen.core.HudHandover.move(old.getAll(), CoreHolder.STORE)) old.edit().clear().commit();
    }

    /**
     * The family's light under Core (capability "light", LightGovernor): its stock calls, its per model limits and the
     * RAM marks of what modules hold. The lease watchdog runs every quarter lease; the crash handler gives the light
     * back before the system's. Returns the governor (the modules that run, ModuleRuns, and the family's frames use it).
     */
    public static LightGovernor light(LightGovernor.Hal hal, LightGovernor.Limits limits, LightGovernor.Journal journal) {
        LightGovernor g = new LightGovernor(hal, limits, journal, android.os.SystemClock::uptimeMillis, CoreHolder.EVENTS);
        CoreHolder.capability(CoreProtocol.CAP_LIGHT, g);
        sLight = g;
        long every = Math.max(100L, limits.leaseMs / 4);
        new java.util.Timer("LumenCoreLight", true).schedule(new java.util.TimerTask() {
            @Override public void run() { g.tick(); }
        }, every, every);
        Thread.setDefaultUncaughtExceptionHandler(g.onCrash(Thread.getDefaultUncaughtExceptionHandler()));
        return g;
    }

    /** The family's light under Core, null where the family has none (the light in the answers of the HUD). */
    static LightGovernor lightGovernor() { return sLight; }

    /**
     * The signal's transfer for the frames feed of Core API level 9 ("sdr", "pq", "hlg", "" unknown): the family's
     * capture asks it per feed answer; it is what the projector's signal state knows, never a read on the caller's thread.
     */
    public static String transfer() { return OverlayCaps.transfer(); }

    /** An event for modules (CoreProtocol.EV_*): Android asleep or awake, a source change, a feature changed. */
    public static void event(String name, String value) {
        CoreHolder.EVENTS.post(name, value);
    }

    /**
     * The family's HAL thread for the light modules hold (sleep, wake, restore run there) and the app start's restore:
     * what a module left off or dimmed in this boot comes back ({@code bootStart}: the first start of a boot, where the
     * light comes on once). After {@link #light}.
     */
    public static synchronized void lightThread(java.util.concurrent.Executor hal, boolean bootStart) {
        ModuleRuns r = runs();
        r.lightThread(hal);
        CoreHolder.calls().goneThread(hal);        // the kill switch's vendor calls never on the main thread
        r.restore(bootStart);
    }

    /** The modules that run (made at the first ask: a family hands over its light before Core starts). */
    private static synchronized ModuleRuns runs() {
        if (sRuns == null) sRuns = new ModuleRuns();
        return sRuns;
    }

    /** Right before every source switch (the family's source path): the modules' light back, their rules start over. */
    public static void sourceChange(String why) {
        ModuleRuns r = sRuns;
        if (r != null) r.release(why);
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

    /**
     * A family whose stock menu hides 3D while its hardware shows it: its own 3D path for the capability "stereo"
     * (Core API 6), before {@link #start}; every other family gets the menu's stock 3D row there.
     */
    public static void stereo(org.lumen.core.StereoCap.Unit unit) {
        StereoCaps.family(unit);
    }

    /**
     * A family with a colour space control of its own beside the menu's row (its stock closes the row
     * in the AI picture modes) for the capability "colorspace" (Core API 12), before {@link #start}; every other family gets
     * the menu's row there. Offered only where the model's signal rows have the HDMI receiver bridge (its label of the source).
     */
    public static void colorSpace(org.lumen.core.ColorSpaceCap.Path path) {
        ColorSpaceCaps.family(path);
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
     * The unit's serial as the catalog's tester rows name it: sha256 of "lumen-store:" + serial (the catalog never
     * carries a serial in clear), "" when the serial is unknown.
     */
    static String serialSha256() {
        String s = Device.serial();
        return s.isEmpty() ? "" : Signers.sha256Hex(("lumen-store:" + s).getBytes(StandardCharsets.UTF_8));
    }

    /** The version of the projector's own firmware the image runs on (its vendor build), "" unknown. */
    static String stock() {
        try {
            String v = android.os.SystemProperties.get("ro.vendor.build.version.incremental", "");
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }
}

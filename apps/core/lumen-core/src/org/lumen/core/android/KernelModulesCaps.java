// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lumen.core.KernelModules;
import org.lumen.core.KoFile;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleTrust;
import org.lumen.moduleapi.Signers;

/**
 * Capability "kmod" on Android (lumen-core KernelModules): the image's kernel profiles and root loader
 * (platform/image/lumen_kmod.rc / .sh), the module packages' assets, and Core's own wishes of the modules
 * (SharedPreferences "lumen_kmod"). Every family registers it; a unit whose image has no loader or whose kernel has no
 * profile row answers the reason and never asks root. The loads after the boot run on their own thread once
 * sys.boot_completed is 1 (never before: the loader itself starts only then); a module removed takes its kernel modules
 * with it, an updated module that wants them gets its new build.
 */
final class KernelModulesCaps {
    private static final String TAG = "LumenCore";
    static final String PROFILES = "/system/etc/lumen/kprofiles.tsv", HUB_DIR = "/system/etc/lumen/";
    static final String PROP_REQ = "sys.lumen.kmod.req", PROP_DONE = "sys.lumen.kmod.done";
    static final String[] STOCK_DIRS = {"/vendor/lib/modules", "/vendor_dlkm/lib/modules", "/odm/lib/modules"};
    static final int MAX_STOCK = 6, MAX_ROWS_BYTES = 16 * 1024;

    private static volatile KernelModules sCap;

    private KernelModulesCaps() {}

    static synchronized void install(Context app) {
        if (sCap != null) return;
        Handler main = new Handler(Looper.getMainLooper());                 // only its clock: the job itself has a thread of its own
        KernelModules cap = new KernelModules(new AndroidUnit(app), (job, afterMs) -> main.postDelayed(() -> background(job), afterMs));
        sCap = cap;
        CoreHolder.capability(CoreProtocol.CAP_KMOD, cap);
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String pkg = i.getData() == null ? null : i.getData().getSchemeSpecificPart();
                if (pkg == null) return;
                boolean replacing = i.getBooleanExtra(Intent.EXTRA_REPLACING, false);
                if (Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction()) && !replacing) background(() -> cap.removed(pkg));
                else if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction()) && replacing) background(() -> cap.updated(pkg));
                else if (Intent.ACTION_PACKAGE_CHANGED.equals(i.getAction())) {
                    if (ModuleMenu.switchedOff(c, pkg)) background(() -> cap.off(pkg));
                    else background(() -> cap.updated(pkg));                      // on again: what it wants goes in
                }
            }
        }, f, Context.RECEIVER_NOT_EXPORTED);
        if ("1".equals(SystemProperties.get("sys.boot_completed", ""))) {
            background(KernelModulesCaps::bootLoad);
        } else {
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    c.unregisterReceiver(this);
                    background(KernelModulesCaps::bootLoad);
                }
            }, new IntentFilter(Intent.ACTION_BOOT_COMPLETED), Context.RECEIVER_EXPORTED);
        }
    }

    private static void bootLoad() {
        KernelModules c = sCap;
        if (c == null) return;
        for (String s : c.bootLoad()) Log.i(TAG, "kmod after boot: " + s);
    }

    private static void background(Runnable r) {
        Thread t = new Thread(() -> {
            try {
                r.run();
            } catch (Throwable x) {
                Log.e(TAG, "kmod", x);
            }
        }, "lumen-kmod");
        t.setDaemon(true);
        t.start();
    }

    /** The Android side of KernelModules. */
    static final class AndroidUnit implements KernelModules.Unit {
        private final Context app;
        private final SharedPreferences prefs;
        private final File dir;

        AndroidUnit(Context app) {
            this.app = app;
            this.prefs = app.getSharedPreferences("lumen_kmod", Context.MODE_PRIVATE);
            this.dir = new File(app.getFilesDir(), "lumen_kmod");
        }

        @Override public String profiles() {
            byte[] b = read(new File(PROFILES), 256 * 1024);
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        }

        @Override public String banner() {
            byte[] b = read(new File("/proc/version"), 4096);
            return b == null ? null : new String(b, StandardCharsets.UTF_8).trim();
        }

        @Override public boolean modulesDisabled() {
            byte[] b = read(new File("/proc/sys/kernel/modules_disabled"), 64);
            return b == null || !"0".equals(new String(b, StandardCharsets.UTF_8).trim());
        }

        @Override public List<byte[]> stockModules() {
            List<byte[]> out = new ArrayList<>();
            for (String d : STOCK_DIRS) {
                String[] names = new File(d).list();
                if (names == null) continue;
                Arrays.sort(names);
                for (String n : names) {
                    if (!n.endsWith(".ko")) continue;
                    byte[] b = read(new File(d, n), KoFile.MAX_BYTES);
                    if (b != null) out.add(b);
                    if (out.size() >= MAX_STOCK) return out;
                }
            }
            return out;
        }

        @Override public boolean trusted(String pkg) {
            try {
                PackageManager pm = app.getPackageManager();
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                Set<String> moduleCerts = CoreGuard.moduleCerts(app);
                Set<String> imageCerts = Signers.set(CoreGuard.digests(app, app.getPackageName()));
                return ModuleTrust.module(pkg, CoreGuard.digests(pi.signingInfo), moduleCerts, imageCerts);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                return false;
            }
        }

        @Override public boolean enabled(String pkg) { return !ModuleMenu.switchedOff(app, pkg); }

        @Override public boolean installed(String pkg) {
            try {
                app.getPackageManager().getPackageInfo(pkg, 0);
                return true;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        }

        @Override public String rows(String pkg) {
            byte[] b = asset(pkg, CoreProtocol.KMOD_ASSET, MAX_ROWS_BYTES);
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        }

        @Override public byte[] asset(String pkg, String path) {
            return asset(pkg, path, KoFile.MAX_BYTES);
        }

        private byte[] asset(String pkg, String path, int max) {
            try {
                Context mc = app.createPackageContext(pkg, 0);
                try (InputStream in = mc.getAssets().open(path)) {
                    return readAll(in, max);
                }
            } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
                return null;
            }
        }

        @Override public byte[] hub(String file) {
            if (file == null || file.contains("/")) return null;
            return read(new File(HUB_DIR + file), KoFile.MAX_BYTES);
        }

        @Override public int installOrder(String pkg) {
            try {
                PackageManager pm = app.getPackageManager();
                long mine = pm.getPackageInfo(pkg, 0).firstInstallTime;
                int n = 1;
                for (String k : keys("want.")) {
                    String other = k.substring(5);
                    if (other.equals(pkg)) continue;
                    try {
                        PackageInfo o = pm.getPackageInfo(other, 0);
                        if (o.firstInstallTime < mine || (o.firstInstallTime == mine && other.compareTo(pkg) < 0)) n++;
                    } catch (PackageManager.NameNotFoundException ignored) {
                        // gone: not counted
                    }
                }
                return n;
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                return 0;
            }
        }

        @Override public long coreVersion() {
            try {
                return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).getLongVersionCode();
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                return 0L;
            }
        }

        @Override public String ask(String req, String request, Map<String, byte[]> files) throws Exception {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no " + dir);
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (f.getName().endsWith(".ko") && !files.containsKey(f.getName().replace(".ko", ""))) f.delete();
            for (Map.Entry<String, byte[]> e : files.entrySet()) write(new File(dir, e.getKey() + ".ko"), e.getValue());
            File result = new File(dir, "result");
            write(result, new byte[0]);                       // Core makes it; the loader only writes into it
            write(new File(dir, "req"), request.getBytes(StandardCharsets.UTF_8));
            if (!KernelModules.await(() -> SystemProperties.set(PROP_REQ, req),
                    () -> SystemProperties.get(PROP_DONE, "").startsWith(req + " "), SystemClock::uptimeMillis, SystemClock::sleep)) {
                Log.w(TAG, "kmod: no answer for " + req);
                return null;
            }
            byte[] b = read(result, 64 * 1024);
            for (String sha : files.keySet()) new File(dir, sha + ".ko").delete();
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        }

        @Override public String get(String key) {
            return prefs.getString(key, null);
        }

        @Override public boolean put(String key, String value) { return prefs.edit().putString(key, value).commit(); }

        @Override public void remove(String key) {
            prefs.edit().remove(key).commit();
        }

        @Override public List<String> keys(String prefix) {
            return prefs.getAll().keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
        }

        private static void write(File f, byte[] b) throws IOException {
            File tmp = new File(f.getPath() + ".new");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(b);
                out.getFD().sync();
            }
            if (!tmp.renameTo(f)) throw new IOException("rename " + f);
        }

        private static byte[] read(File f, int max) {
            try (InputStream in = new FileInputStream(f)) {
                return readAll(in, max);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }

        private static byte[] readAll(InputStream in, int max) throws IOException {
            byte[] b = in.readNBytes(max + 1);
            return b.length > max ? null : b;
        }
    }
}

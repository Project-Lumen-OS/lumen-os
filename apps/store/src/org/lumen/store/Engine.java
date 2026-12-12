// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import org.lumen.moduleapi.CoreClient;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;

/**
 * Lumen Store's work: the unit's facts from Lumen Core, the catalog and its
 * signature from the Lumen server (accepted only when the signature is the Lumen module key's and its serial is not
 * older than the last accepted one; a copy is kept for offline use and checked again when read), the offers
 * (Access.decide over what is installed), downloads checked against their row (Access.check) and the PackageInstaller
 * sessions. One worker thread; listeners on the main thread.
 */
final class Engine {
    static final String TAG = Installer.TAG;

    interface Listener {
        void onStoreChanged();
    }

    enum Phase { IDLE, LOADING, READY, OFFLINE, BAD }

    private static Engine sInstance;

    static synchronized Engine get(Context c) {
        if (sInstance == null) sInstance = new Engine(c.getApplicationContext());
        return sInstance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> new Thread(r, "store-work"));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, StoreView.Op> ops = new ConcurrentHashMap<>();
    private volatile Phase phase = Phase.IDLE;
    private volatile Catalog catalog;
    private volatile Access.Unit unit = new Access.Unit("", 0, CoreProtocol.API, "");
    private volatile List<Access.Offer> offers = Collections.emptyList();
    private volatile Map<String, String> installedNames = Collections.emptyMap();
    private String moduleKey;
    private List<X509Certificate> certs = Collections.emptyList();

    private Engine(Context app) {
        this.app = app;
        this.prefs = app.getSharedPreferences("store", Context.MODE_PRIVATE);
        try (InputStream in = app.getAssets().open("lumen_store/module.x509.pem")) {
            X509Certificate c = CatalogSig.cert(read(in, 64 * 1024));
            certs = Collections.singletonList(c);
            moduleKey = Signers.sha256Hex(c.getEncoded());
        } catch (Exception e) {
            Log.e(TAG, "no module certificate: nothing can be trusted", e);
        }
    }

    void addListener(Listener l) { listeners.add(l); }

    void removeListener(Listener l) { listeners.remove(l); }

    Phase phase() { return phase; }

    long lastCheck() { return prefs.getLong("last_check", 0); }

    StoreView view() { return StoreView.of(offers, installedNames, new HashMap<>(ops)); }

    void refresh() { work.execute(this::load); }

    void install(Access.Offer o) { work.execute(() -> installNow(o)); }

    void remove(Access.Offer o) {
        if (!o.removable) return;
        ops.put(o.module.pkg, new StoreView.Op(StoreView.Op.Kind.REMOVING, 0));
        changed();
        work.execute(() -> Installer.uninstall(app, o.module.pkg));
    }

    /** PackageInstaller's answer for a package: the offers read again. */
    void onSessionResult(String pkg, String op, boolean ok) {
        if (pkg == null) return;
        if (ok) ops.remove(pkg);
        else ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.FAILED, 0));
        work.execute(() -> {
            Catalog c = catalog;
            if (c != null) offers = decide(c);
            changed();
        });
    }

    /** The daily check (UpdateJob): what is automatic, unless something plays. True = it waited (run again later). */
    boolean runAutomatic(BooleanSupplier playing) {
        load();
        for (Access.Offer o : offers) {
            if (!o.automatic || o.build == null) continue;
            if (playing.getAsBoolean()) return true;
            installNow(o);
        }
        return false;
    }

    // ------------------------------------------------------------------ the catalog
    private void load() {
        phase = Phase.LOADING;
        changed();
        unit = unit();
        // the facts the catalog rows are matched against, for a tester: adb logcat -d -s LumenStore
        Log.i(TAG, "unit: model " + unit.model + ", Lumen code " + unit.lumenCode + ", Core API " + unit.coreApi);
        String url = catalogUrl();
        Catalog fresh = null;
        boolean online = true, bad = false;
        try {
            byte[] json = fetch(url, 2 * 1024 * 1024);
            byte[] sig = fetch(url + ".sig", 4096);
            fresh = accept(json, sig, true);
            bad = fresh == null;
        } catch (IOException e) {
            online = false;
            Log.w(TAG, "catalog: " + e);
        }
        Catalog c = fresh != null ? fresh : cached();
        if (c != null) {
            catalog = c;
            offers = decide(c);
        }
        if (fresh != null) prefs.edit().putLong("last_check", System.currentTimeMillis()).apply();
        phase = !online ? Phase.OFFLINE : bad ? Phase.BAD : Phase.READY;
        changed();
    }

    /** The catalog of these bytes when its signature and serial hold (kept as the offline copy if {@code keep}), else null. */
    private Catalog accept(byte[] json, byte[] sig, boolean keep) {
        if (moduleKey == null || !CatalogSig.verify(json, sig, certs)) {
            Log.w(TAG, "catalog signature refused");
            return null;
        }
        Catalog c;
        try {
            c = Catalog.parse(new String(json, StandardCharsets.UTF_8), moduleKey);
        } catch (Catalog.Bad e) {
            Log.w(TAG, "catalog refused: " + e.getMessage());
            return null;
        }
        long last = prefs.getLong("serial", 0);
        if (c.serial < last) {
            Log.w(TAG, "catalog serial " + c.serial + " older than " + last + ": refused");
            return null;
        }
        Log.i(TAG, "catalog serial " + c.serial + ", " + c.modules.size() + " entries" + (keep ? "" : " (the kept copy)"));
        if (keep) {
            try {
                Files.write(new File(app.getFilesDir(), "catalog.json").toPath(), json);
                Files.write(new File(app.getFilesDir(), "catalog.json.sig").toPath(), sig);
                prefs.edit().putLong("serial", c.serial).apply();
            } catch (IOException e) {
                Log.w(TAG, "catalog copy: " + e);
            }
        }
        return c;
    }

    private Catalog cached() {
        try {
            byte[] json = Files.readAllBytes(new File(app.getFilesDir(), "catalog.json").toPath());
            byte[] sig = Files.readAllBytes(new File(app.getFilesDir(), "catalog.json.sig").toPath());
            return accept(json, sig, false);
        } catch (IOException e) {
            return null;
        }
    }

    private String catalogUrl() {
        try (InputStream in = app.getAssets().open("lumen_store/catalog_url.txt")) {
            return new String(read(in, 4096), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /** The unit's facts from Lumen Core (empty facts without a Core: then only builds for every model show). */
    private Access.Unit unit() {
        Bundle b = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        if (!CoreClient.ok(b)) {
            Log.w(TAG, "Lumen Core: " + b.getString(CoreProtocol.KEY_ERROR));
            return new Access.Unit("", 0, CoreProtocol.API, "");
        }
        return new Access.Unit(b.getString(CoreProtocol.KEY_MODEL), b.getLong(CoreProtocol.KEY_LUMEN_CODE, 0),
                b.getInt(CoreProtocol.KEY_API, CoreProtocol.API), b.getString(CoreProtocol.KEY_SERIAL_SHA256));
    }

    private List<Access.Offer> decide(Catalog c) {
        List<Access.Offer> out = new ArrayList<>();
        Map<String, String> names = new HashMap<>();
        PackageManager pm = app.getPackageManager();
        for (Catalog.Module m : c.modules) {
            Access.Installed in = Access.ABSENT;
            try {
                PackageInfo pi = pm.getPackageInfo(m.pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                boolean system = pi.applicationInfo != null && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                in = new Access.Installed(true, pi.getLongVersionCode(), signers(pi), system);
                names.put(m.pkg, pi.versionName == null ? "" : pi.versionName);
            } catch (PackageManager.NameNotFoundException e) {
                // not installed
            }
            out.add(Access.decide(m, unit, in, moduleKey));
        }
        installedNames = names;
        return out;
    }

    private static Set<String> signers(PackageInfo pi) {
        Set<String> out = new HashSet<>();
        if (pi == null || pi.signingInfo == null) return out;
        android.content.pm.Signature[] s = pi.signingInfo.hasMultipleSigners() ? pi.signingInfo.getApkContentsSigners()
                : pi.signingInfo.getSigningCertificateHistory();
        if (s == null || s.length == 0) return out;
        if (pi.signingInfo.hasMultipleSigners()) for (android.content.pm.Signature x : s) out.add(Signers.sha256Hex(x.toByteArray()));
        else out.add(Signers.sha256Hex(s[s.length - 1].toByteArray()));
        return out;
    }

    // ------------------------------------------------------------------ install
    private void installNow(Access.Offer o) {
        Catalog.Build b = o.build;
        if (b == null) return;
        String pkg = o.module.pkg;
        File apk = new File(app.getCacheDir(), pkg + "-" + b.versionCode + ".apk");
        try {
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 0));
            changed();
            String sha = download(b.url, apk, b.size, pkg);
            PackageInfo pi = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            String why = Access.check(o.module, b, sha, apk.length(), pi == null ? null : pi.packageName,
                    pi == null ? -1 : pi.getLongVersionCode(), signers(pi));
            if (why != null) throw new IOException("check failed: " + why);
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
            changed();
            Installer.install(app, pkg, apk);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "install " + pkg + ": " + e);
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.FAILED, 0));
            changed();
        } finally {
            if (!apk.delete() && apk.exists()) Log.w(TAG, "left " + apk);
        }
    }

    /** Downloads at most {@code size} bytes to {@code to}; returns the sha256 of what arrived. */
    private String download(String url, File to, long size, String pkg) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            long got = 0;
            int shown = -1;
            for (int n; (n = in.read(buf)) > 0; ) {
                got += n;
                if (got > size) throw new IOException("larger than the catalog says");
                md.update(buf, 0, n);
                out.write(buf, 0, n);
                int pct = (int) (got * 100 / size);
                if (pct != shown) {
                    shown = pct;
                    ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, pct));
                    changed();
                }
            }
            StringBuilder h = new StringBuilder();
            for (byte x : md.digest()) h.append(String.format("%02x", x & 0xff));
            return h.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] fetch(String url, int max) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            return read(in, max);
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("not https: " + url);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code + " " + url);
        }
        return c;
    }

    private static byte[] read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            b.write(buf, 0, n);
            if (b.size() > max) throw new IOException("larger than " + max);
        }
        return b.toByteArray();
    }

    private void changed() {
        main.post(() -> {
            for (Listener l : listeners) l.onStoreChanged();
        });
    }
}

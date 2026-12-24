// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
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

import org.lumen.moduleapi.CoreClient;
import org.lumen.privacy.NoContact;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;

/**
 * Lumen Store's work: the unit's facts from Lumen Core, the catalog and its
 * signature from the Lumen server (accepted only when the signature is the Lumen module key's and its serial is not
 * older than the last accepted one; a copy is kept for offline use and checked again when read), the offers
 * (Access.decide over what is installed), downloads checked against their row (Access.check) and the PackageInstaller
 * sessions. One worker thread; listeners on the main thread.
 */
final class Engine implements PassportView.Extras {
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
    private volatile String deviceName = "", osVersion = "";
    /**
     * The unit's UnitId as Lumen Core answers it (key {@link #CORE_UNIT} of its info; apps/core/lumen-privacy UnitId, the
     * privacy-safe value of the serial), the unit an entitlement names; "" while Core does not answer it, and then no
     * entitlement holds on this unit (every entitled entry stays hidden).
     */
    private volatile String unitId = "";
    /** The info key of the unit's UnitId (Lumen Core OP_INFO). */
    static final String CORE_UNIT = "unit";
    private volatile boolean coreRows;
    /** Art pictures (catalog format 3) by sha256: fetched on their own thread so an APK download never holds them. */
    private final ExecutorService artWork = Executors.newSingleThreadExecutor(r -> new Thread(r, "store-art"));
    private final Map<String, Bitmap> artPictures = new ConcurrentHashMap<>();
    private final Set<String> artAsked = ConcurrentHashMap.newKeySet();
    private String moduleKey;
    private List<X509Certificate> certs = Collections.emptyList();

    /** the app context the network gate reads the switch "No contact with Lumen servers" from (NoContact) */
    private static volatile Context sNet;

    private Engine(Context app) {
        this.app = app;
        sNet = app;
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

    /** The showcase of the offers now (tabs and cards, Shelf). */
    Shelf shelf() { return Shelf.of(offers, view()); }

    /** The unit's product name and Lumen OS version as Core reports them ("" until the first check). */
    String deviceName() { return deviceName; }

    String osVersion() { return osVersion; }

    @Override
    public boolean coreRows() { return coreRows; }

    /**
     * The checked picture of {@code a}: from memory, else fetched once in the background (kept in files/art by sha256)
     * and the screens redraw when it arrives; null meanwhile, when none is named, or when it failed its check.
     */
    @Override
    public Bitmap art(Catalog.Art a) {
        if (a == null) return null;
        Bitmap b = artPictures.get(a.sha256);
        if (b == null && artAsked.add(a.sha256)) artWork.execute(() -> loadArt(a));
        return b;
    }

    private File artFile(String sha256) {
        return new File(new File(app.getFilesDir(), "art"), sha256 + ".png");
    }

    private void loadArt(Catalog.Art a) {
        File f = artFile(a.sha256);
        try {
            byte[] data = f.isFile() ? Files.readAllBytes(f.toPath()) : null;
            if (data == null || a.problem(data) != null) {    // not kept yet (or the copy went bad): from the server
                data = fetchArt(a);
                String why = a.problem(data);
                if (why != null) {
                    Log.w(TAG, "art " + a.url + " refused: " + why);
                    return;
                }
                Files.createDirectories(f.getParentFile().toPath());
                Files.write(f.toPath(), data);
            }
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (b == null) {
                Log.w(TAG, "art " + a.url + ": not a picture");
                return;
            }
            artPictures.put(a.sha256, b);
            changed();
        } catch (IOException e) {
            Log.w(TAG, "art " + a.url + ": " + e);
            artAsked.remove(a.sha256);                        // offline now: asked again when a screen shows it
        }
    }

    private static byte[] fetchArt(Catalog.Art a) throws IOException {
        return fetch(a.url, (int) a.size);
    }

    /** Drops the kept art files the catalog no longer names. */
    private void pruneArt(Catalog c) {
        Set<String> named = new HashSet<>();
        for (Catalog.Module m : c.modules) for (Catalog.Build b : m.builds) if (b.art != null) named.add(b.art.sha256 + ".png");
        File[] kept = new File(app.getFilesDir(), "art").listFiles();
        if (kept == null) return;
        for (File f : kept) if (!named.contains(f.getName()) && !f.delete()) Log.w(TAG, "art copy " + f + " stays");
    }

    void refresh() { work.execute(this::load); }

    void install(Access.Offer o) { work.execute(() -> installNow(o)); }

    /**
     * The offer whose page confirms what {@code pressed} asks for (Access.confirmPage): a module that needs a newer Lumen
     * Core opens the Core's page, where the user confirms the Core update itself; null when the catalog has none.
     */
    Access.Offer confirmPage(Access.Offer pressed) {
        Access.Offer o = Access.confirmPage(pressed, offers);
        if (o == null && pressed != null) Log.w(TAG, "no Core update for " + pressed.module.pkg);
        return o;
    }

    void remove(Access.Offer o) {
        if (!o.removable) return;
        ops.put(o.module.pkg, new StoreView.Op(StoreView.Op.Kind.REMOVING, 0));
        changed();
        work.execute(() -> Installer.uninstall(app, o.module.pkg));
    }

    /** PackageInstaller's answer for a package: the offers read again (a staged Core update: kept until the restart). */
    void onSessionResult(String pkg, String op, boolean ok) {
        if (pkg == null) return;
        if (ok) ops.remove(pkg);
        else ops.put(pkg, StoreView.Op.failed(Installer.OP_REMOVE.equals(op) ? StoreView.Op.Why.REMOVE : StoreView.Op.Why.INSTALL));
        work.execute(() -> {
            if (Installer.OP_STAGE.equals(op)) staged(pkg, ok);
            Catalog c = catalog;
            if (c != null) offers = decide(c);
            changed();
        });
    }

    /**
     * A Core update staged (ready for the next restart): kept with its version until then, and the projector asked to
     * restart instead of sleeping at the next turn-off where its Core has that path (OtaStateReceiver of the projector
     * app: the update's way since Lumen OS 1.0); elsewhere it takes effect at the next real restart.
     */
    private void staged(String pkg, boolean ok) {
        long vc = prefs.getLong("staging." + pkg, 0);
        if (!ok || vc <= 0) {
            prefs.edit().remove("staging." + pkg).apply();
            return;
        }
        prefs.edit().putLong("staged." + pkg, vc).remove("staging." + pkg).apply();
        Log.i(TAG, "Core " + pkg + " " + vc + " staged: it takes effect at the next restart");
        try {
            // for this one package, and without a permission for the receiver: Core defines OTA_STATE and does not hold it, so Android dropped the request
            app.sendBroadcast(new android.content.Intent(OTA_STATE).setPackage(pkg).putExtra(REBOOT_WHEN_OFF, whenOff(Restart.live())));
        } catch (RuntimeException e) {
            Log.w(TAG, "restart when turned off: " + e);
        }
    }

    /**
     * Whether the next turn-off may be a restart. Not in Lumen OS Live: there it would end Live and drop the update, so an earlier request is taken
     * back, and only the button of the page restarts (Restart).
     */
    static boolean whenOff(boolean live) { return !live; }

    /** The projector app's update hook (org.lumen.projector power.OtaStateReceiver). */
    static final String OTA_STATE = "org.lumen.projector.action.OTA_STATE";
    static final String REBOOT_WHEN_OFF = "reboot_when_off";

    /**
     * Core updates waiting for the restart: version by package, only while Android still holds a ready staged session. 0 for one whose version is not
     * known here, because its result came while the Store itself was replaced.
     */
    private Map<String, Long> stagedCore() {
        Map<String, Long> out = new HashMap<>();
        try {
            for (android.content.pm.PackageInstaller.SessionInfo s : app.getPackageManager().getPackageInstaller().getStagedSessions()) {
                String pkg = s.getAppPackageName();
                if (pkg == null || !s.isStagedSessionReady() || s.isStagedSessionApplied() || s.isStagedSessionFailed()) continue;
                out.put(pkg, prefs.getLong("staged." + pkg, 0));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "staged sessions: " + e);
        }
        return out;
    }

    /**
     * The daily check (UpdateJob): the catalog read again, nothing installed (2026-12-15, promised on AVS: no
     * update of a module, an app or Lumen Core installs without the user's confirmation). What waits shows in the
     * Updates tab and on each page, which names the version, what is new and the file's sha256 before its button
     * (DetailView). Returns how many offers wait.
     */
    int checkDaily() {
        load();
        int n = Access.waiting(offers);
        Log.i(TAG, "daily check: " + n + " waiting for the user's confirmation");
        return n;
    }

    // ------------------------------------------------------------------ the catalog
    private void load() {
        phase = Phase.LOADING;
        changed();
        unit = unit();
        about();
        // the facts the catalog rows are matched against, for a tester: adb logcat -d -s LumenStore
        Log.i(TAG, "unit: model " + unit.model + ", Lumen code " + unit.lumenCode + ", Core API " + unit.coreApi
                + ", unit " + (unitId.isEmpty() ? "unknown" : unitId));
        String url = catalogUrl();
        Catalog fresh = null;
        boolean online = true, bad = false;
        if (NoContact.on(app)) {
            // "No contact with Lumen servers" (lumen-privacy NoContact): the kept copy only, no request at all
            online = false;
            Log.i(TAG, "catalog: no contact with Lumen servers, the kept copy only");
        } else try {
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
        if (fresh != null) {
            pruneArt(fresh);
            prefs.edit().putLong("last_check", System.currentTimeMillis()).apply();
        }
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

    /**
     * The unit's facts from Lumen Core (empty facts without a Core: then only builds for every model show, and never a
     * Core update), with what the image's Core watchdog decided: the Core versions it rolled back here, and whether the
     * image has it at all (no watchdog, no Core update).
     */
    private Access.Unit unit() {
        Set<Long> refused = CoreUpdate.refused(prop(CoreUpdate.PROP_REFUSED));
        boolean watch = new File(CoreUpdate.WATCH_SCRIPT).isFile();
        if (!refused.isEmpty()) Log.i(TAG, "Core versions rolled back here: " + refused + " (" + prop(CoreUpdate.PROP_ROLLBACK) + ")");
        Bundle b = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        java.util.List<String> abis = java.util.Arrays.asList(android.os.Build.SUPPORTED_ABIS);   // a build's abis (format 4)
        if (!CoreClient.ok(b)) {
            Log.w(TAG, "Lumen Core: " + b.getString(CoreProtocol.KEY_ERROR));
            return new Access.Unit("", 0, CoreProtocol.API, "", refused, watch, abis);
        }
        return new Access.Unit(b.getString(CoreProtocol.KEY_MODEL), b.getLong(CoreProtocol.KEY_LUMEN_CODE, 0),
                b.getInt(CoreProtocol.KEY_API, CoreProtocol.API), b.getString(CoreProtocol.KEY_SERIAL_SHA256), refused, watch, abis,
                b.getString(CORE_UNIT));
    }

    /** A system property ("" when unreadable): the Store is platform-signed, android.os.SystemProperties is open to it. */
    static String prop(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : v.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /**
     * The product name and Lumen OS version for the Store's header (Core API level 5 names them; "" before), and
     * whether Core serves module rows (the rows capability, level 4): only then the pin places are named.
     */
    private void about() {
        Bundle b = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        if (!CoreClient.ok(b)) {
            coreRows = false;
            unitId = "";
            return;
        }
        deviceName = nz(b.getString(CoreProtocol.KEY_NAME));
        osVersion = nz(b.getString(CoreProtocol.KEY_LUMEN));
        unitId = nz(b.getString(CORE_UNIT));
        String[] caps = b.getStringArray(CoreProtocol.KEY_CAPABILITIES);
        coreRows = caps != null && java.util.Arrays.asList(caps).contains(CoreProtocol.CAP_ROWS);
    }

    private static String nz(String s) { return s == null ? "" : s.trim(); }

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
            out.add(Access.decide(Entitlement.gate(m, entitlement(m) != null), unit, in, moduleKey));
        }
        installedNames = names;
        return Access.coreFirst(out, unit, stagedCore());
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

    // ------------------------------------------------------------------ entitlements
    /** Where the unit keeps the entitlement tokens it holds: one file per entry, ID.token. */
    private File entitlements() { return new File(app.getFilesDir(), "entitlements"); }

    /** The token the unit keeps for entry {@code item}, as a list of none or one (an unreadable file counts as none). */
    private List<String> tokens(String item) {
        List<String> out = new ArrayList<>();
        File f = new File(entitlements(), item + ".token");
        if (!f.isFile()) return out;
        try (InputStream in = new FileInputStream(f)) {
            out.add(new String(read(in, Entitlement.MAX_TOKEN), StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "entitlement " + f.getName() + ": " + e);
        }
        return out;
    }

    /** The token that lets this unit have entitled entry {@code m} now, null when none does (or {@code m} is free). */
    private String entitlement(Catalog.Module m) {
        if (m.access != Catalog.Terms.ENTITLED) return null;
        return Entitlement.best(tokens(m.id), m.id, unitId, unit.model, System.currentTimeMillis() / 1000, certs);
    }

    /**
     * Keeps {@code token} when it is an entitlement for this unit that holds now (EntitleReceiver), unless the unit
     * already keeps one for that entry that runs longer, and reads the offers again; anything else is refused and only
     * logged. {@code done} runs on the worker when it is over.
     */
    void entitle(String token, Runnable done) {
        work.execute(() -> {
            try {
                if (unit.model.isEmpty()) {                   // before the first catalog check: the unit's facts first
                    unit = unit();
                    about();
                }
                long now = System.currentTimeMillis() / 1000;
                Entitlement e = Entitlement.read(token, certs);
                if (!e.holds(e.item, unitId, unit.model, now)) {
                    Log.w(TAG, "entitlement for " + e.item + " refused: not for this unit, or expired");
                    return;
                }
                File f = new File(entitlements(), e.item + ".token");
                List<String> both = tokens(e.item);
                both.add(token);
                String keep = Entitlement.best(both, e.item, unitId, unit.model, now, certs);
                Files.createDirectories(f.getParentFile().toPath());
                Files.write(f.toPath(), keep.getBytes(StandardCharsets.UTF_8));
                Log.i(TAG, "entitlement for " + e.item + " kept, until " + e.expires);
                Catalog c = catalog;
                if (c != null) offers = decide(c);
                changed();
            } catch (Entitlement.Bad e) {
                Log.w(TAG, "entitlement refused: " + e.getMessage());
            } catch (IOException e) {
                Log.w(TAG, "entitlement: " + e);
            } finally {
                done.run();
            }
        });
    }

    // ------------------------------------------------------------------ install
    private void installNow(Access.Offer o) {
        Catalog.Build b = o.build;
        if (b == null) return;
        String pkg = o.module.pkg;
        File apk = new File(app.getCacheDir(), pkg + "-" + b.versionCode + ".apk");
        StoreView.Op.Why stage = StoreView.Op.Why.DOWNLOAD;     // where a failure stops (the page says why)
        try {
            boolean entitled = o.module.access == Catalog.Terms.ENTITLED;
            String token = entitled ? entitlement(o.module) : null;
            if (entitled && token == null) {                    // held when offered, gone since (expired, removed)
                stage = StoreView.Op.Why.CHECK;
                throw new IOException("no entitlement for " + o.module.id + " on this unit");
            }
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 0));
            changed();
            String sha = download(b.url, apk, b.size, pkg, token);
            stage = StoreView.Op.Why.CHECK;
            int flags = PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_PERMISSIONS;
            PackageInfo pi = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), flags);
            String why = Access.check(o.module, b, sha, apk.length(), pi == null ? null : pi.packageName,
                    pi == null ? -1 : pi.getLongVersionCode(), signers(pi));
            if (why == null && entitled) {                      // GPL: an entitled APK never carries a kernel part
                try (InputStream in = new FileInputStream(apk)) {
                    why = Entitlement.apkProblem(o.module, in);
                }
            }
            boolean core = o.module.kind == Catalog.Kind.CORE;
            if (why == null && core) why = Access.checkCore(b, requested(pi), factoryPermissions(pkg));
            if (why != null) throw new IOException("check failed: " + why);
            stage = StoreView.Op.Why.INSTALL;
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
            changed();
            if (core) {                       // a persistent system app: Android takes its update only as a staged install
                prefs.edit().putLong("staging." + pkg, b.versionCode).apply();
                Installer.stage(app, pkg, apk);
            } else {
                Installer.install(app, pkg, apk);
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "install " + pkg + ": " + e);
            ops.put(pkg, StoreView.Op.failed(stage));
            changed();
        } finally {
            if (!apk.delete() && apk.exists()) Log.w(TAG, "left " + apk);
        }
    }

    /** The permissions an APK requests (its uses-permission rows), null when Android could not read it. */
    private static Set<String> requested(PackageInfo pi) {
        if (pi == null) return null;
        Set<String> out = new java.util.TreeSet<>();
        if (pi.requestedPermissions != null) Collections.addAll(out, pi.requestedPermissions);
        return out;
    }

    /** What the image's own Core (the factory copy under the update) requests, null when it cannot be read. */
    private Set<String> factoryPermissions(String pkg) {
        try {
            return requested(app.getPackageManager().getPackageInfo(pkg,
                    PackageManager.MATCH_FACTORY_ONLY | PackageManager.GET_PERMISSIONS));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /**
     * Downloads at most {@code size} bytes to {@code to}; returns the sha256 of what arrived. {@code token}: the unit's
     * entitlement for an entitled build (the endpoint serves it only against a token that holds), else null.
     */
    private String download(String url, File to, long size, String pkg, String token) throws IOException {
        HttpURLConnection c = open(url, token, MAX_REDIRECTS);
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
        HttpURLConnection c = open(url, null, 0);
        try (InputStream in = c.getInputStream()) {
            return read(in, max);
        } finally {
            c.disconnect();
        }
    }

    /**
     * How many https redirects an APK download follows: an app's file may live on its developer's release page (Lumen
     * Play on GitHub releases answers with a redirect to its file host). The catalog and art never follow one, and the
     * file still has to match the signed catalog's sha256, size, package, version and signer (Access.check).
     */
    static final int MAX_REDIRECTS = 5;

    /**
     * A GET of {@code url} that answered 200, after at most {@code redirects} https redirects; {@code token}: an
     * entitlement sent in its header (Entitlement.HEADER) to {@code url} only, never on to where it redirects.
     */
    private static HttpURLConnection open(String url, String token, int redirects) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("not https: " + url);
        // the catalog, its pictures and every build: none while "No contact with Lumen servers" is on
        Context net = sNet;
        if (net == null || !NoContact.allows(net, url)) throw new IOException("no contact with Lumen servers: " + url);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (token != null) c.setRequestProperty(Entitlement.HEADER, token);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        String to = c.getHeaderField("Location");
        if (redirects > 0 && redirect(code) && to != null) {
            c.disconnect();
            return open(new URL(new URL(url), to).toString(), null, redirects - 1);   // https only (checked above)
        }
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code + " " + url);
        }
        return c;
    }

    private static boolean redirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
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

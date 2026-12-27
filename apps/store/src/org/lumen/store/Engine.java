// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.lumen.download.HttpRequest;
import org.lumen.download.ParallelDownload;
import org.lumen.moduleapi.CoreClient;
import org.lumen.privacy.NoContact;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;

/**
 * Lumen Store's work: the unit's facts from Lumen Core, the catalog ({@link SignedCatalog}), the offers (Access.decide over what is
 * installed), downloads checked against their row (Access.check) and the PackageInstaller sessions. The state that the screens show is
 * here. One worker thread; listeners on the main thread. Requests go out through {@link StoreNet}, pictures are {@link StoreArt}'s.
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
    /** The downloads that go on or wait for the worker, by package. Each has an object of its own, so one that was cancelled is not taken for the next. */
    private final Map<String, Object> downloads = new HashMap<>();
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
    private final StoreArt art;
    private final SignedCatalog signed;

    private Engine(Context app) {
        this.app = app;
        StoreNet.init(app);
        this.prefs = app.getSharedPreferences("store", Context.MODE_PRIVATE);
        this.art = new StoreArt(app, this::changed);
        this.signed = new SignedCatalog(app, prefs);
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

    @Override
    public Bitmap art(Catalog.Art a) { return art.get(a); }

    void refresh() { work.execute(this::load); }

    /** The page says so at once: an install that waits for the one before it is not pressed a second time. */
    void install(Access.Offer o) {
        if (o.build == null) return;
        Object me = new Object();
        synchronized (downloads) {
            downloads.put(o.module.pkg, me);
            ops.put(o.module.pkg, new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 0));
        }
        changed();
        work.execute(() -> installNow(o, me));
    }

    /** The user has changed his mind before Android got the file: the page is as before at once, and nothing of the file stays. */
    void cancel(Access.Offer o) {
        synchronized (downloads) {
            if (downloads.remove(o.module.pkg) == null) return;
            ops.remove(o.module.pkg);
        }
        changed();
    }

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
     * The daily check (UpdateJob): the catalog read again, nothing installed (no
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
        Catalog fresh = null;
        boolean online = true, bad = false;
        if (NoContact.on(app)) {
            // "No contact with Lumen servers" (lumen-privacy NoContact): the kept copy only, no request at all
            online = false;
            Log.i(TAG, "catalog: no contact with Lumen servers, the kept copy only");
        } else try {
            fresh = signed.fetch();
            bad = fresh == null;
        } catch (IOException e) {
            online = false;
            Log.w(TAG, "catalog: " + e);
        }
        Catalog c = fresh != null ? fresh : signed.kept();
        if (c != null) {
            catalog = c;
            offers = decide(c);
        }
        if (fresh != null) {
            art.prune(fresh);
            prune();
            prefs.edit().putLong("last_check", System.currentTimeMillis()).apply();
        }
        phase = !online ? Phase.OFFLINE : bad ? Phase.BAD : Phase.READY;
        changed();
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
            out.add(Access.decide(Entitlement.gate(m, entitlement(m) != null), unit, in, signed.key()));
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
            out.add(new String(StoreNet.read(in, Entitlement.MAX_TOKEN), StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "entitlement " + f.getName() + ": " + e);
        }
        return out;
    }

    /** The token that lets this unit have entitled entry {@code m} now, null when none does (or {@code m} is free). */
    private String entitlement(Catalog.Module m) {
        if (m.access != Catalog.Terms.ENTITLED) return null;
        return Entitlement.best(tokens(m.id), m.id, unitId, unit.model, System.currentTimeMillis() / 1000, signed.certs());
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
                Entitlement e = Entitlement.read(token, signed.certs());
                if (!e.holds(e.item, unitId, unit.model, now)) {
                    Log.w(TAG, "entitlement for " + e.item + " refused: not for this unit, or expired");
                    return;
                }
                File f = new File(entitlements(), e.item + ".token");
                List<String> both = tokens(e.item);
                both.add(token);
                String keep = Entitlement.best(both, e.item, unitId, unit.model, now, signed.certs());
                Files.createDirectories(f.getParentFile().toPath());
                write(f, keep.getBytes(StandardCharsets.UTF_8));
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
    private File file(String pkg, Catalog.Build b) { return new File(app.getCacheDir(), pkg + "-" + b.versionCode + ".apk"); }

    /** What downloads have left that no offer of the catalog names any more. */
    private void prune() {
        Set<String> named = new HashSet<>();
        for (Access.Offer o : offers) if (o.build != null) named.add(file(o.module.pkg, o.build).getName());
        File[] left = app.getCacheDir().listFiles((dir, name) -> name.contains(".apk") && !named.contains(name.substring(0, name.indexOf(".apk") + 4)));
        if (left != null) for (File f : left) if (!f.delete()) Log.w(TAG, "left " + f);
    }

    /** The download {@code me} goes on and shows {@code percent}; false when the user has cancelled it. */
    private boolean downloading(String pkg, Object me, int percent) {
        synchronized (downloads) {
            if (downloads.get(pkg) != me) return false;
            StoreView.Op was = ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, percent));
            if (was != null && was.kind == StoreView.Op.Kind.DOWNLOADING && was.percent == percent) return true;
        }
        changed();
        return true;
    }

    /** From here on it is Android's and nobody can cancel it; false when somebody has. */
    private boolean installing(String pkg, Object me) {
        synchronized (downloads) {
            if (!downloads.remove(pkg, me)) return false;
            ops.put(pkg, new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
        }
        changed();
        return true;
    }

    /** The page says where it stopped; false when it was cancelled before that. */
    private boolean failed(String pkg, Object me, StoreView.Op.Why stage) {
        synchronized (downloads) {
            if (!downloads.remove(pkg, me) && stage != StoreView.Op.Why.INSTALL) return false;
            ops.put(pkg, StoreView.Op.failed(stage));
        }
        changed();
        return true;
    }

    private void installNow(Access.Offer o, Object me) {
        Catalog.Build b = o.build;
        String pkg = o.module.pkg;
        File apk = file(pkg, b);
        StoreView.Op.Why stage = StoreView.Op.Why.DOWNLOAD;     // where a failure stops (the page says why)
        boolean keep = false;
        try {
            if (!downloading(pkg, me, 0)) return;               // cancelled while it waited
            boolean entitled = o.module.access == Catalog.Terms.ENTITLED;
            String token = entitled ? entitlement(o.module) : null;
            if (entitled && token == null) {                    // held when offered, gone since (expired, removed)
                stage = StoreView.Op.Why.CHECK;
                throw new IOException("no entitlement for " + o.module.id + " on this unit");
            }
            StoreNet.download(b.url, apk, b.size, b.sha256, token, percent -> downloading(pkg, me, percent));
            stage = StoreView.Op.Why.CHECK;
            int flags = PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_PERMISSIONS;
            PackageInfo pi = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), flags);
            String why = Access.check(o.module, b, sha256(apk), apk.length(), pi == null ? null : pi.packageName,
                    pi == null ? -1 : pi.getLongVersionCode(), signers(pi));
            if (why == null && entitled) {                      // GPL: an entitled APK never carries a kernel part
                try (InputStream in = new FileInputStream(apk)) {
                    why = Entitlement.apkProblem(o.module, in);
                }
            }
            boolean core = o.module.kind == Catalog.Kind.CORE;
            if (why == null && core) why = Access.checkCore(b, requested(pi), factoryPermissions(pkg));
            if (why != null) throw new IOException("check failed: " + why);
            if (!installing(pkg, me)) return;
            stage = StoreView.Op.Why.INSTALL;
            if (core) {                       // a persistent system app: Android takes its update only as a staged install
                prefs.edit().putLong("staging." + pkg, b.versionCode).apply();
                Installer.stage(app, pkg, apk);
            } else {
                Installer.install(app, pkg, apk);
            }
        } catch (HttpRequest.Stopped e) {
            Log.i(TAG, "install " + pkg + ": cancelled");
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "install " + pkg + ": " + e);
            // what has come of the file stays, and the next try goes on from there
            keep = failed(pkg, me, stage) && stage == StoreView.Op.Why.DOWNLOAD;
        } finally {
            if (!keep) ParallelDownload.discard(apk);
        }
    }

    private static String sha256(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** {@code data} in {@code f}, whole or not at all, also after a power cut. An exception: {@code f} is not what it was asked to be. */
    static void write(File f, byte[] data) throws IOException {
        AtomicFile to = new AtomicFile(f);
        FileOutputStream out = to.startWrite();
        try {
            out.write(data);
            out.getFD().sync();
        } catch (IOException e) {
            to.failWrite(out);
            throw e;
        }
        to.finishWrite(out);                                    // says nothing of a rename that failed
        if (!java.util.Arrays.equals(data, Files.readAllBytes(f.toPath()))) throw new IOException("not kept: " + f);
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

    private void changed() {
        main.post(() -> {
            for (Listener l : listeners) l.onStoreChanged();
        });
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.lumen.download.HttpError;
import org.lumen.download.ParallelDownload;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Foreground service (dataSync) for the two long jobs: download (parallel range connections, resumable,
 * sha256-checked: PackageDownload, ParallelDownload) and install (update_engine writes the other slot). Background
 * priority.
 * Stops itself when idle, so the app keeps 0 MB resident.
 */
public final class UpdateService extends Service implements Engine.Listener, ServiceHost {
    public static final String ACTION_DOWNLOAD = "org.lumen.updater.DOWNLOAD";
    public static final String ACTION_INSTALL = "org.lumen.updater.INSTALL";
    public static final String ACTION_PAUSE = "org.lumen.updater.PAUSE";
    public static final String ACTION_CANCEL = "org.lumen.updater.CANCEL";
    public static final String ACTION_REVERT = "org.lumen.updater.REVERT";
    public static final String ACTION_WATCH = "org.lumen.updater.WATCH";
    /** Test: preflight + payload metadata signature + snapshot space, never applies. */
    public static final String ACTION_VERIFY_ONLY = "org.lumen.updater.VERIFY_ONLY";
    /** extra: continue with the install after the download (the user pressed "Download and install") */
    public static final String EXTRA_THEN_INSTALL = "then_install";

    static final int NOTIF_PROGRESS = 1, NOTIF_RESULT = 2;

    private final JobRunner jobs = new JobRunner();
    private PowerManager.WakeLock wake;
    private long lastNotif;

    public static void start(Context c, String action, boolean thenInstall) {
        if (Ota.T.dsuHandover && Dsu.running()) {   // a DSU try on the stock system: never any update work
            Log.i(Ota.TAG, "DSU try: no update work (" + action + ")");
            return;
        }
        c.startForegroundService(new Intent(c, UpdateService.class).setAction(action)
                .putExtra(EXTRA_THEN_INSTALL, thenInstall));
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        channel(this);
        InstallWay.current().listen(this, true);
    }

    @Override
    public void onDestroy() {
        InstallWay.current().listen(this, false);
        releaseWake();
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null && intent.getAction() != null ? intent.getAction() : ACTION_WATCH;
        startForeground(NOTIF_PROGRESS, progressNotification(getString(R.string.inst_preparing), 0, true),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        Store st = Store.get(this);
        switch (a) {
            case ACTION_PAUSE:
                jobs.requestStop();
                if (st.state() == UpdateState.DOWNLOADING) st.setState(UpdateState.PAUSED);
                stopIfIdle();
                break;
            case ACTION_CANCEL: {
                jobs.requestStop();
                // update_engine's cancel blocks while it writes: never on this (main) thread (CancelFlow)
                final Thread engineCancel = CancelFlow.start(st.state() == UpdateState.INSTALLING,
                        () -> InstallWay.current().cancel(), e -> Log.w(Ota.TAG, "cancel", e));
                runWorker(ServiceJob.OTHER, () -> {
                    CancelFlow.await(engineCancel);
                    // 2026-11-04 (M2): Cancel just as update_engine reached NEED_REBOOT: the cancel above failed
                    // quietly and the slot switch is staged; undo it, or the next restart installs it unasked
                    try {
                        if (InstallWay.current().status() == Ota.UE_NEED_REBOOT) {
                            Log.i(Ota.TAG, "cancel: update_engine already finished, reverting the staged slot");
                            InstallWay.current().revertReady();
                            st.clearPending();
                        }
                    } catch (Throwable t) {
                        Log.w(Ota.TAG, "cancel revert: " + t);
                    }
                    cancelled(st);
                    stopIfIdle();
                });
                break;
            }
            case ACTION_REVERT:
                runWorker(ServiceJob.OTHER, () -> {
                    InstallWay.current().revertReady();
                    st.clearPending();
                    st.setState(UpdateState.DOWNLOADED);
                    cancelNotif(NOTIF_RESULT);
                    stopIfIdle();
                });
                break;
            case ACTION_DOWNLOAD: {
                if (Checker.dropStaleOffer(this, "download")) {
                    stopIfIdle();
                    break;
                }
                boolean then = intent.getBooleanExtra(EXTRA_THEN_INSTALL, false);
                ServiceJob kind = then ? ServiceJob.DOWNLOAD_INSTALL : ServiceJob.DOWNLOAD;
                if (repeat(kind)) break;
                runWorker(kind, () -> {
                    if (download() && then) installNewest();
                    stopIfIdle();
                });
                break;
            }
            case ACTION_INSTALL:
                if (InstallWay.current().dropsInstall(this)) break;
                if (Checker.dropStaleOffer(this, "install")) {
                    stopIfIdle();
                    break;
                }
                runWorker(ServiceJob.INSTALL, () -> {
                    installNewest();
                    stopIfIdle();
                });
                break;
            case ACTION_VERIFY_ONLY:
                runWorker(ServiceJob.OTHER, () -> {
                    verifyOnly();
                    stopIfIdle();
                });
                break;
            default: // WATCH: re-attach to an install that runs in update_engine
                // 2026-11-04 (M1): the activity sends WATCH at every onResume during an install. A worker that is
                // already following it must not be stopped (runWorker's join used to end its wait loop, and then
                // nothing ended the foreground service after READY)
                if (jobs.busy()) {
                    Log.i(Ota.TAG, "watch: a worker is already running, nothing to do");
                    break;
                }
                runWorker(ServiceJob.OTHER, this::watch);
        }
        return START_NOT_STICKY;
    }

    /**
     * Runs {@code r} on a new worker after the previous one ended (asked to stop, joined up to 10 s). 2026-11-04
     * (M3): the join runs on the new worker, not on the main thread (the activity shares this process: Pause or
     * Cancel froze the UI for up to 10 s).
     */
    private void runWorker(ServiceJob kind, Runnable r) {
        jobs.start(kind, () -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, e -> {
            Log.e(Ota.TAG, "worker", e);
            Store.get(this).setError("err_install_unknown", "");
            stopIfIdle();
        });
    }

    /** The request repeats the running job (a second "Install now" press while it installs): nothing to start. */
    @Override
    public boolean repeat(ServiceJob kind) {
        if (!jobs.repeats(kind)) return false;
        Log.i(Ota.TAG, kind + ": the running job already does it");
        return true;
    }

    /**
     * Worker: follow an install the store says is running (InstallWay.watch), after settling a stale state; its end may
     * ask for the same package once more (ApplyEnd), then this worker installs it.
     */
    private void watch() {
        BootReceiver.settleIfStale(this, "watch");
        Store st = Store.get(this);
        InstallWay.current().watch(this, st);
        if (st.takeRetry() && !jobs.stopRequested()) installNewest();
        stopIfIdle();
    }

    private void stopIfIdle() {
        if (!jobs.mayEnd()) return;                           // a newer job runs and ends the service itself
        UpdateState s = Store.get(this).state();
        if (s != UpdateState.DOWNLOADING && s != UpdateState.INSTALLING) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    // ------------------------------------------------------------------ files
    static File zipFile(Context c, UpdateManifest.Pkg p) { return new File(Ota.dir(c), p.fileName()); }
    static File metaFile(Context c, UpdateManifest.Pkg p) { return new File(Ota.dir(c), p.fileName() + ".metadata"); }

    /** The file update_engine reads: the download, or the zip on the USB stick. */
    static File payloadSource(Context c, Store st, UpdateManifest.Pkg p) {
        return st.fromUsb() ? new File(st.usbPath(), p.fileName()) : zipFile(c, p);
    }

    public static void deleteFiles(Context c) { Ota.deleteFiles(c); }

    private UpdateManifest.Pkg pkg() {
        try {
            return UpdateManifest.Pkg.parse(Store.get(this).packageJson());
        } catch (JSONException e) {
            return null;
        }
    }

    @Override
    public String version() {
        try {
            return new UpdateManifest(Store.get(this).manifestJson()).version;
        } catch (JSONException e) {
            return "?";
        }
    }

    // ------------------------------------------------------------------ download
    /**
     * The offer's package, verified; a newer build that replaces the offer meanwhile is downloaded instead and the old
     * files go (Newest.downloadNewest). @return true when the verified zip + metadata of the newest offer are ready
     */
    private boolean download() {
        return Newest.downloadNewest(Store.get(this), this::downloadOnce);
    }

    /**
     * Right before an install: a fresh check, a newer build is downloaded first (Newest.beforeInstall), so the install
     * is always of the newest verified build. @return true = install the saved offer
     */
    private boolean newest() {
        return Newest.beforeInstall(Store.get(this), () -> Checker.check(this), this::download);
    }

    /**
     * One package (its json): download and verify, stopped early once a check replaced the offer with a newer build.
     * DOWNLOADED is set by Newest.downloadNewest. @return true when the verified zip + metadata are ready
     */
    private boolean downloadOnce(String pkgJson) {
        Store st = Store.get(this);
        UpdateManifest.Pkg p;
        try {
            p = UpdateManifest.Pkg.parse(pkgJson);
        } catch (JSONException e) {
            st.setState(UpdateState.IDLE);
            return false;
        }
        String ver = version();
        File meta = metaFile(this, p);
        File src = payloadSource(this, st, p);
        InstallKind kind = Ota.T.install;
        if (st.state() == UpdateState.DOWNLOADED && src.isFile() && (!kind.metadataCompletesDownload || meta.isFile())) {
            return true;
        }
        st.setState(UpdateState.DOWNLOADING);
        Ota.setBusy(this, true, "downloading");
        try {
            if (st.fromUsb()) {
                if (kind.needsMetadata(p)) copyUsbMetadata(st, p, meta);
                if (!verified(src, p)) {
                    st.setError("err_hash", "");
                    return false;
                }
            } else {
                Preflight.Block b = Preflight.downloadSpace(this, p, ParallelDownload.have(src, p.size));
                if (b != null) {
                    st.setError(b.res, b.arg);
                    return false;
                }
                if (kind.needsMetadata(p) && !meta.isFile()) {
                    byte[] m = fetchWithRetry(p.metadataUrl);
                    if (m == null) return false;
                    if (!p.metadataSha256.isEmpty() && !Trust.hex(Trust.sha256().digest(m)).equals(p.metadataSha256)) {
                        if (Newest.deltaFailed(st, "metadata sha256", UpdateState.DOWNLOADING)) return false;
                        throw new IOException("metadata sha256 mismatch");
                    }
                    try (FileOutputStream o = new FileOutputStream(meta)) {
                        o.write(m);
                    }
                }
                String tag = new PackageDownload(downloader(), downloadHost(st, p, ver))
                        .fetch(p.url, src, p.size, p.sha256, kind.skipsCompleteFile);
                if (tag == null) return false;
                st.setDownload(p.size, p.size, tag, 0);
            }
            // the way's own check: metadata = payload prefix, or the package signature
            if (!InstallWay.current().verifyDownload(st, src, p, meta)) {
                Newest.deltaFailed(st, "payload check", UpdateState.DOWNLOADING);   // a full package keeps its error
                return false;
            }
            Log.i(Ota.TAG, "download verified: " + p.fileName());
            return true;
        } catch (PackageDownload.HashMismatch e) {
            if (Newest.deltaFailed(st, "sha256", UpdateState.DOWNLOADING)) return false;
            st.setError("err_hash", "");
            return false;
        } catch (IOException e) {
            if (gone(e) && Newest.deltaFailed(st, e.getMessage(), UpdateState.DOWNLOADING)) return false;
            Log.w(Ota.TAG, "download failed", e);
            if (!jobs.stopRequested()) st.setError(st.fromUsb() ? "usb_none" : "err_network", "");
            return false;
        } finally {
            if (jobs.stopRequested() && st.state() == UpdateState.DOWNLOADING) st.setState(UpdateState.PAUSED);
            Ota.setBusy(this, false, st.state().name().toLowerCase());
        }
    }

    /** The file is not on the server (404, 410): a delta that was taken down gives way to the full package. */
    static boolean gone(IOException e) {
        return e instanceof HttpError && (((HttpError) e).code == 404 || ((HttpError) e).code == 410);
    }

    /** The whole zip against the manifest's sha256: the same check for a download and a file on the USB stick. */
    private boolean verified(File f, UpdateManifest.Pkg p) throws IOException {
        notifyProgress(getString(R.string.dl_verifying), -1);
        String h = Trust.sha256(f, -1, jobs::stopRequested);
        if (h.equals(p.sha256)) return true;
        Log.w(Ota.TAG, "zip sha256 " + h + " != " + p.sha256);
        return false;
    }

    /** Parallel range connections over HTTPS, on background threads. */
    private static ParallelDownload downloader() {
        return new ParallelDownload(Http.OPENER, r -> new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "lumen-download"), ParallelDownload.Tuning.DEFAULT, m -> Log.i(Ota.TAG, m));
    }

    /**
     * The download's view of the service. A download that lasts (a slow line, a network gap, retries) checks the
     * manifests again (Newest.Recheck) and stops as soon as a newer build replaced its package (Newest.superseded).
     */
    private PackageDownload.Host downloadHost(Store st, UpdateManifest.Pkg p, String ver) {
        Newest.Recheck recheck = new Newest.Recheck(SystemClock.elapsedRealtime());
        return new PackageDownload.Host() {
            @Override
            public boolean online() { return UpdateService.this.online(); }

            @Override
            public boolean stopRequested() { return jobs.stopRequested() || Newest.superseded(p.json, st); }

            @Override
            public void sleep(long ms) {
                UpdateService.this.sleep(ms);
                recheck();
            }

            @Override
            public void offline(long have, long total) {
                recheck.offline();
                st.setDownload(have, total, st.dlEtag(), 0);
                notifyProgress(getString(R.string.dl_waiting_network), -1);
            }

            @Override
            public boolean progress(long bytes, long total, long speed) {
                st.setDownload(bytes, total, st.dlEtag(), speed);
                notifyProgress(getString(R.string.dl_title, ver), total > 0 ? (int) (bytes * 100 / total) : -1);
                recheck();
                return !stopRequested();
            }

            private void recheck() {
                if (recheck.due(SystemClock.elapsedRealtime(), UpdateService.this.online())) Checker.check(UpdateService.this);
            }

            @Override
            public boolean verified(File f) throws IOException { return UpdateService.this.verified(f, p); }
        };
    }

    private void copyUsbMetadata(Store st, UpdateManifest.Pkg p, File meta) throws IOException {
        String name = p.metadataUrl.substring(p.metadataUrl.lastIndexOf('/') + 1);
        File m = new File(st.usbPath(), name);
        if (!m.isFile() || m.length() > (8 << 20)) throw new IOException("no " + m);
        byte[] data = java.nio.file.Files.readAllBytes(m.toPath());
        try (FileOutputStream o = new FileOutputStream(meta)) {
            o.write(data);
        }
    }

    private byte[] fetchWithRetry(String url) throws IOException {
        for (int i = 0; ; i++) {
            if (jobs.stopRequested()) return null;
            try {
                return Http.fetch(url, 8 << 20);
            } catch (HttpError e) {
                if (e.code == 404 || e.code == 410) throw e;
            } catch (IOException e) {
                if (i > 20) throw e;
            }
            sleep(Math.min(60000, 5000L * (i + 1)));
        }
    }

    private boolean online() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        return cm != null && cm.getActiveNetwork() != null;
    }

    @Override
    public void sleep(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;   // a monotonic clock: the network time may jump the wall clock
        while (!jobs.stopRequested() && SystemClock.elapsedRealtime() < end) {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    // ------------------------------------------------------------------ install
    /**
     * The install of the newest offer: its last check (Newest.beforeInstall), the install, and once more when its end
     * asks for it (ApplyEnd.Next.RETRY, update_engine's code 20 the first time). From the check until update_engine
     * ends the update screen and Lumen Home show the install (Store.installQueued, Shown), not the offer the check and
     * the preparation pass through.
     */
    private void installNewest() {
        Store st = Store.get(this);
        st.takeRetry();                             // a request of an install no worker followed is old here
        st.setInstallQueued(true);
        try {
            do {
                if (!newest()) return;
                if (!confirmedNow(st)) return;
                install();
            } while (st.takeRetry() && !jobs.stopRequested());
        } finally {
            st.setInstallQueued(false);
        }
    }

    /**
     * The install goes on only for the package the user confirmed on the update screen (Newest.confirmed): a newer build
     * the last check found waits, downloaded, for his word with its own version, notes and sha256 (the notification
     * opens that screen).
     */
    private boolean confirmedNow(Store st) {
        UpdateManifest.Pkg p = pkg();
        if (p != null && Newest.confirmed(st.confirmedSha(), p.sha256)) return true;
        Log.i(Ota.TAG, "install: the newest package is not the one the user confirmed; it waits for his word");
        st.setConfirmedSha("");
        notifyResult(this, getString(R.string.avail_title, version()), getString(R.string.n_available_body));
        return false;
    }

    private void install() {
        Store st = Store.get(this);
        UpdateManifest.Pkg p = pkg();
        UpdateManifest m;
        try {
            m = new UpdateManifest(st.manifestJson());
        } catch (JSONException e) {
            st.setState(UpdateState.IDLE);
            return;
        }
        if (p == null) return;
        InstallWay.current().install(this, st, m, p);
    }

    /** Dry run of everything install() checks; logs the result, writes nothing to any slot. */
    private void verifyOnly() {
        Store st = Store.get(this);
        UpdateManifest.Pkg p = pkg();
        if (p == null || st.state() != UpdateState.DOWNLOADED) {
            Log.i(Ota.TAG, "verify-only: no downloaded update (state " + st.state() + ")");
            return;
        }
        Log.i(Ota.TAG, InstallWay.current().dryRun(this, st, p));
    }

    // ------------------------------------------------------------------ ServiceHost (InstallWay's view)
    @Override
    public Context context() { return this; }

    @Override
    public boolean stopRequested() { return jobs.stopRequested(); }

    @Override
    public void progress(String title, int pct) { notifyProgress(title, pct); }

    @Override
    public void complete(int code) { onComplete(code); }

    @Override
    public boolean busy() { return jobs.busy(); }

    @Override
    public void onStatus(int status, float percent) {
        Store st = Store.get(this);
        if (st.state() != UpdateState.INSTALLING) return;
        float f;
        switch (status) {
            case Ota.UE_DOWNLOADING: f = 0.90f * percent; break;
            case Ota.UE_VERIFYING: f = 0.90f + 0.05f * percent; break;
            case Ota.UE_FINALIZING: f = 0.95f + 0.05f * percent; break;
            default: return;
        }
        st.setProgress(f);
        notifyProgress(getString(R.string.inst_title, version()), (int) (f * 100));
    }

    /**
     * An install ends on two threads: update_engine's callback tells its end here, and the clean-up after Cancel
     * ({@link #cancelled}) does not wait for it. Each asks for the state and changes it in one go under Newest.LOCK, so the
     * one that comes second sees what the first has done: after a Cancel no end brings back a package whose files are gone.
     */
    @Override
    public void onComplete(int code) {
        Store st = Store.get(this);
        synchronized (Newest.LOCK) {
            if (st.state() != UpdateState.INSTALLING || !ended(st, code)) return;
        }
        releaseWake();
        cancelNotif(NOTIF_PROGRESS);
        stopIfIdle();                                         // finding 5: the foreground service ends here too
    }

    /** Cancel: the package goes and the offer is back, whatever update_engine has said about its install or will say. */
    private void cancelled(Store st) {
        synchronized (Newest.LOCK) {
            st.clearPending();
            deleteFiles(this);
            st.setState(UpdateState.AVAILABLE);
            Ota.setBusy(this, false, "idle");
        }
    }

    /** What update_engine's {@code code} makes of the running install. @return false: its last step is still due */
    private boolean ended(Store st, int code) {
        String ver = version();
        UpdateManifest.Pkg p = pkg();
        String sha = p == null ? "" : p.sha256;
        int failedBefore = st.applyFailures(sha);
        if (code == ApplyEnd.CODE_SOURCE_CHANGED) st.addApplyFailure(sha);
        switch (ApplyEnd.of(code, p != null && p.isDelta(), failedBefore, Ota.lastCopy())) {
            case FINISH:
                // the other half is written, the slot not switched: the worker that follows the install does the last
                // copy and then asks for the switch (finish); the state stays INSTALLING, the end comes as code 0
                Log.i(Ota.TAG, "install written without the slot switch (code " + code + "): the last copy is due");
                st.setProgress(0.99f);
                st.setFinishDue(true);
                return false;
            case READY:
                st.setProgress(1f);
                st.setState(UpdateState.READY);
                Ota.setBusy(this, false, "ready");
                result(getString(R.string.n_ready_title), getString(R.string.ready_body, ver));
                break;
            case KEEP:
                st.clearPending();
                st.setState(UpdateState.DOWNLOADED);
                Ota.setBusy(this, false, "idle");
                break;
            case RETRY:
                // a partition the install copies changed under it (the X50 vendor writes xgimiconfig on an input or
                // picture change): the package is fine, the same one goes once more with its files
                Log.w(Ota.TAG, "install of " + (p == null ? "?" : p.fileName()) + " ended with update_engine code " + code
                        + ": a partition changed during the install, the same package once more");
                st.clearPending();
                st.requestRetry();                    // first: the waiting worker reads it once the state moves
                st.setState(UpdateState.DOWNLOADED);
                Ota.setBusy(this, false, "idle");
                break;
            case FULL:
                // the delta did not fit this system: the full package of the same build is the offer now
                if (Newest.deltaFailed(st, "update_engine code " + code, UpdateState.AVAILABLE)) {
                    st.clearPending();
                    Ota.setBusy(this, false, "idle");
                    break;
                }
                error(st, code);                       // a manifest without a full package: the error stays
                break;
            default:
                error(st, code);
        }
        return true;
    }

    /**
     * The last step of an install on an image with a last copy (Finish, 2026-12-02), on the worker that follows
     * the install: the full-screen notice and the hold of the remote for these seconds only, the boot gate's checked
     * copy of the vendor's config into the new half, and only after it the slot switch (its end: onComplete(0), READY).
     * Anything else leaves the slot alone and shows the error; the next try installs again.
     */
    @Override
    public void finish() {
        Store st = Store.get(this);
        if (!st.finishDue() || st.state() != UpdateState.INSTALLING) return;
        UpdateManifest.Pkg p = pkg();
        // an install Install automatically started: its full-screen seconds wait for the idle window too (the worker
        // asks again every second, finishDue stays)
        if (p != null && p.sha256.equalsIgnoreCase(st.autoSha()) && !IdleInstall.free(this)) return;
        st.setFinishDue(false);                       // once: a second pass would copy into a switched slot
        File meta = p == null ? null : metaFile(this, p);
        notifyProgress(getString(R.string.fin_title), -1);
        FinishScreen screen = FinishScreen.show(this);
        Finish.Result r;
        try {
            r = Finish.copy(Ota.PROPS, Ota.CLOCK);
        } finally {
            screen.hide();
        }
        Log.i(Ota.TAG, "last copy: " + r + " (" + Ota.prop(Finish.ANSWER) + ")");
        if (r == Finish.Result.OK && meta != null && meta.isFile() && Engine.get().switchSlot(meta)) {
            Log.i(Ota.TAG, "last copy checked: update_engine switches the slot");
            return;                                   // onComplete(0): READY
        }
        synchronized (Newest.LOCK) {
            if (st.state() == UpdateState.INSTALLING) {       // not after a Cancel in these seconds
                st.clearPending();
                // the running half kept changing (an input or picture change in these seconds after all): the text of an
                // interrupted install (try again, do not switch the input); anything else: the unknown error
                st.setError(r == Finish.Result.CHANGED ? "err_install_changed" : "err_install_unknown", "last copy " + r);
                Ota.setBusy(this, false, "error");
            }
        }
        releaseWake();
        cancelNotif(NOTIF_PROGRESS);
        stopIfIdle();
    }

    /** An install that ended with update_engine's {@code code}: the error in words (Outcome.installError). */
    private void error(Store st, int code) {
        st.clearPending();
        switch (Outcome.installError(code)) {
            case SPACE: st.setError("err_space_device", String.valueOf(code)); break;
            case DOWNGRADE: st.setError("err_downgrade", String.valueOf(code)); break;
            case UNKNOWN: st.setError("err_install_unknown", ""); break;
            case CHANGED: st.setError("err_install_changed", ""); break;
            default: st.setError("err_install", String.valueOf(code));
        }
        Log.w(Ota.TAG, "install ended with update_engine code " + code);
        Ota.setBusy(this, false, "error");
    }

    @Override
    public void acquireWake() {
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:ota-install");
            wake.setReferenceCounted(false);
        }
        wake.acquire(40 * 60 * 1000L);
    }

    @Override
    public void releaseWake() {
        if (wake != null && wake.isHeld()) wake.release();
    }

    // ------------------------------------------------------------------ notifications
    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(Ota.NOTIF_CHANNEL, c.getString(R.string.ch_updates),
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(true);
        nm.createNotificationChannel(ch);
    }

    static PendingIntent openUi(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, UpdaterActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification progressNotification(String title, int pct, boolean indeterminate) {
        return new Notification.Builder(this, Ota.NOTIF_CHANNEL)
                .setSmallIcon(R.drawable.ic_update).setContentTitle(title)
                .setProgress(100, Math.max(0, pct), indeterminate || pct < 0)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openUi(this)).build();
    }

    private void notifyProgress(String title, int pct) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotif < 1000) return;
        lastNotif = now;
        getSystemService(NotificationManager.class).notify(NOTIF_PROGRESS, progressNotification(title, pct, false));
    }

    private void result(String title, String text) { notifyResult(this, title, text); }

    static void notifyResult(Context c, String title, String text) {
        channel(c);
        Notification n = new Notification.Builder(c, Ota.NOTIF_CHANNEL)
                .setSmallIcon(R.drawable.ic_update).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true).setContentIntent(openUi(c)).build();
        c.getSystemService(NotificationManager.class).notify(NOTIF_RESULT, n);
    }

    private void cancelNotif(int id) { getSystemService(NotificationManager.class).cancel(id); }
}

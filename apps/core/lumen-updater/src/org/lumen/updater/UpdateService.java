// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;

/**
 * Foreground service (dataSync) for the two long jobs: download ({@link DownloadJob}: parallel range connections, resumable,
 * sha256-checked) and install ({@link InstallJob}: update_engine writes the other slot). It takes the commands, runs one job at a
 * time on its worker ({@link JobRunner}, background priority), and stops itself when idle, so the app keeps 0 MB resident.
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

    private final JobRunner jobs = new JobRunner();
    private final Handler main = new Handler(Looper.getMainLooper());
    private UpdateNotices notices;
    private DownloadJob download;
    private InstallJob install;
    /** Made before the first job: the worker, update_engine's thread and the end of the service all use it. */
    private PowerManager.WakeLock wake;
    /** The newest command that Android has brought (main thread). */
    private int lastStart;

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
        UpdateNotices.channel(this);
        notices = new UpdateNotices(this);
        download = new DownloadJob(this);
        install = new InstallJob(this, this::download);
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:ota-install");
        wake.setReferenceCounted(false);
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
        lastStart = startId;
        String a = intent != null && intent.getAction() != null ? intent.getAction() : ACTION_WATCH;
        startForeground(UpdateNotices.PROGRESS, notices.progress(getString(R.string.inst_preparing), 0, true),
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
                    install.cancelled(st);
                });
                break;
            }
            case ACTION_REVERT:
                runWorker(ServiceJob.OTHER, () -> {
                    InstallWay.current().revertReady();
                    st.clearPending();
                    st.setState(UpdateState.DOWNLOADED);
                    notices.cancel(UpdateNotices.RESULT);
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
                    if (download() && then) install.run();
                });
                break;
            }
            case ACTION_INSTALL:
                if (InstallWay.current().dropsInstall(this)) break;
                if (Checker.dropStaleOffer(this, "install")) {
                    stopIfIdle();
                    break;
                }
                runWorker(ServiceJob.INSTALL, install::run);
                break;
            case ACTION_VERIFY_ONLY:
                runWorker(ServiceJob.OTHER, install::verifyOnly);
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
     * Runs {@code r} on a new worker after the previous one ended (asked to stop, joined up to 10 s), and ends the service after it unless
     * there is more to do. 2026-11-04 (M3): the join runs on the new worker, not on the main thread (the activity shares this process:
     * Pause or Cancel froze the UI for up to 10 s).
     */
    private void runWorker(ServiceJob kind, Runnable r) {
        jobs.start(kind, () -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, e -> {
            Log.e(Ota.TAG, "worker", e);
            Store.get(this).setError("err_install_unknown", "");
        }, this::stopIfIdle);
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
        if (st.takeRetry() && !jobs.stopRequested()) install.run();
    }

    /**
     * Ends the service when no job runs and no update is under way (any thread). It is asked on the main thread, where the commands come
     * in one after the other: a command that has just started a job keeps the service, and one that Android has not brought yet does too
     * (stopSelfResult: its start is newer), so no press is lost at the end of the job before it.
     */
    private void stopIfIdle() {
        main.post(() -> {
            if (jobs.busy()) return;                          // that job ends the service itself
            UpdateState s = Store.get(this).state();
            if (s == UpdateState.DOWNLOADING || s == UpdateState.INSTALLING) return;
            if (stopSelfResult(lastStart)) stopForeground(STOP_FOREGROUND_REMOVE);
        });
    }

    @Override
    public String version() {
        try {
            return new UpdateManifest(Store.get(this).manifestJson()).version;
        } catch (JSONException e) {
            return "?";
        }
    }

    /**
     * The offer's package, verified; a newer build that replaces the offer meanwhile is downloaded instead and the old
     * files go (Newest.downloadNewest). @return true when the verified zip + metadata of the newest offer are ready
     */
    private boolean download() { return Newest.downloadNewest(Store.get(this), download::run); }

    // ------------------------------------------------------------------ what the jobs ask for (ServiceHost)
    @Override
    public Context context() { return this; }

    @Override
    public boolean stopRequested() { return jobs.stopRequested(); }

    @Override
    public void progress(String title, int pct) { notices.progress(title, pct); }

    @Override
    public void complete(int code) { onComplete(code); }

    @Override
    public boolean busy() { return jobs.busy(); }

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

    @Override
    public void acquireWake() { wake.acquire(40 * 60 * 1000L); }

    @Override
    public void releaseWake() { if (wake.isHeld()) wake.release(); }

    @Override
    public void finish() { if (install.finish()) installOver(); }

    // ------------------------------------------------------------------ update_engine tells (Engine.Listener)
    @Override
    public void onStatus(int status, float percent) { install.status(status, percent); }

    @Override
    public void onComplete(int code) { if (install.ends(code)) installOver(); }

    private void installOver() {
        releaseWake();
        notices.cancel(UpdateNotices.PROGRESS);
        stopIfIdle();                                         // finding 5: the foreground service ends here too
    }
}

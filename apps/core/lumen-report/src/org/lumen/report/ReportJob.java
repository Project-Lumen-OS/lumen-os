// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.privacy.NoContact;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The one manual report, process-wide, so ReportActivity can be left and reopened while it runs and still shows the
 * result. A run starts ONLY from ReportActivity's "Send report" / "Try again" buttons, and a canceled run never
 * uploads (its own cancel flag is checked between steps, per 1024 log lines and per 16 KB sent). When the server
 * cannot be reached the zip goes into the queue (state QUEUED) and ReportService sends it later; its code then shows
 * on the consent screen. State is read and changed on the main thread; each run collects and uploads on its own
 * worker thread in its own directory (cacheDir/report/run&lt;n&gt;), which ends with the run.
 */
final class ReportJob {
    private static final String TAG = ReportConfig.TAG;
    /** Letters of the user's own words. */
    static final int NOTE_MAX = 200;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Listener {
        void onReportChanged();
    }

    /** One press of "Send report" / "Try again". */
    private static final class Run {
        final int gen;
        final File dir;
        volatile boolean canceled;
        volatile Process process;
        volatile ReportUploader uploader;
        HandlerThread worker;

        Run(int gen, File dir) {
            this.gen = gen;
            this.dir = dir;
        }
    }

    private static ReportJob sJob;

    private final List<Listener> listeners = new ArrayList<>();
    private ReportState state = ReportState.IDLE;
    private int step, steps = ReportView.STEPS;
    private long sent, total;
    private String code;
    /** What happened, in the words of the user; empty without any. It goes with the next report. */
    private String note = "";
    private ReportFailure failure;
    /** The zip of a refused upload: "Try again" sends it again instead of collecting anew. */
    private File zip;
    private Run current;
    private int generation;

    /** Main thread. */
    static ReportJob get() {
        if (sJob == null) sJob = new ReportJob();
        return sJob;
    }

    ReportState state() { return state; }
    int step() { return step; }
    int steps() { return steps; }
    long sent() { return sent; }
    long total() { return total; }
    String code() { return code; }
    String note() { return note; }
    void note(String words) { note = words.trim(); }
    ReportFailure failure() { return failure; }
    boolean busy() { return state == ReportState.COLLECTING || state == ReportState.UPLOADING; }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    void removeListener(Listener l) { listeners.remove(l); }

    /** "Send report" / "Try again": the user's explicit go. Main thread. */
    void start(Context ctx) {
        if (busy()) return;
        final Context app = ctx.getApplicationContext();
        final List<String> urls = ReportConfig.urls();
        if (urls.isEmpty()) {
            fail(ReportFailure.REJECTED);
            return;
        }
        final File retry = zip != null && zip.isFile() ? zip : null;
        final String words = note;
        final int gen = ++generation;
        final Run r = new Run(gen, retry != null ? retry.getParentFile() : new File(root(app), "run" + gen));
        current = r;
        failure = null;
        code = null;
        sent = total = 0;
        step = 0;
        state = retry != null ? ReportState.UPLOADING : ReportState.COLLECTING;
        notifyListeners();
        r.worker = new HandlerThread("lumen-report");
        r.worker.start();
        new Handler(r.worker.getLooper()).post(() -> run(app, urls, r, retry, words));
    }

    /** Back / Cancel while busy. Main thread. The run stops at its next check and deletes its files. */
    void cancel() {
        if (!busy() || current == null) return;
        Run r = current;
        current = null;
        r.canceled = true;
        Process p = r.process;
        if (p != null) p.destroy();
        ReportUploader u = r.uploader;
        if (u != null) u.abort();
        zip = null;
        state = ReportState.IDLE;
        notifyListeners();
    }

    /** The user left a finished screen (Close / Back): next time starts at the consent screen. */
    void reset() {
        if (busy()) return;
        File z = zip;
        zip = null;
        if (z != null) AutoReports.deleteDir(z.getParentFile());   // a refused run's zip kept for "Try again"
        state = ReportState.IDLE;
        code = null;
        note = "";
        failure = null;
        notifyListeners();
    }

    // ------------------------------------------------------------------ worker thread
    private static File root(Context app) {
        return new File(app.getCacheDir(), "report");
    }

    private void run(Context app, List<String> urls, Run r, File retry, String words) {
        File z = retry;
        try {
            if (z == null) {
                // leftovers of earlier runs (a canceled run still stopping only loses its own files)
                File[] old = root(app).listFiles();
                if (old != null) for (File d : old) if (!d.equals(r.dir)) AutoReports.deleteDir(d);
                AutoReports.deleteDir(r.dir);
                if (!r.dir.mkdirs()) throw new IOException("no dir " + r.dir);
                ReportCollector col = new ReportCollector(app, r.dir, new ReportDraft.Progress() {
                    @Override public void onStep(int s, int n) { post(r, () -> { step = s; steps = n; notifyListeners(); }); }
                    @Override public boolean isCanceled() { return r.canceled; }
                    @Override public void setProcess(Process p) { r.process = p; }
                }, ReportKind.MANUAL, null, words);
                z = col.collect();
            }
            final File done = z;
            post(r, () -> { zip = done; state = ReportState.UPLOADING; total = done.length(); notifyListeners(); });
            if (r.canceled) throw new CanceledException();
            if (NoContact.on(app)) throw new ReportUploader.UploadException(ReportFailure.NO_CONTACT, "no contact with Lumen servers");
            if (!online(app)) throw new ReportUploader.UploadException(ReportFailure.NO_NETWORK, "offline");
            final File up = z;
            final long[] lastPost = {0};
            ReportUploader.Progress shown = (s, t) -> {
                long now = SystemClock.uptimeMillis();
                if (s == t || now - lastPost[0] > 250) {
                    lastPost[0] = now;
                    post(r, () -> { sent = s; total = t; notifyListeners(); });
                }
                return !r.canceled;
            };
            String c;
            if (ReportUploader.big(up)) {
                // a report with the kept starts: in parts, resumable (a failed try goes to the queue and goes on there)
                ReportUploader one = new ReportUploader(() -> NoContact.on(app));
                r.uploader = one;
                if (r.canceled) throw new CanceledException();
                c = one.parts(urls, up, ReportPrefs.installId(app), ReportConfig.prop("ro.lumen.version"),
                        ReportSender.model(), ReportKind.MANUAL, shown);
            } else {
                c = ReportUploader.uploadAny(urls, () -> NoContact.on(app), u -> {
                    ReportUploader one = new ReportUploader(() -> NoContact.on(app));
                    r.uploader = one;
                    if (r.canceled) throw new CanceledException();     // cancel() may have missed the uploader
                    return one.upload(u, up, ReportPrefs.installId(app), ReportConfig.prop("ro.lumen.version"),
                            ReportSender.model(), ReportKind.MANUAL, shown);
                });
            }
            ReportPrefs.setLast(app, ReportKind.MANUAL, c, System.currentTimeMillis());
            Log.i(TAG, "report sent: " + c + " (" + z.length() + " bytes)");
            AutoReports.deleteDir(r.dir);
            post(r, () -> {
                code = c;
                note = "";
                zip = null;
                state = ReportState.DONE;
                current = null;
                notifyListeners();
            });
        } catch (Throwable t) {
            if (r.canceled) {
                Log.i(TAG, "report canceled");
                AutoReports.deleteDir(r.dir);
                return;
            }
            final ReportFailure f = t instanceof ReportUploader.UploadException
                    ? ((ReportUploader.UploadException) t).failure
                    : (z == null ? ReportFailure.COLLECT : ReportFailure.NETWORK);
            Log.w(TAG, "report failed (" + f + "): " + t);
            if (z != null && f.retry() && queue(app, z)) {
                AutoReports.deleteDir(r.dir);
                post(r, () -> {
                    zip = null;
                    note = "";
                    current = null;
                    state = ReportState.QUEUED;
                    notifyListeners();
                });
                return;
            }
            final File keep = f == ReportFailure.COLLECT ? null : z;
            if (keep == null) {
                AutoReports.deleteDir(r.dir);
            } else {
                File[] fs = r.dir.listFiles();                 // section files are no longer needed
                if (fs != null) for (File x : fs) if (!x.equals(keep)) AutoReports.deleteDir(x);   // boots/ too
            }
            post(r, () -> {
                zip = keep;
                current = null;
                fail(f);
            });
        } finally {
            r.uploader = null;
            r.process = null;
            r.worker.quitSafely();                           // the thread ends after this task
        }
    }

    /** The zip into the queue and a send job for when a network is up. */
    private static boolean queue(Context app, File z) {
        try {
            ReportSender.enqueue(app, z, ReportKind.MANUAL);
            ReportService.scheduleSend(app, 0);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "queue: " + t);
            return false;
        }
    }

    private static boolean online(Context app) {
        try {
            ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return true;                                 // let the upload itself find out
        }
    }

    // ------------------------------------------------------------------ main thread helpers
    /** Runs {@code u} on the main thread if {@code r} is still the current run (not canceled, not replaced). */
    private void post(Run r, Runnable u) {
        MAIN.post(() -> {
            if (r == current) u.run();
        });
    }

    private void fail(ReportFailure f) {
        failure = f;
        state = ReportState.FAILED;
        notifyListeners();
    }

    private void notifyListeners() {
        for (Listener l : new ArrayList<>(listeners)) {
            try {
                l.onReportChanged();
            } catch (Throwable t) {
                Log.w(TAG, "listener: " + t);
            }
        }
    }
}

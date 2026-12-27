// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.lumen.download.HttpError;
import org.lumen.download.HttpRequest;
import org.lumen.download.ParallelDownload;
import org.lumen.system.WholeFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Brings one package to the projector and proves that it is the published one: from the server in parts, or from a USB stick. It runs
 * on the worker of the {@link UpdateService} and keeps in the {@link Store} how far it is.
 */
final class DownloadJob {
    private final ServiceHost host;
    private final Context c;

    DownloadJob(ServiceHost host) { this.host = host; c = host.context(); }

    /**
     * One package (its json): download and verify, stopped early once a check replaced the offer with a newer build.
     * DOWNLOADED is set by Newest.downloadNewest. @return true when the verified zip + metadata are ready
     */
    boolean run(String pkgJson) {
        Store st = Store.get(c);
        UpdateManifest.Pkg p;
        try {
            p = UpdateManifest.Pkg.parse(pkgJson);
        } catch (JSONException e) {
            st.setState(UpdateState.IDLE);
            return false;
        }
        File meta = Ota.metadata(c, p);
        File src = Ota.payload(c, st, p);
        InstallKind kind = Ota.T.install;
        if (st.state() == UpdateState.DOWNLOADED && src.isFile() && (!kind.metadataCompletesDownload || meta.isFile())) {
            return true;
        }
        st.setState(UpdateState.DOWNLOADING);
        Ota.setBusy(c, true, "downloading");
        try {
            if (!(st.fromUsb() ? fromUsb(st, p, src, meta) : fromServer(st, p, src, meta))) return false;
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
            // a delta that was taken down gives way to the full package
            if (e instanceof HttpError h && h.gone() && Newest.deltaFailed(st, e.getMessage(), UpdateState.DOWNLOADING)) return false;
            Log.w(Ota.TAG, "download failed", e);
            if (!host.stopRequested()) st.setError(st.fromUsb() ? "usb_none" : "err_network", "");
            return false;
        } finally {
            if (host.stopRequested() && st.state() == UpdateState.DOWNLOADING) st.setState(UpdateState.PAUSED);
            Ota.setBusy(c, false, st.state().word());
        }
    }

    /** The package is used where it lies, its metadata is copied. False: refused, the error is set. */
    private boolean fromUsb(Store st, UpdateManifest.Pkg p, File src, File meta) throws IOException {
        if (Ota.T.install.needsMetadata(p)) copyUsbMetadata(st, p, meta);
        if (verified(src, p)) return true;
        st.setError("err_hash", "");
        return false;
    }

    /** The metadata, then the package in parts. False: no room, stopped, or a delta that gave way to the full package. */
    private boolean fromServer(Store st, UpdateManifest.Pkg p, File src, File meta) throws IOException {
        Preflight.Block b = Preflight.downloadSpace(c, p, ParallelDownload.have(src, p.size));
        if (b != null) {
            st.setError(b.res, b.arg);
            return false;
        }
        if (Ota.T.install.needsMetadata(p) && !meta.isFile()) {
            byte[] m = fetchWithRetry(p.metadataUrl);
            if (m == null) return false;
            if (!p.metadataSha256.isEmpty() && !Trust.hex(Trust.sha256().digest(m)).equals(p.metadataSha256)) {
                if (Newest.deltaFailed(st, "metadata sha256", UpdateState.DOWNLOADING)) return false;
                throw new IOException("metadata sha256 mismatch");
            }
            WholeFile.write(meta, m);          // a cut one would fail the check of the package behind it, and that would throw the package away
        }
        String tag = new PackageDownload(downloader(), watch(st, p, host.version())).fetch(p.url, src, p.size, p.sha256, Ota.T.install.skipsCompleteFile);
        if (tag == null) return false;
        st.setDownload(p.size, p.size, tag, 0);
        return true;
    }

    /** The whole zip against the manifest's sha256: the same check for a download and a file on the USB stick. */
    private boolean verified(File f, UpdateManifest.Pkg p) throws IOException {
        host.progress(c.getString(R.string.dl_verifying), -1);
        String h = Trust.sha256(f, -1, host::stopRequested);
        if (h.equals(p.sha256)) return true;
        Log.w(Ota.TAG, "zip sha256 " + h + " != " + p.sha256);
        return false;
    }

    private static Thread thread(Runnable r) {
        return new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "lumen-download");
    }

    /** Parallel range connections over HTTPS, on background threads. */
    private static ParallelDownload downloader() {
        return new ParallelDownload(Http.OPENER, DownloadJob::thread, ParallelDownload.Tuning.DEFAULT, m -> Log.i(Ota.TAG, m));
    }

    /**
     * The download's view of the job. A download that lasts (a slow line, a network gap, retries) checks the
     * manifests again (Newest.Recheck) and stops as soon as a newer build replaced its package (Newest.superseded). The
     * check has a thread of its own, so Pause and Cancel do not wait for a server that says nothing.
     */
    private PackageDownload.Host watch(Store st, UpdateManifest.Pkg p, String ver) {
        Newest.Recheck recheck = new Newest.Recheck(SystemClock.elapsedRealtime());
        return new PackageDownload.Host() {
            private Thread check;

            @Override
            public boolean online() { return DownloadJob.this.online(); }

            @Override
            public boolean stopRequested() { return host.stopRequested() || Newest.superseded(p.json, st); }

            @Override
            public void sleep(long ms) {
                host.sleep(ms);
                recheck();
            }

            @Override
            public void offline(long have, long total) {
                recheck.offline();
                st.setDownload(have, total, st.dlEtag(), 0);
                host.progress(c.getString(R.string.dl_waiting_network), -1);
            }

            @Override
            public boolean progress(long bytes, long total, long speed) {
                st.setDownload(bytes, total, st.dlEtag(), speed);
                host.progress(c.getString(R.string.dl_title, ver), total > 0 ? (int) (bytes * 100 / total) : -1);
                recheck();
                return !stopRequested();
            }

            private void recheck() {
                if (check != null && check.isAlive() || !recheck.due(SystemClock.elapsedRealtime(), online())) return;
                check = thread(() -> {
                    try {
                        Checker.check(c);
                    } catch (RuntimeException e) {
                        Log.w(Ota.TAG, "check beside the download", e);
                    }
                });
                check.start();
            }

            /** The check that still runs may know a newer build. */
            @Override
            public void complete() {
                while (check != null && check.isAlive() && !stopRequested()) host.sleep(100);
            }

            @Override
            public boolean verified(File f) throws IOException { return DownloadJob.this.verified(f, p); }
        };
    }

    private void copyUsbMetadata(Store st, UpdateManifest.Pkg p, File meta) throws IOException {
        String name = p.metadataUrl.substring(p.metadataUrl.lastIndexOf('/') + 1);
        File m = new File(st.usbPath(), name);
        if (!m.isFile() || m.length() > (8 << 20)) throw new IOException("no " + m);
        WholeFile.write(meta, Files.readAllBytes(m.toPath()));
    }

    private byte[] fetchWithRetry(String url) throws IOException {
        for (int i = 0; ; i++) {
            if (host.stopRequested()) return null;
            try {
                return HttpRequest.whileWanted(DownloadJob::thread, () -> !host.stopRequested(), open -> Http.fetch(url, 8 << 20, open));
            } catch (HttpRequest.Stopped e) {
                return null;
            } catch (HttpError e) {
                if (e.gone()) throw e;
            } catch (IOException e) {
                if (i > 20) throw e;
            }
            host.sleep(Math.min(60000, 5000L * (i + 1)));
        }
    }

    private boolean online() {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        return cm != null && cm.getActiveNetwork() != null;
    }
}

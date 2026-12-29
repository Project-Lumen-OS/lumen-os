// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;

/**
 * How an update gets onto the projector. Two ways, each written once: update_engine writes the other slot
 * (ViaUpdateEngine), or on a projector with one half the root side of the image writes the area that does not run
 * (ViaAreas). A model names its way in its UpdateTarget (InstallKind); UpdateService and the update screen run
 * the shared steps, read the way's facts from InstallKind and ask the way only where the two installs differ.
 */
interface InstallWay {
    /** The code of a way (one instance each). */
    static InstallWay of(InstallKind k) { return k == InstallKind.AREAS ? Ways.AREAS : Ways.UPDATE_ENGINE; }

    /** The way of this model (UpdateTarget.install). */
    static InstallWay current() { return of(Ota.T.install); }

    /** Follows update_engine's progress and end (the other way has no callbacks). */
    void listen(Engine.Listener l, boolean on);

    /** update_engine's status (Ota.UE_*), and what the other way does in the same words. */
    int status();

    void cancel();

    /** Undoes a finished install before its restart: the running version is the one that starts. */
    void revertReady();

    /**
     * The check of a downloaded package after its sha256 matched: false = refused, the error is set in the store
     * and the rejected files are deleted (a file on a USB stick is never deleted).
     */
    boolean verifyDownload(Store st, File src, UpdateManifest.Pkg p, File meta) throws IOException;

    /** An install request is dropped because the running jobs already do it. */
    boolean dropsInstall(ServiceHost h);

    /** The install of a downloaded package (worker thread), after the shared start of InstallJob.install. */
    void install(ServiceHost h, Store st, UpdateManifest m, UpdateManifest.Pkg p);

    /** Follows an install the store says is running (the screen sends WATCH at every resume). */
    void watch(ServiceHost h, Store st);

    /** The dry run of everything install() checks: one log line, nothing written. */
    String dryRun(ServiceHost h, Store st, UpdateManifest.Pkg p);

    /** What both ways ask before anything else: the files, the word of the user, the state of the projector. False: the state says why not. */
    static boolean mayInstall(Context c, Store st, File... files) {
        for (File f : files) {
            if (f.isFile()) continue;
            st.setState(UpdateState.AVAILABLE);
            return false;
        }
        if (!st.firmwareConsent()) {          // the activity asks first; never install without it
            st.setState(UpdateState.DOWNLOADED);
            return false;
        }
        Preflight.Block b = Preflight.install(c);
        if (b != null) st.setError(b.res, b.arg);
        return b == null;
    }

    /**
     * The install begins: what it is for is on the disk, then the state {@code next}. Under the Checker lock, so a background check cannot write
     * CHECKING (and then the old state) between these lines; a stop asked meanwhile (Cancel) is honoured here. False: it does not begin.
     */
    static boolean begin(ServiceHost h, Store st, UpdateManifest m, UpdateState next, float progress) {
        synchronized (Checker.class) {
            if (h.stopRequested() || st.state() != UpdateState.DOWNLOADED) {
                Log.i(Ota.TAG, "install not started: stop " + h.stopRequested() + ", state " + st.state());
                return false;
            }
            if (!st.setPending(m.buildId, m.version, Ota.buildId(), Ota.currentVersion())) {
                Log.w(Ota.TAG, "install not started: the disk does not keep what it is for");
                st.clearPending();
                st.setError("err_install_unknown", "");
                return false;
            }
            st.setProgress(progress);
            st.setState(next);
            return true;
        }
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.util.function.BooleanSupplier;

/**
 * The install of the newest package, from its last check to its end. It runs on the worker of the {@link UpdateService}; how a package
 * gets into the other half is the {@link InstallWay}'s, what its end means is decided here.
 */
final class InstallJob {
    private final ServiceHost host;
    private final Context c;
    /** Downloads the offer of now; true: it is there and verified. */
    private final BooleanSupplier download;

    InstallJob(ServiceHost host, BooleanSupplier download) { this.host = host; this.download = download; c = host.context(); }

    private UpdateManifest.Pkg pkg() {
        try {
            return UpdateManifest.Pkg.parse(Store.get(c).packageJson());
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * The install of the newest offer: its last check (Newest.beforeInstall), the install, and once more when its end
     * asks for it (ApplyEnd.Next.RETRY, update_engine's code 20 the first time). From the check until update_engine
     * ends the update screen and Lumen Home show the install (Store.installQueued, Shown), not the offer the check and
     * the preparation pass through.
     */
    void run() {
        Store st = Store.get(c);
        st.takeRetry();                             // a request of an install no worker followed is old here
        st.setInstallQueued(true);
        try {
            do {
                if (!Newest.beforeInstall(st, () -> Checker.check(c), download)) return;
                if (!confirmedNow(st)) return;
                install();
            } while (st.takeRetry() && !host.stopRequested());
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
        UpdateNotices.result(c, c.getString(R.string.avail_title, host.version()), c.getString(R.string.n_available_body));
        return false;
    }

    private void install() {
        Store st = Store.get(c);
        UpdateManifest.Pkg p = pkg();
        UpdateManifest m;
        try {
            m = new UpdateManifest(st.manifestJson());
        } catch (JSONException e) {
            st.setState(UpdateState.IDLE);
            return;
        }
        if (p == null) return;
        InstallWay.current().install(host, st, m, p);
    }

    /** Dry run of everything install() checks; logs the result, writes nothing to any slot. */
    void verifyOnly() {
        Store st = Store.get(c);
        UpdateManifest.Pkg p = pkg();
        if (p == null || st.state() != UpdateState.DOWNLOADED) {
            Log.i(Ota.TAG, "verify-only: no downloaded update (state " + st.state() + ")");
            return;
        }
        Log.i(Ota.TAG, InstallWay.current().dryRun(host, st, p));
    }

    /** update_engine tells how far it is. */
    void status(int status, float percent) {
        Store st = Store.get(c);
        if (st.state() != UpdateState.INSTALLING) return;
        float f;
        switch (status) {
            case Ota.UE_DOWNLOADING: f = 0.90f * percent; break;
            case Ota.UE_VERIFYING: f = 0.90f + 0.05f * percent; break;
            case Ota.UE_FINALIZING: f = 0.95f + 0.05f * percent; break;
            default: return;
        }
        st.setProgress(f);
        host.progress(c.getString(R.string.inst_title, host.version()), (int) (f * 100));
    }

    /**
     * An install ends on two threads: update_engine's callback tells its end here, and the clean-up after Cancel
     * ({@link #cancelled}) does not wait for it. Each asks for the state and changes it in one go under Newest.LOCK, so the
     * one that comes second sees what the first has done: after a Cancel no end brings back a package whose files are gone.
     *
     * @return the install is over; false: none runs, or its last step is still due
     */
    boolean ends(int code) {
        Store st = Store.get(c);
        synchronized (Newest.LOCK) {
            return st.state() == UpdateState.INSTALLING && ended(st, code);
        }
    }

    /** Cancel: the package goes and the offer is back, whatever update_engine has said about its install or will say. */
    void cancelled(Store st) {
        synchronized (Newest.LOCK) {
            st.clearPending();
            Ota.deleteFiles(c);
            st.setState(UpdateState.AVAILABLE);
            Ota.setBusy(c, false, "idle");
        }
    }

    /** What update_engine's {@code code} makes of the running install. @return false: its last step is still due */
    private boolean ended(Store st, int code) {
        String ver = host.version();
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
                Ota.setBusy(c, false, "ready");
                UpdateNotices.result(c, c.getString(R.string.n_ready_title), c.getString(R.string.ready_body, ver));
                break;
            case KEEP:
                st.clearPending();
                st.setState(UpdateState.DOWNLOADED);
                Ota.setBusy(c, false, "idle");
                break;
            case RETRY:
                // a partition the install copies changed under it (a vendor writes xgimiconfig on an input or
                // picture change): the package is fine, the same one goes once more with its files
                Log.w(Ota.TAG, "install of " + (p == null ? "?" : p.fileName()) + " ended with update_engine code " + code
                        + ": a partition changed during the install, the same package once more");
                st.clearPending();
                st.requestRetry();                    // first: the waiting worker reads it once the state moves
                st.setState(UpdateState.DOWNLOADED);
                Ota.setBusy(c, false, "idle");
                break;
            case FULL:
                // the delta did not fit this system: the full package of the same build is the offer now
                st.clearPending();                     // first: the waiting worker ends the service once the state moves
                if (Newest.deltaFailed(st, "update_engine code " + code, UpdateState.AVAILABLE)) {
                    Ota.setBusy(c, false, "idle");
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
     * copy of the vendor's config into the new half, and only after it the slot switch (its end comes as code 0: READY).
     * Anything else leaves the slot alone and shows the error; the next try installs again.
     *
     * @return the install is over without the switch; false: it is not due, or update_engine tells the end
     */
    boolean finish() {
        Store st = Store.get(c);
        if (!st.finishDue() || st.state() != UpdateState.INSTALLING) return false;
        UpdateManifest.Pkg p = pkg();
        // an install Install automatically started: its full-screen seconds wait for the idle window too (the worker
        // asks again every second, finishDue stays)
        if (p != null && p.sha256.equalsIgnoreCase(st.autoSha()) && !IdleInstall.free(c)) return false;
        st.setFinishDue(false);                       // once: a second pass would copy into a switched slot
        File meta = p == null ? null : Ota.metadata(c, p);
        host.progress(c.getString(R.string.fin_title), -1);
        FinishScreen screen = FinishScreen.show(c);
        Finish.Result r;
        try {
            r = Finish.copy(Ota.PROPS, Ota.CLOCK);
        } finally {
            screen.hide();
        }
        Log.i(Ota.TAG, "last copy: " + r + " (" + Ota.prop(Finish.ANSWER) + ")");
        if (r == Finish.Result.OK && meta != null && meta.isFile() && Engine.get().switchSlot(meta)) {
            Log.i(Ota.TAG, "last copy checked: update_engine switches the slot");
            return false;                             // its end comes as code 0: READY
        }
        synchronized (Newest.LOCK) {
            if (st.state() == UpdateState.INSTALLING) {       // not after a Cancel in these seconds
                st.clearPending();
                // the running half kept changing (an input or picture change in these seconds after all): the text of an
                // interrupted install (try again, do not switch the input); anything else: the unknown error
                st.setError(r == Finish.Result.CHANGED ? "err_install_changed" : "err_install_unknown", "last copy " + r);
                Ota.setBusy(c, false, "error");
            }
        }
        return true;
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
        Ota.setBusy(c, false, "error");
    }
}

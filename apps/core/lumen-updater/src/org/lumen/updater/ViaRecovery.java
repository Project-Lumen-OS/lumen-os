// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * The recovery installs a whole package: no update_engine and no second slot. The package is a whole
 * recovery OTA zip (signed with the model's OTA key) downloaded to
 * /cache/lumen_ota (OtaDir.CACHE) and installed by the recovery of the maker, which trusts the Lumen certificate after the
 * one-time step by hand: RecoveryPackage.verify, then RecoveryPackage.install (BCB +
 * restart). READY lasts only the seconds between the BCB and the restart; the result is read after the boot
 * (Outcome.afterBoot). The update_engine view of the shared code answers "idle, nothing pending".
 */
final class ViaRecovery implements InstallWay {
    @Override
    public void listen(Engine.Listener l, boolean on) {}

    /** No update_engine: always idle (the install ends in the recovery, the result is read after the boot). */
    @Override
    public int status() { return Ota.UE_IDLE; }

    @Override
    public void cancel() {}

    @Override
    public void revertReady() {}

    /** The whole-file signature against the system OTA certificates. */
    @Override
    public boolean verifyDownload(Store st, File src, UpdateManifest.Pkg p, File meta) {
        if (!RecoveryPackage.verify(src)) {
            if (!st.fromUsb()) src.delete();
            st.setError("err_signature", "");
            return false;
        }
        return true;
    }

    /** One install at a time: a second press must not race the USB copy or the signature check. */
    @Override
    public boolean dropsInstall(ServiceHost h) { return h.busy(); }

    @Override
    public void install(ServiceHost h, Store st, UpdateManifest m, UpdateManifest.Pkg p) {
        Context c = h.context();
        File src = Ota.payload(c, st, p);
        if (!InstallWay.mayInstall(c, st, src)) return;
        // a package on a USB stick is copied to /cache first: the recovery reads only /cache
        if (st.fromUsb()) {
            File dst = Ota.zip(c, p);
            try {
                h.progress(c.getString(R.string.inst_title, h.version()), -1);
                Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (!Trust.sha256(dst, -1, h::stopRequested).equals(p.sha256)) throw new IOException("copy sha256");
                src = dst;
            } catch (IOException e) {
                Log.w(Ota.TAG, "USB copy to " + dst + ": " + e);
                dst.delete();
                st.setError("err_hash", "");
                return;
            }
        }
        // the whole-file signature, while the state still says DOWNLOADED (the screen offers nothing to restart)
        h.progress(c.getString(R.string.dl_verifying), -1);
        if (!RecoveryPackage.verify(src)) {
            src.delete();
            st.setError("err_signature", "");
            return;
        }
        if (h.stopRequested()) {
            st.setState(UpdateState.DOWNLOADED);
            return;
        }
        // READY only right before the BCB and the restart: after the boot, Outcome.afterBoot says "updated" when
        // the new build runs and "could not be installed, the previous version runs" when the recovery refused.
        if (!InstallWay.begin(h, st, m, UpdateState.READY, 1f)) return;
        Ota.setBusy(c, true, "installing");
        h.acquireWake();
        try {
            RecoveryPackage.install(c, src);
        } catch (IOException e) {
            Log.w(Ota.TAG, "apply failed", e);
            st.clearPending();
            st.setError("err_install_unknown", "");
            Ota.setBusy(c, false, "error");
            h.releaseWake();
        }
    }

    /**
     * There is no update_engine (status idle) and the recovery install goes from DOWNLOADED to READY right before
     * the BCB, so an INSTALLING state left behind counts as failed.
     */
    @Override
    public void watch(ServiceHost h, Store st) {
        int s = status();
        if (st.state() == UpdateState.INSTALLING && (s == Ota.UE_IDLE || s < 0)) {
            st.setError("err_install", "-1");
        } else if (s == Ota.UE_NEED_REBOOT) {
            st.setState(UpdateState.READY);
        }
    }

    @Override
    public String dryRun(ServiceHost h, Store st, UpdateManifest.Pkg p) {
        Context c = h.context();
        Preflight.Block b = Preflight.install(c);
        boolean sig = RecoveryPackage.verify(Ota.payload(c, st, p));
        return "verify-only: preflight=" + (b == null ? "ok" : b.res + ":" + b.arg)
                + " package_signature=" + (sig ? "ok" : "FAILED")
                + " consent=" + st.firmwareConsent() + " (nothing written)";
    }
}

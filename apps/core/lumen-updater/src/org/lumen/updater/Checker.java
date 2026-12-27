// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.Log;

import org.lumen.download.HttpError;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Fetches the update manifest + .sig (with beta updates on: the stable and the beta one, Channels), verifies the
 * signature with the system OTA certificates, checks applicability and records the offer of the newest version
 * (Newest: the rule every path follows). Runs on a worker thread.
 */
public final class Checker {
    private Checker() {}

    /**
     * Online check: every channel manifest read fresh (Http.fetchFresh), the newest verified build is the offer
     * (Newest.check). Also while a download runs: a newer build replaces it.
     */
    public static synchronized CheckResult check(Context c) {
        Stats.maybeSend(c);   // own thread, at most once a day, when the user has not turned it off
        Store st = Store.get(c);
        // beta on: the stable and the beta manifest, the higher version is offered; a beta manifest that is
        // missing, unreachable or does not verify is skipped (Channels)
        String[] urls = Channels.read();
        CheckResult r = Newest.check(st, urls, Http::fetchFresh, Trust::verifyWithSystemCerts, Ota.currentVersionCode(),
                System.currentTimeMillis());
        if (urls.length == 1 && r.outcome != CheckOutcome.BUSY) probeBeta(st);
        return r;
    }

    /**
     * With beta updates off on an edition that has a beta channel: is a beta published? Only then the updater shows
     * the "Beta updates" switch (a switch with nothing behind it is not shown). A network error keeps the last answer.
     */
    private static void probeBeta(Store st) {
        String[] c = Ota.channels(Ota.imageManifestUrl());
        if (c == null) return;
        Newest.Read r = Newest.read(Http::fetchFresh, Trust::verifyWithSystemCerts, c[1]);
        if (r.error == null) st.setBetaPublished(r.manifest != null);
        else if (r.error instanceof HttpError e && e.code == 404) st.setBetaPublished(false);
    }

    /** A verified manifest beside its package on a USB stick. */
    private record OnStick(String name, UpdateManifest manifest) {}

    /** Offline: an update copied to the root (or lumen-os/) of a USB stick. */
    public static synchronized CheckResult checkUsb(Context c) {
        Store st = Store.get(c);
        UpdateState before = st.state();
        if (before == UpdateState.DOWNLOADING || before == UpdateState.INSTALLING || before == UpdateState.READY) {
            return new CheckResult(CheckOutcome.BUSY, null, "", "");
        }
        for (File dir : usbDirs(c)) {
            // only this image's own manifest files (an update of another edition is never offered); with beta on
            // the stable and the beta file, the higher version first, then the other one
            List<OnStick> found = new ArrayList<>();
            String unverified = null;
            for (String name : Channels.files()) {
                File json = new File(dir, name), sig = new File(dir, name + ".sig");
                if (!json.isFile() || !sig.isFile() || json.length() > Newest.MAX_MANIFEST) continue;
                try {
                    UpdateManifest m = Newest.verified(Files.readAllBytes(json.toPath()), Files.readAllBytes(sig.toPath()), Trust::verifyWithSystemCerts);
                    if (m != null) found.add(new OnStick(name, m));
                    else if (unverified == null) unverified = name;
                } catch (IOException e) {
                    Log.w(Ota.TAG, "USB " + json + ": " + e);
                }
            }
            if (found.isEmpty() && unverified != null) {
                // only an unverified manifest here: recorded as before (err_signature), the next folder is tried
                Log.w(Ota.TAG, "USB manifest signature invalid: " + unverified);
                st.setError("err_signature", "");
            }
            found.sort(Comparator.comparingInt((OnStick f) -> f.manifest.versionCode).reversed());
            for (OnStick f : found) {
                // asked first: a manifest without its package takes nothing away that is found or downloaded already
                UpdateManifest.Pkg p = DeltaRule.choose(f.manifest, Ota.buildId(), Ota.currentVersionCode(), true, st.refusedDeltas());
                if (p != null && !new File(dir, p.fileName()).isFile() && Preflight.applicable(f.manifest) == null) {
                    Log.w(Ota.TAG, "USB: " + p.fileName() + " not next to " + f.name);
                    continue;
                }
                CheckResult r = Newest.accept(st, f.manifest, true, dir.getAbsolutePath(), before, Ota.currentVersionCode(), System.currentTimeMillis());
                if (r.outcome != CheckOutcome.ERROR) return r;   // also a newer offer than this stick's build that is saved already: it stays
            }
        }
        return new CheckResult(CheckOutcome.ERROR, null, "usb_none", "");
    }

    static List<File> usbDirs(Context c) {
        List<File> out = new ArrayList<>();
        StorageManager sm = c.getSystemService(StorageManager.class);
        if (sm == null) return out;
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (!v.isRemovable() || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
            File root = v.getDirectory();
            if (root == null) continue;
            out.add(root);
            out.add(new File(root, "lumen-os"));
        }
        return out;
    }

    /**
     * Drops a saved offer that is not newer than the running build (Newest.dropStale): at boot, before a download
     * and before an install. @return true = it was stale and is gone
     */
    static boolean dropStaleOffer(Context c, String why) {
        return Newest.dropStale(Store.get(c), Ota.currentVersionCode(), why);
    }
}

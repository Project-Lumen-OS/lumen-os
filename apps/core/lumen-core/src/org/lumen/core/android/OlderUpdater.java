// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.privacy.OlderImage;

/**
 * The statistics switch of the updater in an older image ({@link OlderImage}): asked at the start of Lumen Core and told
 * when the user moves the switch of the menu. Binder calls into another app, so they run on a thread of their own. An
 * image that has the common choice, and one without an updater, never gets here.
 */
final class OlderUpdater {
    private static final String AUTHORITY = "org.lumen.updater";
    private static final long AGAIN_MS = 60_000;
    private static final int TRIES = 5;

    private OlderUpdater() {}

    static void start(Context app) {
        if (!OlderImage.here()) return;
        HandlerThread thread = new HandlerThread("lumen-older-updater");
        thread.start();
        Handler worker = new Handler(thread.getLooper());
        OlderImage.teller(on -> worker.post(() -> {
            OlderImage.Updater said = ask(app, "stats_set", on ? "1" : "0");
            OlderImage.updater(said);
            if (said == OlderImage.Updater.UNKNOWN) look(app, worker, TRIES);
        }));
        worker.post(() -> look(app, worker, TRIES));
    }

    private static void look(Context c, Handler worker, int tries) {
        OlderImage.Updater said = ask(c, "stats", null);
        OlderImage.updater(said);
        if (said == OlderImage.Updater.UNKNOWN && tries > 0) worker.postDelayed(() -> look(c, worker, tries - 1), AGAIN_MS);
    }

    private static OlderImage.Updater ask(Context c, String method, String arg) {
        try {
            int either = PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
            if (c.getPackageManager().resolveContentProvider(AUTHORITY, either) == null) return OlderImage.Updater.NONE;
            Bundle b = c.getContentResolver().call(Uri.parse("content://" + AUTHORITY), method, arg, null);
            if (b == null) return OlderImage.Updater.UNKNOWN;
            if (!b.getBoolean("available", true)) return OlderImage.Updater.NONE;     // a build that sends nothing
            return b.getBoolean("on") ? OlderImage.Updater.ON : OlderImage.Updater.OFF;
        } catch (Throwable t) {
            Log.i("LumenCore", "updater of the image, " + method + ": " + t);
            return OlderImage.Updater.UNKNOWN;
        }
    }
}

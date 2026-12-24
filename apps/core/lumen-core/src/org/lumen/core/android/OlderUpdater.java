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
import org.lumen.privacy.StatisticsConsent;

/**
 * The statistics switch of the updater in an older image ({@link OlderImage}): asked at the start of Lumen Core and told
 * when the user moves the switch of the menu. Binder calls into another app, so they run on a thread of their own. An
 * image that has the common choice, and one without an updater, never gets here.
 */
final class OlderUpdater {
    private static final String AUTHORITY = "org.lumen.updater";
    private static final long FIRST_MS = 60_000, LONGEST_MS = 60 * 60_000;

    private static Handler sWorker;
    /** The user's last press that the updater has not confirmed yet, null when there is none. Worker thread. */
    private static Boolean sWanted;

    private OlderUpdater() {}

    static void start(Context app) {
        if (!OlderImage.here()) {
            OlderImage.remind(false);
            return;
        }
        HandlerThread thread = new HandlerThread("lumen-older-updater");
        thread.start();
        sWorker = new Handler(thread.getLooper());
        OlderImage.teller(on -> sWorker.post(() -> {
            sWanted = on;
            sWorker.removeCallbacksAndMessages(sWorker);          // the rounds that wait: this one is newer
            round(app, FIRST_MS);
        }));
        sWorker.post(() -> {
            if (OlderImage.yesOnItsWay(app)) sWanted = true;          // pressed before this start, never confirmed
            round(app, FIRST_MS);
        });
    }

    /** Asks or tells the updater, does what is left ({@link OlderImage#next}), and comes again while something is open. */
    private static void round(Context c, long pause) {
        int press = OlderImage.press();
        OlderImage.Updater said = sWanted == null ? ask(c, "stats", null) : ask(c, "stats_set", sWanted ? "1" : "0");
        if (said != OlderImage.Updater.UNKNOWN) {
            sWanted = null;
            OlderImage.arrived(c, press);
        }
        OlderImage.Step step = OlderImage.next(said, StatisticsConsent.chosen(c), sWanted != null);
        if (step == OlderImage.Step.SWITCH_OFF) {
            said = ask(c, "stats_set", "0");
            step = OlderImage.next(said, false, false);
        } else if (step == OlderImage.Step.STORE_OFF) {
            OlderImage.storeOff(c, press);
        }
        if (press == OlderImage.press()) OlderImage.updater(said);     // else the answer to the later press comes
        if (step == OlderImage.Step.ASK_AGAIN || step == OlderImage.Step.SWITCH_OFF) {
            sWorker.postDelayed(() -> round(c, Math.min(LONGEST_MS, pause * 2)), sWorker, pause);
        }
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

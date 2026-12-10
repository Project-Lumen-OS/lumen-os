// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

/**
 * The blank: this app's own full-screen black window ({@link CoverActivity}) over the picture. No vendor call and no
 * stored state: it lives in this process and is gone after a reboot (gsi-stock analysis: the vendor's
 * own eye-protection calls 61 / 126 are stored outside /data and 66 drives the vendor cover, so none is used). A
 * persistent system app may start an activity from the background (as NoticeActivity). {@link #show} and
 * {@link #hide} wait for the result and run on the HAL thread, never on the main thread; {@link #ensure} puts the cover
 * back within {@link #RELAUNCH_MS} when another window (Home, an app) hid it while the blank is on.
 */
final class Cover {
    private static final String TAG = "LumenEye";
    static final long WAIT_MS = 3_000L, POLL_MS = 100L, RELAUNCH_MS = 2_000L;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile long lastStart = -RELAUNCH_MS;

    Cover(Context app) {
        this.app = app;
    }

    /** true while the cover is on screen (between onStart and onStop) */
    boolean shown() {
        return CoverActivity.visible();
    }

    /** Start the cover and wait until it is on screen (at most {@link #WAIT_MS}). */
    boolean show() {
        start();
        return waitFor(true);
    }

    /** Close the cover and wait until it is gone (at most {@link #WAIT_MS}). */
    boolean hide() {
        main.post(CoverActivity::close);
        return waitFor(false);
    }

    /** Watch thread, every tick of a confirmed blank: start the cover again when something hid it. */
    void ensure() {
        if (CoverActivity.visible()) return;
        if (SystemClock.elapsedRealtime() - lastStart < RELAUNCH_MS) return;
        Log.w(TAG, "cover hidden during the blank: starting it again");
        start();
    }

    private void start() {
        lastStart = SystemClock.elapsedRealtime();
        app.startActivity(new Intent(app, CoverActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private boolean waitFor(boolean visible) {
        long t0 = SystemClock.elapsedRealtime();
        while (CoverActivity.visible() != visible && SystemClock.elapsedRealtime() - t0 < WAIT_MS) {
            SystemClock.sleep(POLL_MS);
        }
        return CoverActivity.visible() == visible;
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

/**
 * An X50 family image on another model (Fit.FOREIGN): its eye protection belongs to another vendor and drawer, so the
 * cover stays up for the whole boot with the reason on it. No vendor call, no way out but a restart into the system
 * made for this projector. Thread "lumen-eye-foreign" puts the cover back whenever another window hides it.
 */
final class ForeignBlank {
    private static final String TAG = "LumenEye";
    private static boolean sStarted;

    private ForeignBlank() {}

    /** Idempotent. Callers check Device.fit first. */
    static synchronized void start(Context ctx) {
        if (sStarted) return;
        sStarted = true;
        Context app = ctx.getApplicationContext();
        Cover cover = new Cover(app);
        String text = app.getString(R.string.eye_foreign);
        new Handler(Looper.getMainLooper()).post(() -> CoverActivity.say(text));
        cover.wantBlank();
        HandlerThread t = new HandlerThread("lumen-eye-foreign");
        t.start();
        Handler h = new Handler(t.getLooper());
        h.post(new Runnable() {
            @Override public void run() {
                cover.ensure();
                h.postDelayed(this, Watch.POLL_MS);
            }
        });
        Log.e(TAG, "image for another model: the picture stays covered");
    }
}

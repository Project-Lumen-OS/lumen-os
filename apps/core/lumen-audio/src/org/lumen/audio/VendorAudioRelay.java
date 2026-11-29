// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

/**
 * Sends the keys of {@link VendorAudioEvents} to the audio HAL the moment the vendor raises its audio event, as stock
 * XgimiServices does inside its GmAudioManager listener (AudioSystem.setParameters right in onAudioEvent). The vendor's
 * binder thread only posts; the keys go out on the thread "lumen-vendor-audio" in the vendor's order. A projector app
 * installs it once and registers {@link #onAudioEvent} with its HAL family's audio callback (gmpf families:
 * GmpfBase.setAudioListener; MT9681: Gmpf.audioCallbackSet). Log tag LumenVendorAudio.
 */
public final class VendorAudioRelay {
    private static final String TAG = "LumenVendorAudio";
    private static volatile AudioManager sAudio;
    private static volatile Handler sLane;

    private VendorAudioRelay() {}

    /** App start, once. */
    public static synchronized void install(Context ctx) {
        sAudio = ctx.getApplicationContext().getSystemService(AudioManager.class);
        if (sLane == null) {
            HandlerThread t = new HandlerThread("lumen-vendor-audio");
            t.start();
            sLane = new Handler(t.getLooper());
        }
    }

    /** A vendor audio event on its binder thread: only posts. Without an install the events are dropped. */
    public static void onAudioEvent(int type, String msg) {
        Handler lane = sLane;
        if (lane == null) return;
        String kv = VendorAudioEvents.keyFor(type, msg);
        if (kv == null) {
            Log.d(TAG, "event " + type + " (" + msg + "): not passed on (stock logs it only)");
            return;
        }
        lane.post(() -> {
            AudioManager am = sAudio;
            if (am == null) return;
            try {
                am.setParameters(kv);
                Log.i(TAG, "event " + type + " -> " + kv);
            } catch (Throwable t) {
                Log.w(TAG, kv + ": " + t);
            }
        });
    }
}

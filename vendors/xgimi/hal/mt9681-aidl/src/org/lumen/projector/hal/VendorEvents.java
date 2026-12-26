// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.util.Log;

import org.lumen.audio.VendorAudioRelay;
import org.lumen.hdmi.TvEvents;

/**
 * The vendor's event callbacks of the MT9681 projectors, once per vendor binder, on "lumen-hal": GmTvManager 1
 * setGmTvCallback (the TV events, lumen-hdmi TvEvents) and GmAudioManager 1 setAudioCallback (the audio events to the audio
 * HAL, as stock XgimiServices registerAudioEvent). The start waits for the vendor service, and so does every new start of the
 * vendor process: without them no picture mode, game, HDR or eARC event would come. The screen on asks once more.
 */
public final class VendorEvents {
    private static final String TAG = "LumenTvEvents";
    /** How long the start waits for the vendor service (xgimi_middle starts about 10 s into the boot), and the poll gap. */
    private static final long START_MAX_MS = 120_000L, START_POLL_MS = 2_000L;

    /**
     * Hears on "lumen-hal" that the vendor has the callbacks. {@code loaded}: its process has just started, so it has loaded the
     * picture values that it stores.
     */
    public interface Connected {
        void on(boolean loaded);
    }

    private static Connected sConnected;

    private VendorEvents() {}

    /** Process start, once, after the sinks added themselves to TvEvents. */
    public static void install(Connected c) {
        sConnected = c;
        Gmpf.whenVendorDied(() -> start(0));
        start(0);
    }

    private static void start(long waited) {
        HalThread.postDelayed("vendor events start", g -> {
            try {
                if (!g.events.tvCallbackSet(TvEvents::dispatch)) return;          // the screen on was first
            } catch (Exception e) {
                if (waited >= START_MAX_MS) {
                    Log.w(TAG, "GmTvManager event callback: no vendor for " + START_MAX_MS / 1000 + " s: " + e);
                    return;
                }
                start(waited + START_POLL_MS);
                return;
            }
            Log.i(TAG, "GmTvManager event callback registered");
            audio(g);
            sConnected.on(true);
        }, waited == 0 ? 0 : START_POLL_MS);
    }

    /** SCREEN_ON: the callbacks if the vendor has not got them yet. */
    public static void onScreenOn() {
        HalThread.post("vendor events screen on", g -> {
            audio(g);
            if (!g.events.tvCallbackSet(TvEvents::dispatch)) return;
            Log.i(TAG, "GmTvManager event callback registered again (new vendor binder)");
            sConnected.on(false);
        });
    }

    private static void audio(Clients g) {
        try {
            if (g.events.audioCallbackSet(VendorAudioRelay::onAudioEvent)) Log.i(TAG, "GmAudioManager event callback registered");
        } catch (Throwable t) {
            Log.w(TAG, "GmAudioManager event callback: " + t);
        }
    }
}

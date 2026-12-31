// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;
import android.util.Log;

import org.lumen.hdmi.TvEvents;
import org.lumen.projector.audio.Mt9681Peq;
import org.lumen.projector.power.HeatEvents;
import org.lumen.xgimi.audio.VendorAudioRelay;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The vendor's event callbacks of the MT9681 projectors, once per vendor binder, on "lumen-hal": TemperatureManager 1
 * setTemperatureCallback (what the vendor's guard over the heat has found, to {@link HeatEvents}), GmTvManager 1
 * setGmTvCallback (the TV events, lumen-hdmi TvEvents) and GmAudioManager 1 setAudioCallback (the audio events to the audio
 * HAL, as stock XgimiServices registerAudioEvent). Each waits for its own service of the vendor, at the start and after every new
 * start of the vendor process: without them no picture mode, game, HDR or eARC event would come, and nobody would turn a projector off that
 * is too hot. That one is looked for without an end, the others for two minutes. The screen on asks once more.
 */
public final class VendorEvents {
    private static final String TAG = "LumenTvEvents";
    private static final long START_MAX_MS = 120_000L;

    /**
     * Hears on "lumen-hal" that the vendor has the callback of the TV events. {@code loaded}: its process has just started, so it has
     * loaded the picture values that it stores.
     */
    public interface Connected {
        void on(boolean loaded);
    }

    private static final List<Connected> CONNECTED = new CopyOnWriteArrayList<>();

    private VendorEvents() {}

    /** Whoever has to tell the vendor something again when its process has started again asks here, before {@link #install}. */
    public static void whenConnected(Connected c) { CONNECTED.add(c); }

    /** One that fails keeps nothing from the others. */
    private static void tell(boolean loaded) {
        for (Connected c : CONNECTED) {
            try {
                c.on(loaded);
            } catch (Throwable t) {
                Log.w(TAG, "after the connect: " + t);
            }
        }
    }

    /** Process start, once, after the sinks added themselves to TvEvents. */
    public static void install() {
        Gmpf.whenVendorDied(VendorEvents::start);
        start();
    }

    private static void start() {
        HeatEvents.missing("waits for the vendor");
        HalThread.until("heat events", Long.MAX_VALUE, VendorEvents::heat);
        HalThread.until("TV events", START_MAX_MS, g -> {
            if (!g.events.tvCallbackSet(TvEvents::dispatch)) return;       // the screen on was first
            Log.i(TAG, "GmTvManager event callback registered");
            tell(true);
        });
        HalThread.until("audio events", START_MAX_MS, VendorEvents::audio);
    }

    /** SCREEN_ON: the callbacks if the vendor has not got them yet. */
    public static void onScreenOn() {
        HalThread.post("heat events screen on", VendorEvents::heat);
        HalThread.post("audio events screen on", VendorEvents::audio);
        HalThread.post("TV events screen on", g -> {
            if (!g.events.tvCallbackSet(TvEvents::dispatch)) return;
            Log.i(TAG, "GmTvManager event callback registered again (new vendor binder)");
            tell(false);
        });
    }

    private static void heat(Clients g) throws RemoteException {
        if (g.events.temperatureCallbackSet(HeatEvents::heard)) HeatEvents.registered();
    }

    private static void onAudioEvent(int type, String msg) {
        VendorAudioRelay.onAudioEvent(type, msg);
        Mt9681Peq.onAudioEvent(type);
    }

    private static void audio(Clients g) throws RemoteException {
        if (g.events.audioCallbackSet(VendorEvents::onAudioEvent)) Log.i(TAG, "GmAudioManager event callback registered");
    }
}

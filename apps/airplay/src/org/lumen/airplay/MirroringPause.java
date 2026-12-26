/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import org.lumen.miracast.core.DiscoveryHold;

import java.util.function.Consumer;

/**
 * The screen mirroring receiver (org.lumen.miracast) stays visible to phones with Wi-Fi Direct peer discovery,
 * whose scans take the one Wi-Fi radio off the access point's channel every second or so: AirPlay packets then
 * come in bursts with gaps of several hundred ms (a test RS30 Pro Flagship, 2026-12-07: 66 scans in 81 s of
 * AirPlay audio). So discovery is held off while a session plays, as the stock firmware stops its mirroring service
 * while its AirPlay screen is in front. The hold is a lease (DiscoveryHold, the class of the receiver): a crash of
 * this app leaves the receiver visible again. Without the receiver (no Wi-Fi Direct, other image) the call fails
 * quietly.
 */
final class MirroringPause {
    private static final String METHOD = "hold_discovery";

    private final DiscoveryHold.Holder lease;

    /** {@code background}: a provider call is IPC, never on the main thread. */
    MirroringPause(Context c, Handler main, Consumer<Runnable> background) {
        lease = new DiscoveryHold.Holder(ms -> background.accept(() -> {
            try {
                c.getContentResolver().call(CastActivity.MIRACAST, METHOD, ms, null);
            } catch (Throwable t) {
                Log.i(AirPlayService.TAG, "screen mirroring discovery hold " + ms + " ms: " + t);
            }
        }), new DiscoveryHold.Holder.Timer() {
            @Override public void start(Runnable r, long ms) { main.postDelayed(r, ms); }

            @Override public void stop(Runnable r) { main.removeCallbacks(r); }
        });
    }

    /** Main thread. */
    void hold(boolean on) { lease.hold(on); }
}

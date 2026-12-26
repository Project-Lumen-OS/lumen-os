// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.SafeHandler;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The vendor's part of a real power off and of a restart. The stock tells it inside of PowerManager's shutdown and reboot, whoever asks for them (services.jar
 * PowerManagerService.shutdownOrRebootInternal, read in those of the T10 v1.6.3 and the Z9X). Lumen has the Android of the base there, so it is told at ACTION_SHUTDOWN, which
 * every way down sends and waits for: the menu, an update, adb. Last of all receivers, because the picture and the sound end with it. The owner of a T10 heard its
 * mechanics grind for the 12 s of a power off without this step, and never in the stock.
 */
final class VendorHalt {
    private static final String TAG = "LumenPower";
    /** ShutdownThread gives all receivers 10 s together. */
    private static final long WAIT_MS = 4_000L;
    /** ShutdownThread writes it before the broadcast: 1 for a restart or 0, then the reason. */
    private static final String REQUESTED = "sys.shutdown.requested";

    private VendorHalt() {}

    static void install(Context app, SafeHandler worker) {
        if (!Family.HALT_STEP) return;
        IntentFilter f = new IntentFilter(Intent.ACTION_SHUTDOWN);
        f.setPriority(IntentFilter.SYSTEM_LOW_PRIORITY);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i != null && Intent.ACTION_SHUTDOWN.equals(i.getAction())) tell(SystemProperties.get(REQUESTED, "").startsWith("1"));
            }
        }, f, null, worker, Context.RECEIVER_EXPORTED);
    }

    /** Waits for the vendor, the power stays on that long. */
    private static void tell(boolean restart) {
        String what = (restart ? "restart" : "power off") + ": the vendor's stop";
        CountDownLatch done = new CountDownLatch(1);
        Hal.runDelayed((g, g2) -> {
            try {
                if (!g.hasStrPrepareSleep()) return;
                g.haltSleep(restart);
                Log.i(TAG, what + " sent");
            } catch (Throwable t) {
                Log.w(TAG, what + " failed: " + t);
            } finally {
                done.countDown();
            }
        }, 0, () -> {
            Log.w(TAG, what + " not sent, HAL not connected");
            done.countDown();
        });
        try {
            if (!done.await(WAIT_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, what + ": no answer in " + WAIT_MS + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

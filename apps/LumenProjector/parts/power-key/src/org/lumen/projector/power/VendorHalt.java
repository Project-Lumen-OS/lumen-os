// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.SafeHandler;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The vendor's part of a real power off and of a restart. The stock tells it inside of PowerManager's shutdown and reboot, whoever asks for them
 * (services.jar PowerManagerService.shutdownOrRebootInternal). Lumen has the Android of the base there, so it is told at ACTION_SHUTDOWN, which
 * every way down sends and waits for: the menu, an update, adb. Last of all receivers, because the picture and the sound end with it. The owner of a T10 heard its
 * mechanics grind for the 12 s of a power off without this step, and never in the stock. An adapter installs it only for a projector whose stock shutdown was read.
 */
public final class VendorHalt {
    private static final String TAG = "LumenPower";
    /** ShutdownThread gives all receivers 10 s together. */
    private static final long WAIT_MS = 4_000L;
    /** ShutdownThread writes it before the broadcast: 1 for a restart or 0, then the reason. */
    private static final String REQUESTED = "sys.shutdown.requested";

    /** The projector that has to be told. */
    public interface Vendor {
        /**
         * Sends the stop of the stock on the thread that may ask the vendor, and comes back at once. {@code answer} gets what came of it, null = the
         * vendor took it, and has to be called in any case: the power stays on until then, for {@link #WAIT_MS} at most.
         */
        void halt(boolean restart, Answer answer);
    }

    public interface Answer {
        void done(String fault);
    }

    private VendorHalt() {}

    /** {@code restarts}: the vendor is told of a restart too, and not only of a power off. */
    public static void install(Context app, Vendor vendor, boolean restarts) {
        IntentFilter f = new IntentFilter(Intent.ACTION_SHUTDOWN);
        f.setPriority(IntentFilter.SYSTEM_LOW_PRIORITY);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i == null || !Intent.ACTION_SHUTDOWN.equals(i.getAction())) return;
                boolean restart = SystemProperties.get(REQUESTED, "").startsWith("1");
                if (restart && !restarts) Log.i(TAG, "restart: the vendor's stop is for a power off alone here");
                else tell(vendor, restart);
            }
        }, f, null, SafeHandler.newThread("lumen-vendorhalt"), Context.RECEIVER_EXPORTED);
    }

    /** Waits for the vendor, the power stays on that long. */
    private static void tell(Vendor vendor, boolean restart) {
        String what = (restart ? "restart" : "power off") + ": the vendor's stop";
        CountDownLatch done = new CountDownLatch(1);
        vendor.halt(restart, fault -> {
            if (fault == null) Log.i(TAG, what + " sent");
            else Log.w(TAG, what + ": " + fault);
            done.countDown();
        });
        try {
            if (!done.await(WAIT_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, what + ": no answer in " + WAIT_MS + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

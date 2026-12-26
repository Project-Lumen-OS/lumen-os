// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

/**
 * The background thread "lumen-hal" of the HDMI / sound modules (Mt9681AudioPath, Mt9681InputWindow): one HAL call at a time, never
 * on the main thread (Gmpf refuses that). The menu has its own (MenuHost.halThread).
 */
public final class HalThread {
    private static final String TAG = "LumenHal";
    /** The vendor's services come up one after the other, the first about 10 s into the boot: so often one is looked for again. */
    private static final long AGAIN_MS = 2_000;
    private static Handler sH;
    private static Clients sVendor = new Clients();

    public interface Job { void run(Clients vendor) throws Exception; }

    private HalThread() {}

    private static synchronized Handler h() {
        if (sH == null) {
            HandlerThread t = new HandlerThread("lumen-hal");
            t.start();
            sH = new Handler(t.getLooper());
        }
        return sH;
    }

    /** cec.EarcLink through Family.earcStatus: one TV 79 read, its value to status on this thread. */
    public static void earcStatus(java.util.function.IntConsumer status) {
        post("eARC status", g -> {
            int s = g.hdmi.earcStatus();
            status.accept(s);
        });
    }

    public static void post(String what, Job j) {
        postDelayed(what, j, 0);
    }

    public static void postDelayed(String what, Job j, long ms) {
        h().postDelayed(() -> {
            try {
                j.run(sVendor);
            } catch (Throwable t) {
                Log.w(TAG, what + ": " + t);
            }
        }, Math.max(0, ms));
    }

    /** {@code j} until the vendor takes it, for {@code ms} at most. A call that this model does not have is not waited for. */
    public static void until(String what, long ms, Job j) { attempt(what, ms, j, 0); }

    private static void attempt(String what, long left, Job j, long wait) {
        h().postDelayed(() -> {
            try {
                j.run(sVendor);
            } catch (UnsupportedOperationException e) {
                Log.w(TAG, what + ": " + e);
            } catch (Throwable t) {
                if (wait == 0 || left <= 0) Log.w(TAG, what + (left <= 0 ? ": given up: " : ": waits for the vendor: ") + t);
                if (left > 0) attempt(what, left - AGAIN_MS, j, AGAIN_MS);
            }
        }, wait);
    }
}

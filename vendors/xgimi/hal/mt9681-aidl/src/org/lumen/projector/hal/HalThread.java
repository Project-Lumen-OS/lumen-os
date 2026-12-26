// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

/**
 * The background thread "lumen-hal" of the HDMI / sound modules (AudioPath, Mt9681InputWindow): one HAL call at a time, never
 * on the main thread (Gmpf refuses that). The menu has its own (MenuHost.halThread).
 */
public final class HalThread {
    private static final String TAG = "LumenHal";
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
}

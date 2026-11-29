// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.hdmi.HdmiControlManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.lumen.cec.CecWakeFlag;

/**
 * The vendor's own wake flag (org.lumen.cec.CecWakeFlag through {@link CecSettings}) in a projector app without
 * CecPolicy (Play 6, the X50 line), on its own thread. CecPolicy (Z9X, RS 20, HB) runs the same CecSettings steps on its
 * worker.
 * <ul>
 *   <li>A real power off (ACTION_SHUTDOWN; ShutdownThread waits for the receiver, which runs here) holds the flag off:
 *       no HDMI-CEC cold start (decision PLAN Q13).</li>
 *   <li>The start puts it back after a power off, retried every {@link #RETRY_MS} while the vendor service is not up
 *       (at most {@link #RETRIES} times) and again at every {@link #again} (a HAL reconnect).</li>
 *   <li>{@link Writer#FRAMEWORK}: no Lumen HDMI-CEC page, so the flag follows the framework's two switches (Android
 *       TV settings) at every start and at every change of the HDMI-CEC switch (the framework's listener). The
 *       framework has no listener for "turn on with an HDMI device" (tv_wake_on_one_touch_play), so a change of that
 *       one reaches the flag at the next start.</li>
 * </ul>
 */
public final class CecVendorWake {
    private static final String TAG = "CecWake";
    static final long RETRY_MS = 2_000;
    static final int RETRIES = 60;

    /** Who writes the flag while the projector runs. */
    public enum Writer {
        /** The family's HDMI-CEC page driver itself (the X50 line's stock sequences): only the power-off hold here. */
        PAGE,
        /** Nobody in Lumen (Play 6: no Lumen HDMI-CEC page): it follows the framework's switches. */
        FRAMEWORK
    }

    private static Context sApp;
    private static Writer sWriter;
    private static Handler sWorker;
    private static volatile boolean sShutdown;
    /** Worker thread only: the start step went through; its tries so far. */
    private static boolean sStarted;
    private static int sTries;

    private CecVendorWake() {}

    /** Once at the projector app's start; nothing when the family has no flag. */
    public static synchronized void install(Context ctx, CecWakeFlag.Vendor v, Writer w, String thread) {
        if (sWorker != null || v == null) return;
        sApp = ctx.getApplicationContext();
        sWriter = w;
        if (w == Writer.PAGE) CecSettings.usePageVendorWake(v);
        else CecSettings.useVendorWake(v);
        HandlerThread th = new HandlerThread(thread);
        th.start();
        sWorker = new Handler(th.getLooper());
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (i == null || !Intent.ACTION_SHUTDOWN.equals(i.getAction())) return;
                    sShutdown = true;
                    CecSettings.holdVendorWakeOff(sApp);
                }
            };
            sApp.registerReceiver(r, new IntentFilter(Intent.ACTION_SHUTDOWN), null, sWorker, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "shutdown receiver: " + t);
        }
        if (w == Writer.FRAMEWORK) {
            try {
                HdmiControlManager m = sApp.getSystemService(HdmiControlManager.class);
                if (m != null) m.addHdmiCecEnabledChangeListener(sWorker::post, name -> {
                    if (!sShutdown) CecSettings.followVendor(sApp, "HDMI-CEC switch changed");
                });
            } catch (Throwable t) {
                Log.w(TAG, "HDMI-CEC switch listener: " + t);
            }
        }
        sWorker.post(CecVendorWake::start);
    }

    /** A HAL reconnect: the start step again (it writes nothing more once it went through). */
    public static void again() {
        Handler h = sWorker;
        if (h != null) h.post(CecVendorWake::start);
    }

    private static void start() {
        if (sShutdown || sStarted) return;
        boolean done = CecSettings.vendorWakeHeld(sApp) ? CecSettings.releaseVendorWake(sApp)
                : sWriter == Writer.PAGE || CecSettings.followVendor(sApp, "start, the framework's HDMI-CEC switches");
        if (done) sStarted = true;
        else if (sTries++ < RETRIES) sWorker.postDelayed(CecVendorWake::start, RETRY_MS);
    }
}

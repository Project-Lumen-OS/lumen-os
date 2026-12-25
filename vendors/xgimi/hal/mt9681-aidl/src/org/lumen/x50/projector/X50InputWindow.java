// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import org.lumen.core.android.LumenCore;
import org.lumen.hdmi.InputWindow;
import org.lumen.hdmiports.HdmiPorts;

/**
 * The input window (lumen-hdmi InputWindow) of the MT9681 projectors: GmTvManager 3 switchInputSource and 4
 * getCurrentInputSource on "lumen-hal", HDMI 1 to 3 are the sources 1 to 3. The HDMI app tells which ports it shows through
 * its provider (HdmiPorts.watchShown). Around a switch the steps of the stock player: its display area check as it starts
 * (X50AreaReset), its screen blank (X50SwitchScreen), its game mode close (X50NonGameClose). The Store modules hear of the
 * switch before it (LumenCore.sourceChange: they give the light back). This family has no standby with the light off and
 * Android awake.
 */
final class X50InputWindow implements InputWindow.Host {
    private static final String TAG = "LumenHdmi";

    private final Context app;

    private X50InputWindow(Context app) {
        this.app = app;
    }

    /** Process start. No HAL call here. */
    static void install(Context ctx) {
        Context app = ctx.getApplicationContext();
        InputWindow window = InputWindow.get();
        window.install(new X50InputWindow(app));
        HandlerThread t = new HandlerThread("lumen-hdmisource");
        t.start();
        HdmiPorts.watchShown(app, new Handler(t.getLooper()), window::onShown);
    }

    @Override public int sourceOf(int port) { return HdmiRules.sourceOfPort(port); }

    @Override public void run(InputWindow.Job job, long ms) {
        HalThread.postDelayed("input window", g -> job.run(vendor(g)), ms);
    }

    /** The binder is fetched for every call, so there is no connect to wait for: once, now. */
    @Override public void onConnect(Runnable r) { HalThread.post("input window", g -> r.run()); }

    @Override public int[] shown() { return HdmiPorts.shown(app); }

    @Override public boolean standby() { return false; }

    @Override public void log(String line, boolean problem) {
        if (problem) Log.w(TAG, line);
        else Log.i(TAG, line);
    }

    private InputWindow.Vendor vendor(Gmpf g) {
        return new InputWindow.Vendor() {
            @Override public int read() throws Exception { return g.currentInputSource(); }

            @Override public boolean switchTo(int source) throws Exception { return g.switchInputSource(source); }

            @Override public void beforePort() { X50AreaReset.onPlayerStart(screen(), g); }

            @Override public void beforeSwitch(int source) {
                X50SwitchScreen.onSwitch(g, source);
                LumenCore.sourceChange("source change");
            }

            @Override public void afterSwitch(int source, boolean accepted) { X50NonGameClose.onSwitch(source); }
        };
    }

    /** {width, height} of the default display's metrics (stock ScreenUtils.getScreenWidth / getScreenHeight). */
    private int[] screen() {
        DisplayMetrics m = new DisplayMetrics();
        app.getSystemService(WindowManager.class).getDefaultDisplay().getMetrics(m);
        return new int[] {m.widthPixels, m.heightPixels};
    }
}

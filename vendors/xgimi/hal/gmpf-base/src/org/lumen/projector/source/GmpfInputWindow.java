// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.ReplyException;
import org.lumen.projector.power.StandbyState;

/**
 * The input window (lumen-hdmi InputWindow) of the projectors with the gmpf HAL (Z9X, RS 20 line, Z9X HB, Play 6): IGmpf
 * 696 / 698 with our pid, HB GmTvManager 4 / 3, on the HAL thread of the app.
 */
public final class GmpfInputWindow implements InputWindow.Host {
    private static final String TAG = "LumenHdmi";

    /** What differs between these projectors. */
    public interface Model {
        /** The vendor source of a port, -1 for a port that the projector does not have. */
        int sourceOf(int port);

        /** HAL thread: a port follows a source that is none, what the stock player does as it starts. */
        default void beforePort(GmpfBase<?> g) {}

        /** HAL thread: a switch reached the vendor, with its answer. */
        default void afterSwitch(int source, boolean accepted) {}
    }

    private final Context app;
    private final Model model;

    private GmpfInputWindow(Context app, Model model) {
        this.app = app;
        this.model = model;
    }

    /** App start: follows the HDMI app from the first connect of the HAL on. No HAL call here. */
    public static void install(Context ctx, Model model) {
        InputWindow.get().install(new GmpfInputWindow(ctx.getApplicationContext(), model));
    }

    @Override public int sourceOf(int port) { return model.sourceOf(port); }

    @Override public void run(InputWindow.Job job, long ms) {
        Hal.runDelayed((g, g2) -> job.run(vendor(g)), ms);
    }

    @Override public void onConnect(Runnable r) { Hal.addConnectedListener(r); }

    @Override public int[] shown() { return HdmiPorts.shown(app); }

    @Override public boolean standby() { return StandbyState.isActive(); }

    @Override public void log(String line, boolean problem) {
        if (problem) Log.w(TAG, line);
        else Log.i(TAG, line);
    }

    private InputWindow.Vendor vendor(GmpfBase<?> g) {
        return new InputWindow.Vendor() {
            @Override public int read() throws Exception { return g.getCurrentInputSource(); }

            @Override public boolean switchTo(int source) throws Exception {
                try {
                    return g.switchInputSource(source);
                } catch (ReplyException e) {                    // it reached the vendor: never sent twice
                    Log.w(TAG, "source " + source + ": bad reply, not repeated: " + e.getMessage());
                    return false;
                }
            }

            @Override public void beforePort() { model.beforePort(g); }

            @Override public void afterSwitch(int source, boolean accepted) { model.afterSwitch(source, accepted); }
        };
    }
}

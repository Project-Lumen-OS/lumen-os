// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.util.Log;

import org.lumen.hdmi.AreaReset;
import org.lumen.projector.hal.Clients;

/**
 * The MT9681 driver of the stock HDMI player start's display area check (lumen-hdmi {@link AreaReset}, xhplayer
 * checkAndResetDisplayArea of every mt9681 player): GmTvManager 151 getDisplayArea, DisplayManager 57 disp size, the
 * default display's metrics, GmTvManager 36 and 171 restoreWinByAspRatio, on the HAL thread. Mt9681InputWindow calls
 * {@link #onPlayerStart} when the video window goes from a non HDMI source to a port, before the screen blank and TV 3.
 */
final class Mt9681AreaReset {
    private static final String TAG = "LumenHdmi";

    private Mt9681AreaReset() {}

    /** HAL thread; {@code screen} = {width, height} of the default display's metrics (stock ScreenUtils). */
    static void onPlayerStart(int[] screen, Clients g) {
        AreaReset.onPlayerStart(new AreaReset.Host() {
            @Override public int[] area() throws Exception { return g.hdmi.displayArea(); }
            @Override public int[] timing() throws Exception { return g.hdmi.dispSize(); }
            @Override public int[] screen() { return screen; }
            @Override public int aspect() throws Exception { return g.hdmi.aspect(); }
            @Override public boolean restore(int ratio) throws Exception { return g.hdmi.restoreWin(ratio); }
            @Override public void log(String line) { Log.i(TAG, "player start: " + line); }
        });
    }
}

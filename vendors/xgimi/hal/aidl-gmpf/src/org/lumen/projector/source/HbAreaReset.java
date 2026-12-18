// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.Context;
import android.util.DisplayMetrics;
import android.util.Log;

import org.lumen.hdmi.AreaReset;
import org.lumen.projector.hal.GmpfClient;

/**
 * The HB driver of the stock HDMI player start's display area check (lumen-hdmi {@link AreaReset}; xhplayer
 * InputActivity.onCreate -> checkAndResetDisplayArea of the HB G0130 and G0148 players, both dex files carry it, the Z9X
 * player does not): GmTvManager 151 getDisplayArea, DisplayManager 57 disp size, the default display's metrics,
 * GmTvManager 36 and 171 restoreWinByAspRatio, on the HAL thread. The HB outputs 3840 x 2160 on a 1920 x 1080 screen,
 * so stock's integer factor is 0 and the frame of the aspect ratio is put back at every player start (an earlier change
 * H4a). core source/HdmiSource calls it through Family.onHdmiPlayerStart when the video window goes from a non HDMI
 * source to a port, before the source switch (stock: onCreate, before checkInSignal).
 */
public final class HbAreaReset {
    private static final String TAG = "LumenHdmi";

    private HbAreaReset() {}

    /** HAL thread. */
    public static void onPlayerStart(Context app, GmpfClient g) {
        final int[] screen = screen(app);
        AreaReset.onPlayerStart(new AreaReset.Host() {
            @Override public int[] area() throws Exception { return g.getDisplayArea(); }
            @Override public int[] timing() throws Exception { return g.getDispSize(); }
            @Override public int[] screen() { return screen; }
            @Override public int aspect() throws Exception { return g.getAspectRatioRaw(); }
            @Override public boolean restore(int ratio) throws Exception { return g.restoreWinByAspRatio(ratio); }
            @Override public void log(String line) { Log.i(TAG, "player start: " + line); }
        });
    }

    /** The default display's size in the app's metrics (stock ScreenUtils.getScreenWidth / getScreenHeight). */
    private static int[] screen(Context app) {
        DisplayMetrics m = app.getResources().getDisplayMetrics();
        return new int[] {m.widthPixels, m.heightPixels};
    }
}

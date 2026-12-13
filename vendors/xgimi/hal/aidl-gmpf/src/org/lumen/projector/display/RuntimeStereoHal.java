// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;

/**
 * RuntimeStereo over this family's HAL client (Hal.readNow: Core's thread, never the main thread), handed to Lumen Core as
 * the family's 3D path at the modules' start (Family.startModules), and the end-of-video watch: a daemon timer every
 * RuntimeStereo.WATCH_MS that reads only while 3D is on.
 */
public final class RuntimeStereoHal implements RuntimeStereo.Vendor {
    static final String TAG = "LumenRuntimeStereo";

    private RuntimeStereoHal() {}

    /** Family.startModules: the family's 3D for Lumen Core, before LumenCore.start. */
    public static void install() {
        final RuntimeStereo s = new RuntimeStereo(new RuntimeStereoHal());
        org.lumen.core.android.LumenCore.stereo(s);
        new java.util.Timer("lumen-runtime-3d", true).schedule(new java.util.TimerTask() {
            @Override public void run() {
                if (s.on()) s.watch();
            }
        }, RuntimeStereo.WATCH_MS, RuntimeStereo.WATCH_MS);
        Log.i(TAG, "3D for Lumen Core: side by side, top and bottom");
    }

    @Override public boolean enable3D(int format) throws Exception {
        boolean took = Hal.readNow((g, g2) -> g.enable3DRuntime(format));
        Log.i(TAG, "22 enable3D(" + format + ") -> " + took);
        return took;
    }

    @Override public int format() throws Exception { return Hal.readNow((g, g2) -> g.current3DFormatRuntime()); }

    @Override public boolean videoPlaying() throws Exception { return Hal.readNow((g, g2) -> g.isVideoPlaying()); }

    @Override public int hdrType() throws Exception { return Hal.readNow((g, g2) -> g.getHdrType()); }

    @Override public int hdmiHeight() throws Exception {
        return Hal.readNow((g, g2) -> {
            int src = g.getCurrentInputSource();
            if (src != GmpfClient.SOURCE_HDMI1 && src != GmpfClient.SOURCE_HDMI2) return 0;
            HdmiSignal s = g.getHdmiInfo();
            return s != null && s.plausible() ? s.height : 0;
        });
    }

    @Override public int lightLevel() throws Exception { return Hal.readNow((g, g2) -> g.getLampLevel()); }

    @Override public void lightLevel(int level) throws Exception {
        Hal.readNow((g, g2) -> {
            g.setLampLevel(level);
            return null;
        });
        Log.i(TAG, "6 setDlpLumensLevel(" + level + "): the light level from before 3D");
    }

    @Override public void sleep(long ms) {
        SystemClock.sleep(ms);
    }
}

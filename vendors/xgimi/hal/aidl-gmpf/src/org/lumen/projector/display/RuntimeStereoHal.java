// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;

/**
 * RuntimeStereo over this family's HAL client (Hal.readNow: Core's thread, never the main thread), handed to Lumen Core as
 * the family's 3D path at the modules' start (Family.startModules), and the end-of-video watch: a daemon timer every
 * RuntimeStereo.WATCH_MS that reads only while 3D is on (its first run also puts the graphics plane's layout right).
 *
 * <p>The graphics plane's 3D layout goes to the vendor's composer as its own property {@link #OSD_PROP} (6.17.12
 * hwcomposer.mt5873: HWCDisplayDevicePrimary::get3DTransform reads it, 1 = the plane at half width twice, 2 = at half
 * height twice, 0 = as is; a change forces a GLES redraw and the OSD layer's 3D mode, HWComposerDisplayHalMiOsd). The
 * vendor's build.prop sets 0 at every boot and no stock code writes it (stock HB has no 3D). Its SELinux type lets only
 * the composer write it: the write relies on the permissive boot of these units (MBOOT), and a refused write only leaves
 * the plane as before (logged).
 */
public final class RuntimeStereoHal implements RuntimeStereo.Vendor {
    static final String TAG = "LumenRuntimeStereo";
    /** The vendor composer's 3D layout of the graphics plane (vendor_property_contexts: vendor_mstar_display_prop). */
    static final String OSD_PROP = "vendor.mstar.desk-display-mode";

    private RuntimeStereoHal() {}

    /** Family.startModules: the family's 3D for Lumen Core, before LumenCore.start. */
    public static void install() {
        final RuntimeStereo s = new RuntimeStereo(new RuntimeStereoHal());
        org.lumen.core.android.LumenCore.stereo(s);
        new java.util.Timer("lumen-runtime-3d", true).schedule(new java.util.TimerTask() {
            private boolean synced;

            @Override public void run() {
                if (!synced) {
                    synced = true;
                    s.sync();
                }
                if (s.on()) s.watch();
            }
        }, RuntimeStereo.WATCH_MS, RuntimeStereo.WATCH_MS);
        Log.i(TAG, "3D for Lumen Core: side by side, top and bottom");
    }

    @Override public void osdLayout(int layout) {
        SystemProperties.set(OSD_PROP, String.valueOf(layout));
        String now = SystemProperties.get(OSD_PROP);
        Log.i(TAG, OSD_PROP + " " + layout + " -> " + now + ": the graphics plane's 3D layout");
        if (!String.valueOf(layout).equals(now)) throw new IllegalStateException(OSD_PROP + " not taken: " + now);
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

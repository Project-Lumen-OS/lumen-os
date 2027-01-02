// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.Marks;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;

/**
 * RuntimeStereo over this family's HAL client (Hal.readNow: Core's thread, never the main thread), handed to Lumen Core as
 * the family's 3D path as a step of the start (Family.modules). One read soon after the start puts the graphics
 * plane's layout right.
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

    /** Readable before the unlock, as the app is. */
    private static final String PREFS = "lumen_stereo", LIGHT = "light_before_3d";

    private final SharedPreferences prefs;

    private RuntimeStereoHal(Context app) { prefs = app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** A step of the start: the family's 3D for Lumen Core, before LumenCore.start. */
    public static void install(Context app) {
        if (!AidlFeatures.on(AidlFeatures.F.LIGHT_LEVEL)) {
            Log.i(TAG, "no 3D for Lumen Core: the vendor raises the light for it, and here nobody may give the level back");
            return;
        }
        final RuntimeStereo s = new RuntimeStereo(new RuntimeStereoHal(app));
        org.lumen.core.android.LumenCore.stereo(s);
        Hal.runDelayed((g, g2) -> s.sync(), StereoRun.WATCH_MS);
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

    @Override public int keptLight() { return prefs.getInt(LIGHT, RuntimeStereo.NO_LIGHT); }

    @Override public boolean keepLight(int level) {
        if (level == RuntimeStereo.NO_LIGHT) {
            Marks.paid(prefs, e -> e.putInt(LIGHT, level));
            return true;
        }
        if (Marks.keep(prefs, e -> e.putInt(LIGHT, level), LIGHT)) return true;
        Log.w(TAG, "the light level from before 3D is not on disk: no 3D");
        return false;
    }

    @Override public void sleep(long ms) {
        SystemClock.sleep(ms);
    }

    @Override public void later(Runnable step, long ms) { Hal.runDelayed((g, g2) -> step.run(), ms, step); }
}

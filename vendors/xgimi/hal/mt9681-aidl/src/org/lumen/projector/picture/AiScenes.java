// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import android.content.Context;
import android.util.Log;

import org.lumen.aipq.AiPqDriver;
import org.lumen.aipq.AiPqVendor;
import org.lumen.aipq.PictureHold;
import org.lumen.projector.display.Mt9681Stereo;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.model.Unit;
import org.lumen.projector.video.Mt9681VideoFormat;

/**
 * The stock AI picture quality of XRMService (org.lumen.aipq.AiPq, the same core as the gmpf projectors'
 * AiScenePolicy) on the MT9681 family (X50 Ultra, Ultra Max, RS30, Titan: one app, one vendor table): the menu writes
 * picture mode AI (10) only, the vendor answers every picture mode change with the TV event 5 "picturemode:N"
 * (lumen-hdmi TvEvents) and AiPq turns AI 10 into the default scene (ro.xgimi.default.aipq film = 16), also when the
 * vendor itself reloads AI (source switch, HDR change, boot). Start once the vendor answers and after a restart of it
 * (VendorEvents), reset at every screen on, the video types of com.xgimi.ai.NOTIFICATION. Every vendor call on the lumen-hal thread (HalThread), the menu's own write on its worker
 * (PictureGmpf.pictureModeWritten). The vendor reads AI 10 for every scene 11..17 (34), so the menu shows AI.
 */
public final class AiScenes {
    private static final String TAG = "LumenAiPq";
    /** Every family model file: ro.xgimi.default.aipq=film, support_multipq_type 2. */
    private static final String MODEL_SCENE = "film";
    private static final int MODEL_MULTIPQ = 2;
    private static volatile AiPqDriver sDriver;

    private AiScenes() {}

    /** Process start, main thread, once. */
    public static synchronized void install(Context ctx) {
        if (sDriver != null) return;
        AiPqDriver d = new AiPqDriver(TAG, task -> HalThread.post("ai picture", g -> task.run(new Vendor(g.picture))),
                MODEL_SCENE, MODEL_MULTIPQ);
        sDriver = d;
        PictureChecks.checks(AiScenes::holdCheck);                // the checks after a menu write (an iris the user set)
        d.install(ctx);
        Mt9681VideoFormat.install(ctx);                                 // the stock screen tip, Dolby Vision start, Dolby logos
    }

    /** The vendor has the event callbacks (VendorEvents, lumen-hal), {@code loaded}: it loaded its stored picture values. */
    public static void connected(boolean loaded) {
        AiPqDriver d = sDriver;
        if (d == null) return;
        d.connected();
        if (loaded) PictureChecks.screenOn(AiScenes::holdCheck);
    }

    /** SCREEN_ON (XRMService.onScreenOn): the reset. */
    public static void onScreenOn() {
        AiPqDriver d = sDriver;
        if (d == null) return;
        d.screenOn();
        PictureChecks.screenOn(AiScenes::holdCheck);
    }

    /** A TV event (lumen-hdmi TvEvents). */
    public static void onTvEvent(int type, String msg) {
        AiPqDriver d = sDriver;
        if (d != null) d.onTvEvent(type, msg);
    }

    /** A TV event after which the vendor may have loaded its own picture values: the checks of the held ones. */
    public static void checkHolds(int type, String msg) {
        PictureChecks.onTvEvent(type, msg, AiScenes::holdCheck);
    }

    /** Right after the menu's own 33 (PictureGmpf.pictureModeWritten, the menu worker): the vendor event of that write. */
    public static void afterOwnWrite(PictureGmpf g, int mode) {
        AiPqDriver d = sDriver;
        if (d != null) d.afterOwnWrite(new Vendor(g), mode);
    }

    /**
     * The HAL calls of AiPq (each one a stock call of the allow list). HDR Vivid and IMAX read as not
     * playing, as on the gmpf projectors (no Chinese firmware content on Lumen).
     */
    private static final class Vendor implements AiPqVendor {
        private final PictureGmpf g;

        public Vendor(PictureGmpf g) { this.g = g; }

        @Override public int pictureMode() throws Exception { return g.pictureMode(); }
        @Override public void setPictureMode(int mode) throws Exception { g.aiSceneSet(mode); }
        @Override public int hdrType() throws Exception { return g.hdrType(); }
        @Override public boolean hdrVividAuto(int pictureMode) { return false; }
        @Override public boolean hdrVividPlaying() { return false; }
        @Override public boolean imaxPlaying() { return false; }
        @Override public int current3DFormat() throws Exception { return g.format3d(); }
        /** DisplayManager 5 where this model's menu reads it (ModelMenu); elsewhere not the vibrant light mode. */
        @Override public int lumensMode() throws Exception {
            try {
                return g.lightMode();
            } catch (IllegalStateException refusedOnThisModel) {
                return 0;
            }
        }
        @Override public boolean videoPlaying() throws Exception { return g.videoPlaying(); }
    }

    /**
     * One check of every value the user's picture options hold (PictureHolds), unless a newer trigger has brought its own: Turn off DBLE in 3D looks
     * at the 3D now (only while it has work: on, or DBLE owed back, by an add-on too), then Turn off rainbow reduction in 3D (the same while it has
     * work), Turn off Original frame rate in 3D too while it owes the original frame, then the contrast settings of Same
     * contrast and DBLE everywhere
     * (PictureHoldTable) and the light level at f/5.5 and f/7 (IrisLight); an option that holds nothing makes no
     * call, a failing one does not stop the other.
     */
    private static void holdCheck(long ms) {
        int trigger = PictureChecks.trigger();
        HalThread.postDelayed("picture holds", g -> {
            if (trigger != PictureChecks.trigger()) return;
            if (PictureHolds.threeD().active()) PictureHoldTable.look(Mt9681Stereo.read(g.stereo), g.picture, g.stereo);
            if (PictureHolds.rbe3d().active()) logHold("rainbow reduction in 3d", () -> PictureHoldTable.lookRbe(Mt9681Stereo.read(g.stereo), g.picture, g.stereo));
            if (PictureHolds.frame3d().owes()) logHold("original frame in 3d", () -> PictureHoldTable.lookFrame(Mt9681Stereo.read(g.stereo), g.picture));
            logHold("contrast hold", () -> PictureHolds.hold().checkAll(PictureHoldTable.table(g.picture, g.stereo)));
            logHold("iris light hold", () -> PictureChecks.narrow(g.picture, StockLight.boost(Unit.model())));
        }, ms);
    }

    private static void logHold(String what, java.util.concurrent.Callable<Integer> check) {
        try {
            int r = check.call();
            if (r == PictureHold.WRITTEN || r == PictureHold.FAILED) {
                Log.i(TAG, what + ": " + (r == PictureHold.WRITTEN ? "written back" : "write refused"));
            }
        } catch (Exception e) {
            Log.w(TAG, what + ": " + e);
        }
    }
}

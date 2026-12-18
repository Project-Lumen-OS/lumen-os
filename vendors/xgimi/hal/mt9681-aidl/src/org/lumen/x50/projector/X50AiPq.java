// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.aipq.AiPqDriver;
import org.lumen.aipq.PictureHold;
import org.lumen.aipq.AiPqVendor;

/**
 * The stock AI picture quality of XRMService (org.lumen.aipq.AiPq, the same core as the gmpf projectors'
 * AiScenePolicy) on the X50 family (X50 Ultra, Ultra Max, RS30, Titan: one app, one vendor table): the menu writes
 * picture mode AI (10) only, the vendor answers every picture mode change with GmTvManager event 5 "picturemode:N"
 * (IGmTvCallback, GmTvManager 1 setGmTvCallback) and AiPq turns AI 10 into the default scene (ro.xgimi.default.aipq
 * film = 16), also when the vendor itself reloads AI (source switch, HDR change, boot). Start once the vendor answers
 * at process start, the callback again after a vendor restart, reset at every screen on, the video types of
 * com.xgimi.ai.NOTIFICATION. Every vendor call on the lumen-hal thread (HalThread), the menu's own write on its worker
 * (Gmpf.pictureModeWritten). The X50 vendor reads AI 10 for every scene 11..17 (34), so the menu shows AI as before.
 */
final class X50AiPq {
    private static final String TAG = "LumenAiPq";
    /** Every family model file: ro.xgimi.default.aipq=film, support_multipq_type 2. */
    private static final String MODEL_SCENE = "film";
    private static final int MODEL_MULTIPQ = 2;
    /** How long the start waits for the vendor service (xgimi_middle starts ~10 s into the boot), and the poll gap. */
    private static final long START_MAX_MS = 120_000L, START_POLL_MS = 2_000L;
    private static volatile AiPqDriver sDriver;

    private X50AiPq() {}

    /** App.onCreate, main thread, once. */
    static synchronized void install(Context ctx) {
        if (sDriver != null) return;
        AiPqDriver d = new AiPqDriver(TAG, task -> HalThread.post("ai picture", g -> task.run(new Vendor(g))),
                MODEL_SCENE, MODEL_MULTIPQ);
        sDriver = d;
        PictureChecks.checks(X50AiPq::holdCheck);                // the checks after a menu write (an iris the user set)
        d.install(ctx);
        X50NonGameClose.install(ctx);
        org.lumen.projector.game.GameHdr.install(new org.lumen.projector.game.GameHdrPrefs(ctx));   // the game mode's HDR pick
        // the removed option Allow picture mode in game mode: its file goes, the levels it held come back (GamePicture)
        org.lumen.projector.panel.GamePictureFreePrefs.forget(ctx);
        org.lumen.projector.game.GamePicturePrefs.install(ctx);
        // the user's own values of the game picture lead over the game picture style once written (core GamePicture);
        // a reset of the picture mode in game mode sends the style again through the game menu's gates of this boot
        org.lumen.projector.game.GamePicturePrefs.installOwn(ctx);
        final GameSequences gates = GameSequences.boot(new GameSequences.Clock() {
            @Override public long now() { return android.os.SystemClock.uptimeMillis(); }

            @Override public void sleep(long ms) { android.os.SystemClock.sleep(ms); }
        });
        org.lumen.projector.game.GamePicture.sendStyleWith(port -> HalThread.post("game picture style",
                g -> Log.i(TAG, "HDMI " + port + " game picture style after a reset: " + gates.styleAgain(g, port))));
        X50GamePicture.log(s -> Log.i(TAG, s));
        X50GameFrame.log(s -> Log.i(TAG, s));                       // the option Allow original frame rate in game mode
        VideoFormatAdapter.install(ctx);                                 // the stock screen tip, Dolby Vision start, Dolby logos
        start(0);
    }

    /** Registers the TV events and starts the core once the vendor answers; polls until then. */
    private static void start(long waited) {
        HalThread.postDelayed("ai picture start", g -> {
            AiPqDriver d = sDriver;
            try {
                g.tvCallbackSet(sink(d));
            } catch (Exception e) {
                if (waited >= START_MAX_MS) {
                    Log.w(TAG, "GmTvManager event callback: no vendor for " + START_MAX_MS / 1000 + " s: " + e);
                    return;
                }
                start(waited + START_POLL_MS);
                return;
            }
            Log.i(TAG, "GmTvManager event callback registered");
            audioCallback(g);
            d.connected();
            PictureChecks.screenOn(X50AiPq::holdCheck);      // boot: the vendor loaded its stored picture values
        }, waited == 0 ? 0 : START_POLL_MS);
    }

    /** The vendor's audio events to the audio HAL (stock XgimiServices registerAudioEvent), once per vendor binder. */
    private static void audioCallback(Gmpf g) {
        try {
            if (g.audioCallbackSet(org.lumen.audio.VendorAudioRelay::onAudioEvent)) {
                Log.i(TAG, "GmAudioManager event callback registered");
            }
        } catch (Throwable t) {
            Log.w(TAG, "GmAudioManager event callback: " + t);
        }
    }

    /** SCREEN_ON (XRMService.onScreenOn): the callback again if the vendor restarted, then the reset. */
    static void onScreenOn() {
        AiPqDriver d = sDriver;
        if (d == null) return;
        HalThread.post("ai picture screen on", g -> {
            audioCallback(g);
            if (g.tvCallbackSet(sink(d))) {
                Log.i(TAG, "GmTvManager event callback registered again (new vendor binder)");
                d.connected();
            }
        });
        d.screenOn();
        PictureChecks.screenOn(X50AiPq::holdCheck);
    }

    /** Right after the menu's own 33 (Gmpf.pictureModeWritten, the menu worker): the vendor event of that write. */
    static void afterOwnWrite(Gmpf g, int mode) {
        AiPqDriver d = sDriver;
        if (d != null) d.afterOwnWrite(new Vendor(g), mode);
    }

    /**
     * The HAL calls of AiPq over the X50 Gmpf (each one its allow list's stock call). HDR Vivid and IMAX read as not
     * playing, as on the gmpf projectors (no Chinese firmware content on Lumen).
     */
    private static final class Vendor implements AiPqVendor {
        private final Gmpf g;

        Vendor(Gmpf g) { this.g = g; }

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
     * The GmTvManager events: the AI picture driver, then the signal panel (a stable new signal may show its card), then
     * the HDMI relink (signal reads only without a stable picture), then the stock HDMI audio keys, the eARC link, the
     * stock player's screen blank around a source switch, its game mode close for a source that is not a game, its game
     * mode start from ALLM with the game picture sent again (X50GameAuto), the picture values of every input
     * (ProjectorMenu.onTvEvent: only posts, nothing read while nothing is stored) and the IMAX Enhanced answer (ImaxAnswer).
     */
    private static org.lumen.hal.AidlTransport.EventSink sink(AiPqDriver d) {
        return (type, msg) -> {
            d.onTvEvent(type, msg);
            org.lumen.signal.SignalPanel.onTvEvent(type, msg);
            org.lumen.hdmi.HdmiRelink.onTvEvent(type, msg);
            org.lumen.hdmi.HdmiAudio.onTvEvent(type, msg);
            org.lumen.projector.cec.EarcLink.onTvEvent(type, msg);
            X50SwitchScreen.onTvEvent(type, msg);
            X50NonGameClose.onTvEvent(type, msg);
            org.lumen.projector.panel.ProjectorMenu.onTvEvent(type, msg);   // the picture values of every input
            PictureChecks.onTvEvent(type, msg, X50AiPq::holdCheck);
            X50GameAuto.onTvEvent(type, msg);
            org.lumen.projector.video.VideoFormat.onTvEvent(type, msg);   // the stock video format behaviour
            ImaxAnswer.onTvEvent(type, msg);                     // stock SystemUI's IMAX answer (event 18)
        };
    }

    /**
     * One check of every value the user's picture options hold (PictureHolds): Turn off DBLE in 3D looks at the 3D now
     * (only while it has work: on, or DBLE owed back), then Turn off rainbow reduction in 3D (the same while it has
     * work), Turn off Original frame rate in 3D too while it owes the original frame, then the contrast settings of Same
     * contrast and DBLE everywhere
     * (PictureHoldTable) and the light level at f/5.5 and f/7 (IrisLight); an option that holds nothing makes no
     * call, a failing one does not stop the other.
     */
    private static void holdCheck(long ms) {
        HalThread.postDelayed("picture holds", g -> {
            if (PictureHolds.threeD().active()) PictureHoldTable.look(X50ThreeD.read(g), g, g, g);
            if (PictureHolds.rbe3d().active()) logHold("rainbow reduction in 3d", () -> PictureHoldTable.lookRbe(X50ThreeD.read(g), g, g, g, g));
            if (PictureHolds.frame3d().owes()) logHold("original frame in 3d", () -> PictureHoldTable.lookFrame(X50ThreeD.read(g), g));
            logHold("contrast hold", () -> PictureHolds.hold().checkAll(PictureHoldTable.table(g, g, g, g)));
            logHold("iris light hold", () -> IrisLight.check(g, StockLight.boost(App.bootModel())));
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

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import android.content.Context;
import android.util.Log;

import org.lumen.aipq.PictureHold;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.Mode3D;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.panel.PanelRules;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.panel.RefusalReason;
import org.lumen.projector.panel.RuleNotes;
import org.lumen.projector.picture.ContrastHold;

/**
 * 3D of the Z9X and the RS 20 line for {@link StereoRun}, the stock "3D设置" of XGIMI's settings (com.android.newsettings,
 * Picture page, image_3d_info_state; PictureRepository.setImage3D): Off = IGmpf 190 enable3D(1), side by side = 190(2), top
 * and bottom = 190(3), "as 2D" = 191 enable3DTo2D(2 | 3) (one eye's picture, for watching a 3D file without glasses). Read
 * back by 192 getCurrent3DFormat and 193 is3DTo2DEnabled. The vendor (gmpf_main Msrv_Display_Control_V4::Enable3D) does the
 * rest: MediaTek 3D panel profile, the DLP controller's 3D mode (DLP-Link glasses sync through the light), pixel shift off,
 * a short black frame. It checks again (game mode, > 65 fps, non-default output timing) and refuses by itself.
 *
 * <p>The keystone stays (stock resets it first when support_Trapezoid_3D is 0, DisplayMutexManager.threeDimension). With the
 * option Turn off Original frame rate in 3D on, that refusal gives way: once every other one passed, the original frame rate
 * goes off before the call (ContrastHold.frameOff) and comes back with the look at the end of 3D, also right away when the
 * vendor does not take the mode. The same look serves Turn off DBLE in 3D. HAL thread; reasons are names of string resources.
 */
public final class HidlStereo implements StereoRun.Unit {
    private static final String TAG = "Lumen3D";

    private final Context app;

    public HidlStereo(Context app) {
        this.app = app;
    }

    private String name(int note) { return app.getResources().getResourceEntryName(note); }

    @Override public String ready(ThreeDMode want) throws Exception {
        if (want == ThreeDMode.FRAME_PACKING) return name(R.string.panel_3d_not_now);        // no mode of this stock
        return Hal.readNow((g, g2) -> {
            boolean givesWay = ContrastHold.frameGivesWay(g, g2);
            int no = refusal(g, g2, givesWay);
            if (no != 0) return name(no);
            return givesWay && ContrastHold.frameOff(g, g2) == PictureHold.FAILED ? name(R.string.three_d_native_fps) : null;
        });
    }

    /**
     * Stock image_3d_info, then the common.json list (S 0x0684-0x06c3, CJ:196), in the order of PanelRules.threeDOn: Ultra
     * 120 (157), original frame rate (IGmpf2 283), game (55 / 666 == 4), top speed, Performance (175 == 15), no video (180:
     * the hardware video path), HDR (620; stock's 194 isPlayingHDRVideo is not used here), HDMI 120 Hz (662). 0 = allowed. A
     * read that fails skips its rule, but nothing is sent without knowing the video, its HDR kind and the picture mode. The
     * original frame rate is not read when {@code givesWay}.
     */
    private static int refusal(GmpfClient g, Gmpf2Client g2, boolean givesWay) {
        PanelRules.In in = new PanelRules.In();
        try {
            OutputTimingInfo t = g.getOutputTimingInfo();
            in.ultra120 = t == null ? null : t.isUltra120();
        } catch (Throwable t) { Log.d(TAG, "157: " + t); }
        if (!givesWay) try { in.nativeFps283 = g2.getNativeFrameRate(); } catch (Throwable t) { Log.d(TAG, "IGmpf2 283: " + t); }
        try {
            GameModeOption o = g.getGameModeOption();
            in.opt647 = o == null ? null : o.wire;
        } catch (Throwable t) { Log.d(TAG, "647: " + t); }
        int src = -1;
        try { src = g.getCurrentInputSource(); } catch (Throwable t) { Log.d(TAG, "696: " + t); }
        in.hdmi = src == GmpfClient.SOURCE_HDMI1 || src == GmpfClient.SOURCE_HDMI2;
        if (in.opt647 != null) {
            try {
                GameState game = GameState.of(g2.getGameModeProp(), in.opt647);
                if (game != null) in.game55 = game.running;
            } catch (Throwable t) { Log.d(TAG, "IGmpf2 55: " + t); }
        }
        try { in.pic666 = g.getPictureModeRaw(); } catch (Throwable t) { Log.d(TAG, "666: " + t); }
        try { in.lumens175 = g.getLumensModeRaw(); } catch (Throwable t) { Log.d(TAG, "175: " + t); }
        try { in.videoPlaying = g.isVideoPlaying(); } catch (Throwable t) { Log.d(TAG, "180: " + t); }
        try { in.hdr620 = g.getHdrType(); } catch (Throwable t) { Log.d(TAG, "620: " + t); }
        if (in.hdmi) {
            try {
                HdmiSignal sig = g.getHdmiInfo();
                if (sig != null && sig.plausible()) in.hdmiFpsCenti = sig.frameRateCenti;
            } catch (Throwable t) { Log.d(TAG, "662: " + t); }
        }
        RefusalReason w = PanelRules.threeDOn(in);
        if (w == RefusalReason.NONE) {
            if (in.videoPlaying == null || in.hdr620 == null || in.pic666 == null) throw new IllegalStateException("180, 620 or 666 not read");
            return 0;
        }
        Log.i(TAG, "3D refused (stock rule " + w + "): 157=" + in.ultra120 + " 283=" + in.nativeFps283 + " 647="
                + in.opt647 + " 55=" + in.game55 + " 666=" + in.pic666 + " 175=" + in.lumens175 + " 180="
                + in.videoPlaying + " 620=" + in.hdr620 + " 662=" + in.hdmiFpsCenti);
        return w == RefusalReason.NATIVE_FPS ? R.string.three_d_native_fps : RuleNotes.note(w, true);
    }

    @Override public boolean send(ThreeDMode m) throws Exception {
        return Hal.readNow((g, g2) -> {
            boolean ok = m.to2d ? g.set3DTo2D(m == ThreeDMode.TB_2D) : g.set3DMode(m == ThreeDMode.OFF ? Mode3D.OFF
                    : m == ThreeDMode.TB ? Mode3D.TOP_BOTTOM : Mode3D.SIDE_BY_SIDE);
            Log.i(TAG, (m.to2d ? "191 enable3DTo2D(" : "190 enable3D(") + m.format + ") -> " + ok);
            return ok;
        });
    }

    @Override public void notTaken() {
        try {
            Hal.readNow((g, g2) -> {
                if (ContrastHold.frameGivesWay(g, g2)) ContrastHold.look(ContrastHold.read3d(g), g, g2);
                return null;
            });
        } catch (Exception e) {
            Log.w(TAG, "the original frame rate stays off until 3D is read again: " + e);
        }
    }

    @Override public ThreeDMode read() {
        try {
            return Hal.readNow((g, g2) -> ContrastHold.read3d(g));
        } catch (Exception e) {
            return null;
        }
    }

    @Override public boolean videoPlaying() throws Exception { return Hal.readNow((g, g2) -> g.isVideoPlaying()); }

    @Override public void shown(ThreeDMode now) throws Exception {
        Hal.readNow((g, g2) -> {
            ContrastHold.look(now, g, g2);
            return null;
        });
    }

    @Override public void ended() {
        Log.i(TAG, "3D ended with its video or its signal");
        Ui.main().post(QuickPanel::refreshIfShowing);
    }

    @Override public void later(Runnable step, long ms) { Hal.runDelayed((g, g2) -> step.run(), ms, step); }
}

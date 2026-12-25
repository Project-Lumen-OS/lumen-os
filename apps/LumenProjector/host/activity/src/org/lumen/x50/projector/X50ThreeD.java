// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfModel;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.StereoRun;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The stock 3D of the X50 family (picture.3d of the shared menu: the 3D tile, its popup and the last Picture row) over
 * {@link ThreeDHal}, run by {@link StereoRun}. Plain Java, host-tested by Mt9681FeaturesTest.
 *
 * Stock path (newsettings PictureRepository$setImage3D$1, the same bytecode in the X50 1.2.64, TITAN 1.2.99 and RS30
 * 1.1.42 builds; calls and evidence in devices/g0111/research/allowed_lumenprojector.tsv):
 * - Refusal order ({@link #refusal}): picture mode 4 or game mode running, no video, no 3D in 4K, HDR, high frame rate
 *   output, HDMI 120 Hz. HDR reads GmTvManager 78 getHdrType (stock isHdrOn = DisplayManager 26 is banned). The keystone
 *   rule (support_Trapezoid_3D) never refuses on this family: its feature.xml says 3 on every model.
 * - Off is never refused. Stock X50 and TITAN refuse it with no video (the RS30 only skips the game and HDMI 120 Hz
 *   checks for it), and no vendor turns 3D off when the video ends, so the picture would stay split. Lumen sends Off
 *   whenever asked.
 * - Send ({@link #send}): enable3D(format) for Off, side by side, top and bottom, frame packing, enable3DTo2D(2 | 3) for
 *   the two "as 2D" modes. Read back by 24 / 25 ({@link ThreeDMode#read}, stock get3dModeToResult) after the vendor's
 *   black frame (PlatformPanel::enable3D mutes the display while it switches; how long was not measured on this family).
 */
final class X50ThreeD implements StereoRun.Unit {
    /** Stock GmDisplayManager.getPictureMode() value in which 3D is refused (with the game mode note). */
    static final int PICTURE_MODE_NO_3D = 4;
    /** getGameModeProp state while the game mode runs. */
    static final int GAME_RUNNING = 0;

    /** The card title and the refusal notes: lumen-menu strings, the stock texts. */
    static final String TITLE = "lumen_m_3d_title";
    static final String R_GAME = "lumen_m_3d_game", R_NO_VIDEO = "lumen_m_3d_no_video", R_4K = "lumen_m_3d_4k",
            R_HDR = "lumen_m_3d_hdr", R_HIGH_FPS = "lumen_m_3d_120hz", R_HDMI_120 = "lumen_m_3d_high_fps";

    /** Stock image_3d_info_state of dianapro, dianamax, dianahypro, dianahymax, in tree order. */
    static final List<String> SIX = List.of("off", "sbs", "tb", "sbs_2d", "tb_2d", "frame_packing");
    /** Stock image_3d_info_state of athena35ultramax, athena35ultrahl, athena3*, bollywood*, oscar: no frame packing node. */
    static final List<String> FIVE = List.of("off", "sbs", "tb", "sbs_2d", "tb_2d");

    /** The 3D options of this model's stock tree, in its order (ModelMenu.threeD); empty for a model outside the family table. */
    static List<String> options(String bootModel) {
        String b = bootModel == null ? "" : bootModel.trim();
        for (GmpfModel m : GmpfModel.values()) if (m.model.equals(b)) return ModelMenu.of(b).threeD;
        return Collections.emptyList();
    }

    /** What the refusal list reads; null = that read failed (its rule is skipped, as the Z9X does). */
    static final class In {
        Integer pictureMode, gameState, hdrType, userTiming, source, hdmiFrameRate;
        Boolean videoPlaying, support4k;
    }

    /** The stock refusal note for {@code want}, or null when it may be sent. Off: never refused. */
    static String refusal(ThreeDMode want, In in) {
        if (want == null || want == ThreeDMode.OFF) return null;
        if (is(in.pictureMode, PICTURE_MODE_NO_3D) || is(in.gameState, GAME_RUNNING)) return R_GAME;
        if (Boolean.FALSE.equals(in.videoPlaying)) return R_NO_VIDEO;
        if (Boolean.FALSE.equals(in.support4k)) return R_4K;
        if (in.hdrType != null && in.hdrType != ThreeDHal.HDR_SDR) return R_HDR;
        if (is(in.userTiming, ThreeDHal.TIMING_HIGH_FPS)) return R_HIGH_FPS;
        if (in.source != null && HdmiRules.isHdmi(in.source) && in.hdmiFrameRate != null
                && in.hdmiFrameRate > ThreeDHal.HDMI_120_CENTI) return R_HDMI_120;
        return null;
    }

    private static boolean is(Integer v, int x) { return v != null && v == x; }

    private interface Read<T> { T get() throws Exception; }

    private static <T> T tryRead(Read<T> r) {
        try {
            return r.get();
        } catch (Exception e) {
            return null;
        }
    }

    /** The refusal list's reads in stock order (HAL thread); the HDMI frame rate only on an HDMI input. */
    static In readIn(ThreeDHal h) {
        In in = new In();
        in.pictureMode = tryRead(h::pictureMode);
        int[] game = tryRead(h::gameProp);
        in.gameState = game == null || game.length == 0 ? null : game[0];
        in.videoPlaying = tryRead(h::videoPlaying);
        in.support4k = tryRead(h::format3dSupported);
        in.hdrType = tryRead(h::hdrType);
        in.userTiming = tryRead(h::userTiming);
        in.source = tryRead(h::currentInputSource);
        if (in.source != null && HdmiRules.isHdmi(in.source)) in.hdmiFrameRate = tryRead(h::hdmiFrameRate);
        return in;
    }

    /** The mode read back now (HAL thread), null when either read fails. */
    static ThreeDMode read(ThreeDHal h) {
        return ThreeDMode.read(tryRead(h::format3d), tryRead(h::to2d));
    }

    // ------------------------------------------------------------------ the run of it

    /** The rows of this model that go on and off with 3D (X50PictureRows). HAL thread. */
    interface Rows {
        /** Before a mode, every refusal passed: false = what has to be off for it stayed on. */
        boolean clear();

        /** The vendor did not take the mode after {@link #clear}. */
        void back();

        void look(ThreeDMode now);
    }

    private final ThreeDHal hal;
    private final Executor halThread;
    private final Mt9681Features.Host host;
    private final Rows rows;

    X50ThreeD(ThreeDHal hal, Executor halThread, Mt9681Features.Host host, Rows rows) {
        this.hal = hal;
        this.halThread = halThread;
        this.host = host;
        this.rows = rows;
    }

    @Override public String ready(ThreeDMode want) {
        String no = refusal(want, readIn(hal));
        return no != null ? no : rows.clear() ? null : StereoRun.NOT_TAKEN;
    }

    /** Sends {@code m} as stock does; the vendor's answer. */
    @Override public boolean send(ThreeDMode m) throws Exception {
        return m.to2d ? hal.enable3dTo2d(m.format) : hal.enable3d(m.format);
    }

    @Override public void notTaken() { rows.back(); }

    @Override public ThreeDMode read() { return read(hal); }

    @Override public boolean videoPlaying() throws Exception { return hal.videoPlaying(); }

    @Override public void shown(ThreeDMode now) { rows.look(now); }

    /** The open menu reads again: its tile and popup follow. */
    @Override public void ended() { host.menuChanged(); }

    @Override public void later(Runnable step, long ms) { host.later(() -> halThread.execute(step), ms); }
}

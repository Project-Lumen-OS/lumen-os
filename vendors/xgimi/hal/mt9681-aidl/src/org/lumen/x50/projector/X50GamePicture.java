// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.GamePictureOption;
import org.lumen.projector.game.GamePicture;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The MT9681 driver of core {@link GamePicture} (X50, X50 Max, RS30, TITAN, MIRA): the user's picture mode in game mode
 * when the option Allow picture mode in game mode is on. Calls: DM 148 getGameModeProp, TV 78 getHdrType, TV 34 / 33 the
 * picture mode (Sequences.pictureModeChoose, as the menu's own write), and the settings that add frames of delay this
 * model offers: motion compensation (stock MOTION_COMPENSATION_ACTION_V4: TV 161 FD boost, then 31 / 32) and noise
 * reduction (stock setNoiseReductionMode: 29 / 30). The 1.3.38 vendor loads each of them per picture mode key
 * (xgimipq.db settings_field_info: memc, nr), its game pictures with noise reduction 0 and MEMC 0 but Sports. There is no
 * Ultra 120 Hz row or call on this family. Two entries: {@link #picked} right after the menu's picture mode write
 * (X50PictureRows), {@link #keep} at the game picture re-send moments (X50GameAuto). HAL thread only.
 */
final class X50GamePicture {
    /** EN_XGIMI_PICTURE_MODE game: the vendor's game picture (DispDispatchV4::_setPictureMode refuses only it). */
    static final int GAME_PICTURE = 4;

    private static volatile Consumer<String> sLog = s -> { };

    private X50GamePicture() {}

    /** Where the log lines go (X50AiPq: logcat). */
    static void log(Consumer<String> sink) { sLog = sink == null ? s -> { } : sink; }

    /**
     * The MT9681 calls of the shared rule; {@code features}: the model's rows (X50Features.featuresOf), only their
     * settings are turned off.
     */
    static GamePicture.Vendor vendor(Hal hal, HdmiHal hdmi, PictureHal pic, ProPictureHal pro, ModelMenu menu,
                                     Sequences.Pause pause, Set<FeatureId> features) {
        final List<GamePicture.Latency> latency = new ArrayList<>();
        if (pic != null && features.contains(FeatureId.PICTURE_MEMC)) latency.add(memc(pic, hdmi, pro));
        if (pro != null && features.contains(FeatureId.PICTURE_NOISE)) latency.add(noise(pro));
        return new GamePicture.Vendor() {
            @Override public int[] prop() throws Exception { return hdmi.gameProp(); }                 // DM 148
            @Override public int hdrType() throws Exception { return pro == null ? GamePicture.NONE : pro.hdrType(); }   // 78
            @Override public int mode() throws Exception { return hal.pictureMode(); }                  // TV 34
            @Override public boolean write(int mode) throws Exception {                              // TV 33, read back
                return Sequences.pictureModeChoose(hal, menu, mode, pause) == mode;
            }
            @Override public boolean gamePicture(int mode) { return mode == GAME_PICTURE; }
            // TITAN Noir beta22 logcat (FS, 2026-12-09): any other mode loads with PQ game flag 0 and "exit from game
            // mode" in DispDispatchV4::_setPictureMode, while DM 148 still reads the game mode on
            @Override public boolean gameOnlyLowLatency() { return true; }
            @Override public List<GamePicture.Latency> latency() { return latency; }
        };
    }

    /**
     * Motion compensation as the menu row reads and writes it (4 = the original frame, FD boost on). The original frame
     * stays where the option Allow original frame rate in game mode keeps it for the picture on screen (X50GameFrame):
     * it adds no frame of delay of a motion level.
     */
    private static GamePicture.Latency memc(final PictureHal p, final HdmiHal hdmi, final ProPictureHal pro) {
        return new GamePicture.Latency() {
            @Override public String name() { return "memc"; }
            @Override public int read() throws Exception {
                int v = PictureSequences.memcRead(p);
                return v < 0 ? GamePicture.NONE : v;
            }
            @Override public int off() { return PictureHal.MEMC_OFF; }
            @Override public boolean kept(int level) {
                return level == PictureSequences.MEMC_ORIGINAL && X50GameFrame.keeps(hdmi, pro);
            }
            @Override public boolean write(int level) throws Exception {
                if (level == PictureSequences.MEMC_ORIGINAL) return PictureSequences.originalSet(p) == level;
                return PictureSequences.memcSet(p, level) == level;
            }
        };
    }

    /** Noise reduction as the menu row reads and writes it (0 off .. 4 auto). */
    private static GamePicture.Latency noise(final ProPictureHal p) {
        return new GamePicture.Latency() {
            @Override public String name() { return "nr"; }
            @Override public int read() throws Exception {
                int v = p.noise();
                return v >= 0 && v < ProPictureSequences.NOISE_TOKENS.length ? v : GamePicture.NONE;
            }
            @Override public int off() { return 0; }
            @Override public boolean write(int level) throws Exception {
                p.noiseSet(level);
                return p.noise() == level;
            }
        };
    }

    /**
     * After the menu's own picture mode write read back as {@code id}: with the option on and game mode running it is the
     * game mode's pick, and the settings that add frames of delay go off at once. Nothing read with the option off.
     */
    static String picked(GamePicture.Vendor v, int id) throws Exception {
        if (!GamePictureOption.on()) return "kept: option off";
        String r = GamePicture.chose(v, true, id);
        if (r.startsWith("picked")) r += "; " + GamePicture.apply(v, true);
        sLog.accept("picture mode in game: " + r);
        return r;
    }

    /** A game picture re-send moment: the pick back where the vendor's game picture replaced it, then latency off. */
    static String keep(GamePicture.Vendor v) throws Exception {
        if (!GamePicture.busy()) return "kept: nothing picked";
        String r = GamePicture.apply(v, GamePictureOption.on());
        sLog.accept("picture mode in game (re-send): " + r);
        return r;
    }
}

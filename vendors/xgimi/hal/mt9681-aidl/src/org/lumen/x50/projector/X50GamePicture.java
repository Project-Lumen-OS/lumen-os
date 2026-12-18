// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.projector.game.GamePicture;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The MT9681 driver of core {@link GamePicture} (X50, X50 Max, RS30, TITAN, MIRA): the user's own motion compensation
 * and noise reduction levels that the removed option Allow picture mode in game mode held come back when the game mode
 * reads off. Calls: DM 148 getGameModeProp, TV 78 getHdrType, TV 34 the picture mode, motion compensation (stock
 * MOTION_COMPENSATION_ACTION_V4: TV 161 FD boost, then 31 / 32) and noise reduction (stock setNoiseReductionMode: 29 /
 * 30), only the settings the model's rows offer. One entry: {@link #keep} at the game picture re-send moments
 * (X50GameAuto), only while something is held. HAL thread only.
 */
final class X50GamePicture {
    private static volatile Consumer<String> sLog = s -> { };

    private X50GamePicture() {}

    /** Where the log lines go (X50AiPq: logcat). */
    static void log(Consumer<String> sink) { sLog = sink == null ? s -> { } : sink; }

    /** The MT9681 calls of the shared rule; {@code features}: the model's rows (Mt9681Features.featuresOf). */
    static GamePicture.Vendor vendor(Hal hal, HdmiHal hdmi, PictureHal pic, ProPictureHal pro, Set<FeatureId> features) {
        final List<GamePicture.Latency> latency = new ArrayList<>();
        if (pic != null && features.contains(FeatureId.PICTURE_MEMC)) latency.add(memc(pic));
        if (pro != null && features.contains(FeatureId.PICTURE_NOISE)) latency.add(noise(pro));
        return new GamePicture.Vendor() {
            @Override public int[] prop() throws Exception { return hdmi.gameProp(); }                 // DM 148
            @Override public int hdrType() throws Exception { return pro == null ? GamePicture.NONE : pro.hdrType(); }   // 78
            @Override public int mode() throws Exception { return hal.pictureMode(); }                  // TV 34
            @Override public List<GamePicture.Latency> latency() { return latency; }
        };
    }

    /** Motion compensation as the menu row reads and writes it (4 = the original frame, FD boost on). */
    private static GamePicture.Latency memc(final PictureHal p) {
        return new GamePicture.Latency() {
            @Override public String name() { return "memc"; }
            @Override public int read() throws Exception {
                int v = PictureSequences.memcRead(p);
                return v < 0 ? GamePicture.NONE : v;
            }
            @Override public int off() { return PictureHal.MEMC_OFF; }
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

    /** A game picture re-send moment: the held levels back once the game mode reads off. Nothing read without a hold. */
    static String keep(GamePicture.Vendor v) throws Exception {
        if (!GamePicture.busy()) return "kept: nothing held";
        String r = GamePicture.restore(v);
        sLog.accept("held latency levels (re-send): " + r);
        return r;
    }
}

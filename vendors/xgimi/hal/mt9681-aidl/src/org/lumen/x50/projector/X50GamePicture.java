// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.projector.game.GamePicture;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The settings of an MT9681 projector that add frames of delay, for core {@link GamePicture}: the user's own levels that the removed
 * option Allow picture mode in game mode held come back when the game mode reads off. Motion compensation is written as its row does
 * (stock MOTION_COMPENSATION_ACTION_V4: TV 161 FD boost, then 31 / 32), noise reduction too (stock setNoiseReductionMode: 29 / 30),
 * each only where the model's rows offer it. HAL thread only.
 */
final class X50GamePicture {
    private X50GamePicture() {}

    /** {@code features}: the model's rows (Mt9681Features.featuresOf). */
    static List<GamePicture.Latency> latency(PictureHal pic, ProPictureHal pro, Set<FeatureId> features) {
        List<GamePicture.Latency> out = new ArrayList<>();
        if (features.contains(FeatureId.PICTURE_MEMC)) {            // 4: the original frame, FD boost on
            out.add(new GamePicture.Latency("memc", PictureHal.MEMC_OFF, PictureSequences.MEMC_ORIGINAL + 1, () -> PictureSequences.memcRead(pic),
                    v -> (v == PictureSequences.MEMC_ORIGINAL ? PictureSequences.originalSet(pic) : PictureSequences.memcSet(pic, v)) == v));
        }
        if (features.contains(FeatureId.PICTURE_NOISE)) {           // 0 off .. 4 auto
            out.add(new GamePicture.Latency("nr", 0, ProPictureSequences.NOISE_TOKENS.length, pro::noise, v -> {
                pro.noiseSet(v);
                return pro.noise() == v;
            }));
        }
        return out;
    }

    /** The held levels back once the game mode reads off. Nothing read without a hold. */
    static String keep(Gmpf g) throws Exception {
        return GamePicture.busy() ? GamePicture.restore(g, g::pictureMode, latency(g, g, Mt9681Features.featuresOf(Unit.model()))) : "nothing held";
    }
}

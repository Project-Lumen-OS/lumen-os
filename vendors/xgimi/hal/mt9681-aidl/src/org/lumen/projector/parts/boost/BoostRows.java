// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.boost;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.display.Mt9681Stereo;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PicturePageSequences;

import static org.lumen.projector.panel.MenuTokens.R_BOOST_3D;
import static org.lumen.projector.panel.MenuTokens.R_BOOST_IMAX;

import java.util.function.LongConsumer;

/**
 * The Boost step of the light slider (stock support_brightness_boost 2, BrightnessCell version 2), on a model whose stock has it. Whether it is
 * on is read with the light level (Mt9681LightRows: one 152 read for both rows).
 */
final class BoostRows extends Mt9681Rows {
    private final BoostGmpf boost;

    BoostRows(RowsEnv env, BoostGmpf boost) {
        super(env);
        this.boost = boost;
        toggle(FeatureId.BOOST).refuses(this::refusal).sets(want -> send(boost, picture, want, host::pause));
    }

    /**
     * Stock BrightnessCell.startBoostMode / exitBoostMode refusals, in its order: 3D on (PictureManager.get3dMode() != 1,
     * three_d_not_image_mode), then, switching on only, an IMAX video (isImaxVideoPlaying, imax_enhanced_dont_support).
     * A failed read skips its rule, as the 3D refusal list does.
     */
    private String refusal(boolean on) {
        ThreeDMode m = Mt9681Stereo.read(env.threeD);
        if (m != null && m.on()) return R_BOOST_3D;
        if (!on) return null;
        try {
            return boost.imaxVideoPlaying() ? R_BOOST_IMAX : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The stock switch (newsettings BrightnessCell.startBoostMode / exitBoostMode, X50 1.2.64, TITAN 1.2.99): GmDisplayManager.setLensDispMode(1 on /
     * 0 off), then setLedLevel(11 / 10) = 200 ms later (jobDelay, {@link PicturePageSequences#LIGHT_SEND_DELAY_MS}) BrightnessManager.setLedLight =
     * DisplayManager 6. Read back by 152; true = the Boost is on now. Not sent, as for the level: MiddlewareManager.syncBrightness (the RS232 mirror).
     */
    static boolean send(BoostGmpf h, PictureHal picture, boolean on, LongConsumer pause) throws Exception {
        h.lensDispModeSet(on ? PictureHal.LENS_DISP_BOOST : PictureHal.LENS_DISP_NORMAL);
        pause.accept(PicturePageSequences.LIGHT_SEND_DELAY_MS);
        picture.lightLevelSet(on ? PictureHal.LIGHT_BOOST : PictureHal.LIGHT_MAX);
        return picture.lensDispMode() == PictureHal.LENS_DISP_BOOST;
    }
}

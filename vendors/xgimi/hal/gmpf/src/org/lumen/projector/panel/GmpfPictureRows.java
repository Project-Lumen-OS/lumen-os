// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.AiScenePolicy;
import org.lumen.projector.game.PictureResets.Part;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.PictureReset;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.power.LampOffHal;

/** The two lists that every model has in a file of its own, the picture modes and the colour temperatures, the resets, and the light off with Android awake. */
final class GmpfPictureRows extends GmpfRows {
    private final GmpfOwnRows own;

    GmpfPictureRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
        row(FeatureId.PICTURE_MODE, word -> PictureModes.model().wire(FeatureId.PICTURE_MODE, word)).writes(this::mode);
        row(FeatureId.PICTURE_COLOR_TEMP, word -> PictureModes.model().wire(FeatureId.PICTURE_COLOR_TEMP, word))
                .writes((to, g, g2) -> own.change("panel_color_temp", g, g2, () -> g.setColorTemp(to)));
        action(FeatureId.PICTURE_RESET, stock.resetsProfessional() ? reset(Part.MODE, PictureReset.BASIC, PictureReset.PROFESSIONAL) : reset(Part.BASIC, PictureReset.BASIC));
        action(FeatureId.PICTURE_PRO_RESET, reset(Part.PROFESSIONAL, PictureReset.PROFESSIONAL));
        action(FeatureId.PICTURE_RESET_ALL, reset(Part.ALL, PictureReset.ALL));
        action(FeatureId.LAMP_OFF, cb -> LampOffHal.get(app).run(cb));
    }

    /** The modes that this content does not allow are greyed in the menu (SignalRule) and never come here. */
    private Result mode(int mode, GmpfClient g, Gmpf2Client g2) throws Exception {
        Result no = own.beforePictureMode(mode, g, g2);
        if (no != null) return no;
        took(g.setPictureMode(mode));
        AiScenePolicy.afterOwnWrite(g, mode);
        return null;
    }
}

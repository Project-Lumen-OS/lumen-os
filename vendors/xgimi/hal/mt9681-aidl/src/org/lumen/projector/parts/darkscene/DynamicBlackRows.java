// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PicturePageSequences;

import static org.lumen.projector.panel.MenuTokens.R_DB_OFF;

/**
 * The dynamic black page of XGIMI v1.3.38 (newsettings picture.dynamic_black.*), on
 * the models whose stock tree has it and only on a firmware whose gmpf hash has its calls (FirmwareRows,
 * ModelRows.of, the transport refuses the calls everywhere else). Stock: the switch is the dynamic
 * black type (172 / 174, the picture settings row's setting and refusals), the level arrows send 173 with 1 low or
 * 3 high (175 reads 3 as high, anything else as low), the reset clears both subtitle masks (235) and reads the page
 * again, the two subtitle rows (the mask editor, SubtitleMaskActivity) and the reset are greyed while the switch
 * reads off (PictureFactory bindPicture: Button.setEnabled(blackBitEnhancement)).
 */
final class DynamicBlackRows extends Mt9681Rows {
    static final String LOW = "low", HIGH = "high";

    DynamicBlackRows(RowsEnv env, DarkSceneGmpf masks) {
        super(env);
        toggle(FeatureId.PICTURE_DB_SWITCH)                            // the picture settings row's rules
                .readsInto(b -> {
                    boolean on = PicturePageSequences.dynamicBlackOn(picture.dynamicBlack());
                    b.on(FeatureId.PICTURE_DB_SWITCH, on);
                    if (!on) b.disable(FeatureId.PICTURE_DB_SUBTITLE_TOP).disable(FeatureId.PICTURE_DB_SUBTITLE_BOTTOM).disable(FeatureId.PICTURE_DB_RESET);
                })
                .refuses(want -> PicturePageSequences.dynamicBlackRefusal(picture.pictureMode()))
                .sets(want -> PicturePageSequences.dynamicBlackUserSet(picture, want))
                .then(env::choseBlack);
        row(FeatureId.PICTURE_DB_LEVEL, word -> LOW.equals(word) || HIGH.equals(word) ? word : null)
                .reads(this::level)
                .sets(word -> {
                    picture.dynamicBlackLevelSet(HIGH.equals(word) ? PictureHal.DYNAMIC_BLACK_HIGH : PictureHal.DYNAMIC_BLACK_LOW);
                    return level();
                })
                .then(env::choseBlackLevel);
        action(FeatureId.PICTURE_DB_RESET, () -> PicturePageSequences.dynamicBlackOn(picture.dynamicBlack())
                ? check(masks.subtitleMaskReset() == 0) : refused(R_DB_OFF));
    }

    private String level() throws Exception { return picture.dynamicBlackLevel() == PictureHal.DYNAMIC_BLACK_HIGH ? HIGH : LOW; }
}

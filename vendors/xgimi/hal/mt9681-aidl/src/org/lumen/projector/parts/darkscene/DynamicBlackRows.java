// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.darkscene;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.model.FirmwareRows;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.picture.PicturePageSequences;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.R_DB_OFF;
import static org.lumen.projector.panel.MenuTokens.R_UNAVAILABLE;
import static org.lumen.projector.panel.MenuTokens.dynamicBlackBlocked;

/**
 * The dynamic black page of XGIMI v1.3.38 (newsettings picture.dynamic_black.*, stock analysis), on
 * the models whose stock tree has it and only on a firmware whose gmpf hash has its calls (FirmwareRows,
 * ModelRows.of, the transport refuses the calls everywhere else). Stock: the switch is the dynamic
 * black type (172 / 174, the picture settings row's setting and refusals), the level arrows send 173 with 1 low or
 * 3 high (175 reads 3 as high, anything else as low), the reset clears both subtitle masks (235) and reads the page
 * again, the two subtitle rows (the mask editor, SubtitleMaskActivity) and the reset are greyed while the switch
 * reads off (PictureFactory bindPicture: Button.setEnabled(blackBitEnhancement)).
 */
final class DynamicBlackRows extends Mt9681Rows {
    static final String LOW = "low", HIGH = "high";
    /** the rows stock greys while the dynamic black is off */
    private static final FeatureId[] OFF_GREYED = {FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM,
            FeatureId.PICTURE_DB_RESET};

    private final SubtitleMaskHal masks;

    DynamicBlackRows(RowsEnv env, SubtitleMaskHal masks) {
        super(env);
        this.masks = masks;
    }

    static String levelToken(int v) { return v == PicturePageHal.DYNAMIC_BLACK_HIGH ? HIGH : LOW; }

    static int levelValue(String token) {
        if (HIGH.equals(token)) return PicturePageHal.DYNAMIC_BLACK_HIGH;
        if (LOW.equals(token)) return PicturePageHal.DYNAMIC_BLACK_LOW;
        return -1;
    }

    @Override public void readRows(MenuState.Builder b) {
        if (!features.contains(FeatureId.PICTURE_DB_SWITCH)) return;
        read(b, x -> {
            boolean on = PicturePageSequences.dynamicBlackOn(page.dynamicBlack());
            x.on(FeatureId.PICTURE_DB_SWITCH, on);
            if (!on) for (FeatureId f : OFF_GREYED) if (features.contains(f)) x.disable(f);
        });
        if (features.contains(FeatureId.PICTURE_DB_LEVEL)) {
            read(b, x -> x.put(FeatureId.PICTURE_DB_LEVEL, levelToken(page.dynamicBlackLevel())));
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (!FirmwareRows.dynamicBlack(feature)) return null;
        if (!features.contains(feature)) return Result.refused(R_UNAVAILABLE, readNow());
        switch (feature) {
            case PICTURE_DB_SWITCH: {                                    // the picture settings row's rules
                boolean want = onOff(value);
                int mode = page.pictureMode();
                if (!PicturePageSequences.dynamicBlackAllowed(mode)) return Result.refused(dynamicBlackBlocked(mode), readNow());
                boolean done = PicturePageSequences.dynamicBlackUserSet(page, want) == want;
                if (done) PictureHolds.chose(PictureHoldTable.black(page, env.pro, env.threeD));   // the held value of the user's option
                return check(done);
            }
            case PICTURE_DB_LEVEL: {
                int v = levelValue(value);
                if (v < 0) throw new IllegalArgumentException("dynamic black level " + value);
                page.dynamicBlackLevelSet(v);
                boolean done = levelValue(levelToken(page.dynamicBlackLevel())) == v;
                if (done) PictureHolds.chose(PictureHoldTable.black(page, env.pro, env.threeD));
                return check(done);
            }
            default:
                return null;                                             // the masks: SubtitleMaskActivity
        }
    }

    /** Both masks go. No table of a model names the row yet: Lumen has never sent this call, and a projector has to show it first. */
    @Override public Result run(FeatureId action) throws Exception {
        if (action != FeatureId.PICTURE_DB_RESET) return null;
        if (!PicturePageSequences.dynamicBlackOn(page.dynamicBlack())) return Result.refused(R_DB_OFF, readNow());
        return check(masks.subtitleMaskReset() == 0);
    }
}

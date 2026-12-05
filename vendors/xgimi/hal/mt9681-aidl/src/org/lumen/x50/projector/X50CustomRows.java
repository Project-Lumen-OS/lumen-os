// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.R_UNAVAILABLE;

/**
 * User picture modes (stock newsettings PictureViewModel picture_customize, image_mode_custom_base_*,
 * delete_image_mode_user_setting): the vendor calls of the shared menu flow (lumen-menu CustomPictures). A picture
 * mode id this model's menu does not name and that is no AI scene is a user mode; the menu shows its rows only when
 * its own list names that id. While Dolby Vision plays the vendor reads its own Dolby Vision mode id: no user mode
 * then, and no new one (stock closes those cells).
 */
final class X50CustomRows extends X50Rows {
    /** The AI scenes setPictureMode writes over the AI mode (EN_XGIMI_PICTURE_MODE tv 10 .. football 17). */
    private static final int AI_FIRST = 10, AI_LAST = 17;

    private final CustomPictureHal custom;

    X50CustomRows(X50RowsEnv env) {
        super(env);
        custom = env.hal instanceof CustomPictureHal ? (CustomPictureHal) env.hal : null;
    }

    private boolean on() { return custom != null && features.contains(FeatureId.PICTURE_CUSTOM_NEW); }

    boolean userMode(int id) { return id >= 0 && (id < AI_FIRST || id > AI_LAST) && env.menu.pictureToken(id) == null; }

    /** After the picture rows: a user mode in use reads as its token, with its base. */
    void readRows(MenuState.Builder b) {
        if (!on()) return;
        read(b, x -> {
            boolean dolby = dolbyPlays();
            x.hideIf(FeatureId.PICTURE_CUSTOM_NEW, dolby);              // stock handleDolbyVideo: no user mode cells
            int mode = hal.pictureMode();
            if (!userMode(mode) || dolby) return;
            x.put(FeatureId.PICTURE_MODE, CustomModes.token(mode));
            if (features.contains(FeatureId.PICTURE_CUSTOM_BASE)) x.put(FeatureId.PICTURE_CUSTOM_BASE, env.menu.pictureToken(custom.customBase(mode)));
        });
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        if (!on()) return null;
        if (FeatureId.PICTURE_MODE == feature) {                       // stock picture_customize_<id>
            Integer id = CustomModes.value(value);
            if (id == null) return null;
            if (!userMode(id)) throw new IllegalArgumentException("picture mode " + value);
            return check(select(id));
        }
        if (FeatureId.PICTURE_CUSTOM_BASE != feature) return null;    // stock setCustomBasePictureMode
        int base = env.menu.pictureId(value);
        if (base < 0) throw new IllegalArgumentException("custom base " + value);
        int mode = modeNow();
        custom.customBaseSet(mode, base);                              // TV 197
        return check(custom.customBase(mode) == base);                 // TV 198
    }

    /** The mode list's "Custom" entry and "Delete"; null for any other action. */
    Result run(FeatureId action) throws Exception {
        if (!on()) return null;
        if (FeatureId.PICTURE_CUSTOM_NEW == action) {
            if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());
            int id = custom.customCreate();                            // TV 195 (-1: from the mode in use)
            if (id < 0 || !userMode(id)) return Result.failed(readNow());   // 195 gave no user mode id
            return check(select(id));
        }
        if (FeatureId.PICTURE_CUSTOM_DELETE != action) return null;
        int mode = modeNow();
        int r = custom.customDelete(mode);                             // TV 196, stock: 1 = deleted
        return check(r == 1);
    }

    /** Dolby Vision plays: the vendor reads its own Dolby Vision mode id, the picture mode is X50PictureRows'. */
    private boolean dolbyPlays() {
        try {
            return env.color != null && ColorSequences.dvShown(env.color.hdrType());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean select(int id) throws Exception {
        custom.customSelect(id);                                       // TV 33
        return hal.pictureMode() == id;                                // TV 34
    }

    private int modeNow() throws Exception {
        int mode = hal.pictureMode();
        if (!userMode(mode)) throw new IllegalStateException("picture mode " + mode + " is not a user mode");
        return mode;
    }
}

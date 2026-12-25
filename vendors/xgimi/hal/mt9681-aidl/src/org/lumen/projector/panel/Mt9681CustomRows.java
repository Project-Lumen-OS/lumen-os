// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.picture.ColorSequences;
import org.lumen.projector.picture.CustomPictureHal;
import org.lumen.projector.picture.Mt9681PictureNow;

import java.util.Collections;
import java.util.Set;

import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.R_UNAVAILABLE;

/**
 * User picture modes (stock newsettings PictureViewModel picture_customize, image_mode_custom_base_*,
 * delete_image_mode_user_setting): the vendor calls of the shared menu flow (lumen-menu CustomPictures). A user mode is an
 * id that the stock list names, or the one the vendor made just now. While Dolby Vision plays the vendor reads its own
 * Dolby Vision mode id: no user mode then, and no new one (stock closes those cells).
 */
final class Mt9681CustomRows extends Mt9681Rows {
    private final CustomPictureHal custom;

    Mt9681CustomRows(RowsEnv env) {
        super(env);
        custom = env.hal instanceof CustomPictureHal ? (CustomPictureHal) env.hal : null;
    }

    private boolean on() { return custom != null && features.contains(FeatureId.PICTURE_CUSTOM_NEW); }

    /** The vendor ids of the user's modes; none on a model without them. */
    Set<Integer> userIds() { return on() ? host.userModes() : Collections.emptySet(); }

    /** After the picture rows: the base of a user mode in use. */
    public void readRows(MenuState.Builder b) {
        if (!on()) return;
        read(b, x -> {
            boolean dolby = dolbyPlays();
            x.hideIf(FeatureId.PICTURE_CUSTOM_NEW, dolby);              // stock handleDolbyVideo: no user mode cells
            int mode = hal.pictureMode();
            if (dolby || !userIds().contains(mode)) return;
            if (features.contains(FeatureId.PICTURE_CUSTOM_BASE)) x.put(FeatureId.PICTURE_CUSTOM_BASE, env.menu.pictureToken(custom.customBase(mode)));
        });
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (!on()) return null;
        if (FeatureId.PICTURE_MODE == feature) {                       // stock picture_customize_<id>
            Integer id = CustomModes.value(value);
            if (id == null) return null;
            if (!userIds().contains(id)) throw new IllegalArgumentException("picture mode " + value);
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
    @Override public Result run(FeatureId action) throws Exception {
        if (!on()) return null;
        if (FeatureId.PICTURE_CUSTOM_NEW == action) {
            if (dolbyPlays()) return Result.refused(R_UNAVAILABLE, readNow());
            int id = custom.customCreate();                            // TV 195 (-1: from the mode in use)
            if (!PictureNow.free(id, m -> Mt9681PictureNow.name(env.menu, m))) return Result.failed(readNow());   // 195 gave no user mode id
            host.userModeMade(id);
            return check(select(id));
        }
        if (FeatureId.PICTURE_CUSTOM_DELETE != action) return null;
        int mode = modeNow();
        int r = custom.customDelete(mode);                             // TV 196, stock: 1 = deleted
        return check(r == 1);
    }

    /** Dolby Vision plays: the vendor reads its own Dolby Vision mode id, the picture mode is Mt9681PictureRows'. */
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
        if (!userIds().contains(mode)) throw new IllegalStateException("picture mode " + mode + " is not a user mode");
        return mode;
    }
}

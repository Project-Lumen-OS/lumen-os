// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.DolbyScreen;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.picture.Mt9681PictureNow;

import java.util.Set;

import static org.lumen.projector.panel.MenuTokens.R_UNAVAILABLE;

/**
 * User picture modes (stock newsettings PictureViewModel picture_customize, image_mode_custom_base_*,
 * delete_image_mode_user_setting): the vendor calls of the shared menu flow (lumen-menu CustomPictures). A user mode is an
 * id that the stock list names, or the one the vendor made just now. While Dolby Vision plays the vendor reads its own
 * Dolby Vision mode id: no user mode then, and no new one (stock closes those cells).
 */
final class Mt9681CustomRows extends Mt9681Rows {
    Mt9681CustomRows(RowsEnv env) {
        super(env);
        reads(this::readBase, FeatureId.PICTURE_CUSTOM_NEW);
        // stock setCustomBasePictureMode
        row(FeatureId.PICTURE_CUSTOM_BASE, word -> listed(env.menu.pictureId(word))).sets(base -> {
            int mode = modeNow();
            picture.customBaseSet(mode, base);                         // TV 197
            return picture.customBase(mode);                           // TV 198
        });
        action(FeatureId.PICTURE_CUSTOM_NEW, this::create);
        action(FeatureId.PICTURE_CUSTOM_DELETE, () -> check(picture.customDelete(modeNow()) == 1));      // TV 196, stock: 1 = deleted
    }

    /** The vendor ids of the user's modes; none on a model without them. */
    Set<Integer> userIds() { return has(FeatureId.PICTURE_CUSTOM_NEW) ? host.userModes() : Set.of(); }

    /** The base of a user mode in use. */
    private void readBase(MenuState.Builder b) throws Exception {
        boolean dolby = dolbyPlays();
        b.hideIf(FeatureId.PICTURE_CUSTOM_NEW, dolby);                  // stock handleDolbyVideo: no user mode cells
        int mode = picture.pictureMode();
        if (dolby || !userIds().contains(mode) || !has(FeatureId.PICTURE_CUSTOM_BASE)) return;
        b.put(FeatureId.PICTURE_CUSTOM_BASE, word(env.menu.pictureToken(picture.customBase(mode))));
    }

    /** A mode of the user from the list of the picture modes (stock picture_customize_&lt;id&gt;). */
    Result choose(int id) throws Exception {
        if (!has(FeatureId.PICTURE_CUSTOM_NEW)) return refused(R_UNAVAILABLE);
        if (!userIds().contains(id)) throw new IllegalArgumentException("picture mode of the user " + id);
        return check(select(id));
    }

    /** The mode list's "Custom" entry. */
    private Result create() throws Exception {
        if (dolbyPlays()) return refused(R_UNAVAILABLE);
        int id = picture.customCreate();                               // TV 195 (-1: from the mode in use)
        if (!PictureNow.free(id, m -> Mt9681PictureNow.name(env.menu, m))) return check(false);   // 195 gave no user mode id
        host.userModeMade(id);
        return check(select(id));
    }

    /** Dolby Vision plays: the vendor reads its own Dolby Vision mode id, the picture mode is Mt9681LightRows'. */
    private boolean dolbyPlays() {
        try {
            return DolbyScreen.shown(env.color.hdrType());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean select(int id) throws Exception {
        picture.customSelect(id);                                      // TV 33
        return picture.pictureMode() == id;                             // TV 34
    }

    private int modeNow() throws Exception {
        int mode = picture.pictureMode();
        if (!userIds().contains(mode)) throw new IllegalStateException("picture mode " + mode + " is not a user mode");
        return mode;
    }
}

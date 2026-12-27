// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.ProjectionSetup;
import org.lumen.projector.R;

/** The hint pictures HintBlock draws, by the profile's hint token (MenuProfile.HINT_PICTURES), each with the words under it. */
enum HintPicture {
    /** Three takes of one landscape: the picture modes. It explains the rows under it, so it has no words. */
    PICTURE_MODE("picture_mode", 0),
    /** The projection setup read back now (ProjectionSetup), redrawn on every change, and its words with it. */
    PROJECTION(ProjectionSetup.HINT, 0),
    /** A remote with the focus key on its front (vendors/<vendor>/remotes/focus_guide.tsv, stock RemoteFocusCell). */
    FOCUS_FRONT("focus_guide_front", R.string.lumen_qpd_tip_focus_guide_front),
    /** A remote with the focus key on its side (the B990C remote of the same table). */
    FOCUS_SIDE("focus_guide_side", R.string.lumen_qpd_tip_focus_guide);

    private final String hint;
    /** The words under the picture, a string resource; 0: none, or they change with the picture. */
    final int text;

    HintPicture(String hint, int text) {
        this.hint = hint;
        this.text = text;
    }

    /** The picture of a profile hint, or null while the module cannot draw it yet. */
    static HintPicture of(String hint) {
        for (HintPicture p : values()) if (p.hint.equals(hint)) return p;
        return null;
    }
}

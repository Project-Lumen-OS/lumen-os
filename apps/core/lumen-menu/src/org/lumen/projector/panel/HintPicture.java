// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.ProjectionSetup;

/** The hint pictures HintBlock draws, by the profile's hint token (MenuProfile.HINT_PICTURES). */
enum HintPicture {
    /** Three takes of one landscape: the picture modes. */
    PICTURE_MODE,
    /** The projection setup read back now (ProjectionSetup), redrawn on every change. */
    PROJECTION,
    /** A remote with the focus key on its front (vendors/<vendor>/remotes/focus_guide.tsv, stock RemoteFocusCell). */
    FOCUS_FRONT,
    /** A remote with the focus key on its side (the B990C remote of the same table). */
    FOCUS_SIDE,
    /** A film frame with the light on, then the black frame with the light off: Full frame to black (beta). */
    BLACK_FRAME,
    /** One dark scene twice: the full beam with grey blacks, then the dimmed beam with deep blacks: Dynamic laser (beta). */
    DYNAMIC_LIGHT;

    /**
     * Whether the picture heads its page's popup (the quick panel's page shows it above every row): the pictures of a
     * page's own subject do; a picture of one row among many (Full frame to black and Dynamic laser in Professional
     * settings) shows only beside its row in All settings, never above the other rows of the page.
     */
    boolean headsPage() {
        return this != BLACK_FRAME && this != DYNAMIC_LIGHT;
    }

    /** The picture of a profile hint, or null while the module cannot draw it yet. */
    static HintPicture of(String hint) {
        if ("picture_mode".equals(hint)) return PICTURE_MODE;
        if (ProjectionSetup.HINT.equals(hint)) return PROJECTION;
        if ("focus_guide_front".equals(hint)) return FOCUS_FRONT;
        if ("focus_guide_side".equals(hint)) return FOCUS_SIDE;
        if ("black_frame".equals(hint)) return BLACK_FRAME;
        if ("dynamic_light".equals(hint)) return DYNAMIC_LIGHT;
        return null;
    }
}

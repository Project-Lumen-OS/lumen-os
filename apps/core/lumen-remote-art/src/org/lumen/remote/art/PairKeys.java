// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.art;

import android.os.SystemProperties;

/**
 * Which two keys of its remote a user holds to pair it. Those of XGIMI and Dangbei have Back and Home, those of another maker other ones, and the image
 * of the projector says which ({@value #PROP}). What a text or a picture shows follows from it, so nobody is told to hold keys that do nothing.
 */
public enum PairKeys {
    BACK_HOME,
    /** The gear and the three lines. */
    SETTINGS_MENU;

    static final String PROP = "ro.lumen.remote.pair";

    public static PairKeys ofThisProjector() { return "settings_menu".equals(SystemProperties.get(PROP, "")) ? SETTINGS_MENU : BACK_HOME; }

    /** The text about the keys of this projector's remote, out of the two that a place has. */
    public static int text(int backAndHome, int settingsAndMenu) { return ofThisProjector() == SETTINGS_MENU ? settingsAndMenu : backAndHome; }
}

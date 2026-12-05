// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import org.lumen.projector.R;

/**
 * The icons of "Remote buttons": Material Symbols of the Lumen icon set (apps/core/lumen-icons, tools/icons/icons.tsv),
 * the icon of each projector action (KeyTable ACTION_ICON) and the marks of the rows.
 */
final class KeyIcons {
    static final int ADD = R.drawable.lumen_ic_add;
    static final int RESTORE = R.drawable.lumen_ic_restore;
    static final int REMOTE = R.drawable.lumen_ic_remote;
    static final int KEYBOARD = R.drawable.lumen_ic_keyboard;
    static final int RADIO_ON = R.drawable.lumen_ic_radio_on;
    static final int RADIO_OFF = R.drawable.lumen_ic_radio_off;
    static final int CHEVRON = R.drawable.lumen_ic_chevron_right;
    static final int DONE = R.drawable.lumen_ic_check_circle;
    static final int WARNING = R.drawable.lumen_ic_warning;

    private KeyIcons() {}

    /** Icon of a saved do:<id> (of the table or a run-time action), 0 = not an action. */
    static int action(String value) {
        int i = KeyActions.index(value);
        if (i >= 0) return id(KeyTable.ACTION_ICON[i]);
        String more = KeyActions.moreIcon(value);
        return more == null ? 0 : id(more);
    }

    /** Drawable of an action icon name, 0 = none (test/keys checks every action of the table has one). */
    static int id(String name) {
        switch (name) {
            case "input": return R.drawable.lumen_ic_input;
            case "hdmi": return R.drawable.lumen_ic_hdmi;
            case "keystone": return R.drawable.lumen_ic_keystone;
            case "focus": return R.drawable.lumen_ic_focus;
            case "settings": return R.drawable.lumen_ic_settings;
            case "3d": return R.drawable.lumen_ic_3d;
            case "info": return R.drawable.lumen_ic_info;
            case "sensors": return R.drawable.lumen_ic_sensors;
            case "picture_mode": return R.drawable.lumen_ic_picture_mode;
            case "brightness": return R.drawable.lumen_ic_brightness;
            case "contrast": return R.drawable.lumen_ic_contrast;
            case "gamepad": return R.drawable.lumen_ic_gamepad;
            case "tiles": return R.drawable.lumen_ic_tiles;
            case "palette": return R.drawable.lumen_ic_palette;
            default: return 0;
        }
    }
}

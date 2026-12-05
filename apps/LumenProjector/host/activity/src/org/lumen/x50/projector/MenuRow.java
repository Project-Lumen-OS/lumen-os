// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

enum MenuRow {
    AUTO_FOCUS(MenuSection.FOCUS, RowKind.ACTION, null),
    MANUAL_FOCUS(MenuSection.FOCUS, RowKind.LINK, null),
    // the X50 tree focus_tab: auto_focus, manual_focus, smart_auto_focus; no power-on AF or AF-when-moved row (t17)
    SMART_AF(MenuSection.FOCUS, RowKind.TOGGLE, HalToggle.SMART_AF),
    AUTO_KEYSTONE(MenuSection.KEYSTONE, RowKind.ACTION, null),
    MANUAL_KEYSTONE(MenuSection.KEYSTONE, RowKind.LINK, null),
    // t20 (decision 2026-11-10): the stock zoom and lens shift screen (tree projection_screen >
    // title_size_and_location > zoom_and_optical_shift, after the keystone rows and before reset_keystone): LensActivity
    ZOOM_SHIFT(MenuSection.KEYSTONE, RowKind.LINK, null),
    KEYSTONE_RESET(MenuSection.KEYSTONE, RowKind.ACTION, null),
    HORIZONTAL_ANGLE(MenuSection.KEYSTONE, RowKind.INFO, null),
    VERTICAL_ANGLE(MenuSection.KEYSTONE, RowKind.INFO, null),
    POWER_ON_AK(MenuSection.KEYSTONE, RowKind.TOGGLE, HalToggle.POWER_ON_AK),
    MOVE_AK(MenuSection.KEYSTONE, RowKind.TOGGLE, HalToggle.MOVE_AK),
    OBSTACLE(MenuSection.KEYSTONE, RowKind.TOGGLE, HalToggle.OBSTACLE),
    SCREEN_ALIGN(MenuSection.KEYSTONE, RowKind.TOGGLE, HalToggle.SCREEN_ALIGN),
    // the stock projection page radios Auto / desk / ceiling (tree order) as a list page, like the picture modes
    PLACEMENT(MenuSection.PROJECTION, RowKind.LIST, null),
    REAR(MenuSection.PROJECTION, RowKind.SWITCH, null),
    // t20 (decision 2026-11-10): the stock light source level, first on the stock picture page (tree image >
    // projector_brightness_title, brightness_adjustment 1..10, before image_mode_4_state; the ambient light row
    // env_adapt_settings_kirin between them stays out), Sequences.lightRead / lightNext / lightSend
    LIGHT(MenuSection.PICTURE, RowKind.SLIDER, null),
    // the X50 picture page (settings tree image_mode_4_state, then image_mode_setting in its order)
    PICTURE_MODE(MenuSection.PICTURE, RowKind.LIST, null),
    BRIGHTNESS(MenuSection.PICTURE, RowKind.SLIDER, null),
    CONTRAST(MenuSection.PICTURE, RowKind.SLIDER, null),
    SATURATION(MenuSection.PICTURE, RowKind.SLIDER, null),
    SHARPNESS(MenuSection.PICTURE, RowKind.SLIDER, null),
    DYNAMIC_CONTRAST(MenuSection.PICTURE, RowKind.SWITCH, null),
    DYNAMIC_BLACK(MenuSection.PICTURE, RowKind.SWITCH, null),
    // no contrast enhancement row: the X50 settings tree has no such node (t14 live: 167 read 0 and the row showed)
    SOUND_MODE(MenuSection.SOUND, RowKind.CHOICE, null),
    // x50-hdmi (devices/g0111/stock analysis): stock Sound > Output, audio format, eARC
    SOUND_OUTPUT(MenuSection.SOUND, RowKind.CHOICE, null),
    AUDIO_FORMAT(MenuSection.SOUND, RowKind.CHOICE, null),
    EARC(MenuSection.SOUND, RowKind.SWITCH, null),
    // the stock input signal page: HDMI version (EDID), colour range, game mode, ALLM; the input options of tvinput
    HDMI_VERSION(MenuSection.HDMI, RowKind.CHOICE, null),
    HDMI_RANGE(MenuSection.HDMI, RowKind.CHOICE, null),
    GAME_MODE(MenuSection.HDMI, RowKind.CHOICE, null),
    // stock game_enhance_mode page, "switch when": on game content (ALLM) / on a game device; on screen only while
    // the game mode reads Auto (AudioRules.allmShown), as stock (t15 live: a switch here always sent 129(1))
    ALLM(MenuSection.HDMI, RowKind.CHOICE, null),
    // t19: the stock level radios of the same page (image_mode_game_basic / _low_latency): Standard / Top speed;
    // top speed only after the stock confirm dialog (it resets the keystone corners)
    GAME_SPEED(MenuSection.HDMI, RowKind.CHOICE, null),
    HDMI_INPUTS(MenuSection.HDMI, RowKind.LINK, null),
    EYE(MenuSection.EYE, RowKind.SWITCH, null),
    EYE_MODE(MenuSection.EYE, RowKind.CHOICE, null),
    SLEEP_TIMER(MenuSection.SYSTEM, RowKind.CHOICE, null),
    REMOTE(MenuSection.SYSTEM, RowKind.ACTION, null),
    PERMISSIONS(MenuSection.SYSTEM, RowKind.INFO, null),
    // the anonymous statistics switch (apps/core/lumen-stats PrefsState: this app keeps it, the image has no updater)
    STATS(MenuSection.SYSTEM, RowKind.SWITCH, null),
    ANDROID_SETTINGS(MenuSection.SYSTEM, RowKind.LINK, null);

    final MenuSection section;
    final RowKind kind;
    final HalToggle toggle;

    MenuRow(MenuSection s, RowKind k, HalToggle t) {
        section = s;
        kind = k;
        toggle = t;
    }

    /** The string resource name of the title: "row_" + lower-case name. */
    String key() {
        return "row_" + name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The picture item of a SLIDER row. */
    PictureItem picture() {
        switch (this) {
            case BRIGHTNESS: return PictureItem.BRIGHTNESS;
            case CONTRAST: return PictureItem.CONTRAST;
            case SATURATION: return PictureItem.SATURATION;
            case SHARPNESS: return PictureItem.SHARPNESS;
            default: return null;
        }
    }
}

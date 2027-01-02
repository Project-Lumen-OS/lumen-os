// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static java.util.Map.entry;
import static org.lumen.menu.Fact.icon;
import static org.lumen.menu.Fact.line;
import static org.lumen.menu.Fact.tile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.lumen.projector.R;

/**
 * Every feature of the shared menu, one line for each, with all that is the same on every model: its id, what kind of row it is, its name, the
 * {@link Trait}s, the list of its options ({@link Choices}), its short name and its picture on a tile, the line under its row.
 *
 * <p>A device profile may only name these ids (MenuGuard of image-plan reads them here, each on one line), the menu
 * shows a row or tile only for an id the profile names, and adapters switch on these constants, so a typo fails the
 * build. The picture sliders are ids of their own ({@link #PQ_BRIGHTNESS} ...): an
 * item of {@link #PICTURE_PQ}, never named by a profile. {@link #toString()} is the id text. Which page a feature stands on: {@link MenuSpec}.
 */
public enum FeatureId {
    /** eye protection; options off/on or off/follow/rest */
    EYE("eye", FeatureKind.CHOICE, R.string.lumen_m_panel_eye, Choices.EYE_MODES, tile(R.string.lumen_m_panel_tile_eye), icon(R.drawable.lumen_qpd_ic_eye)),
    /** Auto keystone now (wide Autocorrect tile + keystone row) */
    KEYSTONE_AK_NOW("keystone.ak_now", FeatureKind.ACTION, R.string.lumen_m_panel_ak_now, Trait.CLOSE_FIRST, tile(R.string.lumen_qpd_autocorrect), icon(R.drawable.lumen_qpd_ic_ak)),
    /** fit to the screen now */
    KEYSTONE_FIT_NOW("keystone.fit_now", FeatureKind.ACTION, R.string.lumen_m_panel_fit_now, Trait.CLOSE_FIRST),
    /** manual keystone corners */
    KEYSTONE_MANUAL("keystone.manual", FeatureKind.SCREEN, R.string.lumen_m_panel_manual_keystone),
    /** picture rotation */
    KEYSTONE_ROTATION("keystone.rotation", FeatureKind.SCREEN, R.string.lumen_m_rot_title),
    /**
     * Wall colour adaptation (stock wall_color_calibration): the card of apps/core/lumen-wallcolor on
     * every model whose stock has it. A module screen ({@link Trait#OWN_SCREEN}): the menu opens it itself, the
     * device's part is its WallColorHal and devices/&lt;c&gt;/wallcolor.conf
     */
    KEYSTONE_WALL_COLOR("keystone.wall_color", FeatureKind.SCREEN, R.string.lumen_wall_color_adaptation, Trait.OWN_SCREEN),
    /**
     * the stock colour uniformity adjustment (color_uniformity_adjustment, keystone page, org.lumen.hal.GmpfFirmware):
     * a white grid of cells whose red, green and blue gains the user evens out by eye
     */
    KEYSTONE_COLOR_UNIFORMITY("keystone.color_uniformity", FeatureKind.SCREEN, R.string.lumen_m_color_uniformity),
    /** real-time keystone (Auto keystone when moved) */
    KEYSTONE_REALTIME("keystone.realtime", FeatureKind.TOGGLE, R.string.lumen_m_panel_rt_keystone),
    /** keystone at power on */
    KEYSTONE_ON_POWER("keystone.on_power", FeatureKind.TOGGLE, R.string.lumen_m_panel_power_on_keystone),
    /** fit the picture to the screen (curtain) when correcting */
    KEYSTONE_CURTAIN("keystone.curtain", FeatureKind.TOGGLE, R.string.lumen_m_panel_fit_screen),
    /** avoid obstacles when correcting */
    KEYSTONE_OBSTACLE("keystone.obstacle", FeatureKind.TOGGLE, R.string.lumen_m_panel_obstacle),
    /** restore the full picture (corners reset) */
    KEYSTONE_RESTORE("keystone.restore", FeatureKind.ACTION, R.string.lumen_m_kst_restore),
    /** zoom screen (small Zoom tile + keystone row with its summary) */
    ZOOM("zoom", FeatureKind.SCREEN, R.string.lumen_m_optical_zoom_and_shift, tile(R.string.lumen_qpd_zoom), icon(R.drawable.lumen_qpd_ic_zoom)),
    /** Autofocus now */
    FOCUS_AF_NOW("focus.af_now", FeatureKind.ACTION, R.string.lumen_m_panel_af_now, Trait.CLOSE_FIRST, icon(R.drawable.lumen_ic_focus)),
    /** manual focus */
    FOCUS_MANUAL("focus.manual", FeatureKind.SCREEN, R.string.lumen_m_panel_manual_focus, Trait.CLOSE_FIRST),
    /** smart autofocus */
    FOCUS_SMART("focus.smart", FeatureKind.TOGGLE, R.string.lumen_m_panel_smart_af),
    /** autofocus at power on (stock boot_focus, where the focus page has no smart autofocus, which is one switch for both) */
    FOCUS_ON_POWER("focus.on_power", FeatureKind.TOGGLE, R.string.lumen_m_af_on_power),
    /** autofocus after the projector was moved (stock displacement_focus, on the same pages) */
    FOCUS_ON_MOVE("focus.on_move", FeatureKind.TOGGLE, R.string.lumen_m_af_on_move),
    /** brightness of the light (bottom slider); min, max */
    LAMP("lamp", FeatureKind.SLIDER, R.string.lumen_m_panel_lamp, icon(R.drawable.lumen_qpd_ic_sun), line(R.string.lumen_m_panel_lamp_hint)),
    /** Boost above the top light level (yellow); level = the slider step that means Boost */
    BOOST("boost", FeatureKind.TOGGLE, R.string.lumen_m_panel_boost, line(R.string.lumen_m_boost_effect)),
    /** picture mode; options */
    PICTURE_MODE("picture.mode", FeatureKind.CHOICE, R.string.lumen_m_panel_picture_mode, Trait.SKIP_SAME, Choices.PICTURE_MODES, icon(R.drawable.lumen_ic_picture_mode)),
    /** brightness, contrast, saturation, sharpness sliders; items, min, max */
    PICTURE_PQ("picture.pq", FeatureKind.SLIDER),
    /** colour temperature; options */
    PICTURE_COLOR_TEMP("picture.color_temp", FeatureKind.CHOICE, R.string.lumen_m_panel_color_temp, Choices.COLOR_TEMPS, icon(R.drawable.lumen_qpd_ic_ctemp)),
    /** motion smoothing; options */
    PICTURE_MEMC("picture.memc", FeatureKind.CHOICE, R.string.lumen_m_panel_memc, Choices.MOTION, icon(R.drawable.lumen_qpd_ic_memc)),
    /** AI contrast */
    PICTURE_AI_CONTRAST("picture.ai_contrast", FeatureKind.TOGGLE, R.string.lumen_m_panel_ai_contrast, Choices.OFF_LEVELS, icon(R.drawable.lumen_qpd_ic_ai)),
    /** super resolution */
    PICTURE_SUPER_RES("picture.super_res", FeatureKind.TOGGLE, R.string.lumen_m_panel_super_resolution, icon(R.drawable.lumen_qpd_ic_sres)),
    /** 120 Hz output */
    PICTURE_ULTRA120("picture.ultra120", FeatureKind.TOGGLE, R.string.lumen_m_panel_ultra120),
    /**
     * the stock professional settings: a page whose rows and groups the profile gives
     * (sections.picture), beside the rows of the basic settings; {@link #PICTURE_SETTINGS} is the one page of both
     */
    PICTURE_PRO("picture.pro", FeatureKind.PAGE, R.string.lumen_m_pro_title, Trait.PRO_PAGE),
    /** the rows of {@link #PICTURE_PRO} back to their defaults */
    PICTURE_PRO_RESET("picture.pro.reset", FeatureKind.ACTION, R.string.lumen_m_pro_reset),
    /** reset this picture mode */
    PICTURE_RESET("picture.reset", FeatureKind.ACTION, R.string.lumen_m_panel_picture_reset),
    /** reset every picture setting */
    PICTURE_RESET_ALL("picture.reset_all", FeatureKind.ACTION, R.string.lumen_m_picture_reset_all),
    /** User picture modes (stock image_mode_custom_base_*, CustomizeDataManager): the mode list's "Custom" entry. */
    PICTURE_CUSTOM_NEW("picture.custom_new", FeatureKind.ACTION, R.string.lumen_m_pm_custom, Trait.WINDOW),
    /** The stock mode a user mode is based on (Switch / GetCustomImageModeMapping), shown in a user mode only. */
    PICTURE_CUSTOM_BASE("picture.custom_base", FeatureKind.CHOICE, R.string.lumen_m_custom_base, Choices.BASE_MODES),
    /** Delete the user mode in use (stock delete_image_mode_user_setting), shown in a user mode only. */
    PICTURE_CUSTOM_DELETE("picture.custom_delete", FeatureKind.ACTION, R.string.lumen_m_custom_delete),
    /**
     * 3D: the stock 3D modes of the model ({@link ThreeDMode} tokens, in its stock order); the small 3D tile in the
     * network slot of the card (network is in the catalogue of the pencil then), its popup and the last Picture row
     */
    PICTURE_3D("picture.3d", FeatureKind.CHOICE, R.string.lumen_m_3d_title, Trait.SKIP_SAME, Choices.STEREO, tile(R.string.lumen_m_3d), icon(R.drawable.lumen_qpd_ic_3d)),
    /**
     * the user's option "Turn off DBLE in 3D" (org.lumen.aipq.ThreeDBlack), right under the 3D row, where the model has
     * 3D and DBLE: on, DBLE goes off while 3D for glasses is on (DLP-Link glasses lose their sync light when DBLE dims
     * the lasers) and comes back exactly as it was after; off = stock
     */
    PICTURE_DBLE_OFF_3D("picture.dble_off_3d", FeatureKind.TOGGLE, R.string.lumen_m_dble_off_3d, icon(R.drawable.lumen_qpd_ic_3d)),
    /**
     * the user's option "Turn off Original frame rate in 3D" (org.lumen.aipq.ThreeDOriginalFrame), under the
     * 3D row next to Turn off DBLE in 3D, where the model has 3D and the Original frame rate: on, a 3D pick switches the
     * Original frame rate off first (stock refuses 3D while it is on) and it comes back when 3D ends; off = stock
     */
    PICTURE_NATIVE_FPS_OFF_3D("picture.native_fps_off_3d", FeatureKind.TOGGLE, R.string.lumen_m_native_fps_off_3d, icon(R.drawable.lumen_qpd_ic_3d)),
    /**
     * the user's option "Turn off rainbow reduction in 3D" (org.lumen.aipq.ThreeDBlack, the engine of Turn off DBLE in
     * 3D), under the 3D row next to the other 3D options, where the model has 3D and rainbow reduction: on, rainbow
     * reduction goes off while 3D for glasses is on and comes back exactly as it was after; off = stock
     */
    PICTURE_ANTI_RBE_OFF_3D("picture.anti_rbe_off_3d", FeatureKind.TOGGLE, R.string.lumen_m_anti_rbe_off_3d, icon(R.drawable.lumen_qpd_ic_3d)),
    /** aspect ratio; options */
    PICTURE_ASPECT("picture.aspect", FeatureKind.CHOICE, R.string.lumen_m_panel_aspect, Choices.ASPECTS, icon(R.drawable.lumen_ic_aspect)),
    /** HDMI colour range; options */
    HDMI_RANGE("hdmi.range", FeatureKind.CHOICE, R.string.lumen_m_hdmi_range, Choices.HDMI_RANGES),
    /** HDMI mode (EDID version); options */
    HDMI_EDID("hdmi.edid", FeatureKind.CHOICE, R.string.lumen_m_hdmi_mode, Choices.EDID),
    /** sound processing (DTS Virtual:X and the rest); options */
    SOUND_ENHANCEMENT("sound.enhancement", FeatureKind.CHOICE, R.string.lumen_m_panel_sound_enhancement, Choices.ENHANCEMENTS),
    /** sound mode; options */
    SOUND_MODE("sound.mode", FeatureKind.CHOICE, R.string.lumen_m_panel_sound_mode, Choices.SOUND_MODES, icon(R.drawable.lumen_ic_playing)),
    /** equalizer page (shared rules: speaker only, not with DTS) */
    SOUND_EQ("sound.eq", FeatureKind.SCREEN, R.string.lumen_m_eq_title),
    /** volume leveling */
    SOUND_LEVELING("sound.leveling", FeatureKind.TOGGLE, R.string.lumen_m_sound_volume_leveling),
    /** eARC */
    SOUND_EARC("sound.earc", FeatureKind.TOGGLE, R.string.lumen_m_earc),
    /** sound output; options */
    SOUND_OUTPUT("sound.output", FeatureKind.CHOICE, R.string.lumen_m_sound_output, Choices.OUTPUTS, icon(R.drawable.lumen_ic_speaker)),
    /** digital sound format (shared DTS rules); options */
    SOUND_FORMAT("sound.format", FeatureKind.CHOICE, R.string.lumen_m_sound_format, Choices.SOUND_FORMATS),
    /** inputs (wide tile, popup of the sources) */
    INPUT("input", FeatureKind.TILE, Trait.SETUP_GATED, tile(R.string.lumen_m_panel_tile_input), icon(R.drawable.lumen_qpd_ic_src)),
    /** Bluetooth settings: the tile opens the menu's Bluetooth page (stock Bluetooth and accessories) */
    BLUETOOTH("bluetooth", FeatureKind.TILE, Trait.SETUP_GATED, tile(R.string.lumen_qpd_bluetooth), icon(R.drawable.lumen_qpd_ic_bt)),
    /**
     * Stock Bluetooth and accessories > Add more devices (scan_device_title): the menu's own search page, found devices
     * pair on OK. The paired devices stand under it on the page (BtPage), as stock My devices. A module row.
     */
    BLUETOOTH_ADD("bluetooth.add", FeatureKind.SCREEN, R.string.lumen_m_bt_add, Trait.OWN_SCREEN, Trait.WINDOW),
    /** Bluetooth absolute volume: persist.bluetooth.disableabsvol (stock more_bluetooth_switch, lumen-system BtAbsVolume) */
    BLUETOOTH_ABS_VOLUME("bluetooth.abs_volume", FeatureKind.TOGGLE, R.string.lumen_m_bt_abs_volume, Trait.OWN),
    /**
     * Stock Input source > the source list (signal_list): the input picker the Input tile opens (MenuController
     * SourcePage, the same on every model). A module row of every model with the Input tile.
     */
    SOURCE_LIST("source.list", FeatureKind.SCREEN, R.string.lumen_m_source_list, Trait.OWN_SCREEN, Trait.WINDOW),
    /** network settings */
    NETWORK("network", FeatureKind.TILE, Trait.SETUP_GATED, tile(R.string.lumen_qpd_network), icon(R.drawable.lumen_qpd_ic_wifi)),
    /**
     * The Network tile's popup, stock Settings > Network order: the Connection row (the
     * network the projector is on, Ethernet first, then Wi-Fi; opens Android's network page), a line, the stock Wireless
     * Hotspot rows. Module rows
     * (lumen-system Hotspot): every model has the connection, and one whose stock tree has the hotspot names its four rows too.
     */
    NETWORK_WIFI("network.wifi", FeatureKind.SCREEN, R.string.lumen_m_net_connection, Trait.OWN_SCREEN),
    /** the stock hotspot switch (network_ap): start or stop Android's hotspot */
    NETWORK_HOTSPOT("network.hotspot", FeatureKind.TOGGLE, R.string.lumen_m_hotspot_hotspot, Trait.OWN, Trait.LOCAL_ONLY),
    /** the stock hotspot name (network_ap_ssid): the text edit screen, greyed while the hotspot is off */
    NETWORK_HOTSPOT_NAME("network.hotspot_name", FeatureKind.SCREEN, R.string.lumen_m_hotspot_name, Trait.OWN_SCREEN, Trait.OVER_MENU, Trait.LOCAL_ONLY),
    /** the stock hotspot password (network_ap_password): the text edit screen, greyed while the hotspot is off */
    NETWORK_HOTSPOT_PASSWORD("network.hotspot_password", FeatureKind.SCREEN, R.string.lumen_m_hotspot_password, Trait.OWN_SCREEN, Trait.OVER_MENU, Trait.LOCAL_ONLY),
    /** the stock restore default (network_ap_reset): the first name and password again, hidden while the hotspot is off */
    NETWORK_HOTSPOT_RESET("network.hotspot_reset", FeatureKind.ACTION, R.string.lumen_m_hotspot_reset, Trait.OWN, Trait.LOCAL_ONLY),
    /** screen mirroring receiver (shown only when the receiver app is installed) */
    MIRRORING("mirroring", FeatureKind.TILE, tile(R.string.lumen_qpd_mirroring), icon(R.drawable.lumen_qpd_ic_mirror)),
    /** game mode; options */
    GAME_MODE("game.mode", FeatureKind.CHOICE, R.string.lumen_m_panel_game_mode, Choices.GAME_MODES),
    /** game speed (input lag) option; options */
    GAME_SPEED("game.speed", FeatureKind.CHOICE, R.string.lumen_m_panel_game_speed, Choices.GAME_SPEEDS),
    /** ALLM handling; options */
    GAME_ALLM("game.allm", FeatureKind.CHOICE, R.string.lumen_m_panel_allm, Choices.ALLM),
    /**
     * Lumen option (off = stock): the user's Original frame rate
     * (the output follows the source's frame rate, no frame blended or made up) stays on when the game mode starts, the
     * other motion levels stay off (org.lumen.aipq.GameOriginalFrame); where the model's motion row has the Original frame
     */
    GAME_NATIVE_FPS("game.native_fps", FeatureKind.TOGGLE, R.string.lumen_m_game_native_fps),
    /** the game mode starts by itself when a console is found on the HDMI input (GameHold); off as it comes where the stock has an Auto of its own */
    GAME_AUTO_CONSOLE("game.auto_console", FeatureKind.TOGGLE, R.string.lumen_m_game_auto_console, Trait.MODULE),
    /** the found console is offered 120 Hz: the game speed goes from Standard to Standard + HFR with the game mode */
    GAME_HFR_CONSOLES("game.hfr_consoles", FeatureKind.TOGGLE, R.string.lumen_m_game_hfr_consoles, Trait.MODULE),
    /** the HDMI input on screen has a console, for one that cannot be found (CEC off, no ALLM, 60 Hz) */
    GAME_INPUT_CONSOLE("game.input_console", FeatureKind.TOGGLE, R.string.lumen_m_game_input_console, Trait.MODULE),
    /** projection: options auto, table, ceiling */
    PROJECTION_MODE("projection.mode", FeatureKind.CHOICE, R.string.lumen_m_panel_projection_mode, Trait.SKIP_SAME, Trait.INLINE_RADIO, Choices.PLACEMENTS),
    /** rear projection */
    PROJECTION_REAR("projection.rear", FeatureKind.TOGGLE, R.string.lumen_m_panel_proj_rear),
    /** Android settings */
    SETTINGS_SYSTEM("settings.system", FeatureKind.SCREEN, R.string.lumen_m_panel_system_settings, Trait.LOCAL_ONLY, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** HDMI-CEC page */
    SETTINGS_CEC("settings.cec", FeatureKind.SCREEN, R.string.lumen_m_cec_entry, Trait.SETUP_GATED),
    /** recent apps */
    SETTINGS_RECENTS("settings.recents", FeatureKind.SCREEN, R.string.lumen_m_recents_title, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** home screen choice; options lumen, classic */
    SETTINGS_LAUNCHER("settings.launcher", FeatureKind.CHOICE, R.string.lumen_m_launcher_row, Trait.OWN, Trait.CLOSE_FIRST, Trait.SETUP_GATED, Trait.SKIP_SAME, Choices.LAUNCHERS),
    /** horizontal tilt of the projector, as text */
    KEYSTONE_ANGLE_H("keystone.angle_h", FeatureKind.INFO, R.string.lumen_m_angle_h),
    /** vertical tilt of the projector, as text */
    KEYSTONE_ANGLE_V("keystone.angle_v", FeatureKind.INFO, R.string.lumen_m_angle_v),
    /** dynamic contrast */
    PICTURE_DYNAMIC_CONTRAST("picture.dynamic_contrast", FeatureKind.TOGGLE, R.string.lumen_m_dynamic_contrast, Choices.OFF_LEVELS, icon(R.drawable.lumen_qpd_ic_dcontrast)),
    /** dynamic black level enhancement */
    PICTURE_DYNAMIC_BLACK("picture.dynamic_black", FeatureKind.TOGGLE, R.string.lumen_m_dynamic_black, icon(R.drawable.lumen_qpd_ic_black)),
    /**
     * The dynamic black page (stock dynamic_black_setting, picture settings, above the dynamic black
     * row, org.lumen.hal.GmpfFirmware): its switch, level, the two subtitle masks and their reset.
     */
    PICTURE_DB_PAGE("picture.db_page", FeatureKind.PAGE, R.string.lumen_m_db_page, icon(R.drawable.lumen_qpd_ic_black)),
    /** the page's dynamic black switch (stock dynamic_black_switch: the same setting as the dynamic black row) */
    PICTURE_DB_SWITCH("picture.db_page.switch", FeatureKind.TOGGLE, R.string.lumen_m_dynamic_black),
    /** how strong the dynamic black works, low or high (stock dynamic_black_level), options */
    PICTURE_DB_LEVEL("picture.db_page.level", FeatureKind.CHOICE, R.string.lumen_m_db_level, Choices.LEVELS),
    /** the area at the top of the screen the dynamic black leaves out for subtitles: the stock mask editor */
    PICTURE_DB_SUBTITLE_TOP("picture.db_page.subtitle_top", FeatureKind.SCREEN, R.string.lumen_m_db_subtitle_top),
    /** the same at the bottom of the screen */
    PICTURE_DB_SUBTITLE_BOTTOM("picture.db_page.subtitle_bottom", FeatureKind.SCREEN, R.string.lumen_m_db_subtitle_bottom),
    /** clears both subtitle masks (stock dynamic_black_reset), only while the dynamic black is on */
    PICTURE_DB_RESET("picture.db_page.reset", FeatureKind.ACTION, R.string.lumen_m_db_reset),
    /**
     * the lens iris (stock picture_iris_ring_adjustment, first row of the picture page); options dynamic, f2, f3, f4,
     * f5_5, f7 in the stock order of the model. Dynamic, f5.5 and f7 hold the light level ({@link IrisRule})
     */
    PICTURE_IRIS("picture.iris", FeatureKind.CHOICE, R.string.lumen_m_iris, Choices.IRIS, icon(R.drawable.lumen_qpd_ic_iris)),
    /**
     * the user's option "Separate iris for SDR and HDR" (every model with an iris, off = stock): the stop that the user picks belongs to SDR or to HDR,
     * whichever is on screen, and the adapter brings the other one with a picture of the other group; the line under it names that one
     */
    PICTURE_IRIS_FORMAT("picture.iris_format", FeatureKind.TOGGLE, R.string.lumen_m_iris_format, icon(R.drawable.lumen_qpd_ic_iris), Trait.NOTED),
    /**
     * the user's option "Allow lowering brightness at F5.5 and F7" (models whose stock iris has f5.5 and f7,
     * whose picture database forces the light level 10 there: settings_t_chain aperture_f_num 55 / 70 -> lumens_level 10, and
     * whose unit's own laser tables are read there: the lumens_mode rows of the model's hal/stock_rows.tsv): on, the light level row stays open
     * at f5.5 and f7 from 1 up to the device's top level there (MenuState.top: never above the stock light) and the
     * adapter sends the user's one level for the narrow iris after each forced 10; the dynamic iris keeps holding it;
     * off = stock ({@link IrisRule})
     */
    PICTURE_IRIS_LIGHT("picture.iris_light", FeatureKind.TOGGLE, R.string.lumen_m_iris_light, icon(R.drawable.lumen_qpd_ic_iris)),
    /** sleep timer */
    SETTINGS_SLEEP_TIMER("settings.sleep_timer", FeatureKind.SCREEN, R.string.lumen_m_sleep_timer, Trait.OWN_SCREEN),
    /**
     * Power On Auto Boot (stock 通电自动开机, General, Advanced, Power on/off): the projector starts by itself when the
     * mains comes on. The vendor stores it for its own boot loader; the adapter reads it with the menu and writes it
     * only when the user flips the row, never at boot
     */
    POWER_ON_AC("power.on_ac", FeatureKind.TOGGLE, R.string.lumen_m_power_on_ac),
    /** pair the remote */
    SETTINGS_REMOTE("settings.remote", FeatureKind.SCREEN, R.string.lumen_m_remote, Trait.OWN_SCREEN, Trait.CLOSE_FIRST),
    /** auto keystone after the projector was moved (a row of its own where the stock lists it apart from focus) */
    KEYSTONE_ON_MOVE("keystone.on_move", FeatureKind.TOGGLE, R.string.lumen_m_panel_move_ak),
    /** digital zoom and shift (stock zoom_and_displacement): the tile slot and keystone row of zoom, no optical claim */
    ZOOM_DIGITAL("zoom.digital", FeatureKind.SCREEN, R.string.lumen_m_zs_title, tile(R.string.lumen_qpd_zoom), icon(R.drawable.lumen_qpd_ic_zoom)),
    /** power saving (stock eco_mode_switch, battery models); the vendor changes the light level with it */
    LAMP_ECO("lamp.eco", FeatureKind.TOGGLE, R.string.lumen_m_eco),
    /** ambient speaker page (Bluetooth speaker mode, ambient light, what closing the projector does) */
    SETTINGS_AMBIENT_SPEAKER("settings.ambient_speaker", FeatureKind.SCREEN, R.string.lumen_m_ambient_speaker),
    /**
     * the shared Licences screen (panel LicencesPage: the credits of the works of others in this app) in General
     */
    SETTINGS_LICENCES("settings.licences", FeatureKind.SCREEN, R.string.lumen_licenses, Trait.OWN_SCREEN, Trait.WINDOW),
    /**
     * "Send a problem report": the shared report screen of apps/core/lumen-report, the same on every projector. A
     * module screen ({@link Trait#OWN_SCREEN}): the menu opens it itself, the device adapter has no part in it
     */
    SETTINGS_REPORT("settings.report", FeatureKind.SCREEN, R.string.lumen_report_title, Trait.OWN_SCREEN),
    /** "Support the project": a card with the address of the project for a phone (panel SupportActivity), which nobody sees who does not press the row */
    SETTINGS_SUPPORT("settings.support", FeatureKind.SCREEN, R.string.lumen_m_support, Trait.OWN_SCREEN, Trait.OVER_MENU, Trait.LOCAL_ONLY),
    /**
     * the signal panel of apps/core/lumen-signal: a round button on the card's top row
     * and a General row; each press goes card, full panel, hidden. A module screen ({@link Trait#OWN_SCREEN}):
     * the menu opens it itself, the device's part is its SignalReader and devices/&lt;c&gt;/signal.tsv
     */
    SIGNAL_PANEL("signal.panel", FeatureKind.SCREEN, R.string.lumen_m_signal, Trait.OWN_SCREEN, icon(R.drawable.lumen_qpd_ic_info)),
    /**
     * "Keep the signal card on screen" (for people who film the screen): the small card stays over
     * every HDMI input until the option goes off or the panel's key closes it. Off by default. A module setting
     * ({@link Trait#OWN}): lumen-signal stores it, no device adapter
     */
    SIGNAL_PIN("signal.pin", FeatureKind.TOGGLE, R.string.lumen_m_signal_pin, Trait.OWN),
    /**
     * How often the visible panel reads the HDMI receiver: normal (a change and every 5 s, the default) or fast (every
     * second, rare frame stutter possible). Only where the model reads the receiver (lumen-signal HDMI_FORMAT). A
     * module setting ({@link Trait#OWN})
     */
    SIGNAL_REFRESH("signal.refresh", FeatureKind.CHOICE, R.string.lumen_m_signal_refresh, Trait.OWN, Choices.REFRESH, line(R.string.lumen_m_signal_refresh_note)),
    /**
     * The sensor card of apps/core/lumen-sensors, an overlay: a row of
     * the For developers page of All settings; each press goes card, full sheet, hidden. A module screen ({@link Trait#OWN_SCREEN})
     */
    SENSORS_PANEL("sensors.panel", FeatureKind.SCREEN, R.string.lumen_m_sensors, Trait.OWN_SCREEN),
    /**
     * "Miracast diagnostics" on the For developers page: the receiver's state and stage report (org.lumen.miracast
     * StateProvider "state" and "diag"; it was the sink's own hidden status page) as readable rows of the menu, where
     * the image has the sink. A module screen (MirrorDiagPage).
     */
    MIRROR_DIAG("dev.mirror_diag", FeatureKind.SCREEN, R.string.lumen_m_mirror_diag, Trait.OWN_SCREEN, Trait.WINDOW),
    /** "Remote buttons": give a remote key an app or an action (apps/core/lumen-remote keys, KeyBindActivity) */
    SETTINGS_REMOTE_KEYS("settings.remote_keys", FeatureKind.SCREEN, R.string.lumen_remote_keys_title, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /**
     * "Show the remote reminder at start": on = lumen-remote asks for the remote when none came back after a start or its
     * bond went (RemoteReminder.on); off as it comes, stock never asks. Every model with the remote module.
     */
    SETTINGS_REMOTE_REMINDER("settings.remote_reminder", FeatureKind.TOGGLE, R.string.lumen_m_remote_reminder, Trait.OWN),
    /** the stock power-on melody */
    POWER_ON_MUSIC("power.on_music", FeatureKind.TOGGLE, R.string.lumen_m_power_music, Trait.OWN),
    /** the voice assistant's speech language (mic key), only where a speech recogniser exists; options system, ru, en ... */
    VOICE_LANGUAGE("voice.language", FeatureKind.CHOICE, R.string.lumen_m_voice_language, Trait.OWN, Choices.LANGUAGES),
    /** the voice assistant speaks its answers */
    VOICE_SPEAK("voice.speak", FeatureKind.TOGGLE, R.string.lumen_m_voice_speak, Trait.OWN),
    /** the optional voice key of the assistant: a text field on its own small screen */
    VOICE_KEY("voice.key", FeatureKind.SCREEN, R.string.lumen_m_voice_key, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** the anonymous statistics switch (rules 2.19: the only one), hidden where nobody owns it on this unit */
    SETTINGS_STATS("settings.stats", FeatureKind.TOGGLE, R.string.lumen_m_stats, Trait.OWN, Trait.LOCAL_ONLY),
    /** the app's diagnostic lines (HAL state, versions) in the developer sheet of apps/core/lumen-sensors */
    SETTINGS_DIAGNOSTICS("settings.diagnostics", FeatureKind.SCREEN, R.string.lumen_m_diag, Trait.CLOSE_FIRST),
    /**
     * The sound volume (the music stream, the level the remote's volume keys move): an item the quick menu editor
     * offers on every model, never in the default menu. A module setting of every model
     * ({@link Trait#EVERY_MODEL}): no profile names it, no device adapter
     */
    SOUND_VOLUME("sound.volume", FeatureKind.SLIDER, R.string.lumen_m_volume, Trait.OWN, Trait.EVERY_MODEL, icon(R.drawable.lumen_ic_volume)),
    /**
     * the stock power menu's "Turn off screen" (关屏): the light goes off, sound and apps go on, the power key gives
     * it back ({@link LampOff})
     */
    LAMP_OFF("lamp.off", FeatureKind.ACTION, R.string.lumen_m_lamp_off, Trait.QUICK_ONLY, Trait.CLOSE_FIRST),
    /** colour gamut (native, BT.2020, DCI-P3, BT.709, Adobe RGB: the stock picture_gamut) */
    PICTURE_GAMUT("picture.gamut", FeatureKind.CHOICE, R.string.lumen_m_gamut, Choices.GAMUTS, icon(R.drawable.lumen_qpd_ic_gamut)),
    /** rainbow reduction (the DLP colour wheel's rainbow effect, the stock picture_anti_rbe) */
    PICTURE_ANTI_RBE("picture.anti_rbe", FeatureKind.TOGGLE, R.string.lumen_m_anti_rbe, icon(R.drawable.lumen_qpd_ic_rbe)),
    /**
     * the rainbow reduction mode, standard or enhanced (the stock picture_anti_rbe_entrance page: its
     * picture_anti_rbe_mode_standard / _enhanced cells, shown while rainbow reduction is on, enhanced greyed in the
     * Boost brightness); options
     */
    PICTURE_ANTI_RBE_MODE("picture.anti_rbe_mode", FeatureKind.CHOICE, R.string.lumen_m_anti_rbe_mode, Trait.SKIP_SAME, Trait.INLINE_RADIO, Choices.ANTI_RBE, icon(R.drawable.lumen_qpd_ic_rbe)),
    /** gamma curve (stock image_mode_gamma: BT.1886, ST 2084, HLG by content, or manual); options */
    PICTURE_GAMMA("picture.gamma", FeatureKind.CHOICE, R.string.lumen_m_gamma, Choices.GAMMAS, icon(R.drawable.lumen_qpd_ic_gamma)),
    /** manual gamma value 1.8 .. 2.6 (stock image_mode_custom_gamma, only with the manual gamma); options */
    PICTURE_GAMMA_INDEX("picture.gamma_index", FeatureKind.CHOICE, R.string.lumen_m_gamma_index, Choices.GAMMA_VALUES, icon(R.drawable.lumen_qpd_ic_gamma)),
    /** noise reduction (stock image_mode_noise_reduct); options */
    PICTURE_NOISE("picture.noise", FeatureKind.CHOICE, R.string.lumen_m_noise, Choices.NOISE, icon(R.drawable.lumen_qpd_ic_noise)),
    /** local contrast (stock image_mode_part_constrast_ratio); options */
    PICTURE_LOCAL_CONTRAST("picture.local_contrast", FeatureKind.CHOICE, R.string.lumen_m_local_contrast, Choices.OFF_LEVELS, icon(R.drawable.lumen_qpd_ic_dcontrast)),
    /** colour optimisation (stock image_mode_custom_color_optimization) */
    PICTURE_COLOR_OPT("picture.color_opt", FeatureKind.TOGGLE, R.string.lumen_m_color_opt),
    /** HDR dynamic tone mapping, HDR10 content only (stock picture_enhanced_hdr_mapping) */
    PICTURE_HDR_MAPPING("picture.hdr_mapping", FeatureKind.TOGGLE, R.string.lumen_m_hdr_mapping, icon(R.drawable.lumen_qpd_ic_hdr)),
    /**
     * the user's option "Same contrast and DBLE everywhere" (org.lumen.aipq.PictureHold): on, AI contrast,
     * dynamic black and its level, local contrast and dynamic contrast keep the user's values in every picture mode,
     * for SDR and HDR10, on every input (the vendor stores them per key and moves them through the links of its picture database,
     * vendors/xgimi/stock-settings/pq_hold.tsv), and the AI contrast and local contrast rows stay with HDR10 content; off = stock
     */
    PICTURE_KEEP_CONTRAST("picture.keep_contrast", FeatureKind.TOGGLE, R.string.lumen_m_keep_contrast, icon(R.drawable.lumen_qpd_ic_dcontrast), line(R.string.lumen_m_keep_contrast_note)),
    /** the HDR enhancement page (stock picture_hdr_enhancement: tone mapping, screen size and gain), HDR content only */
    PICTURE_HDR("picture.hdr", FeatureKind.PAGE, R.string.lumen_m_hdr_enh, icon(R.drawable.lumen_qpd_ic_hdr)),
    /** the screen size the HDR tone mapping assumes, in inches (stock picture_hdr_curtain_size); options */
    PICTURE_HDR_SCREEN_SIZE("picture.hdr.screen_size", FeatureKind.CHOICE, R.string.lumen_m_screen_size, Choices.INCHES),
    /** the screen gain the HDR tone mapping assumes, x10 (stock picture_hdr_curtain_gain); options */
    PICTURE_HDR_SCREEN_GAIN("picture.hdr.screen_gain", FeatureKind.CHOICE, R.string.lumen_m_screen_gain, Choices.GAINS),
    /** the Dolby Vision screen page (stock picture_dolby_curtain at the end of the picture modes), Dolby Vision only */
    PICTURE_DV_SCREEN("picture.dv_screen", FeatureKind.PAGE, R.string.lumen_m_dv_screen),
    /** the screen size Dolby Vision maps for, in inches (stock picture_dolby_curtain_size); options */
    PICTURE_DV_SCREEN_SIZE("picture.dv_screen.size", FeatureKind.CHOICE, R.string.lumen_m_screen_size, Choices.INCHES),
    /** the screen gain Dolby Vision maps for, x10 (stock picture_dolby_curtain_gain); options */
    PICTURE_DV_SCREEN_GAIN("picture.dv_screen.gain", FeatureKind.CHOICE, R.string.lumen_m_screen_gain, Choices.GAINS),
    /** the white balance page (stock image_mode_prof_setting_whiteBalance: the 2-point and the 11-point pages) */
    PICTURE_WB("picture.wb", FeatureKind.PAGE, R.string.lumen_m_wb, icon(R.drawable.lumen_qpd_ic_wb)),
    /** the 2-point white balance page (stock image_2_point_white_balance): three gains, three offsets, reset */
    PICTURE_WB2("picture.wb2", FeatureKind.PAGE, R.string.lumen_m_wb_2, icon(R.drawable.lumen_qpd_ic_wb)),
    /** red gain of the 2-point white balance; min, max */
    PICTURE_WB2_RED_GAIN("picture.wb2.red_gain", FeatureKind.SLIDER, R.string.lumen_m_red_gain),
    /** green gain of the 2-point white balance; min, max */
    PICTURE_WB2_GREEN_GAIN("picture.wb2.green_gain", FeatureKind.SLIDER, R.string.lumen_m_green_gain),
    /** blue gain of the 2-point white balance; min, max */
    PICTURE_WB2_BLUE_GAIN("picture.wb2.blue_gain", FeatureKind.SLIDER, R.string.lumen_m_blue_gain),
    /** red offset of the 2-point white balance; min, max */
    PICTURE_WB2_RED_OFFSET("picture.wb2.red_offset", FeatureKind.SLIDER, R.string.lumen_m_red_offset),
    /** green offset of the 2-point white balance; min, max */
    PICTURE_WB2_GREEN_OFFSET("picture.wb2.green_offset", FeatureKind.SLIDER, R.string.lumen_m_green_offset),
    /** blue offset of the 2-point white balance; min, max */
    PICTURE_WB2_BLUE_OFFSET("picture.wb2.blue_offset", FeatureKind.SLIDER, R.string.lumen_m_blue_offset),
    /** the 2-point white balance back to its defaults (stock two_point_white_balance_reset_btn) */
    PICTURE_WB2_RESET("picture.wb2.reset", FeatureKind.ACTION, R.string.lumen_m_reset_defaults),
    /** the 11-point white balance page (stock image_11_point_white_balance): grey level, red, green, blue, reset */
    PICTURE_WB11("picture.wb11", FeatureKind.PAGE, R.string.lumen_m_wb_11, icon(R.drawable.lumen_qpd_ic_wb)),
    /** the grey level the 11-point sliders edit, in percent (stock image_segmentation); options */
    PICTURE_WB11_LEVEL("picture.wb11.level", FeatureKind.CHOICE, R.string.lumen_m_gray_level, Choices.PERCENT),
    /** red of the grey level shown; min, max */
    PICTURE_WB11_RED("picture.wb11.red", FeatureKind.SLIDER, R.string.lumen_m_red),
    /** green of the grey level shown; min, max */
    PICTURE_WB11_GREEN("picture.wb11.green", FeatureKind.SLIDER, R.string.lumen_m_green),
    /** blue of the grey level shown; min, max */
    PICTURE_WB11_BLUE("picture.wb11.blue", FeatureKind.SLIDER, R.string.lumen_m_blue),
    /** the 11-point white balance back to its defaults (stock eleven_point_white_balance_reset_btn) */
    PICTURE_WB11_RESET("picture.wb11.reset", FeatureKind.ACTION, R.string.lumen_m_reset_defaults),
    /** the colour correction page (stock image_mode_custom_color_correction): colour, hue, saturation, lightness */
    PICTURE_CC("picture.cc", FeatureKind.PAGE, R.string.lumen_m_cc, icon(R.drawable.lumen_qpd_ic_cc)),
    /** the colour the three sliders edit (stock image_mode_color_correction_switch); options */
    PICTURE_CC_COLOR("picture.cc.color", FeatureKind.CHOICE, R.string.lumen_m_cc_color, Choices.COLORS),
    /** hue of the colour shown; min, max */
    PICTURE_CC_HUE("picture.cc.hue", FeatureKind.SLIDER, R.string.lumen_m_hue),
    /** saturation of the colour shown; min, max */
    PICTURE_CC_SATURATION("picture.cc.saturation", FeatureKind.SLIDER, R.string.lumen_m_panel_pq_saturation),
    /** lightness of the colour shown; min, max */
    PICTURE_CC_LIGHTNESS("picture.cc.lightness", FeatureKind.SLIDER, R.string.lumen_m_panel_pq_brightness),
    /** colour correction back to its defaults (stock image_mode_custom_color_correction_reset) */
    PICTURE_CC_RESET("picture.cc.reset", FeatureKind.ACTION, R.string.lumen_m_reset_defaults),
    /** switch to the matching picture mode for IMAX Enhanced, HDR Vivid and filmmaker content (stock image_set_mode_auto_switch) */
    PICTURE_AUTO_SWITCH("picture.auto_switch", FeatureKind.TOGGLE, R.string.lumen_m_auto_switch),
    /** the style filter (stock picture_3d_lut_bt, a 3D LUT): original, or a filter set on stock; options */
    PICTURE_STYLE_FILTER("picture.style_filter", FeatureKind.CHOICE, R.string.lumen_m_style_filter, Choices.STYLE_FILTERS),
    /**
     * colour enhancement for older viewers (stock more_elderly_color_enhancement: off or a strength); a row of the
     * general page, where stock lists it (General, Display group, with the eye protection); options
     */
    EYE_ELDER_COLOR("eye.elder_color", FeatureKind.CHOICE, R.string.lumen_m_elder_color, Choices.OFF_LEVELS),
    /**
     * screen displacement: the arrows shift the picture digitally, and past its edge a motorised pan-tilt head turns the projector
     * where there is one (the stock move_only page)
     */
    ZOOM_MOVE("zoom.move", FeatureKind.SCREEN, R.string.lumen_m_zoom_move),
    /** the shift of the lens alone (the stock optics_move page), where the stock has it beside the zoom: elsewhere it is the second page of {@link #ZOOM} */
    ZOOM_SHIFT("zoom.shift", FeatureKind.SCREEN, R.string.lumen_m_lens_shift),
    /** key sounds: Android's sound_effects_enabled (the stock sound page's voice_key_tone switch) */
    SOUND_KEY_TONE("sound.key_tone", FeatureKind.TOGGLE, R.string.lumen_m_sound_key_tone, Trait.OWN),
    /**
     * the HDMI page (lumen-menu HdmiPage: switch to a newly connected device, back home when it goes, the startup
     * source, the ports), the stock signal page's signal_source_setting_auto and signal_boot_source_info: a row of All
     * settings, Input source on every model whose image has the HDMI app (org.lumen.tvinput), the HDMI-CEC page links
     * the same page. A module screen
     */
    SETTINGS_HDMI("settings.hdmi", FeatureKind.SCREEN, R.string.lumen_m_hdmi_options, Trait.OWN_SCREEN, Trait.SETUP_GATED, Trait.WINDOW),
    /**
     * Android's colour correction (lumen-system ColourVision), the stock General page's colour vision row; options off and
     * the stock filters gray, red_green, green_red, blue_yellow
     */
    SETTINGS_COLOUR_VISION("settings.colour_vision", FeatureKind.CHOICE, R.string.lumen_m_colour_vision, Trait.OWN, Choices.COLOUR_VISION),
    /** the system temperature the vendor reports, as text (the stock About page's sys_tempe row) */
    SETTINGS_TEMPERATURE("settings.temperature", FeatureKind.INFO, R.string.lumen_m_temperature),
    /** the screensaver comes at the idle time; off: the projector goes into its own standby then (dream/IdleOwner of the projector app) */
    SETTINGS_SCREENSAVER("settings.screensaver", FeatureKind.TOGGLE, R.string.lumen_m_dream, Trait.MODULE, line(R.string.lumen_m_dream_note)),
    /** the light level while a screensaver runs (dream/ScreensaverLight); options lowest, low, unchanged */
    SETTINGS_SCREENSAVER_LIGHT("settings.screensaver_light", FeatureKind.CHOICE, R.string.lumen_m_dream_light, Trait.MODULE, Choices.SAVER_LIGHT),
    /** how long a screensaver runs before the projector goes into standby (dream/IdleOwner); options are times */
    SETTINGS_SCREENSAVER_STANDBY("settings.screensaver_standby", FeatureKind.CHOICE, R.string.lumen_m_dream_standby, Trait.MODULE, Choices.TIMES),
    /** the photos of Lumen Home's Photos screensaver, while it is installed */
    SETTINGS_SCREENSAVER_PHOTOS("settings.screensaver_photos", FeatureKind.SCREEN, R.string.lumen_m_dream_choose_photos, Trait.MODULE, Trait.CLOSE_FIRST),
    /**
     * the stock screensaver page's start now row (screen_saver_simple enter_screen_saver_text): Android's screensaver
     * (lumen-system ScreensaverStart), a module screen
     */
    SETTINGS_SCREENSAVER_NOW("settings.screensaver_now", FeatureKind.SCREEN, R.string.lumen_m_dream_now, Trait.OWN_SCREEN, Trait.SETUP_GATED),
    /**
     * the stock screensaver page's start after row (screen_waiting_time_close): Android's idle time (lumen-system
     * ScreensaverDelay), a module setting; options are times, those of the model's stock
     */
    SETTINGS_SCREENSAVER_DELAY("settings.screensaver_delay", FeatureKind.CHOICE, R.string.lumen_m_dream_delay, Trait.OWN, Choices.TIMES),
    /**
     * which screensaver shows (Lumen OS 1.1: the living sky, Gallery, Photos, the clock, each while installed as a
     * dream; Android's active dream, lumen-system ScreensaverShow / ScreensaverDreams), a module setting
     */
    SETTINGS_SCREENSAVER_SHOW("settings.screensaver_show", FeatureKind.CHOICE, R.string.lumen_m_dream_show, Trait.OWN, Choices.SAVERS),
    /**
     * high altitude mode: the fans run faster for thin air (the stock General advanced page high_altitude_mode switch,
     * MoreRepository.setHighAltitudeMode: SystemManager setHighAltitudeMode / getHighAltitudeMode)
     */
    SETTINGS_HIGH_ALTITUDE("settings.high_altitude", FeatureKind.TOGGLE, R.string.lumen_m_high_altitude),
    /**
     * quiet mode: the vendor takes its quiet fan table and its light table for it (the stock General advanced page silent_mode
     * switch, MoreRepository.setSilentMode: SystemManager setSilentMode / getSilentMode)
     */
    SETTINGS_QUIET("settings.quiet", FeatureKind.TOGGLE, R.string.lumen_m_quiet, line(R.string.lumen_m_quiet_note)),
    /**
     * the stock General page serial port control (serial_port_control_state_diana): a USB
     * to RS-232 adapter drives the projector; the vendor service owns the port, the rows are its stock switches
     */
    SETTINGS_SERIAL("settings.serial", FeatureKind.PAGE, R.string.lumen_m_serial),
    /** serial_port_control.switch: SystemManager setConsoleEnable / getConsoleEnable */
    SERIAL_SWITCH("serial.switch", FeatureKind.TOGGLE, R.string.lumen_m_serial_switch),
    /** serial_port_control.id_group A..Z: SystemManager setConsoleID(group, number) / getConsoleID "group,number" */
    SERIAL_ID_GROUP("serial.id_group", FeatureKind.CHOICE, R.string.lumen_m_serial_id_group, Choices.AS_WRITTEN),
    /** serial_port_control.id_number 0..20: the same call as the group */
    SERIAL_ID_NUMBER("serial.id_number", FeatureKind.CHOICE, R.string.lumen_m_serial_id_number, Choices.AS_WRITTEN),
    /** serial_port_control.response_group: SystemManager setConsoleGroupAckEnable / getConsoleGroupAckEnable */
    SERIAL_ACK_GROUP("serial.ack_group", FeatureKind.TOGGLE, R.string.lumen_m_serial_ack_group),
    /** serial_port_control.response_all: SystemManager setConsoleAllAckEnable / getConsoleAllAckEnable */
    SERIAL_ACK_ALL("serial.ack_all", FeatureKind.TOGGLE, R.string.lumen_m_serial_ack_all),
    /** serial_port_control.master_mode: SystemManager setConsoleSeriesHost / getConsoleSeriesHost */
    SERIAL_MASTER("serial.master", FeatureKind.TOGGLE, R.string.lumen_m_serial_master),
    /**
     * the stock General row parental settings (parental_settings, data.backup.parental_settings: the stock launcher's parent
     * page): the shared parental controls of apps/core/lumen-parental, hosted by Lumen Home. A module screen
     */
    SETTINGS_PARENTAL("settings.parental", FeatureKind.SCREEN, R.string.lumen_m_parental, Trait.OWN_SCREEN, Trait.LOCAL_ONLY, Trait.WINDOW),
    /**
     * Screen casting, the same on every model: the casting screen of the AirPlay receiver
     * app (org.lumen.airplay, action org.lumen.cast.SCREEN) with AirPlay, Miracast and DLNA. A module screen
     */
    SETTINGS_CASTING("settings.casting", FeatureKind.SCREEN, R.string.lumen_m_casting, Trait.OWN_SCREEN),
    /**
     * lens memory: stored zoom and lens shift positions to go back to, save, rename and delete (the stock
     * lens_memory list)
     */
    ZOOM_MEMORY("zoom.memory", FeatureKind.SCREEN, R.string.lumen_m_lens_memory),
    /** how the remote focuses (the stock remote_focus_img_guide row: a picture and one sentence, nothing to set) */
    FOCUS_GUIDE("focus.guide", FeatureKind.INFO, R.string.lumen_m_focus_guide, Trait.OWN),
    /**
     * the focus rows of the Image correction page (mirroring the keystone rows): auto focus
     * now and manual focus on the page itself, smart auto focus and the remote picture on this sub page of the profile
     */
    FOCUS_SETTINGS("focus.settings", FeatureKind.PAGE, R.string.lumen_m_focus_settings, Trait.OWN),
    /**
     * the stock picture settings page (newsettings image_mode_setting, Professional settings): a page whose rows and
     * groups the profile gives (sections.picture, a {"page": ..., "groups": ...} row), on the models whose stock has it
     */
    PICTURE_SETTINGS("picture.settings", FeatureKind.PAGE, R.string.lumen_m_picture_settings, Trait.PRO_PAGE),
    /**
     * the stock General page Advanced settings (newsettings more_setting): the power on and off page
     * and the model's own system switches (high altitude), a page of the menu's own rows on every model
     */
    SETTINGS_ADVANCED("settings.advanced", FeatureKind.PAGE, R.string.lumen_m_advanced, Trait.OWN),
    /**
     * the stock Advanced settings page Power on and off (boot_and_power_off_settings): what opens at power-on, the
     * power-on melody and power on with mains, in the stock order; a page of the menu's own rows on every model
     */
    SETTINGS_POWER_ON_OFF("settings.power_on_off", FeatureKind.PAGE, R.string.lumen_m_power_on_off, Trait.OWN),
    /**
     * how strong the dynamic black is where the stock has it in one row of steps (image_mode_set_dynamic_state: off, low, medium, high), shown
     * only while {@link #PICTURE_DYNAMIC_BLACK}, its Off, is on; options in the profile
     */
    PICTURE_DYNAMIC_BLACK_LEVEL("picture.dynamic_black_level", FeatureKind.CHOICE, R.string.lumen_m_db_level, Choices.LEVELS, icon(R.drawable.lumen_qpd_ic_black)),
    /**
     * dynamic black level tuning (stock image_mode_vibrant_correct, right under the dynamic black switch and shown only
     * while it is on): a two-way slider, min and max in the profile (stock -40..40, 0 in the middle)
     */
    PICTURE_BLACK_TUNING("picture.black_tuning", FeatureKind.SLIDER, R.string.lumen_m_black_tuning, icon(R.drawable.lumen_qpd_ic_black)),
    /** light, dark or by the time of day, the same for Lumen Home, Setup and the menus (lumen-ui LumenTheme); a module setting of every model */
    THEME("theme", FeatureKind.CHOICE, R.string.lumen_qpd_theme, Trait.OWN, Choices.THEMES, icon(R.drawable.lumen_qpd_ic_theme_light)),
    /** which side of the screen the menu sits on (General, MenuLook: left / right), a module setting of every model */
    SETTINGS_MENU_SIDE("settings.menu_side", FeatureKind.CHOICE, R.string.lumen_m_menu_side, Trait.OWN, Choices.SIDES),
    /** the menu's size (General, MenuLook: normal / compact, more rows on a page), a module setting of every model */
    SETTINGS_MENU_DENSITY("settings.menu_density", FeatureKind.CHOICE, R.string.lumen_m_menu_density, Trait.OWN, Choices.DENSITIES),
    /** whether LEFT and RIGHT change the value of a row at once or only after OK (General, MenuLook: at_once / after_ok), a module setting of every model */
    SETTINGS_MENU_ARROWS("settings.menu_arrows", FeatureKind.CHOICE, R.string.lumen_m_menu_arrows, Trait.OWN, Choices.ARROWS),
    /**
     * "Animation speed" (General): Android's three animation scales as one
     * choice, normal / fast / off (lumen-system AnimationSpeed); a module setting of every model.
     */
    SETTINGS_ANIM_SPEED("settings.anim_speed", FeatureKind.CHOICE, R.string.lumen_m_anim_speed, Trait.OWN, Choices.ANIMATIONS),
    /**
     * "No contact with Lumen servers" (General, Help): one switch that stops every
     * call to Lumen's servers (statistics, problem reports, the Store, update checks, the catalogs), off by default;
     * lumen-privacy NoContact, Settings.Global lumen_no_contact. A module setting of every model.
     */
    SETTINGS_NO_CONTACT("settings.no_contact", FeatureKind.TOGGLE, R.string.lumen_m_no_contact, Trait.OWN),
    /**
     * what a short press of the remote power key does (General, PowerKeyChoice: power_menu / sleep, the hold does the
     * other one; the profile's keys.power_short is the default), a module setting of every model whose app has the key
     */
    SETTINGS_POWER_KEY("settings.power_key", FeatureKind.CHOICE, R.string.lumen_m_power_key_short, Trait.OWN, Choices.POWER_KEY),
    /**
     * what a short press of the remote's settings button opens (General, GearKeyChoice: quick_menu / picture, the hold
     * keeps its own action; the profile's keys.gear_short is the default), a module setting of every model
     */
    SETTINGS_GEAR_KEY("settings.gear_key", FeatureKind.CHOICE, R.string.lumen_m_gear_key_short, Trait.OWN, Choices.GEAR_KEY),
    /** Android's language page (General, Language and time; the value is the system language), every model */
    SETTINGS_LANGUAGE("settings.language", FeatureKind.SCREEN, R.string.lumen_m_language, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** Android's date and time page (General, Language and time; the value says automatic or manual), every model */
    SETTINGS_DATE_TIME("settings.date_time", FeatureKind.SCREEN, R.string.lumen_m_date_time, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** Android's storage page (General, Storage and updates; the value is the free space), every model */
    SETTINGS_STORAGE("settings.storage", FeatureKind.SCREEN, R.string.lumen_m_storage, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** the system update screen (Lumen updater, Storage and updates; the value is the Lumen OS version) */
    SETTINGS_UPDATE("settings.update", FeatureKind.SCREEN, R.string.lumen_m_update, Trait.OWN_SCREEN, Trait.LOCAL_ONLY, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** Android's about page (General, Storage and updates; the value is the model name), every model */
    SETTINGS_ABOUT("settings.about", FeatureKind.SCREEN, R.string.lumen_m_about, Trait.OWN_SCREEN, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /** ADB over network (For developers, System): the switch of Android's developer options, port 5555 */
    DEV_NETWORK_ADB("dev.network_adb", FeatureKind.TOGGLE, R.string.lumen_m_network_adb, Trait.OWN, Trait.LOCAL_ONLY),
    /** Android's developer options page (For developers, System), every model */
    DEV_ANDROID("dev.android", FeatureKind.SCREEN, R.string.lumen_m_android_dev, Trait.OWN_SCREEN, Trait.LOCAL_ONLY, Trait.CLOSE_FIRST, Trait.SETUP_GATED),
    /**
     * The picture settings of every input (an option, off = stock): stock keeps every
     * picture value per input, picture mode and signal type ({@link InputCopy}). A page of the menu's own rows.
     */
    PICTURE_INPUTS("picture.inputs", FeatureKind.PAGE, R.string.lumen_m_inputs, Trait.OWN),
    /** Same settings on all inputs: a change of a picture value goes to every input (off = stock, {@link InputCopy}). */
    PICTURE_INPUTS_SAME("picture.inputs.same", FeatureKind.TOGGLE, R.string.lumen_m_inputs_same, Trait.OWN),
    /** Copy the values of this picture mode and signal type to every other input, with a question and an undo. */
    PICTURE_INPUTS_COPY("picture.inputs.copy", FeatureKind.ACTION, R.string.lumen_m_inputs_copy, Trait.OWN),
    /** Undo the last copy: every input gets back the values it had before it (shown only while there is one). */
    PICTURE_INPUTS_UNDO("picture.inputs.undo", FeatureKind.ACTION, R.string.lumen_m_inputs_undo, Trait.OWN),
    /**
     * Copy into Game: the values of this picture mode and signal type go into the vendor's game picture of every input
     * (the rows that add delay and the dynamic black left out), with a question and the same undo; where the adapter
     * names the game picture while the game mode runs ({@link PictureNow#GAME}, the platform's menu layer).
     */
    PICTURE_INPUTS_GAME("picture.inputs.game", FeatureKind.ACTION, R.string.lumen_m_inputs_game, Trait.OWN),
    /** the original frame rate, a switch of the professional settings: the picture without added frames */
    PICTURE_NATIVE_FPS("picture.native_fps", FeatureKind.TOGGLE, R.string.lumen_m_memc_original, icon(R.drawable.lumen_qpd_ic_memc)),
    /** HDR by the content, or never (a stock HDR switch) */
    PICTURE_HDR_AUTO("picture.hdr_auto", FeatureKind.TOGGLE, R.string.lumen_m_hdr_auto, icon(R.drawable.lumen_qpd_ic_hdr)),
    /** the picture style of the Custom picture mode; options */
    PICTURE_STYLE("picture.style", FeatureKind.CHOICE, R.string.lumen_m_picture_style, Choices.STYLES),
    /** the light of one colour in the picture style Custom; min, max */
    PICTURE_LIGHT_RED("picture.light.red", FeatureKind.SLIDER, R.string.lumen_m_red),
    PICTURE_LIGHT_GREEN("picture.light.green", FeatureKind.SLIDER, R.string.lumen_m_green),
    PICTURE_LIGHT_BLUE("picture.light.blue", FeatureKind.SLIDER, R.string.lumen_m_blue),
    /** the three of them back to the light of the lamp */
    PICTURE_LIGHT_RESET("picture.light.reset", FeatureKind.ACTION, R.string.lumen_m_light_reset),
    /** the brightness slider of {@link #PICTURE_PQ} */
    PQ_BRIGHTNESS(PICTURE_PQ, "brightness", R.string.lumen_m_panel_pq_brightness, tile(R.string.lumen_qe_pq_brightness), icon(R.drawable.lumen_ic_brightness)),
    /** the contrast slider of {@link #PICTURE_PQ} */
    PQ_CONTRAST(PICTURE_PQ, "contrast", R.string.lumen_m_panel_pq_contrast, icon(R.drawable.lumen_ic_contrast)),
    /** the saturation slider of {@link #PICTURE_PQ} */
    PQ_SATURATION(PICTURE_PQ, "saturation", R.string.lumen_m_panel_pq_saturation, icon(R.drawable.lumen_ic_palette)),
    /** the sharpness slider of {@link #PICTURE_PQ} */
    PQ_SHARPNESS(PICTURE_PQ, "sharpness", R.string.lumen_m_panel_pq_sharpness, icon(R.drawable.lumen_ic_sharpness));

    /** The id text of the profile and of the menu state. */
    public final String id;
    public final FeatureKind kind;
    /** {@link #PICTURE_PQ} for a picture slider, else null. */
    public final FeatureId parent;
    /** The slider item of a picture slider ("contrast"), else null. */
    public final String item;
    /** The name on its row and on its page, a string resource; 0 for one that is only a tile, and for the four picture sliders together. */
    public final int title;
    /** The name on a tile of the card. */
    public final int tile;
    /** The picture on a tile, a drawable; 0: that of its page or section. */
    public final int icon;
    /** The line of text under its row, 0: none. */
    public final int line;
    /** The words of its options. Which of them a model has stands in its profile. */
    public final Choices choices;

    private final Set<Trait> traits = EnumSet.noneOf(Trait.class);

    FeatureId(String id, FeatureKind kind, int title, Fact... facts) { this(null, null, id, kind, title, facts); }

    FeatureId(String id, FeatureKind kind, Fact... facts) { this(null, null, id, kind, 0, facts); }

    FeatureId(FeatureId parent, String item, int title, Fact... facts) { this(parent, item, parent.id + "." + item, FeatureKind.SLIDER, title, facts); }

    FeatureId(FeatureId parent, String item, String id, FeatureKind kind, int title, Fact... facts) {
        int tile = title, icon = 0, line = 0;
        Choices choices = Choices.NONE;
        for (Fact fact : facts) {
            if (fact instanceof Trait its) traits.add(its);
            else if (fact instanceof Choices its) choices = its;
            else if (fact instanceof Fact.Tile its) tile = its.text();
            else if (fact instanceof Fact.Icon its) icon = its.drawable();
            else if (fact instanceof Fact.Line its) line = its.text();
        }
        this.parent = parent;
        this.item = item;
        this.id = id;
        this.kind = kind;
        this.title = title;
        this.tile = tile;
        this.icon = icon;
        this.line = line;
        this.choices = choices;
    }

    private static final Map<String, FeatureId> BY_ID = Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(f -> f.id, f -> f));
    /** Names of professional settings rows that remote keys were saved with before the rows had ids, and those of a page older than that. */
    private static final Map<String, FeatureId> OLD_KEYS = Map.ofEntries(
            entry("white_balance", PICTURE_WB), entry("color_space", PICTURE_GAMUT), entry("color_opt", PICTURE_COLOR_OPT),
            entry("color_correction", PICTURE_CC), entry("gamma", PICTURE_GAMMA), entry("gamma_value", PICTURE_GAMMA_INDEX),
            entry("hdr_mapping", PICTURE_HDR_MAPPING), entry("local_contrast", PICTURE_LOCAL_CONTRAST),
            entry("dynamic_contrast", PICTURE_DYNAMIC_CONTRAST), entry("dynamic_black", PICTURE_DYNAMIC_BLACK),
            entry("native_fps", PICTURE_NATIVE_FPS), entry("noise", PICTURE_NOISE), entry("hdr", PICTURE_HDR_AUTO), entry("style", PICTURE_STYLE),
            entry("light_red", PICTURE_LIGHT_RED), entry("light_green", PICTURE_LIGHT_GREEN), entry("light_blue", PICTURE_LIGHT_BLUE),
            entry("red_gain", PICTURE_WB2_RED_GAIN), entry("green_gain", PICTURE_WB2_GREEN_GAIN), entry("blue_gain", PICTURE_WB2_BLUE_GAIN),
            entry("red_offset", PICTURE_WB2_RED_OFFSET), entry("green_offset", PICTURE_WB2_GREEN_OFFSET),
            entry("blue_offset", PICTURE_WB2_BLUE_OFFSET));
    /** That older page called its gamma values by the name of the curve. */
    private static final String GAMMA_VALUES = "gamma";

    public boolean is(Trait t) { return traits.contains(t); }

    /** The ids with this trait, in the order of this list. */
    public static List<FeatureId> with(Trait t) {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : values()) if (f.is(t)) out.add(f);
        return out;
    }

    /** The app or the menu handles it itself, the device adapter has no part in it. */
    public boolean own() { return is(Trait.OWN) || is(Trait.OWN_SCREEN) || is(Trait.MODULE); }

    /**
     * The rows that {@code key} may mean, the likeliest first: a remote key and the place of a Store module's row name a feature by
     * its id, or a row of the professional settings by the name that it had before it was a feature ({@code dynamic_black}, or
     * {@code picture.hdr} for the HDR row of others). A model has one of them or none.
     */
    public static List<FeatureId> ofKey(String key) {
        Set<FeatureId> out = new LinkedHashSet<>();
        if (of(key) != null) out.add(of(key));
        String old = key == null ? "" : key.startsWith("picture.") ? key.substring("picture.".length()) : key;
        if (OLD_KEYS.containsKey(old)) out.add(OLD_KEYS.get(old));
        if (GAMMA_VALUES.equals(old)) out.add(PICTURE_GAMMA_INDEX);
        return new ArrayList<>(out);
    }

    /** The id with this text (a catalogue id or a picture slider), or null. */
    public static FeatureId of(String id) { return id == null ? null : BY_ID.get(id); }

    /** The catalogue id a profile may name, or null (a picture slider is not one). */
    public static FeatureId known(String id) {
        FeatureId f = of(id);
        return f == null || f.parent != null ? null : f;
    }

    /** The picture slider of {@code item} ("contrast"), or null. */
    public static FeatureId pq(String item) { return item == null ? null : of(PICTURE_PQ.id + "." + item); }

    /**
     * The profile row of this id: {@link #PICTURE_PQ} for a picture slider, else the id itself. A profile, an adapter's
     * {@link ProjectorFeatures#implemented()} and the stock page rules name rows; the sliders of a row cross the
     * interface as ids of their own.
     */
    public FeatureId row() { return parent != null ? parent : this; }

    @Override public String toString() { return id; }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.DolbyMode;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameSteps;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The stock of the HIDL gmpf projectors (Z9X, RS 20, T10) in the common menu: its refusals before a press, in the order of
 * its handlers (SettingMutexManager, common.json; {@link PanelRules}), and its questions. Plain Java.
 */
final class HidlStock implements GmpfStock {
    static final HidlStock STOCK = new HidlStock();

    /** Every row that this family serves; which of them a model has is its menu. */
    private static final Set<FeatureId> FEATURES = Collections.unmodifiableSet(EnumSet.of(
            FeatureId.EYE, FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL,
            FeatureId.ZOOM, FeatureId.ZOOM_MEMORY, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_MOVE,
            FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_OBSTACLE, FeatureId.KEYSTONE_RESTORE,
            FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V,
            FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_SMART, FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_MODE,
            FeatureId.PICTURE_PQ, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_SUPER_RES, FeatureId.PICTURE_ULTRA120, FeatureId.PICTURE_AUTO_SWITCH, FeatureId.PICTURE_STYLE_FILTER,
            FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE, FeatureId.PICTURE_DV_SCREEN_GAIN, FeatureId.PICTURE_HDR,
            FeatureId.PICTURE_HDR_SCREEN_SIZE, FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_PRO, FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2,
            FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET,
            FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB11, FeatureId.PICTURE_WB11_LEVEL,
            FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN, FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_GAMUT,
            FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_CC, FeatureId.PICTURE_CC_COLOR, FeatureId.PICTURE_CC_HUE,
            FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, FeatureId.PICTURE_BLACK_TUNING, FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_NATIVE_FPS, FeatureId.PICTURE_NOISE,
            FeatureId.PICTURE_PRO_RESET, FeatureId.PICTURE_RESET,
            FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_3D, FeatureId.PICTURE_DBLE_OFF_3D,
            FeatureId.PICTURE_NATIVE_FPS_OFF_3D, FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT,
            FeatureId.SOUND_ENHANCEMENT, FeatureId.SOUND_MODE, FeatureId.SOUND_EQ, FeatureId.SOUND_LEVELING,
            FeatureId.SOUND_EARC, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT, FeatureId.INPUT,
            FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.MIRRORING,
            FeatureId.GAME_MODE, FeatureId.GAME_SPEED, FeatureId.GAME_ALLM, FeatureId.PROJECTION_MODE,
            FeatureId.PROJECTION_REAR, FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_CEC,
            FeatureId.LAMP_OFF, FeatureId.POWER_ON_AC,
            FeatureId.SETTINGS_DIAGNOSTICS,
            FeatureId.SETTINGS_TEMPERATURE, FeatureId.SETTINGS_HIGH_ALTITUDE,
            FeatureId.SETTINGS_SERIAL, FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP, FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP,
            FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER));

    private static final GmpfTables.Table SPEEDS = new GmpfTables.Table(FeatureId.GAME_SPEED,
            "basic", 0, "basic_hfr", 1, "top_speed", 3, "top_speed_hfr", 2);

    /** A press that does nothing: the value of the row was not read, the rows are only read again. */
    static final Note SILENT = Note.text(null, false);

    private HidlStock() {}

    @Override public Set<FeatureId> features() { return FEATURES; }

    @Override public GmpfTables.Table speeds() { return SPEEDS; }

    /** The game menu of the stock player (list Product_dapeng); 21:9 and 32:9 were never read on these projectors. */
    @Override public GameSteps gameSteps() {
        return new GameSteps(2).vrr().pictures().item(GameItem.DARK).item(GameItem.SUPER_RESOLUTION).sounds(192)
                .item(GameItem.ASPECT, new int[] {0, 1, 2, 4, 5, 6}, new int[] {1, 2})
                .proven(GameItem.SUPER_RESOLUTION, GameItem.ASPECT).allm().stateAgain();
    }

    @Override public boolean asksTopSpeed() { return true; }

    /** Picture mode 3.0: the basic and the professional page. */
    @Override public PictureSettingsRule.Layout picturePages() { return PictureSettingsRule.BASIC_AND_PRO; }

    @Override public String unlisted() { return ""; }

    @Override public String officeColorTemp() { return "panel_ct_3"; }

    @Override public boolean gameRowsByMode() { return true; }

    @Override public boolean tellsSound() { return true; }

    @Override public Note gamePage(Snapshot in) { return in == null ? null : note(PanelRules.gamePage(values(in)), true); }

    @Override public Note refusal(FeatureId f, String value, Snapshot in) {
        if (in == null || unread(f, in)) return needsValue(f) ? SILENT : null;
        switch (f) {
            case LAMP:
            case BOOST: return light(in);
            case PICTURE_MODE: return pictureMode(value, in);
            case PICTURE_COLOR_TEMP: return first(page(f, in), note(PanelRules.colorTemp(values(in)), true));
            case PICTURE_MEMC: return first(page(f, in), Boolean.TRUE.equals(in.nativeFps) ? Note.titled("pro_memc_blocked") : null);
            case PICTURE_ULTRA120: return first(page(f, in), "on".equals(value) ? ultra120(in) : null);
            case HDMI_EDID: return note(PanelRules.hdmiMode(values(in)), false);
            case PICTURE_ASPECT: return note(PanelRules.aspect(values(in), in.gamePicture()), false);
            case GAME_SPEED: return gamePage(in);
            case KEYSTONE_REALTIME:
            case KEYSTONE_ON_MOVE: return note(PanelRules.realtimeKeystone(values(in)), false);
            default: return page(f, in);
        }
    }

    /** Rows whose press asks its own value first. */
    private static boolean needsValue(FeatureId f) {
        switch (f) {
            case BOOST:
            case PICTURE_MODE:
            case PICTURE_COLOR_TEMP:
            case PICTURE_MEMC:
            case PICTURE_ASPECT:
            case SOUND_ENHANCEMENT:
            case SOUND_MODE:
            case GAME_SPEED:
            case GAME_ALLM: return true;
            default: return false;
        }
    }

    private static boolean unread(FeatureId f, Snapshot in) {
        switch (f) {
            case BOOST: return in.boost == null;
            case PICTURE_MODE: return in.pictureMode == null;
            case PICTURE_COLOR_TEMP: return in.lumensMode == null;
            case PICTURE_MEMC: return in.memc == null;
            case PICTURE_ASPECT: return in.aspect == null;
            case SOUND_ENHANCEMENT: return in.soundProcess == null;
            case SOUND_MODE: return in.soundEffect == null;
            case GAME_SPEED: return in.gameOption == null;
            case GAME_ALLM: return in.allm == null;
            default: return false;
        }
    }

    /** A film in Dolby Vision closes the picture modes. Where the model has two for it, the list stays open for these ({@code value} null: the list itself). */
    private static Note pictureMode(String value, Snapshot in) {
        RefusalReason why = PanelRules.pictureMode(values(in), in.gamePicture());
        boolean itsOwn = in.picture.kind == PictureNow.Kind.DOLBY && (value == null || DolbyMode.mode(value) >= 0);
        return why == RefusalReason.DOLBY_VISION && itsOwn ? null : note(why, true);
    }

    private Note page(FeatureId f, Snapshot in) { return GmpfRules.page(this, f, in); }

    private static Note first(Note a, Note b) { return a != null ? a : b; }

    /** No change of the light in 3D or while a picture mode holds the light (common.json dlpLumensLevel). */
    private static Note light(Snapshot in) {
        if (!Lamp3d.blocks(in.format3d, in.to2d) && !Lamp3d.modeLocks(in.lumensMode)) return null;
        switch (PanelRules.brightness(values(in))) {
            case PanelRules.LAMP_3D:
            case PanelRules.LAMP_FREE: return Note.titledBy("panel_lamp", "panel_boost_3d");
            case 0: return Note.titledBy("panel_lamp", "panel_lamp_mode_locked", "@rules_custom");
            case 1: return Note.titledBy("panel_lamp", "panel_lamp_mode_locked", "@lumen_m_panel_pm_office");
            default: return Note.titledBy("panel_lamp", "panel_lamp_mode_locked", "@panel_pm_performance");
        }
    }

    /** 120 Hz goes with a slow HDMI signal or with none at all, never with the original frame rate or 3D. */
    private static Note ultra120(Snapshot in) {
        Note n = note(PanelRules.ultra120On(values(in)), true);
        if (n != null || in.offHdmi() || in.slowerThan62Hz()) return n;
        return Note.titled(in.hdmiRate != null ? "panel_ultra120_refused" : "panel_ultra120_hdmi");
    }

    private static PanelRules.In values(Snapshot in) {
        return new PanelRules.In().pic(in.pictureMode).hdr(in.hdr).fmt(in.format3d).to2d(in.to2d).lumens(in.lumensMode).opt(in.gameOption)
                .game(in.gameHere()).nativeFps(in.nativeFps).u120(in.ultra120).hdmi(in.onHdmi()).fps(in.hdmiRate);
    }

    /** The note under the title of the row, null when the rule allows it. */
    static Note note(RefusalReason why, boolean turnOff3d) {
        String text = text(why, turnOff3d);
        return text == null ? null : Note.titled(text);
    }

    private static String text(RefusalReason why, boolean turnOff3d) {
        switch (why) {
            case GAME: return "blocked_game";
            case TOP_SPEED: return "rules_not_top_speed";
            case PERFORMANCE: return "rules_not_performance";
            case OFFICE: return "rules_not_office";
            case THREE_D: return turnOff3d ? "panel_boost_3d" : "panel_ultra120_3d";
            case BOOST: return "rules_not_boost";
            case NATIVE_FPS: return "rules_not_native_fps";
            case ULTRA_120: return "rules_not_ultra120";
            case DOLBY_VISION: return "rules_dv_active";
            case HDR: return "rules_not_hdr";
            case NO_VIDEO: return "panel_3d_need_video";
            case HIGH_FRAME_RATE: return "rules_not_hfr";
            case CLOSE_HFR: return "rules_close_hfr";
            case NOT_HDMI: return "panel_game_hdmi_only";
            default: return null;
        }
    }

    @Override public Confirm question(FeatureId f, String value) {
        switch (f) {
            case EYE:
                boolean on = "on".equals(value);
                return new Confirm("panel_eye", on ? "panel_eye_on_msg" : "panel_eye_off_msg", on ? "panel_turn_on" : "panel_turn_off");
            case PICTURE_MODE:
                return "performance".equals(value) ? new Confirm("panel_pm_performance", "panel_pm_performance_msg", "panel_switch") : null;
            case PICTURE_ULTRA120:
                return "on".equals(value) ? new Confirm("panel_ultra120", "panel_ultra120_msg", "panel_switch") : null;
            case PICTURE_RESET:
                return new Confirm("panel_picture_reset", "panel_picture_reset_msg", "panel_reset");
            case PICTURE_PRO_RESET:
                return PictureSettingsRule.resetQuestion(f);
            case PICTURE_RESET_ALL:
                return new Confirm("picture_reset_all", "picture_reset_all_msg", "panel_reset");
            default:
                return null;
        }
    }
}

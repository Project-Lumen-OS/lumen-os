// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameSteps;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The stock of the AIDL gmpf projectors (Z9X HB, Z6X Pro Flagship, Z6X 5th generation) in the common menu: which rows and items of the game menu a
 * unit has by the feature table of its stock (hal/AidlFeatures), and its refusals and questions. Plain Java.
 */
final class AidlStock implements GmpfStock {
    /**
     * A row and the switch of the feature table that must be on for it, null for a row that every model of the line has. A
     * model or a file that the table does not know has no Boost and no colour temperature.
     */
    static final Object[][] GATES = {
            {FeatureId.EYE, "EYE_PROTECTION"},
            {FeatureId.KEYSTONE_AK_NOW, "AUTO_KEYSTONE"},
            {FeatureId.KEYSTONE_FIT_NOW, "CURTAIN_FIT"},
            {FeatureId.KEYSTONE_MANUAL, "MANUAL_KEYSTONE"},
            {FeatureId.ZOOM, "OPTICAL_ZOOM"},
            {FeatureId.KEYSTONE_ROTATION, "ROTATION"},
            {FeatureId.KEYSTONE_ON_POWER, "MOVE_AK"},
            {FeatureId.KEYSTONE_ON_MOVE, "MOVE_AK"},
            {FeatureId.KEYSTONE_REALTIME, "MOVE_AK"},
            {FeatureId.KEYSTONE_CURTAIN, "CURTAIN_FIT"},
            {FeatureId.KEYSTONE_OBSTACLE, "OBSTACLE_AVOID"},
            {FeatureId.KEYSTONE_RESTORE, "KEYSTONE_RESET"},
            {FeatureId.FOCUS_AF_NOW, null},
            {FeatureId.FOCUS_MANUAL, "MANUAL_FOCUS"},
            {FeatureId.FOCUS_SMART, null},
            {FeatureId.LAMP, "LIGHT_LEVEL"},
            {FeatureId.LAMP_ECO, null},
            {FeatureId.BOOST, "BOOST"},
            {FeatureId.LAMP_OFF, null},
            {FeatureId.PICTURE_MODE, "PICTURE"},
            {FeatureId.PICTURE_PQ, "PICTURE"},
            {FeatureId.PICTURE_COLOR_TEMP, "COLOR_TEMP"},
            {FeatureId.PICTURE_MEMC, "PICTURE"},
            {FeatureId.PICTURE_AUTO_SWITCH, "PICTURE"},
            {FeatureId.PICTURE_PRO, "PICTURE"},
            {FeatureId.PICTURE_WB, "PICTURE"},
            {FeatureId.PICTURE_WB2, "PICTURE"},
            {FeatureId.PICTURE_WB2_RED_GAIN, "PICTURE"},
            {FeatureId.PICTURE_WB2_GREEN_GAIN, "PICTURE"},
            {FeatureId.PICTURE_WB2_BLUE_GAIN, "PICTURE"},
            {FeatureId.PICTURE_WB2_RED_OFFSET, "PICTURE"},
            {FeatureId.PICTURE_WB2_GREEN_OFFSET, "PICTURE"},
            {FeatureId.PICTURE_WB2_BLUE_OFFSET, "PICTURE"},
            {FeatureId.PICTURE_WB2_RESET, "PICTURE"},
            {FeatureId.PICTURE_WB11, "PICTURE"},
            {FeatureId.PICTURE_WB11_LEVEL, "PICTURE"},
            {FeatureId.PICTURE_WB11_RED, "PICTURE"},
            {FeatureId.PICTURE_WB11_GREEN, "PICTURE"},
            {FeatureId.PICTURE_WB11_BLUE, "PICTURE"},
            {FeatureId.PICTURE_WB11_RESET, "PICTURE"},
            {FeatureId.PICTURE_GAMUT, "COLOR_SPACE"},
            {FeatureId.PICTURE_COLOR_OPT, "PICTURE"},
            {FeatureId.PICTURE_CC, "PICTURE"},
            {FeatureId.PICTURE_CC_COLOR, "PICTURE"},
            {FeatureId.PICTURE_CC_HUE, "PICTURE"},
            {FeatureId.PICTURE_CC_SATURATION, "PICTURE"},
            {FeatureId.PICTURE_CC_LIGHTNESS, "PICTURE"},
            {FeatureId.PICTURE_CC_RESET, "PICTURE"},
            {FeatureId.PICTURE_GAMMA, "PICTURE"},
            {FeatureId.PICTURE_GAMMA_INDEX, "PICTURE"},
            {FeatureId.PICTURE_HDR_MAPPING, "PICTURE"},
            {FeatureId.PICTURE_LOCAL_CONTRAST, "PICTURE"},
            {FeatureId.PICTURE_DYNAMIC_CONTRAST, "PICTURE"},
            {FeatureId.PICTURE_DYNAMIC_BLACK, "DYNAMIC_BLACK"},
            {FeatureId.PICTURE_KEEP_CONTRAST, "PICTURE"},
            {FeatureId.PICTURE_NOISE, "PICTURE"},
            {FeatureId.PICTURE_PRO_RESET, "PICTURE"},
            {FeatureId.PICTURE_RESET, "PICTURE"},
            {FeatureId.PICTURE_CUSTOM_NEW, "CUSTOM_PICTURE_MODE"},
            {FeatureId.PICTURE_CUSTOM_BASE, "CUSTOM_PICTURE_MODE"},
            {FeatureId.PICTURE_CUSTOM_DELETE, "CUSTOM_PICTURE_MODE"},
            {FeatureId.PICTURE_RESET_ALL, "PICTURE"},
            {FeatureId.PICTURE_ANTI_RBE, "ANTI_RBE"},
            {FeatureId.HDMI_RANGE, "HDMI"},
            {FeatureId.HDMI_EDID, "HDMI"},
            {FeatureId.PICTURE_ASPECT, null},
            {FeatureId.SOUND_MODE, "SOUND_MODES"},
            {FeatureId.SOUND_EARC, "HDMI"},
            {FeatureId.SOUND_OUTPUT, null},
            {FeatureId.SOUND_FORMAT, null},
            {FeatureId.INPUT, null},
            {FeatureId.BLUETOOTH, null},
            {FeatureId.NETWORK, null},
            {FeatureId.MIRRORING, null},
            {FeatureId.GAME_MODE, "GAME_MODE"},
            {FeatureId.GAME_SPEED, "GAME_MODE"},
            {FeatureId.GAME_ALLM, "GAME_MODE"},
            {FeatureId.PROJECTION_MODE, null},
            {FeatureId.PROJECTION_REAR, null},
            {FeatureId.SETTINGS_SYSTEM, null},
            {FeatureId.EYE_ELDER_COLOR, "ELDER_COLOR"},
            {FeatureId.SETTINGS_TEMPERATURE, null},
            {FeatureId.SETTINGS_CEC, null},
            {FeatureId.POWER_ON_AC, null},
            {FeatureId.SETTINGS_DIAGNOSTICS, null},
    };

    /** The items of the game menu (menu.json game_menu.items) with their switch; this line has no super resolution and no game sound. */
    private static final String[][] GAME_ITEMS = {
            {"lat", "GAME_MODE"},
            {"vrr", "GAME_VRR"},
            {"hfr", "GAME_HFR"},
            {"pic", "GAME_PICTURE"},
            {"dark", "GAME_DARK_BOOST"},
            {"ar", "GAME_MODE"},
            {"aim", "GAME_CROSSHAIR"},
            {"fps", "GAME_FPS"},
    };

    /** The two that this stock sends. */
    private static final GmpfTables.Table SPEEDS = new GmpfTables.Table(FeatureId.GAME_SPEED, "basic_hfr", 1, "top_speed_hfr", 2);
    /** The two that the stock sends on a projector without the high frame rate. */
    private static final GmpfTables.Table SPEEDS_60 = new GmpfTables.Table(FeatureId.GAME_SPEED, "basic", 0, "top_speed", 3);

    private final Set<FeatureId> features;
    private final Predicate<String> on;

    /** {@code on}: a switch of the feature table by its name. */
    AidlStock(Predicate<String> on) {
        this.on = on;
        EnumSet<FeatureId> here = EnumSet.noneOf(FeatureId.class);
        for (Object[] g : GATES) if (g[1] == null || on.test((String) g[1])) here.add((FeatureId) g[0]);
        if (!here.contains(FeatureId.ZOOM) && on.test("DIGITAL_ZOOM")) here.add(FeatureId.ZOOM_DIGITAL);      // a lens without a motor
        features = Collections.unmodifiableSet(here);
    }

    @Override public Set<FeatureId> features() { return features; }

    /** The items of the game menu on this unit; none: it has no game menu. */
    Set<String> gameItems() {
        Set<String> out = new LinkedHashSet<>();
        if (on.test("GAME_MODE") && on.test("GAME_BAR")) for (String[] g : GAME_ITEMS) if (on.test(g[1])) out.add(g[0]);
        return Collections.unmodifiableSet(out);
    }

    /** The game menu of the stock player (list Product_dapengse, GameModeFactory). */
    @Override public GameSteps gameSteps() {
        GameSteps s = new GameSteps(2).item(GameItem.ASPECT, new int[] {0, 1, 2, 4, 5, 6}, new int[] {1, 2}).proven(GameItem.ASPECT)
                .allm().outputRate().vrrOffFirst().resends().ownValues();
        if (on.test("GAME_VRR")) s.vrr();
        if (on.test("GAME_PICTURE")) s.pictures();
        if (on.test("GAME_PICTURE") && on.test("GAME_DARK_BOOST")) s.item(GameItem.DARK);
        return s;
    }

    @Override public GmpfTables.Table speeds() { return on.test("GAME_HFR") ? SPEEDS : SPEEDS_60; }

    /** The other half of the vendor's levels, which old builds of Lumen have left, is shown as the same speed. */
    @Override public Integer speedShown(Integer option) {
        if (option == null || !GameState.isSpeed(option)) return option;
        return speeds().wire((GameState.topSpeed(option) ? "top_speed" : "basic") + (speeds() == SPEEDS ? "_hfr" : ""));
    }

    /** One page image_mode_setting. */
    @Override public PictureSettingsRule.Layout picturePages() { return PictureSettingsRule.ONE_PAGE; }

    @Override public String unlisted() { return null; }

    @Override public boolean hdrHides() { return true; }

    @Override public boolean hlgTakesPq() { return true; }

    /** The vendor refuses it in the AI picture modes. */
    @Override public boolean colorSpaceIn(Integer pictureMode) { return !ColorSpaceRule.aiMode(pictureMode); }

    @Override public boolean namesInput() { return true; }

    @Override public boolean resetsProfessional() { return true; }

    @Override public Note refusal(FeatureId f, String value, Snapshot in) {
        Note eco = in == null ? null : EcoQuestion.refusal(f, value, in.on(FeatureId.LAMP_ECO));
        return eco != null ? eco : GmpfRules.page(this, f, in);
    }

    @Override public Note gamePage(Snapshot in) { return in == null || in.onHdmi() ? null : Note.titled("panel_game_hdmi_only"); }

    /** The resets only: what else this stock asks is not known. */
    @Override public Confirm question(FeatureId f, String value) { return PictureSettingsRule.resetQuestion(f); }
}

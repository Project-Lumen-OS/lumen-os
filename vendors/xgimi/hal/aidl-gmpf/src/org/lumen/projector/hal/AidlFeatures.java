// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * AidlFeatures: the compile-time feature table of the Z9X HB.
 * HB-only file, no HAL access.
 *
 * Sources: the stock switches /mnt/vendor/xgimiconfig/<model>/feature/feature.xml (the model code of this unit, from
 * the core's UnitModel: one stock build serves G0118, G0130 and G0148, each with its own folder), the stock
 * settings tree settings_tree_product_dapengse.json and what the stock apps send. States:
 *   ON       present and proven: rows built.
 *   OFF      absent on the HB: rows never built, the HAL methods send nothing (NotOnHbException).
 *   PENDING  present on the HB but a value or a struct is not proven: rows not built until the check named in the
 *            table passes; then one line here changes to ON.
 * Lumen rule: never show a disabled row; fail toward hiding.
 *
 * At start init() reads the feature.xml of this unit's model once when it is readable and logs every key that
 * disagrees with the table; a key that says "off" where the table says ON or PENDING turns that feature OFF for the
 * process. On top of the file, MODEL_SENSITIVE lists the features whose stock rows differ between the HB model codes
 * and which the menu has as the G0130 (dapengse) tree has them, so
 * G0148 (dapengfhm: support_brightness_boost=0, support_custom_picture_mode=false, colour temperature list 16 / 17
 * instead of 0 / 16) hides them, and so does any model code this table does not know
 * or a feature.xml that cannot be read (fail toward hiding). Everything else keeps the table. Which model codes the
 * menu was checked against and what each hides is model data: devices/g0130/hal/model_features.tsv, shipped
 * as the asset MODEL_TABLE.
 */
package org.lumen.projector.hal;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.StockFeature;
import org.lumen.projector.GmpfFeatureList;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class AidlFeatures {
    private static final String TAG = "LumenFeatures";
    /** The model rows of the line (model code, the MODEL_SENSITIVE features it hides), an asset of the app. */
    static final String MODEL_TABLE = "lumen_hal/model_features.tsv";

    public enum State { ON, OFF, PENDING }

    /**
     * One feature: its state and, where the stock switches name it, the feature.xml key and the values that mean
     * "off" for that key (each key has its own meaning, e.g. support_screen_zoom 0 = supported).
     */
    public enum F {
        /** 3D modes. support_3D=0. */
        THREE_D(State.OFF, "support_3D", "0"),
        /** Dolby Vision picture modes: no DV in the tree (already parked on the Z9X). */
        DOLBY_VISION(State.OFF, null),
        /** Office picture mode: not in image_mode_4_state. */
        OFFICE_MODE(State.OFF, null),
        /** AI contrast: not in the HB tree. */
        AI_CONTRAST(State.OFF, null),
        /** Super resolution: not in the HB tree. */
        SUPER_RESOLUTION(State.OFF, null),
        /** Original frame rate: not in the HB tree. */
        NATIVE_FRAME_RATE(State.OFF, null),
        /** Ultra 120 Hz (Perfect 120): not in the HB tree. */
        ULTRA_120(State.OFF, null),
        /** Volume levelling: not in the HB tree. */
        VOLUME_BALANCE(State.OFF, null),
        /** Harman / DTS Virtual:X / DTS effect. support_dts_effect=false, support_dts_vx_effect=false. */
        SOUND_ENHANCEMENT(State.OFF, "support_dts_effect", "false"),
        /**
         * The auto keystone that the vendor starts by itself. After a move (MOTION 6 / 7): displacement_autoKeystone_v5 (stock ResetAkUtils, KeyStoneManager), on the tree of the
         * Z6X Pro keystone_non_inductive_real_time, the same call (KeyStoneViewModel -> KeyStoneRepository.setAccTriggerAK). At power-on: FACTORY 45 / 46.
         */
        MOVE_AK(State.ON, "support_kst_adjust_type", "0", "1", "3"),
        /** One-press auto keystone (FOCUS 27 autoKst): support_kst_adjust_type=2. */
        AUTO_KEYSTONE(State.ON, "support_kst_adjust_type", "0", "1", "3"),
        /**
         * Obstacle avoidance (FOCUS 33 / 34). G0130 feature.xml support_Adaptived_AK=5: stock SystemUI FeatureUtils
         * reads a value of "4" or more as the AK4 family (supportAk4), stock newsettings refuses the obstacle switch
         * only for "2" (KeyStoneRepository.setAutoAdjustAreaAdp, curtain only), and the dapengse settings tree shows
         * projection_area_self_adapt with no feature condition. ON with fit to screen:
         * fit ON also turns this ON, as the stock setAutoAdjustScreenAdp does.
         */
        OBSTACLE_AVOID(State.ON, "support_Adaptived_AK", "0"),
        /**
         * Fit to screen (curtain, FOCUS 35 / 36) and "Fit to screen now" (FOCUS 53
         * newAutoKst(11)). Stock G0130: the dapengse tree shows curtain_projection_self_adapt with no feature
         * condition, and SystemUI CurtainAdaptManager.autoKeystone sends newAutoKst(11).
         */
        CURTAIN_FIT(State.ON, "support_Adaptived_AK", "0"),
        /**
         * Manual keystone (16 read / 64 check / 15 apply). The read check
         * passed on a unit (81 points, r * 9 + c, corners TL [0][0] TR [0][1] BR [1][1] BL [1][0] inside the
         * panel, vendor full frame 0,0 / 3839,2159) and one corner moved one step and back with 64 + 15 (HW warp,
         * no setKstPrepare). 158 and setKstPrepare type 0 stay refused: the panel sends neither. Off: no corner is set. The read goes on, for Turbo asks for the full frame.
         */
        MANUAL_KEYSTONE(State.ON, null),
        /**
         * The corners of the keystone are counted on 3840 x 2160 (kstAdjust.ini of the G0130: a panel of the type 4K). Off: SurfaceFlinger bends the
         * picture (KstAdjustDeviceType 0, G0147 and G0113), and the corners are pixels of the interface, 1920 x 1080: stock GmTrapzoidUtils over GmDisplayManager.isSoftKeyStone.
         */
        KEYSTONE_4K(State.ON, null),
        /**
         * The steps behind the last one of the lens, DISPLAY 96 over the digital range of 97: zoom_and_move in the trees of the G0130, the G0147 and the G0113, stock
         * newsettings ZoomStateView and KeyStoneManager.setScreenResolutions (from the step just read, one up or down), inside the
         * session of OPTICAL_ZOOM. support_screen_zoom=0 (0 = supported). No motor moves. The G0147 and the G0113 have no zoom motor (support_optical_zoom=false): there
         * the whole dial is digital, in the same session.
         */
        DIGITAL_ZOOM(State.ON, "support_screen_zoom", "1"),
        /** Shift of the picture (translationKst): the stock moves no picture on its zoom page; 158, setKstPrepare type 0 and a check on a unit are open. */
        ZOOM_SHIFT(State.PENDING, "support_screen_zoom", "1"),
        /**
         * Picture rotation (SYSTEM 142 / 134 in a session of 147 and MOTION 15): picture_screen_rotation on every tree of the line, stock
         * newsettings RotateWind. An answer to 142 that is no range of angles opens nothing. Not sent, as with the four corners: 185 type 0
         * and DISPLAY 56.
         */
        ROTATION(State.ON, null),
        /**
         * Optical zoom: support_optical_zoom=true, zoom.ini ZoomControlEn=1. With DISPLAY 185
         * setKstPrepare(enter, 2), 93 / 94, 97 / 98, 95 (+-1
         * from the last 98, inside the last 97 range) and 63 zoomControl(5, 10) only; stock newsettings ZoomStateView.
         */
        OPTICAL_ZOOM(State.ON, "support_optical_zoom", "false"),
        /**
         * Keystone reset (the only way back after "Fit to screen"): the stock HB V3DisplayManager.setIChipReset
         * sequence, DISPLAY 38(0), 84, 85(0, 0) only when 84 returned 6, plus 63(5, 10) with OPTICAL_ZOOM.
         */
        KEYSTONE_RESET(State.ON, null),
        /** Manual focus: the stock HB sends 17 / 0 / 1 / 2 as the Z9X (15 is the Hall calibration). */
        MANUAL_FOCUS(State.ON, null),
        /** Picture modes, MEMC, basic picture, gamma, WB 2 / 11 point, HSY, dynamic contrast, local
         *  contrast, noise reduction, HDR tone mapping, reset: tree image_*. */
        PICTURE(State.ON, null),
        /** Dynamic black: image_dynamic_black_bit_enhancement on dapengse, dapenghm and dapengfhm; mengqinpro (G0147) and falcon (G0113) have no such node. */
        DYNAMIC_BLACK(State.ON, null),
        /**
         * Colour temperature: image_mode_4_color_temp_dapengse, lumens mode 0 Standard / 16 Movie (picture.json map;
         * BrightnessViewModel.java:1655-1660, BrightnessRepository.choiceLedMode).
         */
        COLOR_TEMP(State.ON, null),
        /**
         * The level of the light as a setting: brightness_adjustment on dapengse, dapengfhm and mengqinpro. The falcon tree (G0113) has no such node. Its vendor has the levels all
         * the same, one for each picture mode, and what a change does to them is unread. So nobody changes one here: not the menu, not the screensaver and not the sleep
         * timer, and there is no runtime 3D, which leaves a level behind that has to be given back.
         */
        LIGHT_LEVEL(State.ON, null),
        /**
         * The color space as a setting (DISPLAY 102 / 103): picture_gamut_athenaultra on dapengse, dapenghm and dapengfhm, picture_gamut_diana on mengqinpro. The falcon tree (G0113) has no
         * such node. Its vendor keeps one for each picture mode all the same, in the store that it shares with the stock, whose menu could not take a change back. So
         * nobody changes it here: not the menu, and no module over Lumen Core.
         */
        COLOR_SPACE(State.ON, null),
        /** Brightness levels and Boost: support_brightness_boost=2 (G0130). G0148 has 0: no Boost on its stock. */
        BOOST(State.ON, "support_brightness_boost", "0"),
        /**
         * User picture modes (stock image_mode_custom_base_dapengse, CustomizeDataManager; TV 195 / 196 / 197 / 198):
         * the G0130 newsettings lists them with no feature switch; G0148 stock has support_custom_picture_mode=false
         * and shows no "Custom" entry (MODEL_SENSITIVE).
         */
        CUSTOM_PICTURE_MODE(State.ON, "support_custom_picture_mode", "false"),
        /** Senior colour: more_elderly_color_enhancement on dapengse and dapengfhm, feature.xml support_elder_color (true on both). */
        ELDER_COLOR(State.ON, "support_elder_color", "false"),
        /** Rainbow reduction: picture_anti_rbe only in the G0148 tree (dapengfhm), DisplayManager 203 / 205; model data. */
        ANTI_RBE(State.ON, null),
        /** Sound modes: HB SoundEnum values equal the Z9X ones. */
        SOUND_MODES(State.ON, null),
        /**
         * The 3.5 mm headphone / line output as a sound output row, for HDMI sound on a soundbar
         * or headphones on the jack. Stock GimiAudioService.getSupportWiredHeadphone: listed unless the feature
         * support_wired_headphone is "false" (absent in the G0130 file); the HB kernel reports no plug, so the row is
         * always there and its output is kept connected (lumen-audio OutputRoles).
         */
        WIRED_HEADPHONE(State.ON, "support_wired_headphone", "false"),
        /** eARC, HDMI range, EDID: voice_earc_*, signal_*. */
        HDMI(State.ON, null),
        /**
         * Eye protection (stock "eye radiation protection": newsettings MoreRepository.setHumanDetectOnOff -> DISPLAY 61;
         * focusEvent 500 / 601 -> SystemUI HumanDetectManager -> com.xgimi.config EyeProjectionService: the mask, BACK =
         * 66(true), gear = 66(true) + 61(false); the vendor dims the light itself, 66(false) is only in a debug activity).
         * The same flow as the Z9X EyeGuard; the image runs the NUI fifo reader (lumen_nui_fifo.rc,
         * sys.lumen.nui_fifo=ready), and EyeGuard still sends nothing while it is not ready. The vendor watchdog (99 / 100
         * uiHeartBeatSet("NativeUIWatch", 1|0, 1500) and uiHeartBeatDo every 1 s) stays refused.
         */
        EYE_PROTECTION(State.ON, "support_eye_protect_brightness_mode", "false"),
        /**
         * Game mode: display_gamemode_version=3, support_hfr=true. The stock HB wires (newsettings
         * PictureViewModel, gmuiapi DisplayManager) are the Z9X ones; stock sends option 1 (standard) and 2 (top speed).
         */
        GAME_MODE(State.ON, "display_gamemode_version", "0"),
        /**
         * Game bar (stock analysis): gear long press on HDMI while the game mode runs (148 state 0), the stock
         * xhplayer GameMenuActivity with the Product_dapengse list. The items below are its rows; the bar is built
         * only with GAME_MODE ON.
         */
        GAME_BAR(State.ON, "display_gamemode_version", "0"),
        /**
         * The speeds 1 and 2, which let the input bring a high frame rate: support_hfr=true (G0130). Without the key the stock sends 0 and 3 alone
         * (PictureViewModel.switchGameModeSpeed), so on the G0147 and the G0113, whose panels have 60 Hz.
         */
        GAME_HFR(State.ON, "support_hfr", "false"),
        /** VRR (TV 145 / 146 per input), on only in top speed (support_vrr_only_at_top_speed=true) and 16:9. */
        GAME_VRR(State.ON, null),
        /** Game picture (TV 147 / 148): Standard, FPS, RPG, RTS, Sports. */
        GAME_PICTURE(State.ON, null),
        /** Dark enhance (TV 149 / 150, per game picture and input): not in the game menu of falcon (G0113). */
        GAME_DARK_BOOST(State.ON, null),
        /** HDR settings (TV 174 / 175 tone mapping, 191 / 192 HGiG), only while HDR10 plays. hgig_mode=1. */
        GAME_HDR(State.ON, "hgig_mode", "0"),
        /** FPS overlay (DISPLAY 179 with VRR on, else the TV 38 frame rate). */
        GAME_FPS(State.ON, null),
        /** Screen shift (TV 41 / 151 / 171) in 21:9 and 32:9: the stDisplayArea layout is not read yet. */
        GAME_SCREEN_SHIFT(State.PENDING, null),
        /** Virtual crosshair (an overlay of our own, no HAL): not built yet. */
        GAME_CROSSHAIR(State.PENDING, null),
        /** AMD FreeSync Premium (TV 172 / 173): stock shows it only with support_amd_free_sync_premium=true; G0130 has no key. */
        GAME_FREESYNC(State.OFF, null),
        /** Menu theme: the bar's own vendor skins (Switch, PlayStation, Xbox, Mecha); nothing to copy. */
        GAME_MENU_THEME(State.OFF, null),
        /**
         * The motion reads FOCUS 46 getTofDistance and MOTION 2 getMotionDetection (allowed.tsv): PENDING until both
         * answer plausibly on the device (ToF against a tape, the tilt sign on a ceiling and a desk).
         */
        MOTION(State.PENDING, null);

        final State table;
        final String key;
        final String[] offValues;
        volatile boolean offByFile;
        volatile boolean offByModel;

        F(State table, String key, String... offValues) {
            this.table = table;
            this.key = key;
            this.offValues = offValues;
        }
    }

    /**
     * The features whose stock rows differ between the HB model codes and which the menu has as the G0130 tree has them:
     * Boost (G0148 support_brightness_boost=0), user picture modes (G0148
     * support_custom_picture_mode=false) and the colour temperature list (dapengse 0 Standard / 16 Movie,
     * dapengfhm 16 Movie / 17 Balance: Lumen's 0 is not in the G0148 list, and the vendor stores it).
     */
    static final F[] MODEL_SENSITIVE = {F.BOOST, F.CUSTOM_PICTURE_MODE, F.COLOR_TEMP, F.ANTI_RBE, F.DYNAMIC_BLACK};
    /**
     * What a row may switch off besides: the hardware of a model, which its own row alone says. A model without a row and a list that
     * cannot be read keep the table here, because without these there is no safe answer to fall back to: they say how a call has to be sent.
     */
    static final F[] MODEL_HARDWARE = {F.KEYSTONE_4K, F.OPTICAL_ZOOM, F.GAME_HFR, F.GAME_VRR, F.GAME_FPS, F.GAME_DARK_BOOST, F.LIGHT_LEVEL, F.COLOR_SPACE};

    private static volatile Map<String, F[]> sRows = Map.of();

    /**
     * Package-private for the host test: the model rows of a MODEL_TABLE text ("model<TAB>FEATURE...", # comments).
     * A row naming a feature that is neither MODEL_SENSITIVE nor MODEL_HARDWARE is left out (the model then hides every sensitive one).
     */
    static void rows(String table) {
        Map<String, F[]> rows = new HashMap<>();
        for (String line : table == null ? new String[0] : table.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] w = line.split("\\s+");
            F[] off = new F[w.length - 1];
            try {
                for (int i = 1; i < w.length; i++) {
                    off[i - 1] = F.valueOf(w[i]);
                    if (!Arrays.asList(MODEL_SENSITIVE).contains(off[i - 1]) && !Arrays.asList(MODEL_HARDWARE).contains(off[i - 1])) throw new IllegalArgumentException(w[i]);
                }
            } catch (IllegalArgumentException e) {
                Log.w(TAG, MODEL_TABLE + ": row " + w[0] + " names " + e.getMessage() + ": left out");
                continue;
            }
            rows.put(w[0], off);
        }
        sRows = rows;
    }

    /** What a model code hides: its MODEL_TABLE row; every MODEL_SENSITIVE feature for a model without one. */
    static F[] modelOff(String model) {
        F[] off = model == null ? null : sRows.get(model);
        return off != null ? off : MODEL_SENSITIVE;                // unknown model: hide every model-dependent row
    }

    /** What the stock decides by a key that is no row, as on the G0130 until the file of the unit is read (package-private for the host test). */
    static volatile boolean asksForCeiling = true, correctsIn3d;

    /** {@link GmpfFeatureList#asksForCeiling}. */
    public static boolean asksForCeiling() { return asksForCeiling; }

    /** The keystone works in 3D: support_Trapezoid_3D 2 or 3, without the key 0 (stock DisplayHelper.isKeyStone3DMutex). */
    public static boolean correctsIn3d() { return correctsIn3d; }

    private static volatile boolean sInit;

    private AidlFeatures() {}

    /** The state for this process: the table, or OFF when feature.xml or the model rule says off. */
    public static State state(F f) {
        return f.offByFile || f.offByModel ? State.OFF : f.table;
    }

    /** true only for ON (PENDING and OFF both hide the row). Any thread. */
    public static boolean on(F f) {
        return state(f) == State.ON;
    }

    /** NotOnHbException unless the feature is ON. Nothing is sent by the caller then. */
    static void require(F f, String what) throws NotOnHbException {
        if (!on(f)) throw new NotOnHbException(what + " (" + f + " is " + state(f) + ")");
    }

    /**
     * Reads the model rows and the model's feature.xml once (App start, any thread); model is the unit's model code
     * the core read (UnitModel, "" when unknown). Never throws. An unreadable file keeps the table but hides
     * MODEL_SENSITIVE.
     */
    public static synchronized void init(Context app, String model) {
        if (sInit) return;
        sInit = true;
        if (model == null) model = "";
        try (InputStream in = app.getAssets().open(MODEL_TABLE)) {
            rows(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w(TAG, MODEL_TABLE + " not readable (" + t + "): every model-dependent row hidden");
        }
        init(model, GmpfFeatureList.read(model));
    }

    /** Package-private for the host test: the model rule, then one feature.xml text (null = no readable file). */
    static void init(String model, String xml) {
        for (F f : modelOff(model)) {
            f.offByModel = true;
            Log.w(TAG, f + ": not ported for model " + model + " (stock rows differ): OFF");
        }
        if (xml == null) {
            for (F f : MODEL_SENSITIVE) f.offByModel = true;
            Log.w(TAG, "no stock feature.xml for model '" + model + "': the table stands, "
                    + Arrays.toString(MODEL_SENSITIVE) + " OFF");
            return;
        }
        apply(xml);
    }

    /** Package-private for the host test: applies one feature.xml text. */
    static void apply(String xml) {
        for (F f : F.values()) {
            if (f.key == null) continue;
            String said = StockFeature.value(xml, f.key, null);
            boolean off = said != null && Arrays.stream(f.offValues).anyMatch(said.trim()::equalsIgnoreCase);
            if (off && f.table != State.OFF) {
                f.offByFile = true;
                Log.w(TAG, f + ": feature.xml " + f.key + "=" + said + " says off, table says " + f.table + ": OFF");
            } else {
                Log.i(TAG, f + ": feature.xml " + f.key + "=" + said + ", table keeps " + f.table);
            }
        }
        asksForCeiling = GmpfFeatureList.asksForCeiling(xml);
        correctsIn3d = List.of("2", "3").contains(StockFeature.value(xml, "support_Trapezoid_3D", "").trim());
        Log.i(TAG, "asks before the ceiling: " + asksForCeiling + ", keystone in 3D: " + correctsIn3d);
    }
}

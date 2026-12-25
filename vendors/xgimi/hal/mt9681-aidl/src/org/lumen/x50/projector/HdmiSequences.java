// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.PictureSettingsRule;

/**
 * The stock X50 HDMI call sequences of the menu (plain Java, host-tested by test/HdmiAudioTest). Worker thread only
 * (Gmpf refuses the main thread). The HDMI-only rows act only while TV 4 getCurrentInputSource reads an HDMI input:
 * the stock rows live on the input's own signal page, and the vendor applies EDID / range / game mode to the input on
 * screen (setEdidVersion takes no port).
 */
final class HdmiSequences {
    private HdmiSequences() {}

    /** Thrown when an HDMI-only row is used without an HDMI input on screen: nothing was sent. */
    static final class NoHdmi extends Exception {
        NoHdmi() { super("no HDMI input on screen"); }
    }

    /** TV 4: the input on screen, refused unless it is HDMI 1..3. Returns the source. */
    static int needHdmi(HdmiHal h) throws Exception {
        int s = h.currentInputSource();
        if (!AudioRules.isHdmi(s)) throw new NoHdmi();
        return s;
    }

    /**
     * HDMI mode, stock SignalManager.setHdmiVersion through gmuiapi (lumen-hdmi EdidModes): TV 40 with the row's value
     * (Compatible 0, Enhanced 1) unless TV 39 reads it already, then TV 39 again. Returns the TV 39 read after.
     */
    static int edidSet(HdmiHal h, int row) throws Exception {
        needHdmi(h);
        if (HdmiHal.EDID.needsWrite(h.edidVersion(), row)) h.edidVersionSet(HdmiHal.EDID.wire(row));
        return h.edidVersion();
    }

    /** One step of the HDMI mode row of the old menu: the other row than the one TV 39 shows. Returns TV 39 after. */
    static int edidFlip(HdmiHal h) throws Exception {
        needHdmi(h);
        h.edidVersionSet(HdmiHal.EDID.other(h.edidVersion()));
        return h.edidVersion();
    }

    /** HDMI colour range, stock SignalViewModel: TV 63 (0 auto, 1 full, 2 limited), read back TV 64. */
    static int rangeStep(HdmiHal h, int dir) throws Exception {
        needHdmi(h);
        h.hdmiRangeSet(AudioRules.rangeStep(h.hdmiRange(), dir));
        return h.hdmiRange();
    }

    /**
     * Game mode level, stock gmuiapi DisplayManager.setGameMode as the HB QuickPanelController.onGameMode sends it:
     * off = 147(0) + 146(1); on = 77 read, 76(that option) again, 147(0) + 146(0); auto = 147(1). Read back with 77 + 148
     * (AudioRules.gameModeOf; -1 = the vendor's answer does not fit).
     */
    static int gameModeSet(HdmiHal h, int level) throws Exception {
        if (level < AudioRules.GAME_OFF || level > AudioRules.GAME_AUTO) throw new IllegalArgumentException("game mode " + level);
        needHdmi(h);
        boolean ok;
        if (level == AudioRules.GAME_OFF) {
            ok = h.gameTypeSet(HdmiHal.GAME_TYPE_MANUAL);
            ok &= h.gameStateSet(false);
        } else if (level == AudioRules.GAME_ON) {
            int o = h.gameOption();
            if (o >= 0 && o <= HdmiHal.GAME_OPTION_MAX) h.gameOptionSet(o);
            ok = h.gameTypeSet(HdmiHal.GAME_TYPE_MANUAL);
            ok &= h.gameStateSet(true);
        } else {
            ok = h.gameTypeSet(HdmiHal.GAME_TYPE_AUTO);
        }
        if (!ok) throw new IllegalStateException("147 / 146 returned false");
        return gameModeRead(h);
    }

    /** 77 then 148: the game mode level, -1 when the reply does not fit. */
    static int gameModeRead(HdmiHal h) throws Exception {
        int opt = h.gameOption();
        return AudioRules.gameModeOf(h.gameProp(), opt);
    }

    /** ALLM, stock PictureRepository.setGameEnhanceTiming: TV 129 setAllmEnable(z), read back TV 130. */
    static boolean allmSet(HdmiHal h, boolean on) throws Exception {
        h.allmSet(on);
        return h.allm();
    }

    /** Thrown when the ALLM row is used while the game mode is not Auto: nothing was sent. */
    static final class NotAuto extends Exception {
        NotAuto() { super("game mode is not auto"); }
    }

    /**
     * The ALLM row (stock game_enhance_mode_switch_game_content / _device): TV 130 true = "on game content (ALLM)" =
     * stock switch timing 0, false = "on a game device" = timing 1 (PictureViewModel: timing = !130 ? 1 : 0). A step
     * sends the OTHER value, TV 129 setAllmEnable(!read) as stock setGameEnhanceTiming(type) sends 129(type == 0), and
     * returns the read-back. Only with an HDMI input on screen and the game mode reading Auto (77 + 148): outside Auto
     * the vendor reads 130 as false whatever is stored, so a step would always send true (t15 live: 129(1) on every
     * press). Vendor store allm_enable_state, stock default 1:1:1:1 (CustomerEnvTbl.xml G0111) = ALLM.
     */
    static boolean allmStep(HdmiHal h) throws Exception {
        needHdmi(h);
        if (!AudioRules.allmShown(gameModeRead(h))) throw new NotAuto();
        return allmSet(h, !h.allm());
    }

    // ------------------------------------------------------------------ game speed (stock game mode level)

    /**
     * The X50 settings tree game_enhance_mode page lists, after the game mode and the ALLM choice, the level title and
     * two radios: image_mode_game_basic (\u57fa\u7840) and image_mode_game_low_latency (top speed). Shown = PictureViewModel
     * refreshImageGameMode: option 2 or 3 = top speed, else basic. The X50 feature.xml has support_hfr=true and
     * display_gamemode_version=3 (FeatureUtils.isGameMode4), so the high frame rate half of the option is kept.
     */
    static boolean topSpeed(int option) {
        return option == HdmiHal.GAME_OPTION_TOP_HFR || option == HdmiHal.GAME_OPTION_TOP;
    }

    /** Stock setGameModeOptionHrrNormal from top speed: isHighFrameRate (option 2) ? 1 : 0. */
    static int basicOption(int option) {
        return option == HdmiHal.GAME_OPTION_TOP_HFR ? HdmiHal.GAME_OPTION_BASIC_HFR : HdmiHal.GAME_OPTION_BASIC;
    }

    /** Stock switchGameModeSpeed from basic: isHighFrameRate (option 1) ? 2 : 3. */
    static int topOption(int option) {
        return option == HdmiHal.GAME_OPTION_BASIC_HFR ? HdmiHal.GAME_OPTION_TOP_HFR : HdmiHal.GAME_OPTION_TOP;
    }

    /** DisplayManager 77 with an HDMI input on screen; -1 when the vendor answers outside 0..3. */
    static int gameSpeedRead(HdmiHal h) throws Exception {
        needHdmi(h);
        int o = h.gameOption();
        return o >= HdmiHal.GAME_OPTION_BASIC && o <= HdmiHal.GAME_OPTION_MAX ? o : -1;
    }

    /** The keystone reset the top speed switch needs (stock GmDisplayManager.setIChipReset = Sequences.cornerReset). */
    interface CornerReset {
        boolean reset() throws Exception;
    }

    /**
     * Basic, stock PictureViewModel.setGameModeOptionHrrNormal: nothing when 77 already reads basic (0 / 1, "no need to
     * switch"), else 76(basicOption) on the IO thread; read back 77. No keystone call. Returns the option shown after.
     */
    static int gameSpeedBasic(HdmiHal h) throws Exception {
        int cur = gameSpeedRead(h);
        if (cur < 0 || !topSpeed(cur)) return cur;
        h.gameOptionSet(basicOption(cur));
        return gameSpeedRead(h);
    }

    /**
     * Top speed, stock PictureViewModel.switchGameModeSpeed (after the user confirmed the stock dialog "switch to top
     * speed to reduce latency? the picture goes back to its default shape"): nothing when 77 already reads top speed,
     * else 76(topOption) then setIChipReset (the corner reset: DM 38(0), 84, 85(0, 0) if 6) because top speed bypasses
     * the keystone warp. MiddlewareManager.syncSuperFrame is the vendor middleware's own bookkeeping and is not sent.
     */
    static int gameSpeedTop(HdmiHal h, CornerReset k) throws Exception {
        int cur = gameSpeedRead(h);
        if (cur < 0 || topSpeed(cur)) return cur;
        h.gameOptionSet(topOption(cur));
        try {
            k.reset();
        } catch (UnsupportedOperationException e) {
            // the model's HAL gate refuses the keystone reset (AidlTransport.NotOffered, ModelMenu.NO_CALLS): the
            // speed alone, nothing sent
        }
        return gameSpeedRead(h);
    }

    /** eARC, stock VoiceRepository.setEarcSound: TV 65 setEARCEnable(z), read back TV 66. */
    static boolean earcSet(HdmiHal h, boolean on) throws Exception {
        h.earcSet(on);
        return h.earc();
    }

    /** The picture mode id stock checkImageRatioMutex refuses the aspect ratio in (GmTvManager 34 reads 4). */
    static final int GAME_PICTURE_MODE = 4;

    /**
     * Stock SettingMutexManager.checkImageRatioMutex, first rule: no aspect ratio in the game picture mode (34 reads 4)
     * or while the game mode is on (148 state 0), toast image_ratio_game_mode_tip.
     */
    static boolean aspectGameRefused(int pictureMode, int[] gameProp) {
        return pictureMode == GAME_PICTURE_MODE || gameOn(gameProp);
    }

    /** 148 getGameModeProp (state, type, option): the game mode is on when the state reads 0, as stock tests it. */
    static boolean gameOn(int[] prop) {
        return prop != null && prop.length > 0 && prop[0] == PictureSettingsRule.GAME_STATE_ON;
    }

    /**
     * The game mode is on and an HDMI input is on screen (148, then 4). It can be switched only there, so a state that the
     * vendor would keep beyond the input must not close the picture rows: nothing could open them again.
     */
    static boolean gameHere(HdmiHal h) throws Exception {
        return gameOn(h.gameProp()) && AudioRules.isHdmi(h.currentInputSource());
    }

    /** 36: the aspect ratio value, one of the four HdmiHal.ASPECT_ values or what the vendor answers. */
    static int aspectRead(HdmiHal h) throws Exception {
        return h.aspect();
    }

    /**
     * HDMI aspect ratio, stock PictureRepository.setImageRatio: HDMI on screen only (checkImageRatioMutex
     * image_ratio_no_hdmi_tip, TV 4), nothing sent when 36 already reads the value, else 35(value); then the read.
     */
    static int aspectSet(HdmiHal h, int value) throws Exception {
        needHdmi(h);
        if (h.aspect() != value) h.aspectSet(value);
        return h.aspect();
    }
}

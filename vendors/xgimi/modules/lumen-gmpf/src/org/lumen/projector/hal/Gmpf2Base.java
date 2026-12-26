// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.*;
import static org.lumen.hal.gmpf.utils.Args.checkRange;
import static org.lumen.hal.gmpf.utils.Args.oneOf;

import android.os.RemoteException;

import org.lumen.aipq.AutoSwitch;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.DynamicBlack;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.hal.gmpf.GmpfCaller;
import org.lumen.hal.gmpf.GmpfCodes;
import org.lumen.hal.gmpf.GmpfGate;
import org.lumen.hal.gmpf.GmpfRules;
import org.lumen.hal.gmpf.GmpfWire;
import org.lumen.hal.gmpf.ZoomGuard;

/**
 * The IGmpf2 client of every projector built on the Z9X app (the Z9X IGmpf2 interface; on the HB the same methods
 * live in its AIDL managers); each device's Gmpf2Client extends it. Same rules as GmpfBase: typed, whitelisted,
 * checked arguments, nothing sent for an absent call or a switched-off feature. The structs are checked inside the
 * reply (a false return, a misread or an implausible value fails the call as a ReplyException).
 */
public abstract class Gmpf2Base<K> extends GmpfCaller<K> implements HdrScreen.Port {
    /** Colours of the HSY arrays, in array order (stock ColorCorrection): red, green, blue, cyan, magenta, yellow, skin. */
    public static final int HSY_COLORS = 7;
    /** The 11 points of multi-point white balance (stock image_segmentation): 5, 10, 20 ... 100 (% of white). */
    public static final int[] WB_POINTS = {5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100};

    static final int WINDOW_MAIN = 0;

    /** The HDR screen of the HIDL stock settings, with the three sizes that they offer in IMAX Enhanced (getHdrCurtainSizeMap). */
    public static final HdrScreen SCREEN = new HdrScreen(80, 135, 200);
    /**
     * IGmTvType::stScreenMeta in 32 bit words, 80 bytes (BpHwGmpf2 writes 0x50 of them, T10 v1.6.3): version, target, gain_value, screen_diag, gain_factor,
     * screen_scale, then 54 reserved bytes and two of padding.
     */
    private static final int META_WORDS = 20, META_GAIN = 2, META_SIZE = 3;
    private static final int ON = 1, OFF = 0;
    private static final int PERCENT_MAX = 100;
    /** setGameModeState: 0 on, 1 off (stock). */
    private static final int GAME_MODE_ON = 0, GAME_MODE_OFF = 1;
    /** setKstPrepare type of the optical zoom dial (stock ZoomStateView). */
    private static final int KST_PREPARE_ZOOM = 2;
    /** setScreenRotation directions and the largest relative step. */
    private static final int ROTATE_CLOCKWISE = 5, ROTATE_COUNTER_CLOCKWISE = 6;
    private static final float ROTATE_STEP_MAX = 10f;
    /** The plausible rotation range of getScreenRotationInfo, and the read tolerance of the current angle. */
    private static final float ROTATION_LIMIT = 45f, ROTATION_SLACK = 0.01f;
    private static final int ROTATION_FIELDS = 4, GAME_PROP_FIELDS = 3, MULTI_WB_FIELDS = 4;
    /** Gamma: 1.8..2.6 = 0..8, BT.1886 / ST.2084 / HLG / DICOM 100..800 = 10..17. */
    private static final int GAMMA_INDEX_MAX = 8, GAMMA_CURVE_MIN = 10, GAMMA_CURVE_MAX = 17;
    /** Game picture of the game menu: 0 Standard, 1 FPS, 2 RPG, 3 RTS, 4 Sports. */
    public static final int GAME_PICTURE_MAX = 4;
    /** setGamingSoundEffectMode: 190 off, 191 surround, 192 story. */
    private static final int GAME_SOUND_OFF = 190, GAME_SOUND_STORY = 192;
    /** The HDMI source of the game menu calls (stock TV.inputToInt): 1 HDMI 1, 2 HDMI 2. */
    private static final int HDMI_1 = 1, HDMI_2 = 2;
    /** The action of the stock power menu's "Turn off screen" (PowerUtils.shutScreen). */
    private static final int SHUT_SCREEN_ACTION = 1;

    protected Gmpf2Base(GmpfWire<K> wire, GmpfCodes<K> codes, GmpfRules rules) {
        super(wire, codes, rules);
    }

    /** Gamma (stock 3.5): 0..8 (1.8..2.6) and 10..17 (curves). */
    public static boolean isValidGamma(int g) {
        return (g >= 0 && g <= GAMMA_INDEX_MAX) || (g >= GAMMA_CURVE_MIN && g <= GAMMA_CURVE_MAX);
    }

    // ------------------------------------------------------------------ wall colour adaptation (apps/core/lumen-wallcolor)
    /** setAEOnOff(on): the camera's auto exposure; stock turns it off right before startAutoColor. The int is not judged (stock). */
    public int setAutoExposure(boolean on) throws RemoteException { return wire.boolRetI32(key(SET_AE_ON_OFF), on); }

    // ------------------------------------------------------------------ brightness Boost
    /** getLensDispMode() -> 1 = Boost. */
    public boolean isBoost() throws RemoteException { return wire.retI32(key(GET_LENS_DISP_MODE)) == ON; }
    /**
     * setLensDispMode(1 Boost | 0 normal): the colour wheel sequence, not the laser current. Keep the stock two-press
     * confirmation and refuse in 3D, as stock. Leaving Boost is always allowed.
     */
    public boolean setBoost(boolean on) throws RemoteException {
        if (on) gate(GmpfGate.BOOST, "setBoost(true)");
        return wire.i32RetBool(key(SET_LENS_DISP_MODE), on ? ON : OFF);
    }

    // ------------------------------------------------------------------ game mode / ALLM
    /** setGameModeType(0 manual | 1 auto). */
    public boolean setGameModeType(GameModeType t) throws RemoteException { return wire.i32RetBool(key(SET_GAME_MODE_TYPE), t.wire); }
    /** setGameModeState(0 on | 1 off). */
    public boolean setGameModeState(boolean on) throws RemoteException {
        return wire.i32RetBool(key(SET_GAME_MODE_STATE), on ? GAME_MODE_ON : GAME_MODE_OFF);
    }

    /** getGameModeProp() -> {state, type, gameModeOpt}; game/GameState of the app decodes it. */
    public int[] getGameModeProp() throws RemoteException { return wire.boolStruct(key(GET_GAME_MODE_PROP), GAME_PROP_FIELDS); }

    public boolean getAllmAutoSwitch() throws RemoteException { return wire.retBool(key(GET_ALLM_ENABLE_STATE)); }
    // ------------------------------------------------------------------ signal panel reads (lumen-signal)
    /** getExtDecInfo keys: IMAX Enhanced and Filmmaker Mode content (1 = yes). Beside them only that of {@link #getAutoSwitch} is ever sent. */
    public static final String EXT_IMAX = "format&isimax", EXT_FILMMAKER = "format&isfmm";

    /** Z9X IGmpf2 271, HB TV 173 getAmdFreeSyncState(). */
    public boolean getFreeSync() throws RemoteException {
        wire.ready();
        return wire.retBool(key(GET_AMD_FREE_SYNC_STATE));
    }

    /** Z9X IGmpf2 279, HB TV 163 getExtDecInfo(EXT_IMAX | EXT_FILMMAKER) -> 1 when the content has it. */
    public int getExtDecInfo(String what) throws RemoteException {
        if (!EXT_IMAX.equals(what) && !EXT_FILMMAKER.equals(what)) throw new IllegalArgumentException("ext dec key " + what);
        return extDecInfo(what);
    }

    private int extDecInfo(String what) throws RemoteException {
        wire.ready();
        return wire.strRetI32(key(GET_EXT_DEC_INFO), what);
    }

    // ------------------------------------------------------------------ Settings > About (lumen-about AboutHost)
    /** getMachineUsageTime type of the stock About page's projector hours (newsettings getDeviceUsedTime). */
    private static final int MACHINE_USAGE_TYPE = 1;

    /**
     * Z9X IGmpf2 108, RS 20 v1.6.55 IGmpf2 101, HB SystemManager 206 getMachineUsageTime(1): the projector's minutes of
     * use, read only, as the stock About page; -1 on a projector whose HAL has no such call (nothing sent).
     */
    public int machineMinutes() throws RemoteException {
        if (!has(GET_MACHINE_USAGE_TIME)) return -1;
        return wire.i32RetI32(key(GET_MACHINE_USAGE_TIME), MACHINE_USAGE_TYPE);
    }

    /**
     * Z9X IGmpf2 27, RS 20 IGmpf2 19 (v1.6.52: 17), HB DisplayManager 176 getLightUsageInfo(): the vendor's JSON of its
     * light sources (light_id 0 usage_time in seconds), read only, as the stock About page; null on a projector whose
     * HAL has no such call (nothing sent).
     */
    public String lightUsageInfo() throws RemoteException {
        if (!has(GET_LIGHT_USAGE_INFO)) return null;
        return wire.retString(key(GET_LIGHT_USAGE_INFO));
    }

    /** HB TV 192 getHGiGMode(). */
    public boolean getHgig() throws RemoteException {
        wire.ready();
        return wire.retBool(key(GET_HGIG_MODE));
    }

    /** getVRREnableState(hdmi) == 1 (stock reads -1 as off). */
    public boolean vrrOn(int hdmi) throws RemoteException { return getVrrState(hdmi) == ON; }

    /** setAllmEnable(bool): true = switch to game mode on ALLM content. */
    public boolean setAllmAutoSwitch(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_ALLM_ENABLE), on); }

    // ------------------------------------------------------------------ game menu (stock xhplayer GameModeApi / OtherViewModel)
    // For the HDMI input 1 or 2, sent by the app's game/GmpfGameHal while the game mode runs there, and read back.

    /** getAllmStatus(hdmi): the ALLM flag now received on that HDMI input. */
    public boolean getAllmStatus(int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(GET_ALLM_STATUS), hdmi(hdmi));
    }

    /** getVRREnableState(hdmi) -> stock 0 off / 1 on (-1 when unknown). */
    public int getVrrState(int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32RetI32(key(GET_VRR_ENABLE_STATE), hdmi(hdmi));
    }

    /** setVRRModeEnable(0 | 1, hdmi). */
    public int setVrrState(boolean on, int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32I32RetI32(key(SET_VRR_MODE_ENABLE), on ? ON : OFF, hdmi(hdmi));
    }

    /** getGamePictureMode(hdmi) -> 0..GAME_PICTURE_MAX (-1 when unknown). */
    public int getGamePicture(int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32RetI32(key(GET_GAME_PICTURE_MODE), hdmi(hdmi));
    }

    /** setGamePictureMode(mode, hdmi). */
    public int setGamePicture(int mode, int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32I32RetI32(key(SET_GAME_PICTURE_MODE), gamePicture(mode), hdmi(hdmi));
    }

    /** getDarkBoostState(game picture, hdmi): one value per game picture in the vendor. */
    public boolean getDarkScenes(int gamePicture, int hdmi) throws RemoteException {
        wire.ready();
        return wire.i32I32RetBool(key(GET_DARK_BOOST_STATE), gamePicture(gamePicture), hdmi(hdmi));
    }

    /** setDarkBoostOnoff(on, game picture, hdmi). */
    public int setDarkScenes(boolean on, int gamePicture, int hdmi) throws RemoteException {
        wire.ready();
        return wire.boolI32I32RetI32(key(SET_DARK_BOOST_ONOFF), on, gamePicture(gamePicture), hdmi(hdmi));
    }

    /** getGamingSoundEffectMode() -> 190 off, 191 surround, 192 story (0 read as off). */
    public int getGameSound() throws RemoteException {
        wire.ready();
        return wire.retI32(key(GET_GAMING_SOUND_EFFECT_MODE));
    }

    /** setGamingSoundEffectMode(190..192). */
    public boolean setGameSound(int mode) throws RemoteException {
        wire.ready();
        return wire.i32RetBool(key(SET_GAMING_SOUND_EFFECT_MODE), checkRange("game sound", mode, GAME_SOUND_OFF, GAME_SOUND_STORY));
    }

    /** getDispOutputFps(): the output frame rate (stock FPS overlay while VRR is on). */
    public int getOutputFps() throws RemoteException { return wire.retI32(key(GET_DISP_OUTPUT_FPS)); }

    private static int hdmi(int v) { return checkRange("hdmi source", v, HDMI_1, HDMI_2); }

    private static int gamePicture(int v) { return checkRange("game picture", v, 0, GAME_PICTURE_MAX); }

    // ------------------------------------------------------------------ focus / keystone
    /** Smart autofocus (stock FocusRepository.setSmartAutoFocus). */
    public boolean getSmartAutofocus() throws RemoteException { return wire.retBool(key(GET_POWER_ON_AF_USE_DISTANCE)); }
    public boolean setSmartAutofocus(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_POWER_ON_AF_USE_DISTANCE), on); }

    /**
     * The HAL has setKstPrepare. The RS 20 v1.6.52 library (IGmpf2 of 312 methods) lacks it: its stock screens send it
     * through MiddleWareApi.notifyKeystone inside simpleCatch, so the call fails there and the manual keystone and zoom
     * screens work on without it (newsettings KeyStoneWind:996 / :1120, ZoomStateView:562 / :1208).
     */
    public boolean hasKstPrepare() { return has(SET_KST_PREPARE); }

    /**
     * setKstPrepare(enter, 2) around an optical zoom session, as stock ZoomStateView. Caller: GmpfZoom. On a
     * HAL without the call ({@link #hasKstPrepare}) nothing is sent and the session goes on, as on its stock: false.
     */
    public boolean setKstPrepareForZoom(boolean enter) throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "setKstPrepare(" + enter + ", 2)");
        if (!hasKstPrepare()) {                     // not in this firmware's HAL: its stock goes on without the call
            ZoomGuard.prepare(enter);
            return false;
        }
        K k = key(SET_KST_PREPARE);
        if (!enter) ZoomGuard.prepare(false);
        boolean r = wire.boolI32RetBool(k, enter, KST_PREPARE_ZOOM);
        if (enter) ZoomGuard.prepare(true);
        return r;
    }

    // ------------------------------------------------------------------ zoom / shift / rotation screens
    /** setPushPullScreenState(1) while a zoom, shift or rotation screen is open, (0) when it closes, as stock. */
    public boolean setAdjustScreenOpen(boolean open) throws RemoteException {
        return wire.i32RetBool(key(SET_PUSH_PULL_SCREEN_STATE), open ? ON : OFF);
    }

    /** getScreenRotationInfo() -> {minAng, maxAng, curAng, startAng}; fails unless plausible: nothing rotates on a misread. */
    public float[] getScreenRotation() throws RemoteException {
        gate(GmpfGate.ROTATION, "getScreenRotationInfo");
        K k = key(GET_SCREEN_ROTATION_INFO);
        int code = wire.code(k);
        return wire.boolFloats(k, ROTATION_FIELDS, v -> {
            float min = v[0], max = v[1], cur = v[2], start = v[3];
            if (!(min >= -ROTATION_LIMIT && min < 0f && max > 0f && max <= ROTATION_LIMIT
                    && cur >= min - ROTATION_SLACK && cur <= max + ROTATION_SLACK)) {
                throw new IllegalStateException(code + " struct " + min + "," + max + "," + cur + "," + start);
            }
        });
    }

    /** setScreenRotation(5 clockwise | 6 counter-clockwise, degrees > 0, relative), one step per key as stock. */
    public boolean rotateScreen(boolean clockwise, float degrees) throws RemoteException {
        gate(GmpfGate.ROTATION, "setScreenRotation");
        if (!(degrees > 0f && degrees <= ROTATE_STEP_MAX)) throw new IllegalArgumentException("rotation step " + degrees);
        return wire.i32F32RetBool(key(SET_SCREEN_ROTATION), clockwise ? ROTATE_CLOCKWISE : ROTATE_COUNTER_CLOCKWISE, degrees);
    }

    /**
     * The stock power menu's "Turn off screen": setScreenOnOffWithAction(false, 1), as PowerUtils.shutScreen sends it
     * (GmDisplayManager, xgimi.api.version 492 and up). false = the vendor did not do it (stock then sends
     * setScreenOnOff(false)).
     */
    public boolean shutScreen() throws RemoteException {
        return wire.boolI32RetBool(key(SET_SCREEN_ON_OFF_WITH_ACTION), false, SHUT_SCREEN_ACTION);
    }

    /** setPushPullScreenOnOff(FALSE) only, when switching to ceiling mount. */
    public boolean disablePushPullScreenForCeiling() throws RemoteException {
        return wire.boolRetBool(key(SET_PUSH_PULL_SCREEN_ON_OFF), false);
    }

    // ------------------------------------------------------------------ AI / picture extras (window 0)
    /** getAisrType() -> 0 off / 1 on (super resolution). */
    public boolean getSuperResolution() throws RemoteException { return wire.retI32(key(GET_AISR_TYPE)) == ON; }
    public boolean setSuperResolution(boolean on) throws RemoteException { return wire.i32RetBool(key(SET_AISR_TYPE), on ? ON : OFF); }

    /** getAIContrastStatus(0) -> 0 / 1. */
    public boolean getAiContrast() throws RemoteException { return wire.i32RetI32(key(GET_AI_CONTRAST_STATUS), WINDOW_MAIN) == ON; }
    /** toggleAIContrast(0, 0|1). SDR only. */
    public boolean setAiContrast(boolean on) throws RemoteException {
        return wire.i32I32RetBool(key(TOGGLE_AI_CONTRAST), WINDOW_MAIN, on ? ON : OFF);
    }
    /** Whether this projector has both AI contrast calls (a table row of the contrast hold; no vendor call). */
    public boolean hasAiContrast() { return has(GET_AI_CONTRAST_STATUS) && has(TOGGLE_AI_CONTRAST); }

    /** getExtDecInfo of the switch: the vendor changes the picture mode by itself. */
    public boolean getAutoSwitch() throws RemoteException { return extDecInfo(AutoSwitch.KEY) == AutoSwitch.ON; }
    /** toggleAutoMode(0, on). */
    public boolean setAutoSwitch(boolean on) throws RemoteException { return wire.i32BoolRetBool(key(TOGGLE_AUTO_MODE), WINDOW_MAIN, on); }

    /** getCustomized3DLut(): the file of the style filter in use. */
    public String getStyleFilter() throws RemoteException { return wire.retString(key(GET_CUSTOMIZED_3D_LUT)); }
    /** setCustomized3DLut(the colours of the model itself), nothing else. */
    public boolean clearStyleFilter(String model) throws RemoteException {
        if (model == null || !model.matches("[A-Z][0-9]{4}")) throw new IllegalArgumentException("model " + model);
        return wire.strRetBool(key(SET_CUSTOMIZED_3D_LUT), StyleFilter.original(model));
    }

    // ------------------------------------------------------------------ professional picture settings (window 0, read back by the panel)
    /** getTvGammaLevel(0) -> 0..8 (gamma 1.8..2.6) or 10..17 (curves). */
    public int getGamma() throws RemoteException { return wire.i32RetI32(key(GET_TV_GAMMA_LEVEL), WINDOW_MAIN); }
    /** setTvGammaLevel(0, g), g per {@link #isValidGamma}. */
    public boolean setGamma(int g) throws RemoteException {
        if (!isValidGamma(g)) throw new IllegalArgumentException("gamma " + g);
        return wire.i32I32RetBool(key(SET_TV_GAMMA_LEVEL), WINDOW_MAIN, g);
    }

    /** GetHDRDyToneMappingStatus(0) == 1. Shown only while HDR10 plays (stock). */
    public boolean getHdrDynamicToneMapping() throws RemoteException {
        return wire.i32RetI32(key(GET_HDR_DY_TONE_MAPPING_STATUS), WINDOW_MAIN) == ON;
    }
    public boolean setHdrDynamicToneMapping(boolean on) throws RemoteException {
        return wire.i32I32RetBool(key(TOGGLE_HDR_DY_TONE_MAPPING), WINDOW_MAIN, on ? ON : OFF);
    }

    /** getFDBoostStatus(0) == 1 ("original frame rate"). */
    public boolean getNativeFrameRate() throws RemoteException { return wire.i32RetI32(key(GET_FD_BOOST_STATUS), WINDOW_MAIN) == ON; }
    /** toggleFDBoost(0, 0|1). Stock turns Ultra 120 Hz off with it and refuses motion smoothing while on; the panel does both. */
    public boolean setNativeFrameRate(boolean on) throws RemoteException {
        return wire.i32I32RetBool(key(TOGGLE_FD_BOOST), WINDOW_MAIN, on ? ON : OFF);
    }
    /** Whether this projector has both original frame rate calls (Turn off Original frame rate in 3D; no vendor call). */
    public boolean hasNativeFrameRate() { return has(GET_FD_BOOST_STATUS) && has(TOGGLE_FD_BOOST); }

    /** getDynamicBlackType() == 1 ("dynamic black enhancement"). */
    public boolean getDynamicBlack() throws RemoteException { return wire.retI32(key(GET_DYNAMIC_BLACK_TYPE)) == ON; }
    public boolean setDynamicBlack(boolean on) throws RemoteException {
        gate(GmpfGate.DYNAMIC_BLACK, "setDynamicBlackType");
        return wire.i32RetBool(key(SET_DYNAMIC_BLACK_TYPE), on ? ON : OFF);
    }
    /** Whether the stock of this projector gives its dynamic black levels: only then the two calls are in the table (no vendor call). */
    public boolean hasDynamicBlackLevel() { return has(GET_DYNAMIC_BLACK_LEVEL) && has(SET_DYNAMIC_BLACK_LEVEL); }
    /** getDynamicBlackLevel(): 0 after an Off of the stock, else 1 to 3. */
    public int getDynamicBlackLevel() throws RemoteException { return wire.retI32(key(GET_DYNAMIC_BLACK_LEVEL)); }
    /** setDynamicBlackLevel(1..3). */
    public boolean setDynamicBlackLevel(int level) throws RemoteException {
        if (!DynamicBlack.isLevel(level)) throw new IllegalArgumentException("dynamic black level " + level);
        return wire.i32RetBool(key(SET_DYNAMIC_BLACK_LEVEL), level);
    }
    /** Whether this projector has both calls of the level tuning (no vendor call). */
    public boolean hasBlackTuning() { return has(GET_VIBRANT_HDRX_COEFF) && has(SET_VIBRANT_HDRX_COEFF); }
    /** getVibrantHDRXCoeff(): the level tuning of the dynamic black, -0.02 to 0.02. */
    public double getBlackTuning() throws RemoteException { return wire.retF64(key(GET_VIBRANT_HDRX_COEFF)); }
    /** setVibrantHDRXCoeff(value). */
    public boolean setBlackTuning(double value) throws RemoteException {
        if (!DynamicBlack.isVendor(value)) throw new IllegalArgumentException("black tuning " + value);
        return wire.f64RetBool(key(SET_VIBRANT_HDRX_COEFF), value);
    }
    /** Whether the stock of this projector gives its HDR screen: only then the two calls are in the table (no vendor call). */
    public boolean hasScreen() { return has(GET_SCREEN_META_DATA) && has(SET_SCREEN_META_DATA); }
    /** {gain, size} of GetScreenMetaData: its int says nothing about them, the stock does not read it either. */
    @Override public int[] screen() throws RemoteException {
        int[] v = wire.i32Struct(key(GET_SCREEN_META_DATA), META_WORDS);
        return new int[] {v[1 + META_GAIN], v[1 + META_SIZE]};
    }
    /** SetScreenMetaData with everything else 0, as the stock always sends it. */
    @Override public int screenSet(int gain, int size) throws RemoteException {
        if (!DolbyScreen.isGain(gain) || !SCREEN.isSize(size)) throw new IllegalArgumentException("HDR screen " + gain + " " + size);
        int[] meta = new int[META_WORDS];
        meta[META_GAIN] = gain;
        meta[META_SIZE] = size;
        return wire.structRetI32(key(SET_SCREEN_META_DATA), meta);
    }
    /** Whether this projector has both dynamic black switch calls (a table row of the contrast hold; no vendor call). */
    public boolean hasDynamicBlack() { return has(GET_DYNAMIC_BLACK_TYPE) && has(SET_DYNAMIC_BLACK_TYPE); }

    public boolean getDynamicContrast() throws RemoteException {
        return wire.i32RetBool(key(GET_TV_DYNAMIC_CONTRAST_ENABLE), WINDOW_MAIN);
    }
    public boolean setDynamicContrast(boolean on) throws RemoteException {
        return wire.i32BoolRetBool(key(SET_TV_DYNAMIC_CONTRAST_ENABLE), WINDOW_MAIN, on);
    }
    /** Whether this projector has both dynamic contrast calls (a table row of the contrast hold; no vendor call). */
    public boolean hasDynamicContrast() {
        return has(GET_TV_DYNAMIC_CONTRAST_ENABLE) && has(SET_TV_DYNAMIC_CONTRAST_ENABLE);
    }

    /** getHsyPictureModeEnable(0) ("colour optimisation"). */
    public boolean getColorOptimization() throws RemoteException {
        return wire.i32RetBool(key(GET_HSY_PICTURE_MODE_ENABLE), WINDOW_MAIN);
    }
    public boolean setColorOptimization(boolean on) throws RemoteException {
        return wire.i32BoolRetBool(key(SET_HSY_PICTURE_MODE_ENABLE), WINDOW_MAIN, on);
    }

    /**
     * getHsyColorModel(0, type) -> the 7 values (0..100, 50 = unchanged) of red, green, blue, cyan, magenta, yellow,
     * skin. A false or a value outside 0..100 fails the call: the panel then hides colour correction.
     */
    public int[] getHsyColorModel(HsyType t) throws RemoteException {
        K k = key(GET_HSY_COLOR_MODEL);
        int code = wire.code(k);
        return wire.i32I32BoolBytes(k, WINDOW_MAIN, t.wire, HSY_COLORS, v -> {
            for (int i = 0; i < v.length; i++) {
                if (v[i] < 0 || v[i] > PERCENT_MAX) throw new IllegalStateException(code + " value " + v[i] + " at " + i);
            }
        });
    }

    /** setHsyColorModel(0, type, 7 values 0..100): the whole array, as stock (one changed colour, six as read). */
    public boolean setHsyColorModel(HsyType t, int[] values) throws RemoteException {
        if (values == null || values.length != HSY_COLORS) throw new IllegalArgumentException("hsy array");
        byte[] b = new byte[HSY_COLORS];
        for (int i = 0; i < HSY_COLORS; i++) b[i] = (byte) checkRange("hsy value", values[i], 0, PERCENT_MAX);
        return wire.i32I32BytesRetBool(key(SET_HSY_COLOR_MODEL), WINDOW_MAIN, t.wire, b);
    }

    /**
     * getOneOfMultiPointWB(point) -> {red, green, blue} 0..100. The struct {per_gain, red, green, blue} must carry
     * per_gain == point and three values 0..100, else the call fails and the panel hides 11-point white balance.
     */
    public int[] getMultiPointWb(int point) throws RemoteException {
        if (!oneOf(point, WB_POINTS)) throw new IllegalArgumentException("wb point " + point);
        K k = key(GET_ONE_OF_MULTI_POINT_WB);
        int code = wire.code(k);
        int[] v = wire.i32BoolStruct(k, point, MULTI_WB_FIELDS, s -> {
            int pg = s[0], red = s[1], green = s[2], blue = s[3];
            if (pg != point || red < 0 || red > PERCENT_MAX || green < 0 || green > PERCENT_MAX || blue < 0 || blue > PERCENT_MAX) {
                throw new IllegalStateException(code + " struct " + pg + "," + red + "," + green + "," + blue + " for " + point);
            }
        });
        return new int[] {v[1], v[2], v[3]};
    }

    /** setOneOfMultiPointWB(point, {point, red, green, blue}), as stock. */
    public boolean setMultiPointWb(int point, int red, int green, int blue) throws RemoteException {
        if (!oneOf(point, WB_POINTS)) throw new IllegalArgumentException("wb point " + point);
        int[] s = {point, checkRange("wb red", red, 0, PERCENT_MAX), checkRange("wb green", green, 0, PERCENT_MAX),
                checkRange("wb blue", blue, 0, PERCENT_MAX)};
        return wire.i32StructRetBool(key(SET_ONE_OF_MULTI_POINT_WB), point, s);
    }

    /** ResetPictureToDefault(one of this projector's stock triples). */
    public boolean resetPicture(PictureReset r) throws RemoteException {
        return wire.i32x3RetBool(key(RESET_PICTURE_TO_DEFAULT), r.a, r.b, r.c);
    }
}

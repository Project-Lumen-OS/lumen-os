// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static org.lumen.hal.gmpf.GmpfOp.*;
import static org.lumen.hal.gmpf.utils.Args.checkRange;
import static org.lumen.hal.gmpf.utils.Args.oneOf;

import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.aipq.DolbyMode;
import org.lumen.aipq.DolbyScreen;
import org.lumen.hal.gmpf.AudioEventSink;
import org.lumen.hal.gmpf.GmpfCaller;
import org.lumen.hal.gmpf.GmpfCodes;
import org.lumen.hal.gmpf.GmpfGate;
import org.lumen.hal.gmpf.GmpfOp;
import org.lumen.hal.gmpf.GmpfRules;
import org.lumen.hal.gmpf.GmpfWire;
import org.lumen.hal.gmpf.SystemEventSink;
import org.lumen.hal.gmpf.TemperatureEventSink;
import org.lumen.hal.gmpf.TvEventSink;
import org.lumen.hal.gmpf.ZoomGuard;
import org.lumen.hal.gmpf.utils.ReadBudget;
import org.lumen.hal.gmpf.utils.Written;

/**
 * The IGmpf client of every projector built on the Z9X app; each device's GmpfClient extends it with its transport,
 * its code table, its rules and its own calls. It is long because the interface is: one method for a call, and nothing else.
 * Which call a projector has is said by its table (GmpfCodes), and what its arguments may be by its rules (GmpfRules), never by
 * a model or a version here. Every public method is one typed, whitelisted call with fixed or
 * range-checked arguments (IllegalArgumentException before anything is sent); there is no generic transact. A call
 * the projector does not have, or a feature its table switched off, throws before anything is sent. Errors:
 * RemoteException = not delivered or vendor dead; ReplyException = delivered with a bad reply, never repeat one-shot
 * calls. Method comments name the stock method.
 */
public abstract class GmpfBase<K> extends GmpfCaller<K> implements DolbyMode.Port, DolbyScreen.Port {
    static final String TAG = "LumenGmpf";

    /** EDID of the current HDMI input (stock GmTvManager): 0 = 1.4, 1 = 2.0, 2 = auto, 3 = the enhanced 2.1 style. */
    public static final int EDID_14 = 0, EDID_20 = 1, EDID_AUTO = 2, EDID_21 = 3;
    /** Input source of getCurrentInputSource: 0 media / storage, 1 HDMI 1, 2 HDMI 2. */
    public static final int SOURCE_MEDIA = 0, SOURCE_HDMI1 = 1, SOURCE_HDMI2 = 2;
    /** getHdrType values (stock PictureUtils). */
    public static final int HDR_SDR = 0, HDR_HDR10 = 1, HDR_DOLBY_VISION = 2, HDR_HLG = 4, HDR_HDR10_PLUS = 5, HDR_VIVID = 6;
    /** SetPEQ bands 1..13 (MTK basic-sound PEQ); our gain limits in 0.1 dB: boosts up to +6 dB, cuts down to -12 dB. */
    public static final int PEQ_BANDS = 13;
    /** setPowerOnMode / getPowerOnMode values: start on mains (1) or stay in standby (0). */
    static final int POWER_ON_MODE_ON = 1, POWER_ON_MODE_OFF = 0;
    /** CreateNewCustomImageMode argument of the stock menu: the new mode copies the mode in use. */
    static final int CUSTOM_FROM_CURRENT = -1;
    /** The top senior colour strength the vendor takes. */
    static final int ELDER_LEVEL_MAX = 2;
    public static final int PEQ_GAIN_MIN = -120, PEQ_GAIN_MAX = 60;
    /** Set to "ready" by the reader service of the vendor native-UI fifos (vendors/xgimi/image/nui_fifo.sh); empty until then. */
    public static final String NUI_READY_PROP = "sys.lumen.nui_fifo";

    /** Picture calls address window 0, as stock XgimiVideo. */
    static final int WINDOW_MAIN = 0;
    /** EN_XGIMI_PICTURE_MODE AI scenes: tv 10 .. football 17 (stock XRMService defaultvideoinfo). */
    static final int AI_SCENE_FIRST = 10, AI_SCENE_LAST = 17;
    private static final int PICTURE_MODE_OFFICE = 25;
    private static final int PERCENT_MAX = 100;
    private static final int FOCUS_STATUS_REMOTE_AF = 44;      // stock FocusUIV2.autoFocus (remote key)
    private static final int FOCUS_STATUS_UI_READY = 17;       // stock FocusUIV2.start: the power-on AF flow
    private static final int FOCUS_STATUS_AF_UI_OPEN = 4;      // stock AutoMaticFA: the AF card is on screen
    private static final int FOCUS_STATUS_AF_CARD_CLOSED = 5;  // stock AutoMaticFA.hideAutoMaticFaView, then 3
    private static final int FOCUS_STATUS_AF_CARD_DONE = 3;    // also alone: stock AutoMaticFA stop / cancel
    private static final int SYSTEM_UI_STATE_READY = 1;        // stock SystemUI systemUIServicesCompleted
    private static final int BOOT_ANIM_STATE_FINISHED = 2;     // stock bootanimation exit
    private static final int TEMPORARY_SWITCH_AK = 2;          // stock KeyStoneManager TEMPORARY_SWITCH_AK
    /** AuxiliaryCurtainAlignDialog.RESET_TEMPORARY_SWITCH_AK = 0 (stock SystemUI, sent as (0, false) on dismiss). */
    private static final int RESET_TEMPORARY_SWITCH_AK = 0;
    /** AK overlay steps acknowledged with uiAkDisplay (110 is never acked). */
    private static final int[] AK_ACK_TYPES = {106, 107, 109, 113, 114, 115, 116, 118};
    /** getCurrentKeystoneMode value after which stock setIChipReset sends switchKeystoneMode(0, 0). */
    private static final int KEYSTONE_MODE_LEAVE_ON_RESET = 6;
    private static final int LAMP_MIN = 1, LAMP_MAX = 10;
    /** getHdmiHwConfig fields; temperature sensor indexes 1..12 (0 is the system slot of 438). */
    private static final int HDMI_HW_FIELDS = 4, SENSOR_MAX = 12;
    private static final int UCD_MAX = 3, SOURCE_MAX = 3;
    /** The picture modes of the stock lists end at 40. Those that the user makes get 51..60 from the vendor. */
    private static final int STOCK_MODE_MAX = 40, PICTURE_MODE_MAX = 60;
    private static final int HEARTBEAT_MIN_MS = 500, HEARTBEAT_MAX_MS = 10_000;
    private static final int DIGITAL_ZOOM_LIMIT = 200;
    private static final int PEQ_FC_MIN = 50, PEQ_FC_MAX = 20_000, PEQ_Q_MIN = 5, PEQ_Q_MAX = 160;
    /**
     * zoomControl modes, all with 10 steps as stock: 5 walks the lens home, 12 reads the limit count, 11 and 13 read the
     * zoom ratios x100 the stock dial writes (getEndRation, getLimitEndRation).
     */
    private static final int ZOOM_HOME = 5;
    private static final int ZOOM_LIMIT_TOTAL = 12;
    private static final int ZOOM_END_RATIO = 11;
    private static final int ZOOM_LIMIT_RATIO = 13;
    private static final int ZOOM_STEPS = 10;
    /** zoomStart / zoomFinish argument (reserved, always 0 as stock). */
    private static final int ZOOM_SESSION = 0;
    /** The getter of the game mode option lags a write by seconds. */
    private static final long OPTION_LAG_MS = 8_000;

    // The app has one client, and what that has to remember of its calls lives as long as it.
    private final Written<GameModeOption> option = new Written<>(OPTION_LAG_MS);
    /** The two sensor reads of the fit: per minute and the gap between two. */
    private final ReadBudget tof = new ReadBudget(6, 1_000), motion = new ReadBudget(20, 80);
    private volatile long soundWrittenAt = Long.MIN_VALUE / 2;
    private volatile boolean foldLogged;

    protected GmpfBase(GmpfWire<K> wire, GmpfCodes<K> codes, GmpfRules rules) {
        super(wire, codes, rules);
    }

    /**
     * The interface of the vendor is one that this Lumen OS does not know, by its hash (AIDL) or by the library that numbers
     * its calls (HIDL): nothing was sent, and no wait changes that.
     */
    public boolean refused() { return false; }

    @Override public void dropConnection() {
        super.dropConnection();
        option.forget();
    }

    // ------------------------------------------------------------------ NUI fifo reader gate
    /**
     * True when a reader holds the vendor native-UI fifo: the vendor opens it blocking, so without a reader the eye
     * protection calls would block the HAL thread until reboot. Fails closed. Any thread.
     */
    public static boolean nuiReaderReady() { return "ready".equals(SystemProperties.get(NUI_READY_PROP, "")); }

    private void requireNuiReader(GmpfOp op) throws NuiNotReadyException {
        if (!nuiReaderReady()) throw new NuiNotReadyException(label(op));
    }

    // ------------------------------------------------------------------ focus listener
    /** connectProjectorFocusManager(pid, callback), or setFocusCallback(callback) where that is the registration. */
    public void connectFocusManager() throws RemoteException {
        wire.focusCallback(key(has(SET_FOCUS_CALLBACK) ? SET_FOCUS_CALLBACK : CONNECT_PROJECTOR_FOCUS_MANAGER));
    }

    /** setProjectorFocusListener(pid, callback); folded into the registration where the HAL has no such call. */
    public void setFocusListener() throws RemoteException {
        if (has(SET_PROJECTOR_FOCUS_LISTENER)) {
            wire.focusCallback(key(SET_PROJECTOR_FOCUS_LISTENER));
        } else if (!foldLogged) {
            foldLogged = true;
            Log.i(TAG, "setFocusListener: folded into the focus callback registration, nothing sent");
        }
    }

    // ------------------------------------------------------------------ TV event listener
    /** True where this HAL can send the GmTvManager events (event 5, picturemode:N, of the AI picture quality). */
    public boolean hasTvListener() { return has(SET_GM_TV_CALLBACK) || has(SET_GM_TV_LISTENER); }

    /**
     * The stock GmTvManagerWrapper registration of the TV event callback: setGmTvCallback(callback) on the AIDL HALs,
     * setGmTvListener(pid, callback) on the HIDL ones (libgmpftvmanager_hidl HIDLconnect passes getpid()). The events
     * go to sink on a binder thread (the transport's one callback object, so a second call only moves the sink).
     */
    public void setTvListener(TvEventSink sink) throws RemoteException {
        wire.tvCallback(key(has(SET_GM_TV_CALLBACK) ? SET_GM_TV_CALLBACK : SET_GM_TV_LISTENER), sink);
    }

    // ------------------------------------------------------------------ audio event listener
    /** True where this HAL can send the vendor's audio events (the stock GmAudioManager listener of XgimiServices). */
    public boolean hasAudioListener() { return has(SET_AUDIO_CALLBACK) || has(SET_AUDIO_LISTENER); }

    /**
     * The stock registration of the audio event callback: GmAudioManager setAudioCallback(callback) on the AIDL HALs,
     * IGmpf setAudioListener(pid, callback) on the HIDL ones. The events go to sink on a binder thread (the transport's
     * one callback object, so a second call only moves the sink).
     */
    public void setAudioListener(AudioEventSink sink) throws RemoteException {
        wire.audioCallback(key(has(SET_AUDIO_CALLBACK) ? SET_AUDIO_CALLBACK : SET_AUDIO_LISTENER), sink);
    }

    // ------------------------------------------------------------------ system event listener
    /** IGmpf setSystemListener(pid, callback), as the stock settings hear the serial port. The one callback object, so a second call only moves the sink. */
    public void setSystemListener(SystemEventSink sink) throws RemoteException { wire.systemCallback(key(SET_SYSTEM_LISTENER), sink); }

    // ------------------------------------------------------------------ heat event listener
    /** True where this HAL can say what its guard over the heat has found. */
    public boolean hasTemperatureListener() { return has(SET_TEMPERATURE_CALLBACK) || has(SET_TEMPERATURE_LISTENER); }

    /**
     * The stock registration of the heat event callback: TemperatureManager setTemperatureCallback(callback) on the AIDL HALs, IGmpf connectTemperatureManager(pid,
     * callback) and then setTemperatureListener(pid, callback) on the HIDL ones. The events go to sink on a binder thread (the transport's one callback object, so a second
     * call only moves the sink). It only listens: what the guard does, and at which temperature, stays the vendor's.
     */
    public void setTemperatureListener(TemperatureEventSink sink) throws RemoteException {
        if (has(SET_TEMPERATURE_CALLBACK)) {
            wire.temperatureCallback(key(SET_TEMPERATURE_CALLBACK), sink);
            return;
        }
        wire.temperatureCallback(key(CONNECT_TEMPERATURE_MANAGER), sink);
        wire.temperatureCallback(key(SET_TEMPERATURE_LISTENER), sink);
    }

    // ------------------------------------------------------------------ boot handshake
    /** setSystemUIState(1). A plain store in the vendor; idempotent. */
    public void setSystemUiReady() throws RemoteException { wire.i32(key(SET_SYSTEM_UI_STATE), SYSTEM_UI_STATE_READY); }

    public int getSystemUiState() throws RemoteException { return wire.retI32(key(GET_SYSTEM_UI_STATE)); }

    /** setBootAnimState(2). A plain store in the vendor; idempotent. */
    public void setBootAnimFinished() throws RemoteException { wire.i32(key(SET_BOOT_ANIM_STATE), BOOT_ANIM_STATE_FINISHED); }

    public int getBootAnimState() throws RemoteException { return wire.retI32(key(GET_BOOT_ANIM_STATE)); }

    /** goToBootCompleted(0 or 1). The caller guarantees once per boot (per stage). */
    public boolean goToBootCompleted(BootStage s) throws RemoteException {
        return wire.i32RetBool(key(GO_TO_BOOT_COMPLETED), s.wire);
    }

    /** goToSleep's values in stock PowerManagerService.xgimiPrepareSleep: mode 0 (STR), type 0 (the framework's prepare). */
    private static final int SLEEP_MODE_STR = 0;
    private static final int SLEEP_TYPE_PREPARE = 0;

    /**
     * goToSleep(0, 0) only: the vendor step of the stock STR sleep (power/StrPrepare, once per Android sleep). The
     * vendor sets its standby stage, runs its shutdown step and releases gmpf_wake_lock, which its wakeUp takes on every
     * STR resume (GitHub issue 5).
     */
    public void strPrepareSleep() throws RemoteException {
        wire.i32I32(key(GO_TO_SLEEP), SLEEP_MODE_STR, SLEEP_TYPE_PREPARE);
    }

    /** goToSleep's mode before a restart (0 before a power off), and its second type: the vendor stops its parts. */
    private static final int SLEEP_MODE_RESTART = 1, SLEEP_TYPE_STOP = 1;

    /**
     * What the stock sends before Android goes down (PowerManagerService.shutdownOrRebootInternal): goToSleep(mode, 0), then goToSleep(mode, 1), with which
     * the vendor mutes its amplifier and stops the display chain and what moves in it. Without them all of that ran on until the power was cut.
     */
    public void haltSleep(boolean restart) throws RemoteException {
        int mode = restart ? SLEEP_MODE_RESTART : SLEEP_MODE_STR;
        wire.i32I32(key(GO_TO_SLEEP), mode, SLEEP_TYPE_PREPARE);
        wire.i32I32(key(GO_TO_SLEEP), mode, SLEEP_TYPE_STOP);
    }

    /** Whether this projector's HAL has goToSleep (a row of its code table). */
    public boolean hasStrPrepareSleep() { return has(GO_TO_SLEEP); }

    /** sendFocusStatus(17): starts the vendor power-on AF flow. Handshake only, last. */
    public void sendPowerOnUiReady() throws RemoteException { wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_UI_READY); }

    // ------------------------------------------------------------------ focus
    /** sendFocusStatus(44): remote focus key short press. */
    public void sendRemoteAutofocus() throws RemoteException { wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_REMOTE_AF); }

    /** sendFocusStatus(4): our AF card is on screen (the vendor AF waits about 3 s for it). Caller: AfCardOverlay. */
    public void sendAfUiOpen() throws RemoteException { wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_AF_UI_OPEN); }

    /** sendFocusStatus(5) then (3): a shown AF card was closed. Caller: AfCardOverlay, after a 4. */
    public void sendAfCardClosed() throws RemoteException {
        wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_AF_CARD_CLOSED);
        wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_AF_CARD_DONE);
    }

    /** sendFocusStatus(3): the user stopped the AF on the card. Caller: AfCardOverlay. */
    public void sendAfStop() throws RemoteException { wire.u8(key(SEND_FOCUS_STATUS), FOCUS_STATUS_AF_CARD_DONE); }

    /** manualFocus(17 / 0 / 1 / 2). Returns at once; the vendor runs the motor itself. */
    public void manualFocus(ManualFocus m) throws RemoteException { wire.u8(key(MANUAL_FOCUS), m.wire); }

    /** Autofocus at power-on. */
    public boolean getPowerOnAf() throws RemoteException { return wire.retBool(key(IS_POWER_ON_AF_ENABLED)); }
    public void setPowerOnAf(boolean on) throws RemoteException { wire.bool(key(POWER_ON_AF_ENABLE), on); }
    /** Autofocus after the projector was moved. */
    public boolean getMoveAf() throws RemoteException { return wire.retBool(key(GET_ANG_TRIGGER_AF)); }
    public boolean setMoveAf(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_ANG_TRIGGER_AF), on); }

    // ------------------------------------------------------------------ keystone
    /** autoKst(). May block inside the HAL for seconds: keystone thread only. */
    public byte autoKst() throws RemoteException {
        gate(GmpfGate.AUTO_KEYSTONE, "autoKst");
        return wire.retI8(key(AUTO_KST));
    }

    /** uiAkDisplay(type): the AK overlay rendered step type (the vendor waits up to 5 s for it). Ack types only. */
    public void uiAkDisplay(int type) throws RemoteException {
        if (!oneOf(type, AK_ACK_TYPES)) throw new IllegalArgumentException("uiAkDisplay: type " + type + " is not an AK ack type");
        wire.i32(key(UI_AK_DISPLAY), type);
    }

    /** generateLogoByTrapezoid(0): regenerate the boot logo after manual keystone. */
    public int regenerateBootLogo() throws RemoteException { return wire.i32RetI32(key(GENERATE_LOGO_BY_TRAPEZOID), 0); }

    /** temporarySwitchTrigger(2, enable): pause / resume real-time AK around the keystone, zoom and rotation screens. */
    public boolean setRealtimeAkTemporarily(boolean enable) throws RemoteException {
        return wire.i32BoolRetBool(key(TEMPORARY_SWITCH_TRIGGER), TEMPORARY_SWITCH_AK, enable);
    }

    /**
     * temporarySwitchTrigger(0, false): ends the temporary switch, exactly as stock SystemUI
     * AuxiliaryCurtainAlignDialog.dismiss (the Z9X HB, the RS 20 v1.6.52). Only from core CurtainAlignOverlay after
     * its show sent (2, false).
     */
    public boolean resetRealtimeAkTemporary() throws RemoteException {
        return wire.i32BoolRetBool(key(TEMPORARY_SWITCH_TRIGGER), RESET_TEMPORARY_SWITCH_AK, false);
    }

    /** correctKeystoneReset(0) with the rest of stock setIChipReset, ONLY in HDMI game top-speed mode (refused otherwise). */
    public void resetKeystoneForTopSpeedGame() throws RemoteException {
        GameModeOption cur = getGameModeOption();
        if (cur == null || !cur.isTopSpeed()) {
            throw new IllegalStateException("correctKeystoneReset only in top-speed game mode (now " + cur + ")");
        }
        chipReset();
    }

    /** Stock setIChipReset: correctKeystoneReset(0), then switchKeystoneMode(0, 0) only when the mode reads 6. */
    protected final int chipReset() throws RemoteException {
        wire.u8(key(CORRECT_KEYSTONE_RESET), 0);
        int mode = wire.retI32(key(GET_CURRENT_KEYSTONE_MODE));
        if (mode == KEYSTONE_MODE_LEAVE_ON_RESET) {
            boolean r = wire.i32I32RetBool(key(SWITCH_KEYSTONE_MODE), 0, 0);
            Log.i(TAG, "keystone reset: mode read " + mode + ", switchKeystoneMode(0,0) -> " + r);
        }
        return mode;
    }

    /** translationKst(dir, onlyCheck) -> 0 possible / -1 at the edge: a software move of the picture (no motor). */
    public int shiftPicture(ShiftDir d, boolean onlyCheck) throws RemoteException {
        gate(GmpfGate.ZOOM_SHIFT, "translationKst");
        return wire.i32BoolRetI32(key(TRANSLATION_KST), d.wire, onlyCheck);
    }

    /**
     * The stock four way check of the picture shift (newsettings PtzViewModel.refresh: translationKst(dir, true) per
     * way): {up, down, left, right}, 0 = the picture can still go that way, -1 = at the edge, -2 = the call failed.
     */
    public int[] shiftChecks() {
        ShiftDir[] ways = {ShiftDir.UP, ShiftDir.DOWN, ShiftDir.LEFT, ShiftDir.RIGHT};
        int[] r = new int[ways.length];
        for (int i = 0; i < ways.length; i++) {
            try {
                r[i] = shiftPicture(ways[i], true);
            } catch (Throwable t) {
                Log.w(TAG, "translationKst check " + ways[i] + ": " + t);
                r[i] = -2;
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ projection toggles (getter first, setter on click)
    /** Fit the picture into the projection screen (curtain). */
    public boolean getCurtainFit() throws RemoteException { return wire.retBool(key(GET_PROJ_CURTAIN_ADP)); }
    public void setCurtainFit(boolean on) throws RemoteException {
        gate(GmpfGate.CURTAIN_FIT, "setProjCurtainAdp");
        wire.bool(key(SET_PROJ_CURTAIN_ADP), on);
    }
    /** Obstacle avoidance. */
    public boolean getObstacleAvoid() throws RemoteException { return wire.retBool(key(GET_PROJ_SCREEN_ADP)); }
    public void setObstacleAvoid(boolean on) throws RemoteException {
        gate(GmpfGate.OBSTACLE_AVOID, "setProjScreenAdp");
        wire.bool(key(SET_PROJ_SCREEN_ADP), on);
    }
    /** Auto keystone at power-on. */
    public boolean getPowerOnAk() throws RemoteException { return wire.retBool(key(GET_POWER_ON_AK_FLAG)); }
    public void setPowerOnAk(boolean on) throws RemoteException { wire.bool(key(SAVE_POWER_ON_AK_FLAG), on); }

    /**
     * Power On Auto Boot (stock 通电自动开机): the projector starts when the mains comes on. Stock newsettings
     * GmDeviceManager.setPowerOnMode(on ? 1 : 0) and getPowerOnMode() == 1; the vendor keeps it in its boot loader
     * environment. Read with the menu, written only when the user flips the row.
     */
    public boolean getPowerOnMode() throws RemoteException { return wire.retU8(key(GET_POWER_ON_MODE)) == POWER_ON_MODE_ON; }

    public void setPowerOnMode(boolean on) throws RemoteException {
        wire.u8(key(SET_POWER_ON_MODE), on ? POWER_ON_MODE_ON : POWER_ON_MODE_OFF);
    }
    // ------------------------------------------------------------------ wall colour adaptation (apps/core/lumen-wallcolor)
    /**
     * startAutoColor(): the vendor runs the stock wall colour adaptation (camera through V4L2, ac_server, the result
     * as the display's colour point) and reports through focus event 11001. Stock calls setAEOnOff(false) first.
     */
    public boolean startAutoColor() throws RemoteException { return wire.retBool(key(START_AUTO_COLOR)); }

    /** setAutoColorCalibration(): the stock use the matched colour of the result bar (libxgimi: select the effect after AC). */
    public boolean useAutoColorMatched() throws RemoteException { return wire.retBool(key(SET_AUTO_COLOR_CALIBRATION)); }

    /** setAutoColorDefault(): the stock use the original colour and the card's reset (select the effect before AC). */
    public boolean useAutoColorOriginal() throws RemoteException { return wire.retBool(key(SET_AUTO_COLOR_DEFAULT)); }

    /** Real-time keystone (auto keystone after the projector was moved). */
    public boolean getMoveAk() throws RemoteException { return wire.retBool(key(GET_ACC_TRIGGER_AK)); }
    public boolean setMoveAk(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_ACC_TRIGGER_AK), on); }
    /** Automatic flip ("Auto" projection mode). */
    public boolean getAutoReverse() throws RemoteException { return wire.retBool(key(GET_AUTO_REVERSE)); }
    public boolean setAutoReverse(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_AUTO_REVERSE), on); }

    /** getProjectorPutMode() (null if not 0..3). */
    public PutMode getPutMode() throws RemoteException { return PutMode.fromWire(wire.retU8(key(GET_PROJECTOR_PUT_MODE))); }
    /** setProjectorPutMode: flips the image at once, confirm first. */
    public void setPutMode(PutMode m) throws RemoteException { wire.u8(key(SET_PROJECTOR_PUT_MODE), m.wire); }

    // ------------------------------------------------------------------ lamp / screen
    /** getDlpLumensLevel() -> 1..10. */
    public int getLampLevel() throws RemoteException {
        gate(GmpfGate.LIGHT_LEVEL, "getDlpLumensLevel");
        return wire.retU8(key(GET_DLP_LUMENS_LEVEL));
    }
    public void setLampLevel(int level) throws RemoteException {
        gate(GmpfGate.LIGHT_LEVEL, "setDlpLumensLevel");
        wire.u8(key(SET_DLP_LUMENS_LEVEL), checkRange("lamp level", level, LAMP_MIN, LAMP_MAX));
    }

    /** getDlpLumensMode() raw: the colour temperature, or the lumens mode that a picture mode holds. */
    public int getLumensModeRaw() throws RemoteException { return wire.retU8(key(GET_DLP_LUMENS_MODE)); }
    /**
     * setDlpLumensMode(mode): a colour temperature of this model's own list, never another lumens mode (7 most light,
     * 8 least light, 15 test). Re-read the lamp level afterwards.
     */
    public void setColorTemp(int mode) throws RemoteException {
        gate(GmpfGate.COLOR_TEMP, "setDlpLumensMode");
        if (!oneOf(mode, rules().lumensModes())) throw new IllegalArgumentException("lumens mode " + mode + ": not of this model");
        wire.u8(key(SET_DLP_LUMENS_MODE), mode);
    }

    /** Light / screen on. */
    public boolean getScreenOn() throws RemoteException { return wire.retBool(key(GET_SCREEN_ON_OFF)); }
    /** setScreenOnOff(bool): lamp and lens door, as stock xgimiPrepareSleep. */
    public void setScreenOn(boolean on) throws RemoteException { wire.bool(key(SET_SCREEN_ON_OFF), on); }

    /** Smart eye protection (ToF human detect); the setter only while the NUI fifo reader is up. Confirm before OFF. */
    public boolean getEyeProtection() throws RemoteException { return wire.retBool(key(GET_HUMAN_DETECT_ON_OFF)); }
    public boolean setEyeProtection(boolean on) throws RemoteException {
        requireNuiReader(SET_HUMAN_DETECT_ON_OFF);
        return wire.boolRetBool(key(SET_HUMAN_DETECT_ON_OFF), on);
    }
    public boolean getEyeProtectionScreenOn() throws RemoteException { return wire.retBool(key(GET_HUMAN_DETECT_SCREEN_ON_OFF)); }
    /** setHumanDetectScreenOnOff(TRUE) only: the light back after an eye-protection blank. */
    public boolean restoreEyeProtectionScreen() throws RemoteException {
        requireNuiReader(SET_HUMAN_DETECT_SCREEN_ON_OFF);
        return wire.boolRetBool(key(SET_HUMAN_DETECT_SCREEN_ON_OFF), true);
    }

    /**
     * uiHeartBeatSet(name, arm, period ms): arms (or disarms) the vendor UI watchdog; without a beat within the period
     * the vendor gives the light back itself. Name and period fixed by the caller; only while the NUI reader is up.
     */
    public byte uiHeartBeatSet(String name, boolean arm, int periodMs) throws RemoteException {
        checkWatchName(name);
        checkRange("heartbeat period", periodMs, HEARTBEAT_MIN_MS, HEARTBEAT_MAX_MS);
        requireNuiReader(UI_HEART_BEAT_SET);
        return wire.strI32I32RetI8(key(UI_HEART_BEAT_SET), name, arm ? 1 : 0, periodMs);
    }

    /** uiHeartBeatDo(name): one beat of the armed watchdog. */
    public byte uiHeartBeatDo(String name) throws RemoteException {
        checkWatchName(name);
        requireNuiReader(UI_HEART_BEAT_DO);
        return wire.strRetI8(key(UI_HEART_BEAT_DO), name);
    }

    /** Watchdog names: short ASCII identifiers only (the vendor compares a fixed buffer). */
    private static void checkWatchName(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_]{1,31}")) throw new IllegalArgumentException("bad watchdog name: " + name);
    }

    /** Senior colour switch: GmTvManager 179 getElderColorTone() (1 = on); only on the Z9X HB here. */
    public int getElderColorTone() throws RemoteException { return wire.retI32(key(GET_ELDER_COLOR_TONE)); }
    /** GmTvManager 180 setElderColorTone(on ? 1 : 0). */
    public boolean setElderColorTone(boolean on) throws RemoteException {
        return wire.i32RetBool(key(SET_ELDER_COLOR_TONE), on ? 1 : 0);
    }
    /** Senior colour strength: GmTvManager 181 getElderColorLevel() (0..2). */
    public int getElderColorLevel() throws RemoteException { return wire.retI32(key(GET_ELDER_COLOR_LEVEL)); }
    /** GmTvManager 182 setElderColorLevel(level), level 0..2 only (stock ElderlyColorDialog levelMap). */
    public boolean setElderColorLevel(int level) throws RemoteException {
        return wire.i32RetBool(key(SET_ELDER_COLOR_LEVEL), checkRange("senior colour", level, 0, ELDER_LEVEL_MAX));
    }
    /** Rainbow reduction switch: DisplayManager 203 getRainbowReductionStatus() (1 = on); Z9X HB G0148 only. */
    public int getRainbowReductionStatus() throws RemoteException { return wire.retI32(key(GET_RAINBOW_REDUCTION_STATUS)); }
    /** DisplayManager 205 setRainbowReductionStatus(on ? 1 : 0). */
    public boolean setRainbowReductionStatus(boolean on) throws RemoteException {
        return wire.i32RetBool(key(SET_RAINBOW_REDUCTION_STATUS), on ? 1 : 0);
    }

    /** getSystemTemperature() -> deg C. */
    public int getSystemTemperature() throws RemoteException { return wire.retU8(key(GET_SYSTEM_TEMPERATURE)); }

    // ------------------------------------------------------------------ picture (window 0)
    /** getPictureMode(0), raw: org.lumen.menu.PictureNow names it. */
    public int getPictureModeRaw() throws RemoteException { return wire.i32RetI32(key(GET_PICTURE_MODE), WINDOW_MAIN); }
    /**
     * setPictureMode(0, mode): a mode of this model's own list, never the game picture, a scene of the AI mode
     * ({@link #setAiScene}) or a Youku mode. Re-read every PQ getter afterwards (vendor side effects).
     */
    public boolean setPictureMode(int mode) throws RemoteException {
        if (mode == PICTURE_MODE_OFFICE) gate(GmpfGate.OFFICE_MODE, "setPictureMode(OFFICE)");
        if (!oneOf(mode, rules().pictureModes())) throw new IllegalArgumentException("picture mode " + mode + ": not of this model");
        return wire.i32I32RetBool(key(SET_PICTURE_MODE), WINDOW_MAIN, mode);
    }
    /**
     * setPictureMode(0, scene) of the AI picture quality (org.lumen.aipq.AiPq): an AI scene 10..17 only, the one
     * stock XRMService writes over the menu's AI 10 (the Youku bluray modes 19 / 20 of stock AIPQ are refused: no
     * Youku app on Lumen).
     */
    public boolean setAiScene(int scene) throws RemoteException {
        return wire.i32I32RetBool(key(SET_PICTURE_MODE), WINDOW_MAIN,
                checkRange("ai scene", scene, AI_SCENE_FIRST, AI_SCENE_LAST));
    }
    /**
     * User picture modes (stock newsettings CustomizeDataManager, Z9X HB G0130 and the MT9681 projectors): TV 195
     * CreateNewCustomImageMode(-1) makes one from the mode in use and returns its id (-1 = none).
     */
    public int createCustomPictureMode() throws RemoteException {
        return wire.i32RetI32(key(CREATE_NEW_CUSTOM_IMAGE_MODE), CUSTOM_FROM_CURRENT);
    }
    /** TV 196 DeleteCustomImageMode(id): 1 = deleted (stock checks == 1). */
    public int deleteCustomPictureMode(int id) throws RemoteException {
        return wire.i32RetI32(key(DELETE_CUSTOM_IMAGE_MODE), checkRange("custom picture mode", id, 0, Integer.MAX_VALUE));
    }
    /** TV 198 GetCustomImageModeMapping(id): the stock mode a user mode is based on. */
    public int customPictureBase(int id) throws RemoteException {
        return wire.i32RetI32(key(GET_CUSTOM_IMAGE_MODE_MAPPING), checkRange("custom picture mode", id, 0, Integer.MAX_VALUE));
    }
    /** TV 197 SwitchCustomImageModeMapping(id, base): the user mode takes the stock mode {@code base} as its base. */
    public int setCustomPictureBase(int id, int base) throws RemoteException {
        return wire.i32I32RetI32(key(SWITCH_CUSTOM_IMAGE_MODE_MAPPING), checkRange("custom picture mode", id, 0, Integer.MAX_VALUE),
                checkRange("custom base", base, 0, Integer.MAX_VALUE));
    }
    /** setPictureMode(0, id) of a user mode (an id CreateNewCustomImageMode gave, never a stock or AI id). */
    public boolean setCustomPictureMode(int id) throws RemoteException {
        return wire.i32I32RetBool(key(SET_CUSTOM_PICTURE_MODE), WINDOW_MAIN, checkRange("custom picture mode", id, 0, Integer.MAX_VALUE));
    }
    /** isVideoPlaying() where this HAL has it, else false (the AI video types then fall back to the default scene). */
    public boolean isVideoPlayingOrFalse() throws RemoteException { return has(IS_VIDEO_PLAYING) && isVideoPlaying(); }

    public int getPq(PqItem item) throws RemoteException {
        switch (item) {
            case BRIGHTNESS: return getWindowValue(GET_BRIGHTNESS);
            case CONTRAST: return getWindowValue(GET_CONTRAST);
            case SATURATION: return getWindowValue(GET_SATURATION);
            case SHARPNESS: return getWindowValue(GET_SHARPNESS);
            default: throw new IllegalArgumentException("pq " + item);
        }
    }
    /** Debounce sliders (200 ms, drop older values). */
    public boolean setPq(PqItem item, int value) throws RemoteException {
        int v = checkRange(item.name(), value, 0, PERCENT_MAX);
        switch (item) {
            case BRIGHTNESS: return setWindowValue(SET_BRIGHTNESS, v);
            case CONTRAST: return setWindowValue(SET_CONTRAST, v);
            case SATURATION: return setWindowValue(SET_SATURATION, v);
            case SHARPNESS: return setWindowValue(SET_SHARPNESS, v);
            default: throw new IllegalArgumentException("pq " + item);
        }
    }

    public int getMemcLevel() throws RemoteException { return wire.i32RetI32(key(GET_MEMC_LEVEL), WINDOW_MAIN); }
    public boolean setMemcLevel(MemcLevel l) throws RemoteException {
        return wire.i32I32RetBool(key(SET_MEMC_LEVEL), WINDOW_MAIN, l.wire);
    }

    /** White balance gains and offsets (stock professional picture settings), 0..100. */
    public int getWb(WbItem item) throws RemoteException {
        switch (item) {
            case RED_GAIN: return getWindowValue(GET_COLOR_TEMP_RED_GAIN);
            case GREEN_GAIN: return getWindowValue(GET_COLOR_TEMP_GREEN_GAIN);
            case BLUE_GAIN: return getWindowValue(GET_COLOR_TEMP_BLUE_GAIN);
            case RED_OFFSET: return getWindowValue(GET_COLOR_TEMP_RED_OFFSET);
            case GREEN_OFFSET: return getWindowValue(GET_COLOR_TEMP_GREEN_OFFSET);
            case BLUE_OFFSET: return getWindowValue(GET_COLOR_TEMP_BLUE_OFFSET);
            default: throw new IllegalArgumentException("wb " + item);
        }
    }
    public boolean setWb(WbItem item, int value) throws RemoteException {
        int v = checkRange(item.name(), value, 0, PERCENT_MAX);
        switch (item) {
            case RED_GAIN: return setWindowValue(SET_COLOR_TEMP_RED_GAIN, v);
            case GREEN_GAIN: return setWindowValue(SET_COLOR_TEMP_GREEN_GAIN, v);
            case BLUE_GAIN: return setWindowValue(SET_COLOR_TEMP_BLUE_GAIN, v);
            case RED_OFFSET: return setWindowValue(SET_COLOR_TEMP_RED_OFFSET, v);
            case GREEN_OFFSET: return setWindowValue(SET_COLOR_TEMP_GREEN_OFFSET, v);
            case BLUE_OFFSET: return setWindowValue(SET_COLOR_TEMP_BLUE_OFFSET, v);
            default: throw new IllegalArgumentException("wb " + item);
        }
    }

    private int getWindowValue(GmpfOp op) throws RemoteException { return wire.i32RetI32(key(op), WINDOW_MAIN); }

    private boolean setWindowValue(GmpfOp op, int value) throws RemoteException {
        return wire.i32I32RetBool(key(op), WINDOW_MAIN, value);
    }

    /** getUcdLevel(0) -> 0..3 ("local contrast"). */
    public int getLocalContrast() throws RemoteException { return wire.i32RetI32(key(GET_UCD_LEVEL), WINDOW_MAIN); }
    public boolean setLocalContrast(int level) throws RemoteException {
        return wire.i32I32RetBool(key(SET_UCD_LEVEL), WINDOW_MAIN, checkRange("ucd level", level, 0, UCD_MAX));
    }
    /** Whether this projector has both local contrast calls (a table row of the contrast hold; no vendor call). */
    public boolean hasLocalContrast() { return has(GET_UCD_LEVEL) && has(SET_UCD_LEVEL); }

    public int getNoiseReduction() throws RemoteException { return wire.i32RetI32(key(GET_3DNR), WINDOW_MAIN); }
    public boolean setNoiseReduction(NoiseReduction n) throws RemoteException {
        return wire.i32I32RetBool(key(SET_3DNR), WINDOW_MAIN, n.wire);
    }

    /** The vendor keeps a colour space for this answer of getPictureMode: a mode of the stock, or one of the user where he can make modes. No vendor call. */
    public boolean keepsColorSpace(int pictureMode) {
        return pictureMode >= 0 && pictureMode <= (has(SET_CUSTOM_PICTURE_MODE) ? PICTURE_MODE_MAX : STOCK_MODE_MAX);
    }
    /** getDispColorSpace(source, pictureMode): as stock, source 1 / 2 on HDMI 1 / 2, else 0; the mode is getPictureMode's. */
    public int getColorSpaceRaw(int source, int pictureMode) throws RemoteException {
        gate(GmpfGate.COLOR_SPACE, "getDispColorSpace");
        return wire.i32I32RetI32(key(GET_DISP_COLOR_SPACE), checkRange("source", source, 0, SOURCE_MAX),
                checkRange("picture mode", pictureMode, 0, PICTURE_MODE_MAX));
    }
    /** switchDispColorSpace(cs) (stock ignores the result and re-reads). */
    public int setColorSpace(ColorSpace cs) throws RemoteException {
        gate(GmpfGate.COLOR_SPACE, "switchDispColorSpace");
        return wire.i32RetI32(key(SWITCH_DISP_COLOR_SPACE), cs.wire);
    }

    public int getHdrType() throws RemoteException { return wire.retI32(key(GET_HDR_TYPE)); }

    // ------------------------------------------------------------------ signal panel reads (lumen-signal)
    /** getDolbyVisionPicMode(): the picture mode of a film in Dolby Vision ({@link DolbyMode}). */
    @Override public int dvMode() throws RemoteException { return wire.retI32(key(GET_DOLBY_VISION_PIC_MODE)); }
    /** setDolbyVisionPicMode(mode), one of the two. */
    @Override public boolean dvModeSet(int mode) throws RemoteException {
        if (!DolbyMode.isMode(mode)) throw new IllegalArgumentException("Dolby Vision mode " + mode);
        return wire.i32RetBool(key(SET_DOLBY_VISION_PIC_MODE), mode);
    }

    /** getDolbyVisionTmaxSize(): the inches of the screen that Dolby Vision is drawn for. */
    @Override public int dvSize() throws RemoteException { return wire.retI32(key(GET_DOLBY_VISION_TMAX_SIZE)); }
    /** getDolbyVisionTmaxGain(): its gain times ten. */
    @Override public int dvGain() throws RemoteException { return wire.retI32(key(GET_DOLBY_VISION_TMAX_GAIN)); }
    /** setDolbyVisionTmax(gain, size), both of the lists of the stock. */
    @Override public boolean dvSet(int gain, int size) throws RemoteException {
        if (!DolbyScreen.isGain(gain) || !DolbyScreen.isSize(size)) throw new IllegalArgumentException("Dolby Vision screen " + gain + " " + size);
        return wire.i32I32RetBool(key(SET_DOLBY_VISION_TMAX), gain, size);
    }

    /** HB TV 153 getHdmiHwConfig(port 1 | 2) -> {hwPortId, cecEnable, arcEnable, physicalAddr}. */
    public int[] getHdmiHwConfig(int hdmi) throws RemoteException {
        return wire.i32RetObject(key(GET_HDMI_HW_CONFIG), checkRange("hdmi port", hdmi, 1, 2), HDMI_HW_FIELDS);
    }

    /** Z9X 439 getTemperatureFromSensor(index 1..12) -> degrees C, 0 = no such sensor (LumenSensors reads the same). */
    public float getSensorTemperature(int index) throws RemoteException {
        return wire.u8RetF32(key(GET_TEMPERATURE_FROM_SENSOR), checkRange("sensor", index, 1, SENSOR_MAX));
    }

    public int getCurrentInputSource() throws RemoteException { return wire.retI32(key(GET_CURRENT_INPUT_SOURCE)); }

    /** getSignalStatus(): the lock of the HDMI input on screen, 3 = a stable picture (lumen-hdmi HdmiLink.STABLE). Read-only. */
    public int getSignalStatus() throws RemoteException { return wire.retI32(key(GET_SIGNAL_STATUS)); }

    /**
     * Connects HDMI 1 / 2 to the main video window, or gives it back to Android (SOURCE_MEDIA), as the stock HDMI player.
     * Where the HAL has switchInputSourceWithCallingPid it takes our pid (kept only for its client-died fallback),
     * else the plain switchInputSource. Any other source is refused.
     */
    public boolean switchInputSource(int source) throws RemoteException {
        if (!oneOf(source, SOURCE_MEDIA, SOURCE_HDMI1, SOURCE_HDMI2)) throw new IllegalArgumentException("source " + source);
        if (has(SWITCH_INPUT_SOURCE_WITH_CALLING_PID)) {
            return wire.i32I32RetBool(key(SWITCH_INPUT_SOURCE_WITH_CALLING_PID), source, Process.myPid());
        }
        return wire.i32RetBool(key(SWITCH_INPUT_SOURCE), source);
    }

    // ------------------------------------------------------------------ HDMI settings of the current input
    /** getHdmiRange() -> 0 auto / 1 full / 2 limited. */
    public int getHdmiRange() throws RemoteException { return wire.retI8(key(GET_HDMI_RANGE)); }
    /** setHdmiRange(r): saved by the vendor per input. Caller checks HDMI is on screen. */
    public boolean setHdmiRange(HdmiRange r) throws RemoteException { return wire.u8RetBool(key(SET_HDMI_RANGE), r.wire); }

    /** The EDID versions {@link #setEdidVersion} may send on this projector (a copy). */
    public int[] edidVersions() { return rules().edidVersions().clone(); }
    public int getEdidVersion() throws RemoteException { return wire.retI32(key(GET_EDID_VERSION)); }
    /** setEdidVersion(v), this projector's stock values only: the source sees a new EDID and reconnects. */
    public boolean setEdidVersion(int v) throws RemoteException {
        if (!oneOf(v, rules().edidVersions())) throw new IllegalArgumentException("edid " + v + ": not a stock value here");
        return wire.i32RetBool(key(SET_EDID_VERSION), v);
    }

    // ------------------------------------------------------------------ 3D (the five stock calls, nothing else)
    public boolean isVideoPlaying() throws RemoteException { return wire.retBool(key(IS_VIDEO_PLAYING)); }

    /** enable3D(1 off | 2 side-by-side | 3 top-bottom). The vendor refuses by itself without a fit video. */
    public boolean set3DMode(Mode3D m) throws RemoteException { return wire.u8RetBool(key(ENABLE_3D), m.wire); }

    /** enable3DTo2D(side-by-side | top-bottom): one eye's picture, no glasses. */
    public boolean set3DTo2D(boolean topBottom) throws RemoteException {
        return wire.u8RetBool(key(ENABLE_3D_TO_2D), (topBottom ? Mode3D.TOP_BOTTOM : Mode3D.SIDE_BY_SIDE).wire);
    }

    /** getCurrent3DFormat(); 2D without a call where the HAL has no 3D (shared code reads an unknown state as 3D). */
    public int getCurrent3DFormat() throws RemoteException {
        return has(GET_CURRENT_3D_FORMAT) ? wire.retU8(key(GET_CURRENT_3D_FORMAT)) : Mode3D.OFF.wire;
    }

    /** is3DTo2DEnabled(); false without a call where the HAL has no 3D. */
    public boolean is3DTo2DEnabled() throws RemoteException {
        return has(IS_3D_TO_2D_ENABLED) && wire.retBool(key(IS_3D_TO_2D_ENABLED));
    }

    // ------------------------------------------------------------------ optical zoom (ZoomGuard holds the session rules)
    /** zoomControl(5, 10): the lens walks home to the biggest picture, into the vendor's limit position, as stock reset. */
    public int zoomHome() throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "zoomControl(5, 10)");
        int r = wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_HOME, ZOOM_STEPS);
        ZoomGuard.noteHome();
        return r;
    }

    /** zoomControl(12, 10): the number of limit positions beyond optical index 0 (a read, stock getLimitStep). */
    public int getZoomLimitTotal() throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "zoomControl(12, 10)");
        int r = wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_LIMIT_TOTAL, ZOOM_STEPS);
        ZoomGuard.noteLimitTotal(r);
        return r;
    }

    /** zoomControl(11, 10): the zoom ratio x100 at the lens start (a read, stock ZoomStateView.getEndRation). */
    public int getZoomEndRatio() throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "zoomControl(11, 10)");
        return wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_END_RATIO, ZOOM_STEPS);
    }

    /** zoomControl(13, 10): the zoom ratio x100 at the limit position (a read, stock ZoomStateView.getLimitEndRation). */
    public int getZoomLimitRatio() throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "zoomControl(13, 10)");
        return wire.i32I32RetI32(key(ZOOM_CONTROL), ZOOM_LIMIT_RATIO, ZOOM_STEPS);
    }

    /** zoomStart(0): opens the session (the vendor takes the motor position here). */
    public int zoomSessionStart() throws RemoteException {
        ZoomGuard.clearReads();
        int r = wire.i32RetI32(key(ZOOM_START), ZOOM_SESSION);
        ZoomGuard.sessionOpened();
        return r;
    }

    /** zoomFinish(0): closes the session; always after zoomStart, also on errors. */
    public int zoomSessionFinish() throws RemoteException {
        ZoomGuard.sessionClosed();
        return wire.i32RetI32(key(ZOOM_FINISH), ZOOM_SESSION);
    }

    /** getZoomStepRange() -> {ret, opticalMin, opticalMax, digitalMin, digitalMax}. Valid inside a session; callers validate. */
    public int[] getZoomStepRange() throws RemoteException {
        int[] v = wire.i32Struct(key(GET_ZOOM_STEP_RANGE), 4);
        ZoomGuard.noteRange(v[1], v[2]);
        return v;
    }

    /** getCurrentZoomStep2() -> {ret, optical, digital}. Callers validate. */
    public int[] getZoomStep() throws RemoteException {
        int[] v = wire.i32Struct(key(GET_CURRENT_ZOOM_STEP2), 2);
        ZoomGuard.noteStep(v[1]);
        return v;
    }

    /**
     * setOpticalZoomStep(step): one bounded lens move, refused here (nothing sent) unless ZoomGuard.checkOpticalStep
     * passes: inside a prepared session, in the read range, the neighbour of a fresh step read, not in the limit zone.
     */
    public int setOpticalZoomStep(int step) throws RemoteException {
        gate(GmpfGate.OPTICAL_ZOOM, "setOpticalZoomStep");
        checkRange("optical zoom step", step, 0, ZoomGuard.MAX_OPTICAL_STEP);
        ZoomGuard.checkOpticalStep(label(SET_OPTICAL_ZOOM_STEP), step, rules().stepNeedsLimitRead());
        return wire.i32RetI32(key(SET_OPTICAL_ZOOM_STEP), step);
    }

    /** setDigitalZoomStep(step): the stock digital zoom inside the panel (no motor); callers send only a neighbour. */
    public int setDigitalZoomStep(int step) throws RemoteException {
        gate(GmpfGate.DIGITAL_ZOOM, "setDigitalZoomStep");
        return wire.i32RetI32(key(SET_DIGITAL_ZOOM_STEP), checkRange("digital zoom step", step, -DIGITAL_ZOOM_LIMIT, DIGITAL_ZOOM_LIMIT));
    }

    /**
     * The digital zoom back to 0 in neighbour steps (setDigitalZoomStep(d - 1), each one read back with
     * getCurrentZoomStep2), as the stock dial walks its digital tail; stops on a refusal or a step that does not move.
     * Inside a zoom session. Returns the digital step reached.
     */
    public int digitalZoomHome(int from) throws RemoteException {
        int d = from;
        for (int i = 0; i <= DIGITAL_ZOOM_LIMIT && d > 0; i++) {
            int r = setDigitalZoomStep(d - 1);
            int now = getZoomStep()[2];
            if (r != 0 || now >= d) {
                Log.w(TAG, "setDigitalZoomStep(" + (d - 1) + ") -> " + r + ", digital " + now + ": stopped");
                return now;
            }
            d = now;
        }
        return d;
    }

    // ------------------------------------------------------------------ motion sensor reads, rate-limited
    /** getTofDistance() -> mm, one active measurement (about 0.6 s). Never in a loop or a timer. */
    public int getTofDistance() throws RemoteException {
        gate(GmpfGate.MOTION, "getTofDistance");
        K k = key(GET_TOF_DISTANCE);
        tof.take(wire.code(k) + " getTofDistance");
        return wire.retI32(k);
    }

    /** getMotionDetection() -> {acc x, y, z, gyro x, y, z, type}; axis order and signs UNVERIFIED for the pitch. */
    public int[] getMotionDetection() throws RemoteException {
        gate(GmpfGate.MOTION, "getMotionDetection");
        K k = key(GET_MOTION_DETECTION);
        motion.take(wire.code(k) + " getMotionDetection");
        return wire.motion(k);
    }

    // ------------------------------------------------------------------ HDMI / game / 120 Hz
    public int getAspectRatioRaw() throws RemoteException { return wire.retI32(key(GET_ASPECT_RATIO)); }
    /** setAspectRatio(a), one that the stock of this projector sends. HDMI only. */
    public boolean setAspectRatio(AspectRatio a) throws RemoteException {
        if (!rules().aspectRatios().contains(a)) throw new IllegalArgumentException("aspect ratio " + a);
        return wire.i32RetBool(key(SET_ASPECT_RATIO), a.wire);
    }

    /** getGameModeOption() -> 0..3 (null otherwise); for OPTION_LAG_MS after a write that answered true, the write. */
    public GameModeOption getGameModeOption() throws RemoteException {
        GameModeOption w = option.now();
        return w != null ? w : GameModeOption.fromWire(wire.retI32(key(GET_GAME_MODE_OPTION)));
    }

    /** setGameModeOption(0..3). HDMI only. After top speed stock also resets the keystone (resetKeystoneForTopSpeedGame). */
    public boolean setGameModeOption(GameModeOption o) throws RemoteException {
        if (o == GameModeOption.BASIC_HFR || o == GameModeOption.TOP_SPEED_HFR) gate(GmpfGate.GAME_HFR, "setGameModeOption(" + o.wire + ")");
        boolean r = wire.i32RetBool(key(SET_GAME_MODE_OPTION), o.wire);
        if (r) option.took(o);
        return r;
    }

    /** setOutputTiming(4 on | 6 off): "Ultra 120 Hz", the screen blanks about 4 s. Caller refuses with 3D or >= 62 Hz input. */
    public boolean setOutputTiming(OutputTiming t) throws RemoteException { return wire.i32RetBool(key(SET_OUTPUT_TIMING), t.wire); }

    // ------------------------------------------------------------------ sound
    /** getSoundeffect() (null if not a known mode). */
    public SoundEffect getSoundEffect() throws RemoteException { return SoundEffect.fromWire(getSoundEffectRaw()); }
    /** getSoundeffect() raw 0..255 (boot safety check of SoundProfiles). */
    public int getSoundEffectRaw() throws RemoteException { return wire.retU8(key(GET_SOUND_EFFECT)) & 0xff; }

    /** setSoundeffect: only AI / MOVIE / MUSIC / SPORTS / KARAOKE (the modes with an amp table). */
    public void setSoundEffect(SoundEffect e) throws RemoteException {
        if (e != SoundEffect.AI && e != SoundEffect.MOVIE && e != SoundEffect.MUSIC
                && e != SoundEffect.SPORTS && e != SoundEffect.KARAOKE) {
            throw new IllegalArgumentException("sound mode " + e + " has no amp table: not sent");
        }
        noteSoundWrite();
        try { wire.u8(key(SET_SOUND_EFFECT), e.wire); } finally { noteSoundWrite(); }
    }

    /** setAutoSoundeffect: the AI-sound sub-mode, MOVIE / MUSIC / SPORTS / KARAOKE only; callers read AI right before. */
    public void setAutoSoundEffect(SoundEffect sub) throws RemoteException {
        if (sub != SoundEffect.MOVIE && sub != SoundEffect.MUSIC && sub != SoundEffect.SPORTS && sub != SoundEffect.KARAOKE) {
            throw new IllegalArgumentException("AI sub-mode " + sub + " has no amp table: not sent");
        }
        noteSoundWrite();
        try { wire.u8(key(SET_AUTO_SOUND_EFFECT), sub.wire); } finally { noteSoundWrite(); }
    }

    private void noteSoundWrite() { soundWrittenAt = SystemClock.elapsedRealtime(); }

    /** elapsedRealtime of the last call that sets the sound, noted before and after it (audio.VendorSoundWatch). */
    public long soundWrittenAt() { return soundWrittenAt; }

    /** SetPEQ(band 1..13, gain 0.1 dB, fc 50..20000 Hz, q 0.5..16.0 in tenths). Caller: audio.PeqEngine only. */
    public int setPeqBand(int band, int gainTenthDb, int fcHz, int qTenth) throws RemoteException {
        return wire.i32x4RetI32(key(SET_PEQ), checkRange("peq band", band, 1, PEQ_BANDS),
                checkRange("peq gain", gainTenthDb, PEQ_GAIN_MIN, PEQ_GAIN_MAX),
                checkRange("peq fc", fcHz, PEQ_FC_MIN, PEQ_FC_MAX), checkRange("peq q", qTenth, PEQ_Q_MIN, PEQ_Q_MAX));
    }

    /** SetPEQEnable(bool): true pushes the stored bands, false bypasses them. No getter. */
    public int setPeqEnabled(boolean on) throws RemoteException { return wire.boolRetI32(key(SET_PEQ_ENABLE), on); }

    /** setAudioOutput(path): the audioserver report of the current media output. Caller: audio.GmpfAudioPath only. */
    public void setAudioOutput(AudioPath p) throws RemoteException { wire.u8(key(SET_AUDIO_OUTPUT), p.wire); }

    /** getAudioOutput(): the path the vendor saved at its last SetOutputType, 0 before its audio thread runs. */
    public int getAudioOutputRaw() throws RemoteException { return wire.retU8(key(GET_AUDIO_OUTPUT)) & 0xff; }

    /** getDtsEffectsEnable(). If true, the enhancement shows neither option. */
    public boolean getDtsEffects() throws RemoteException { return wire.retBool(key(GET_DTS_EFFECTS_ENABLE)); }
    /** getSoundProcessType() (2 Harman, 5 DTS Virtual:X). */
    public int getSoundProcessRaw() throws RemoteException { return wire.retI32(key(GET_SOUND_PROCESS_TYPE)); }

    /** Sound enhancement in the stock order: setDtsEffectsEnable(false), then setSoundProcessType. User action only. */
    public boolean setSoundEnhancement(SoundProcess p) throws RemoteException {
        K dts = key(SET_DTS_EFFECTS_ENABLE);
        K type = key(SET_SOUND_PROCESS_TYPE);
        noteSoundWrite();
        try {
            wire.boolRetBool(dts, false);
            return wire.i32RetBool(type, p.wire);
        } finally {
            noteSoundWrite();
        }
    }

    /** getVolumeBalanceEnable() (volume levelling). */
    public boolean getVolumeBalance() throws RemoteException { return wire.retBool(key(GET_VOLUME_BALANCE_ENABLE)); }

    /** setVolumeBalanceEnable(false): the stock default back, while it reads true. User action only. */
    public boolean disableVolumeBalance() throws RemoteException { return setVolumeBalance(false); }

    /** setVolumeBalanceEnable(on): the stock "Volume balance" switch. User action only. */
    public boolean setVolumeBalance(boolean on) throws RemoteException {
        K k = key(SET_VOLUME_BALANCE_ENABLE);
        noteSoundWrite();
        try { return wire.boolRetBool(k, on); } finally { noteSoundWrite(); }
    }

    /** The stock eARC mode: true = Auto, false = Off. */
    public boolean getEarc() throws RemoteException { return wire.retBool(key(GET_EARC_ENABLE_STATE)); }
    public boolean setEarc(boolean on) throws RemoteException { return wire.boolRetBool(key(SET_EARC_ENABLE), on); }
    /** getEARCStatus(): 3 = eARC linked. */
    public int getEarcStatus() throws RemoteException { return wire.retI32(key(GET_EARC_STATUS)); }

    /** The stock "Power-on music", kept in the vendor's settings store. */
    public boolean getPowerOnMusic() throws RemoteException { return wire.retBool(key(IS_POWER_ON_MUSIC_ENABLED)); }
    public void setPowerOnMusic(boolean on) throws RemoteException { wire.bool(key(ENABLE_POWER_ON_MUSIC), on); }

    /**
     * The vendor's own "turn on with an HDMI device" flag (stock newsettings SignalRepository.setDeviceAutoStart /
     * setCEC through GmDeviceManager.setCecWakeUp): the vendor HDMI-CEC HAL drops a received {@code <Standby>} while it
     * is off, and it arms the PM CEC wake source. Only lumen-cec CecVendorWake writes it.
     */
    public boolean getCecWakeUp() throws RemoteException { return wire.retBool(key(GET_CEC_WAKE_UP_STATE)); }
    public void setCecWakeUp(boolean on) throws RemoteException { wire.boolRetBool(key(SET_CEC_WAKE_UP), on); }

    // ------------------------------------------------------------------ power diagnostics (read-only, logging only)
    public int getBootReason() throws RemoteException { return wire.retI8(key(GET_BOOT_REASON)); }
    public int getWakeUpSource() throws RemoteException { return wire.retI32(key(GET_WAKE_UP_SOURCE)); }
}

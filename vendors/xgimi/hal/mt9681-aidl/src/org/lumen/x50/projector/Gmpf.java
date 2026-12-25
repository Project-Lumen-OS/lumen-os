// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.hardware.HardwareBuffer;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import org.lumen.aipq.VssWire;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.AidlTransport.EventSink;
import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.ElderColorRule;
import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.Placement;

/**
 * X50 ONLY (XGIMI G0111, X50 Ultra, mt9681): the one path from the projector menu to XGIMI's stable AIDL vendor
 * services "xgimi.hardware.gmpf.I{Display,ProjectorFocus,MotionDetection,GmFactory}Manager/default" (format aidl, V1,
 * hash rule of the model, org.lumen.hal.GmpfModel; devices/g0111/research/aidl_codes.tsv). Raw Binder transactions
 * laid out as the stock Java proxies of the X50 (com.xgimi.middle.jar): writeInterfaceToken + arguments -> transact ->
 * readException + value, the wire of apps/eyeguard Gmpf and LumenProjector AidlCaller.
 *
 * Allow list: only the members of {@link Call} can be sent; the list equals stock analysis
 * allowed_lumenprojector.tsv (each row with its X50 code, found by method name in the X50 table, and the stock X50
 * caller it mirrors) and is checked by tools/devices/check_aidl_hal.py on the sources and the dex (test/run.sh), and in
 * the image by verify_tree_x50.py MENU_APP. Every value a setter may carry is fixed here: {@link Hal} has no generic
 * entry, and each method checks its argument against the stock values before anything is sent.
 *
 * t12: the stock eye-protection switch and mode are here, sent ONLY from the user's menu rows and exactly as stock
 * newsettings sends them (MoreRepository.setHumandetect: 61 setHumanDetectOnOff(z), then the property
 * persist.sys.humandetect.enable; MoreViewModel ACTION_EYE_PROJECT_FOLLOW / _BE_AT_EASE: 126 setHumanDetectMode(0 | 1)).
 * Never here (X50 rules, stock analysis and the lumen-os skill): 101 setHumanDetectOnOffEx (not the
 * newsettings path), 66 setHumanDetectScreenOnOff with false (the vendor's eye cover; LumenEyeGuard owns the blank), the heartbeat
 * (99 / 100), the laser current, the ambient light switch and getter (59 / 60) and every factory call except the
 * power-on auto keystone switch (GmFactoryManager 45 / 46, EXCEPTION rows of banned.tsv). t20 (decision
 * 2026-11-10): three BANNED rows are unbanned for this app only, each with its argument range
 * (devices/g0111/research/unbanned_lumenprojector.tsv): correctKeystone((byte) 50) (DisplayManager 11, the stock
 * setLowConfigureKeyStoneValue(50) of the keystone reset), setTiltShiftMove (ProjectorFocusManager 88: the lens shift
 * page and the reset's shift home) and autoFocus((byte) 47) (ProjectorFocusManager 3, the stock auto focus after an
 * optical zoom change; the remote's auto focus stays sendFocusStatus(44)).
 *
 * t14: the stock level angles (newsettings AngleMonitorDialog, the X50 settings row angle_monitor) as a getter only:
 * MotionDetectionManager 25 getMotionAttitude. The stock dialog also sends setMotionACalEnable(true) every 5 s
 * (MotionDetectionManager 24) and switches the move-triggered auto keystone off while it is open; neither is sent here.
 *
 * core-menu-x50game: the stock X50 game menu's calls (GameHal: GmTvManager 120 / 121 / 122 / 145..150, GmAudioManager
 * 75 / 76, DisplayManager 179; xhplayer call sites in stock analysis), each with its argument
 * range, sent only through GameSequences (gate per item: getter in range first, every write read back).
 *
 * rs30-power: the light of the shared "Turn off screen" and of the power key that gives it back ({@link LightHal}, the
 * stock com.xgimi.shutdown PowerUtils.shutScreen and services.jar kPPowerPress): 168 setScreenOnOffWithAction(false, 1)
 * only, 27 setScreenOnOff (false only as 168's fallback, true to relight), the reads 28 / 67, and 66
 * setHumanDetectScreenOnOff with true only (the light back from the eye-protection blank, as kPPowerPress).
 *
 * cec-core: the wake by HDMI devices of the stock HDMI-CEC page ({@link CecHal}, newsettings signal/SignalRepository
 * setCEC / setDeviceAutoStart / isDeviceAutoStart): GmTvManager 52 setCecWakeUp, 53 getCecWakeUpState, sent only
 * through CecSequences from the page's two power rows (X50Cec).
 *
 * rs30-parity-picture2: the family's colour and screen pages ({@link ColorHal}): 2-point white balance GmTvManager 17..28,
 * 11-point 165 / 166 (stOneOfMultiPointWB), colour correction 117 / 118 (byte[7]), their resets 164 with the three page
 * classes, HDR screen 185 / 186 (stScreenMeta), Dolby Vision screen 73 / 76 / 77, the auto mode switch 162 / 163 (one
 * String key), the style filter's original cube 154 (the model's own path only) / 155; the original frame 160 (0, 1)
 * behind the stock mutex reads DisplayManager 24 / 57. Parcel layouts are GmpfParcels' words, written one int at a time.
 *
 * ai-mode-stock: the stock AI picture quality (X50AiPq over org.lumen.aipq.AiPq, XRMService AIPQ): GmTvManager 1
 * setGmTvCallback with the process's one IGmTvCallback object ({@link #tvCallbackSet}) and the AI scenes 10..17 through
 * 33 ({@link #aiSceneSet}); its reads are the menu's 34, 78, DisplayManager 5, 10 and 24.
 *
 * Guard: before the first call on an interface getInterfaceVersion must be 1 and getInterfaceHash a hash the model's
 * rule accepts (org.lumen.hal.GmpfHash: the X50 v1.2.64 hash on any firmware, the v1.2.54 hash only on v1.2.54, whose
 * table devices/g0111/research/aidl_codes_v1254.tsv is v1.2.64's without DisplayManager 217..223, every call of this
 * class with the same code and signature there; the RS30 hash on the RS30); a mismatch closes that interface for the
 * process (an HB, whose hash differs, or another firmware gets nothing). checkService only (never the blocking
 * getService); calls on the main thread are refused. Since 2026-11-10 the transport itself (guard, transact, call log)
 * is the shared org.lumen.hal.AidlTransport (apps/core/lumen-hal, the same code this class held); this class keeps the
 * allow list (Call), the fixed values and the parcel layouts.
 */
final class Gmpf extends AidlTransport<GmpfCall> implements Hal, HdmiHal, GameHal, LightHal, SleepHal, PictureHal, ProPictureHal,
        ColorHal, PanTiltHal, ThreeDHal, SoundHal, CecHal, GeometryHal, LensMemoryHal,
        CustomPictureHal, UniformityHal, CaptureHal, DimHal {
    private static final String TAG = "LumenProj";

    Gmpf() {
        super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), GmpfCall.GET_INTERFACE_VERSION,
                GmpfCall.GET_INTERFACE_HASH);
    }

    /**
     * The HAL call gate of this model (ModelMenu.refusesCall: a capability the model may not use sends none of its
     * calls, whoever asks), asked by AidlTransport before every lookup and transaction.
     */
    @Override protected boolean offered(GmpfCall c) {
        return !ModelMenu.refusesCall(App.bootModel(), c.method());
    }

    // ---------------------------------------------------------------- the menu's calls (Hal), values fixed
    @Override public void manualFocus(int dir) throws RemoteException {
        if (dir != Hal.FOCUS_NEAR && dir != Hal.FOCUS_FAR && dir != Hal.FOCUS_STOP && dir != Hal.FOCUS_ENTER) {
            throw new IllegalArgumentException("manualFocus " + dir + " is not a stock value (0, 1, 2, 17)");
        }
        call(GmpfCall.MANUAL_FOCUS, p -> p.writeByte((byte) dir), p -> null);
    }

    @Override public void autoFocusKey() throws RemoteException {
        call(GmpfCall.SEND_FOCUS_STATUS, p -> p.writeByte((byte) Hal.FOCUS_STATUS_REMOTE_AF), p -> null);
    }

    @Override public void focusCardStatus(int status) throws RemoteException {
        if (status != Hal.FOCUS_STATUS_CARD_OPEN && status != Hal.FOCUS_STATUS_CARD_CLOSED
                && status != Hal.FOCUS_STATUS_CARD_DONE) {
            throw new IllegalArgumentException("sendFocusStatus " + status + " is not a card value (4, 5, 3)");
        }
        call(GmpfCall.SEND_FOCUS_STATUS, p -> p.writeByte((byte) status), p -> null);
    }

    @Override public void uiAkDisplay(int type) throws RemoteException {
        call(GmpfCall.UI_AK_DISPLAY, p -> p.writeInt(type), p -> null);
    }

    @Override public int autoKeystone() throws RemoteException {
        return call(GmpfCall.AUTO_KST, null, Parcel::readByte);
    }

    @Override public void keystoneReset() throws RemoteException {
        call(GmpfCall.CORRECT_KEYSTONE_RESET, p -> p.writeByte((byte) 0), p -> null);
    }

    @Override public int keystoneMode() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_KEYSTONE_MODE, null, Parcel::readInt);
    }

    @Override public boolean keystoneModeNormal() throws RemoteException {
        return call(GmpfCall.SWITCH_KEYSTONE_MODE, p -> { p.writeInt(0); p.writeInt(0); }, Parcel::readBoolean);
    }

    @Override public int keystoneLowDefault() throws RemoteException {
        return call(GmpfCall.CORRECT_KEYSTONE, p -> p.writeByte((byte) Hal.KEYSTONE_LOW_DEFAULT), Parcel::readInt);
    }

    @Override public int zoomHome() throws RemoteException {
        return call(GmpfCall.ZOOM_CONTROL, p -> { p.writeInt(Hal.ZOOM_HOME); p.writeInt(Hal.ZOOM_HOME_STEPS); }, Parcel::readInt);
    }

    @Override public boolean lensShiftHome() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(Hal.SHIFT_HOME); p.writeFloat(0f); }, Parcel::readBoolean);
    }

    /**
     * The light level, the DLP dynamic black and the iris only where this model's stock has the row (StockLight, keyed
     * on ro.boot.xgimi.modelname): on a model without it these calls are refused here, before any transact, whoever
     * asks. The Boost read (152) only where the stock reads it before the level (StockLight.boost).
     */
    private static void stockGuard(FeatureId row, String what) {
        String m = App.bootModel();
        if (!StockLight.has(m, row)) throw new IllegalStateException(what + " refused on model " + m + " (StockLight)");
    }

    private static void boostGuard(String what) {
        String m = App.bootModel();
        if (!StockLight.boost(m)) throw new IllegalStateException(what + " refused on model " + m + " (no Boost)");
    }

    @Override public int lightLevel() throws RemoteException {
        stockGuard(FeatureId.LAMP, "lightLevel");
        return call(GmpfCall.GET_DLP_LUMENS_LEVEL, null, Parcel::readByte);
    }

    @Override public void lightLevelSet(int level) throws RemoteException {
        stockGuard(FeatureId.LAMP, "lightLevelSet");
        if (level == Hal.LIGHT_BOOST) boostGuard("lightLevelSet " + level);     // the Boost step: Boost models only
        else if (level < Hal.LIGHT_MIN || level > Hal.LIGHT_MAX) throw new IllegalArgumentException("light level " + level);
        try {
            call(GmpfCall.SET_DLP_LUMENS_LEVEL, p -> p.writeByte((byte) level), p -> null);
        } finally {
            X50CoreLight.userChanged();                     // also after a bad answer: the vendor may have taken it
        }
    }

    /** The stock Boost switch (151): 1 on, 0 off, where the model's stock has the Boost (StockLight). */
    @Override public boolean lensDispModeSet(int mode) throws RemoteException {
        boostGuard("lensDispModeSet");
        if (mode != Hal.LENS_DISP_BOOST && mode != Hal.LENS_DISP_NORMAL) throw new IllegalArgumentException("lens disp " + mode);
        return call(GmpfCall.SET_LENS_DISP_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    /** The IMAX rule of the stock Boost (127), read only where the model has the Boost. */
    @Override public boolean imaxVideoPlaying() throws RemoteException {
        boostGuard("imaxVideoPlaying");
        return call(GmpfCall.IS_IMAX_VIDEO_PLAYING, null, Parcel::readBoolean);
    }

    /**
     * GmTvManager 124 switchDisplayImax(true): the answer to the vendor's TV event 18 IMAX_LOGO_ON / IMAX_LOGO_OFF
     * (ImaxAnswer, stock SystemUI IMaxHelper.handleEvent). Only true: the vendor's IMAX thread closes IMAX by itself.
     */
    boolean imaxDisplayOn() throws RemoteException {
        return call(GmpfCall.SWITCH_DISPLAY_IMAX, p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    /** The dynamic black level tuning (192 / 193) where the model's stock tree has the row (StockLight). */
    @Override public double blackTuning() throws RemoteException {
        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuning");
        return call(GmpfCall.GET_VIBRANT_HDRX_COEFF, null, Parcel::readDouble);
    }

    @Override public boolean blackTuningSet(double value) throws RemoteException {
        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuningSet");
        double lim = Hal.BLACK_TUNING_MAX / Hal.BLACK_TUNING_SCALE;
        if (!(value >= -lim && value <= lim)) throw new IllegalArgumentException("black tuning " + value);
        return call(GmpfCall.SET_VIBRANT_HDRX_COEFF, p -> p.writeDouble(value), Parcel::readBoolean);
    }

    /**
     * The Boost read (152): the light slider and the colour gamut rule (stock SettingMutexManager refuses the gamut under
     * Boost) where the model's stock reads it (StockLight.boost: the X50 Ultra, Ultra Max and the TITANs).
     */
    @Override public int lensDispMode() throws RemoteException {
        boostGuard("lensDispMode");
        return call(GmpfCall.GET_LENS_DISP_MODE, null, Parcel::readInt);
    }

    // ---------------------------------------------------------------- an earlier change the stock frame capture (CaptureHal)
    @Override public int vssInit() throws RemoteException {
        return call(GmpfCall.VSS_INIT, null, Parcel::readInt);
    }

    @Override public int[] vssPrepare() throws RemoteException {
        return call(GmpfCall.VSS_PREPARE, null, p -> VssWire.prepared(vssIn(p)));
    }

    @Override public int[] vssCapture(int handle, int point, int width, int height, ParcelFileDescriptor buffer, int size)
            throws RemoteException {
        if (buffer == null || width <= 0 || height <= 0 || size < width * height * 4) {
            throw new IllegalArgumentException("capture " + width + "x" + height + " into " + size + " bytes");
        }
        return call(GmpfCall.VSS_CAPTURE_ONE_SYNC, p -> VssWire.capture(vssOut(p, buffer), handle, point, width, height, size),
                p -> VssWire.captured(vssIn(p)));
    }

    @Override public int vssClear(int handle) throws RemoteException {
        return call(GmpfCall.VSS_CLEAR, p -> p.writeInt(handle), Parcel::readInt);
    }

    /** HardwareBuffer.writeToParcel = the flattened GraphicBuffer (VssWire.graphicBuffer), then its descriptors. */
    @Override public ParcelFileDescriptor[] dmabufs(HardwareBuffer b) {
        Parcel p = Parcel.obtain();
        try {
            b.writeToParcel(p, 0);
            p.setDataPosition(0);
            int[] gb = VssWire.graphicBuffer(vssIn(p));
            if (gb == null) return null;
            ParcelFileDescriptor[] fds = new ParcelFileDescriptor[gb[0]];
            for (int i = 0; i < fds.length; i++) fds[i] = p.readFileDescriptor();
            return fds;
        } finally {
            p.recycle();
        }
    }

    /** VssWire's request on a parcel; the one descriptor element is our buffer (writeTypedArray: 1, the descriptor). */
    private static VssWire.Out vssOut(Parcel p, ParcelFileDescriptor buffer) {
        return new VssWire.Out() {
            @Override public void i32(int v) { p.writeInt(v); }

            @Override public void i64(long v) { p.writeLong(v); }

            @Override public void fd() {
                p.writeInt(1);
                buffer.writeToParcel(p, 0);
            }

            @Override public int pos() { return p.dataPosition(); }

            @Override public void seek(int pos) { p.setDataPosition(pos); }
        };
    }

    private static VssWire.In vssIn(Parcel p) {
        return new VssWire.In() {
            @Override public int i32() { return p.readInt(); }

            @Override public long i64() { return p.readLong(); }

            @Override public int pos() { return p.dataPosition(); }

            @Override public void seek(int pos) { p.setDataPosition(pos); }
        };
    }

    // ---------------------------------------------------------------- t20 zoom and lens shift (Zoom, LensHold)
    @Override public int zoomStart() throws RemoteException {
        return call(GmpfCall.ZOOM_START, p -> p.writeInt(Hal.ZOOM_CODE), Parcel::readInt);
    }

    @Override public int zoomFinish() throws RemoteException {
        return call(GmpfCall.ZOOM_FINISH, p -> p.writeInt(Hal.ZOOM_CODE), Parcel::readInt);
    }

    /**
     * 97 getZoomStepRange(out st_ZoomStepRange): reply = int, then the out parcelable (int non-null, int size,
     * zoomInOpticalMinNum, zoomOutOpticalMaxNum, zoomInDigtalMinNum, zoomOutDigtalMaxNum), as the stock gmpf Java proxy.
     */
    @Override public int[] zoomRange() throws RemoteException {
        return call(GmpfCall.GET_ZOOM_STEP_RANGE, null, p -> readInts(p, "st_ZoomStepRange", 4));
    }

    /** 98 getCurrentZoomStep2(out st_ZoomStep): int, then (zoomOpticalstep, zoomDigtalstep). */
    @Override public int[] zoomStep() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_ZOOM_STEP2, null, p -> readInts(p, "st_ZoomStep", 2));
    }

    /** 190 GetCurrentZoomLimitStep(out st_ZoomStep): int, then (zoomOpticalstep = the limit position, zoomDigtalstep). */
    @Override public int[] zoomLimitStep() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_ZOOM_LIMIT_STEP, null, p -> readInts(p, "st_ZoomStep", 2));
    }

    /** {ret, field...}: the int return, then an out parcelable of n int fields (a longer, newer one is skipped by size). */
    static int[] readInts(Parcel p, String what, int n) {
        int[] v = new int[n + 1];
        v[0] = p.readInt();
        if (p.readInt() == 0) throw new IllegalStateException(what + ": null parcelable");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4 + 4 * n) throw new IllegalStateException(what + " of " + size + " bytes");
        for (int k = 1; k <= n; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    @Override public int zoomOptical(int step) throws RemoteException {
        return call(GmpfCall.SET_OPTICAL_ZOOM_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomDigital(int step) throws RemoteException {
        return call(GmpfCall.SET_DIGITAL_ZOOM_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomLimit(int step) throws RemoteException {
        return call(GmpfCall.SET_OPTICAL_ZOOM_LIMIT_STEP, p -> p.writeInt(step), Parcel::readInt);
    }

    @Override public int zoomQuery(int q) throws RemoteException {
        if (q != Hal.ZOOM_Q_END && q != Hal.ZOOM_Q_LIMIT_STEPS && q != Hal.ZOOM_Q_LIMIT_END && q != Hal.ZOOM_Q_START) {
            throw new IllegalArgumentException("zoomControl read " + q + " is not a stock read (11, 12, 13, 18)");
        }
        final int steps = q == Hal.ZOOM_Q_START ? 1 : 10;
        return call(GmpfCall.ZOOM_CONTROL, p -> { p.writeInt(q); p.writeInt(steps); }, Parcel::readInt);
    }

    @Override public boolean kstPrepare(boolean enter, int type) throws RemoteException {
        if (type != Hal.PREPARE_ZOOM && type != Hal.PREPARE_SHIFT && type != GeometryHal.PREPARE_KEYSTONE) {
            throw new IllegalArgumentException("setKstPrepare type " + type);
        }
        return call(GmpfCall.SET_KST_PREPARE, p -> { p.writeBoolean(enter); p.writeInt(type); }, Parcel::readBoolean);
    }

    @Override public void zoomAutoFocus() throws RemoteException {
        call(GmpfCall.AUTO_FOCUS, p -> p.writeByte((byte) Hal.AF_AFTER_ZOOM), p -> null);
    }

    @Override public int shiftProMode() throws RemoteException {
        return call(GmpfCall.GET_SHIFT_PROFESSIONAL_MODE, null, Parcel::readInt);
    }

    @Override public boolean shiftMove(int type) throws RemoteException {
        if (type < Hal.SHIFT_UP || type > Hal.SHIFT_STOP) throw new IllegalArgumentException("setTiltShiftMove type " + type);
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(0f); }, Parcel::readBoolean);
    }

    @Override public boolean shiftSteps(int type, int steps) throws RemoteException {
        if (type < Hal.SHIFT_STEPS_UP || type > Hal.SHIFT_STEPS_RIGHT || steps != Hal.SHIFT_FINE_STEPS) {
            throw new IllegalArgumentException("setTiltShiftMove steps " + type + ", " + steps);
        }
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(steps); }, Parcel::readBoolean);
    }

    @Override public boolean shiftAim(int type, int hall) throws RemoteException {
        if ((type != Hal.SHIFT_AIM_H && type != Hal.SHIFT_AIM_V) || hall < Hal.HALL_MIN || hall > Hal.HALL_MAX) {
            throw new IllegalArgumentException("setTiltShiftMove aim " + type + ", " + hall);
        }
        return call(GmpfCall.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(type); p.writeFloat(hall); }, Parcel::readBoolean);
    }

    @Override public String shiftHalls() throws RemoteException {
        return call(GmpfCall.GET_TILT_SHIFT_CUR_POSITION_INFO, null, Parcel::readString);
    }

    @Override public boolean shiftCompensation() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_COMPENSATION, null, Parcel::readBoolean);
    }

    @Override public boolean shiftKstAlgInfo() throws RemoteException {
        return call(GmpfCall.SET_TILT_SHIFT_KST_ALG_INFO, null, Parcel::readBoolean);
    }

    /** The flag sits at ProjectorFocusManager 112, or 107 on the firmware whose table has no lens memory before it. */
    @Override public void shiftPage(boolean on) throws RemoteException {
        if (GmpfFirmware.SHIFT_PAGE_107.on(guardedHash(GmpfIface.FOCUS))) {
            call(GmpfCall.GET_UITILT_SHIFT_SWITH_STATUS_V125, p -> p.writeBoolean(on), p -> null);
            return;
        }
        firmwareGuard(null, GmpfFirmware.SHIFT_PAGE, GmpfIface.FOCUS, "shiftPage");
        call(GmpfCall.GET_UITILT_SHIFT_SWITH_STATUS, p -> p.writeBoolean(on), p -> null);
    }

    @Override public String shiftPosition(int orientation) throws RemoteException {
        if (orientation != 0 && orientation != 1) throw new IllegalArgumentException("getTiltShiftMovePositionPercentage " + orientation);
        return call(GmpfCall.GET_TILT_SHIFT_MOVE_POSITION_PERCENTAGE, p -> p.writeInt(orientation), Parcel::readString);
    }

    @Override public boolean shiftMoving(int orientation) throws RemoteException {
        if (orientation != 0 && orientation != 1) throw new IllegalArgumentException("getTiltShiftMoveStatus " + orientation);
        return call(GmpfCall.GET_TILT_SHIFT_MOVE_STATUS, p -> p.writeInt(orientation), Parcel::readBoolean);
    }

    @Override public boolean pushPullScreenState(int state) throws RemoteException {
        if (state != 0 && state != 1) throw new IllegalArgumentException("setPushPullScreenState " + state);
        return call(GmpfCall.SET_PUSH_PULL_SCREEN_STATE, p -> p.writeInt(state), Parcel::readBoolean);
    }

    @Override public boolean eyeSwitch() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_ON_OFF, null, Parcel::readBoolean);
    }

    @Override public int eyeMode() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_MODE, null, Parcel::readInt);
    }

    @Override public boolean eyeSwitchSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_HUMAN_DETECT_ON_OFF, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean eyeModeSet(int mode) throws RemoteException {
        if (mode != Hal.EYE_MODE_FOLLOW && mode != Hal.EYE_MODE_FULL) {
            throw new IllegalArgumentException("setHumanDetectMode " + mode + " is not a stock value (0, 1)");
        }
        return call(GmpfCall.SET_HUMAN_DETECT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    @Override public int putMode() throws RemoteException {
        return call(GmpfCall.GET_PROJECTOR_PUT_MODE, null, Parcel::readByte);
    }

    @Override public void putModeSet(int mode) throws RemoteException {
        if (!Placement.isDesk(mode) && !Placement.isCeiling(mode)) {
            throw new IllegalArgumentException("setProjectorPutMode " + mode + " is not a stock value (0..3)");
        }
        call(GmpfCall.SET_PROJECTOR_PUT_MODE, p -> p.writeByte((byte) mode), p -> null);
    }

    @Override public boolean autoReverseOff() throws RemoteException {
        return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    /** The projection Auto choice only (Sequences.autoTurn): the one place that writes true. */
    @Override public boolean autoReverseOn() throws RemoteException {
        return call(GmpfCall.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    @Override public boolean autoReverse() throws RemoteException {
        return call(GmpfCall.GET_AUTO_REVERSE, null, Parcel::readBoolean);
    }

    @Override public boolean pushPullScreenOff() throws RemoteException {
        return call(GmpfCall.SET_PUSH_PULL_SCREEN_ON_OFF, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    @Override public Keystone.Grid keystoneGet() throws RemoteException {
        return call(GmpfCall.GET_CORRECT_KEYSTONE_FULL_PIONT, p -> p.writeByte((byte) Keystone.MODE_FOUR_POINT), Gmpf::readGrid);
    }

    @Override public boolean keystoneCheck(Keystone.Grid g) throws RemoteException {
        Keystone.requireFourPoint(g);
        return call(GmpfCall.CHECK_TRAPEZOID_COORDINATE, p -> writeGrid(p, g), Parcel::readBoolean);
    }

    @Override public boolean keystoneApply(Keystone.Grid g) throws RemoteException {
        Keystone.requireFourPoint(g);
        return call(GmpfCall.SET_CORRECT_KEYSTONE_FULL_PIONT, p -> { p.writeByte((byte) g.mode); writeGrid(p, g); },
                Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the stock stAttitudeInfo reply (xgimi.hardware.gmpf.IMotionType)
    // IMotionDetectionManager.Stub$Proxy.getMotionAttitude (com.xgimi.middle.jar): no argument; reply = readException,
    // boolean, int (0 = no struct), then stAttitudeInfo.readFromParcel = int size, float roll, float pitch (each read
    // only while inside size), position moved to start + size.
    @Override public float[] attitude() throws RemoteException {
        return call(GmpfCall.GET_MOTION_ATTITUDE, null, Gmpf::readAttitude);
    }

    static float[] readAttitude(Parcel p) {
        boolean ok = p.readBoolean();
        if (p.readInt() == 0) return null;
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("stAttitudeInfo too small");
        float roll = 0f, pitch = 0f;
        if (p.dataPosition() - start < size) roll = p.readFloat();
        if (p.dataPosition() - start < size) pitch = p.readFloat();
        p.setDataPosition(start + size);
        return ok ? new float[] {roll, pitch} : null;
    }

    @Override public boolean motionCalSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_MOTION_A_CAL_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean moveAkTriggerSet(boolean on) throws RemoteException {
        return call(GmpfCall.TEMPORARY_SWITCH_TRIGGER, p -> { p.writeInt(Hal.MOVE_AK_TRIGGER); p.writeBoolean(on); },
                Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- t14 picture page, values fixed
    @Override public int dynamicBlack() throws RemoteException {
        stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, "dynamicBlack");
        return call(GmpfCall.GET_DYNAMIC_BLACK_TYPE, null, Parcel::readInt);
    }

    @Override public boolean dynamicBlackSet(boolean on) throws RemoteException {
        stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, "dynamicBlackSet");
        return call(GmpfCall.SET_DYNAMIC_BLACK_TYPE, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- x50-1338-menu: XGIMI v1.3.38 rows
    /**
     * A call of a row only some firmwares have (org.lumen.hal.GmpfFirmware): refused here, before any transact, unless
     * this model's stock has the row (ModelMenu, no row = a signal panel read) and the hash the guard accepted for the
     * interface is one of the row's firmwares, so a v1.3.38 call never reaches a v1.2.64 vendor.
     */
    private void firmwareGuard(FeatureId row, GmpfFirmware f, GmpfIface i, String what) throws RemoteException {
        if (row != null) extraGuard(row, what);
        String h = guardedHash(i);
        if (!f.on(h)) throw new IllegalStateException(what + " refused: gmpf hash " + h + " has no " + f);
    }

    @Override public int dynamicBlackLevel() throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_DB_LEVEL, GmpfFirmware.DYNAMIC_BLACK_LEVEL, GmpfIface.DISPLAY, "dynamicBlackLevel");
        return call(GmpfCall.GET_DYNAMIC_BLACK_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean dynamicBlackLevelSet(int level) throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_DB_LEVEL, GmpfFirmware.DYNAMIC_BLACK_LEVEL, GmpfIface.DISPLAY, "dynamicBlackLevelSet");
        if (level != Hal.DYNAMIC_BLACK_LOW && level != Hal.DYNAMIC_BLACK_HIGH) throw new IllegalArgumentException("level " + level);
        return call(GmpfCall.SET_DYNAMIC_BLACK_LEVEL, p -> p.writeInt(level), Parcel::readBoolean);
    }

    @Override public int subtitleMaskReset() throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_DB_RESET, GmpfFirmware.SUBTITLE_MASK, GmpfIface.DISPLAY, "subtitleMaskReset");
        return call(GmpfCall.RESET_DYNAMIC_BLACK_SUBTITLE_REGION, null, Parcel::readInt);
    }

    /** DisplayManager 233: save one subtitle mask (SubtitleMask.TOP / BOTTOM, a normalized rectangle), true = 0. */
    boolean subtitleMaskSet(int region, int[] rect) throws RemoteException {
        firmwareGuard(SubtitleMask.row(region), GmpfFirmware.SUBTITLE_MASK, GmpfIface.DISPLAY, "subtitleMaskSet");
        int[] w = SubtitleMask.setWords(region, rect);
        return call(GmpfCall.SET_DYNAMIC_BLACK_SUBTITLE_REGION, p -> { for (int x : w) p.writeInt(x); },
                p -> p.readInt() == 0);
    }

    /**
     * DisplayManager 234: the saved mask of a region as {x1, y1, x2, y2}, null when none is saved (1) or the read
     * failed (stock DynamicBlackSubtitleRegionBridge.getRegion: SUCCESS 0 only).
     */
    int[] subtitleMask(int region) throws RemoteException {
        firmwareGuard(SubtitleMask.row(region), GmpfFirmware.SUBTITLE_MASK, GmpfIface.DISPLAY, "subtitleMask");
        return call(GmpfCall.GET_DYNAMIC_BLACK_SUBTITLE_REGION, p -> { p.writeInt(region); p.writeInt(SubtitleMask.POINTS); },
                p -> {
                    int r = p.readInt();
                    int n = p.readInt();
                    int[] out = new int[2 * SubtitleMask.POINTS];
                    for (int k = 0; k < n && k < SubtitleMask.POINTS; k++) {
                        if (p.readInt() == 0) return null;                 // a null element
                        int start = p.dataPosition(), size = p.readInt();
                        out[2 * k] = p.readInt();
                        out[2 * k + 1] = p.readInt();
                        p.setDataPosition(start + size);
                    }
                    return r == 0 && n == SubtitleMask.POINTS ? SubtitleMask.normalized(out) : null;
                });
    }

    // ---------------------------------------------------------------- x50-1338-menu2: the colour uniformity adjustment
    // DisplayManager 217..223 (ColorUniformity: the parcels as DisplayManagerWrapper sends them), each behind
    // firmwareGuard: the X50 v1.2.64 and v1.3.38 and the TITAN v1.2.99 hashes have them, the X50 v1.2.54 has not

    private void uniformityGuard(String what) throws RemoteException {
        firmwareGuard(FeatureId.KEYSTONE_COLOR_UNIFORMITY, GmpfFirmware.COLOR_UNIFORMITY, GmpfIface.DISPLAY, what);
    }

    private static ColorUniformity.Reader reader(Parcel p) { return new ColorUniformity.Reader(p::readInt); }

    private static void words(Parcel p, int[] w) { for (int x : w) p.writeInt(x); }

    @Override public int[] uniformityInfo() throws RemoteException {
        uniformityGuard("uniformityInfo");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_INFO, null, p -> ColorUniformity.info(reader(p)));
    }

    @Override public int[] uniformityCell(int mode, int row, int col) throws RemoteException {
        uniformityGuard("uniformityCell");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_CELL, p -> { p.writeInt(mode); p.writeInt(row); p.writeInt(col); },
                p -> ColorUniformity.cell(reader(p)));
    }

    @Override public boolean uniformityCellSet(int mode, int row, int col, int[] rgb) throws RemoteException {
        uniformityGuard("uniformityCellSet");
        int[] w = ColorUniformity.cellWords(mode, row, col, rgb);
        return call(GmpfCall.SET_USER_COLOR_UNIFORMITY_CELL, p -> words(p, w), p -> p.readInt() == 0);
    }

    @Override public ColorUniformity.Grid uniformityGrid(int mode) throws RemoteException {
        uniformityGuard("uniformityGrid");
        return call(GmpfCall.GET_USER_COLOR_UNIFORMITY_GRID, p -> p.writeInt(mode), p -> ColorUniformity.grid(reader(p)));
    }

    @Override public boolean uniformityGridSet(int mode, int[][] values) throws RemoteException {
        uniformityGuard("uniformityGridSet");
        int[] w = ColorUniformity.gridWords(mode, values);
        return call(GmpfCall.SET_USER_COLOR_UNIFORMITY_GRID, p -> words(p, w), p -> p.readInt() == 0);
    }

    @Override public int uniformityMode(int mode) throws RemoteException {
        uniformityGuard("uniformityMode");
        return call(GmpfCall.SWITCH_USER_COLOR_UNIFORMITY_MODE, p -> p.writeInt(mode), Parcel::readInt);
    }

    @Override public int uniformityReset(int mode, int scope) throws RemoteException {
        uniformityGuard("uniformityReset");
        return call(GmpfCall.RESET_USER_COLOR_UNIFORMITY, p -> { p.writeInt(mode); p.writeInt(scope); }, Parcel::readInt);
    }

    /** DisplayManager 207 (stock GmTrapzoidUtils.isTrapzoid, the colour uniformity entry): a read, every X50 firmware. */
    @Override public boolean[] keystoneAdjusted(int kstMode) throws RemoteException {
        firmwareGuard(null, GmpfFirmware.KEYSTONE_ADJUSTED, GmpfIface.DISPLAY, "keystoneAdjusted");
        return call(GmpfCall.IS_KEYSTONE_ADJUSTED, p -> p.writeInt(kstMode), p -> ColorUniformity.adjusted(reader(p)));
    }

    /** DisplayManager 57: disp_width and disp_height of the OutputTimingInfo (the fields after user_timing_idx). */
    @Override public int[] outputSize() throws RemoteException {
        int[] v = outputTiming();
        return new int[]{v[2], v[3]};
    }

    /**
     * DisplayManager 57 verticalFreq: the Hz the panel runs at now, 0 when the call says not ok (the signal panel's
     * Panel timing line over the apps). The same call as {@link #userTiming}, read to the 7th field of the out
     * parcelable: user_timing_idx, disp_width, disp_height, current timing index, its width and height, verticalFreq.
     */
    int panelTimingHz() throws RemoteException {
        int[] t = outputTiming(TIMING_FIELDS);
        return t[0] == 1 ? t[TIMING_FIELDS] : 0;
    }

    private static final int TIMING_FIELDS = 7;

    /** GmTvManager 204 getHdmiColorSpaceInfo(HDMI 1..3) (v1.3.38): the stock signal OSD colour space code. */
    int hdmiColorSpace(int port) throws RemoteException {
        firmwareGuard(null, GmpfFirmware.HDMI_COLOR_SPACE, GmpfIface.TV, "hdmiColorSpace");    // a signal panel read
        if (port < HdmiHal.SOURCE_HDMI1 || port > HdmiHal.SOURCE_HDMI3) throw new IllegalArgumentException("port " + port);
        return call(GmpfCall.GET_HDMI_COLOR_SPACE_INFO, p -> p.writeInt(port), Parcel::readInt);
    }

    @Override public boolean dynamicContrast() throws RemoteException {
        return call(GmpfCall.GET_TV_DYNAMIC_CONTRAST_ENABLE, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readBoolean);
    }

    @Override public boolean dynamicContrastSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_TV_DYNAMIC_CONTRAST_ENABLE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeBoolean(on); },
                Parcel::readBoolean);
    }

    @Override public int pictureMode() throws RemoteException {
        return call(GmpfCall.GET_PICTURE_MODE, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readInt);
    }

    @Override public boolean pictureModeSet(int id) throws RemoteException {
        if (!ModelMenu.of(App.bootModel()).offered(id)) {
            throw new IllegalArgumentException("setPictureMode " + id + " is not a stock picture mode of this model's menu");
        }
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(id); }, Parcel::readBoolean);
    }

    @Override public int customCreate() throws RemoteException {
        return call(GmpfCall.CREATE_NEW_CUSTOM_IMAGE_MODE, p -> p.writeInt(CUSTOM_FROM_CURRENT), Parcel::readInt);
    }

    @Override public int customDelete(int id) throws RemoteException {
        return call(GmpfCall.DELETE_CUSTOM_IMAGE_MODE, p -> p.writeInt(userId(id)), Parcel::readInt);
    }

    @Override public int customBase(int id) throws RemoteException {
        return call(GmpfCall.GET_CUSTOM_IMAGE_MODE_MAPPING, p -> p.writeInt(userId(id)), Parcel::readInt);
    }

    @Override public int customBaseSet(int id, int base) throws RemoteException {
        if (!ModelMenu.of(App.bootModel()).offered(base)) throw new IllegalArgumentException("custom base " + base + " is no stock mode");
        return call(GmpfCall.SWITCH_CUSTOM_IMAGE_MODE_MAPPING, p -> { p.writeInt(userId(id)); p.writeInt(base); }, Parcel::readInt);
    }

    @Override public boolean customSelect(int id) throws RemoteException {
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(userId(id)); }, Parcel::readBoolean);
    }

    /** CreateNewCustomImageMode argument of the stock menu: the new mode copies the mode in use. */
    private static final int CUSTOM_FROM_CURRENT = -1;

    /** A user mode id: never a stock picture mode of this model (those go through pictureModeSet). */
    private static int userId(int id) {
        if (id < 0 || ModelMenu.of(App.bootModel()).offered(id)) throw new IllegalArgumentException("user picture mode " + id);
        return id;
    }

    /** The AI scenes of setPictureMode (EN_XGIMI_PICTURE_MODE tv 10 .. football 17), X50AiPq only. */
    static final int AI_SCENE_FIRST = 10, AI_SCENE_LAST = 17;
    /** The vendor callback interface of the GmTvManager events (stock com.xgimi.middle.jar IGmTvCallback). */
    static final String TV_CALLBACK = "xgimi.hardware.gmpf.IGmTvCallback";

    /**
     * GmTvManager 33 setPictureMode(0, scene): the AI scene the stock AI picture quality writes over the menu's AI 10
     * (X50AiPq); 10..17 only (the Youku bluray modes 19 / 20 of stock AIPQ are refused: no Youku app on Lumen).
     */
    boolean aiSceneSet(int scene) throws RemoteException {
        if (scene < AI_SCENE_FIRST || scene > AI_SCENE_LAST) {
            throw new IllegalArgumentException("setPictureMode " + scene + " is not an AI scene (10..17)");
        }
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(scene); }, Parcel::readBoolean);
    }

    /**
     * GmTvManager 1 setGmTvCallback(cb), the stock GmTvManagerWrapper registration: the events go to sink. Once per
     * vendor binder (true when sent now), so calling it again after a vendor restart registers again.
     */
    boolean tvCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_GM_TV_CALLBACK, TV_CALLBACK, sink);
    }

    /** The vendor callback interface of the audio events (stock com.xgimi.middle.jar IAudioCallback). */
    static final String AUDIO_CALLBACK = "xgimi.hardware.gmpf.IAudioCallback";

    /**
     * GmAudioManager 1 setAudioCallback(cb), the stock XgimiServices registerAudioEvent (GmAudioManagerWrapper ->
     * GmAudioManagerService.setAudioCallback): the events go to sink (lumen-audio VendorAudioRelay). Once per vendor
     * binder.
     */
    boolean audioCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_AUDIO_CALLBACK, AUDIO_CALLBACK, sink);
    }

    // ---------------------------------------------------------------- the wall colour adaptation (X50WallColor)
    /** The vendor callback interface of the focus events (stock com.xgimi.middle.jar IProjectorFocusCallback). */
    static final String FOCUS_CALLBACK = "xgimi.hardware.gmpf.IProjectorFocusCallback";

    /**
     * ProjectorFocusManager 1 setFocusCallback(cb), the stock ProjectorFocusManagerWrapper.initCallback: the events go
     * to sink (the wall colour messages 11001). Once per vendor binder, sent right before the first start.
     */
    boolean focusCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_FOCUS_CALLBACK, FOCUS_CALLBACK, sink);
    }

    /** DisplayManager 150 setAEOnOff(false): stock, right before startAutoColor; only false is ever sent. */
    int autoExposureOff() throws RemoteException {
        return call(GmpfCall.SET_AE_ON_OFF, p -> p.writeBoolean(false), Parcel::readInt);
    }

    /** DisplayManager 108 startAutoColor(): the vendor measures the wall and reports through event 11001. */
    boolean autoColorStart() throws RemoteException {
        return call(GmpfCall.START_AUTO_COLOR, null, Parcel::readBoolean);
    }

    /** DisplayManager 115 setAutoColorCalibration(): use the matched colour (not the factory calibration). */
    boolean autoColorMatched() throws RemoteException {
        return call(GmpfCall.SET_AUTO_COLOR_CALIBRATION, null, Parcel::readBoolean);
    }

    /** DisplayManager 114 setAutoColorDefault(): use the original colour, the card's reset. */
    boolean autoColorOriginal() throws RemoteException {
        return call(GmpfCall.SET_AUTO_COLOR_DEFAULT, null, Parcel::readBoolean);
    }

    /** Sequences.pictureModeChoose right after 33: the AI picture quality handles the app's own write (X50AiPq). */
    @Override public void pictureModeWritten(int id) {
        X50AiPq.afterOwnWrite(this, id);
    }

    @Override public int pictureGet(PictureItem item) throws RemoteException {
        switch (item) {
            case BRIGHTNESS: return call(GmpfCall.GET_BRIGHTNESS, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readInt);
            case CONTRAST: return call(GmpfCall.GET_CONTRAST, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readInt);
            case SATURATION: return call(GmpfCall.GET_SATURATION, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readInt);
            case SHARPNESS: return call(GmpfCall.GET_SHARPNESS, p -> p.writeInt(Hal.PICTURE_SOURCE), Parcel::readInt);
            default: throw new IllegalArgumentException(String.valueOf(item));
        }
    }

    @Override public boolean pictureSet(PictureItem item, int v) throws RemoteException {
        if (v < Hal.PICTURE_MIN || v > Hal.PICTURE_MAX) {
            throw new IllegalArgumentException(item + " " + v + " is outside the stock range 0..100");
        }
        Args a = p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(v); };
        switch (item) {
            case BRIGHTNESS: return call(GmpfCall.SET_BRIGHTNESS, a, Parcel::readBoolean);
            case CONTRAST: return call(GmpfCall.SET_CONTRAST, a, Parcel::readBoolean);
            case SATURATION: return call(GmpfCall.SET_SATURATION, a, Parcel::readBoolean);
            case SHARPNESS: return call(GmpfCall.SET_SHARPNESS, a, Parcel::readBoolean);
            default: throw new IllegalArgumentException(String.valueOf(item));
        }
    }

    /** MotionDetectionManager 4, only after 85 inside smart auto focus (Sequences.toggle). */
    @Override public boolean moveAfSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_ANG_TRIGGER_AF, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int soundEffect() throws RemoteException {
        return call(GmpfCall.GET_SOUNDEFFECT, null, Parcel::readByte);
    }

    @Override public void soundEffectSet(int mode) throws RemoteException {
        if (!Sequences.isStockSoundMode(mode)) {
            throw new IllegalArgumentException("setSoundeffect " + mode + " is not a stock SoundEnum value of the X50 list");
        }
        call(GmpfCall.SET_SOUNDEFFECT, p -> p.writeByte((byte) mode), p -> null);
    }

    // ---------------------------------------------------------------- x50-iris, values fixed
    @Override public int irisLevel() throws RemoteException {
        stockGuard(FeatureId.PICTURE_IRIS, "irisLevel");
        return call(GmpfCall.GET_IRIS_LEVEL, null, Parcel::readInt);
    }

    @Override public void irisLevelSet(int level) throws RemoteException {
        stockGuard(FeatureId.PICTURE_IRIS, "irisLevelSet");
        if (!Sequences.isIrisLevel(level)) throw new IllegalArgumentException("iris level " + level);
        call(GmpfCall.SET_IRIS_LEVEL, p -> p.writeInt(level), Parcel::readInt);
    }

    // ---------------------------------------------------------------- the stock sound page (SoundHal)
    @Override public boolean dtsEffects() throws RemoteException {
        return call(GmpfCall.GET_DTS_EFFECTS_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean dtsEffectsOff() throws RemoteException {
        return call(GmpfCall.SET_DTS_EFFECTS_ENABLE, p -> p.writeBoolean(false), Parcel::readBoolean);
    }

    @Override public int soundProcess() throws RemoteException {
        return call(GmpfCall.GET_SOUND_PROCESS_TYPE, null, Parcel::readInt);
    }

    @Override public boolean soundProcessSet(int type) throws RemoteException {
        if (!SoundSequences.isChoice(type)) throw new IllegalArgumentException("setSoundProcessType " + type + " is not a strong effect choice");
        return call(GmpfCall.SET_SOUND_PROCESS_TYPE, p -> p.writeInt(type), Parcel::readBoolean);
    }

    @Override public boolean volumeBalance() throws RemoteException {
        return call(GmpfCall.GET_VOLUME_BALANCE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean volumeBalanceSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_VOLUME_BALANCE_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int systemTemperature() throws RemoteException {
        return call(GmpfCall.GET_SYSTEM_TEMPERATURE, null, Parcel::readByte);
    }

    @Override public boolean highAltitude() throws RemoteException {
        extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, "highAltitude");
        return call(GmpfCall.GET_HIGH_ALTITUDE_MODE, null, Parcel::readBoolean);
    }

    @Override public boolean highAltitudeSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.SETTINGS_HIGH_ALTITUDE, "highAltitudeSet");
        return call(GmpfCall.SET_HIGH_ALTITUDE_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean serialOn() throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialOn");
        return call(GmpfCall.GET_CONSOLE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean serialOnSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialOnSet");
        return call(GmpfCall.SET_CONSOLE_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    /**
     * SystemManager 206 getMachineUsageTime(1): the projector's minutes of use, read only (Settings > About, App), as
     * stock newsettings SysInfoRepository.getDeviceUsedTime.
     */
    int machineMinutes() throws RemoteException {
        return call(GmpfCall.GET_MACHINE_USAGE_TIME, p -> p.writeInt(1), Parcel::readInt);
    }

    /**
     * DisplayManager 176 getLightUsageInfo: the light sources' use as the vendor's JSON (light_id 0 = the light source,
     * usage_time in seconds), read only (Settings > About, App), as stock SysInfoRepository.getLightUsedTime.
     */
    String lightUsageInfo() throws RemoteException {
        return call(GmpfCall.GET_LIGHT_USAGE_INFO, null, Parcel::readString);
    }

    /** DisplayManager 37 getDlpImageVersion: the light engine line with the FPGA firmware, read only (About, App). */
    String dlpImageVersion() throws RemoteException {
        return call(GmpfCall.GET_DLP_IMAGE_VERSION, null, Parcel::readString);
    }

    @Override public String serialId() throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialId");
        return call(GmpfCall.GET_CONSOLE_ID, null, Parcel::readString);
    }

    @Override public boolean serialIdSet(String group, int number) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialIdSet");
        if (!SerialId.valid(group, number)) throw new IllegalArgumentException("console id " + group + "," + number);
        return call(GmpfCall.SET_CONSOLE_ID, p -> { p.writeString(group); p.writeInt(number); }, Parcel::readBoolean);
    }

    @Override public boolean serialFlag(SerialFlag flag) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialFlag");
        switch (flag) {
            case ACK_GROUP: return call(GmpfCall.GET_CONSOLE_GROUP_ACK_ENABLE, null, Parcel::readBoolean);
            case ACK_ALL: return call(GmpfCall.GET_CONSOLE_ALL_ACK_ENABLE, null, Parcel::readBoolean);
            default: return call(GmpfCall.GET_CONSOLE_SERIES_HOST, null, Parcel::readBoolean);
        }
    }

    @Override public boolean serialFlagSet(SerialFlag flag, boolean on) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialFlagSet");
        switch (flag) {
            case ACK_GROUP: return call(GmpfCall.SET_CONSOLE_GROUP_ACK_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
            case ACK_ALL: return call(GmpfCall.SET_CONSOLE_ALL_ACK_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
            default: return call(GmpfCall.SET_CONSOLE_SERIES_HOST, p -> p.writeBoolean(on), Parcel::readBoolean);
        }
    }

    @Override public boolean serialSync(int cmd, int value) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialSync");
        return call(GmpfCall.SET_CONSOLE_CMD, p -> { p.writeInt(cmd); p.writeInt(value); }, Parcel::readBoolean);
    }

    /**
     * SystemManager 1 setSystemCallback(cb), the stock SystemManagerService registration of newsettings: event 29 is the
     * serial console's command (SerialPortControlRepository.observeRS232Listener). Once per vendor binder.
     */
    boolean systemCallbackSet(EventSink sink) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "systemCallbackSet");
        return registerCallback(GmpfCall.SET_SYSTEM_CALLBACK, SYSTEM_CALLBACK, sink);
    }

    static final String SYSTEM_CALLBACK = "xgimi.hardware.gmpf.ISystemCallback";

    // ---------------------------------------------------------------- cec-core (CecHal): the stock HDMI-CEC page
    @Override public boolean cecWakeUp() throws RemoteException {
        return call(GmpfCall.GET_CEC_WAKE_UP_STATE, null, Parcel::readBoolean);
    }

    @Override public boolean cecWakeUpSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_CEC_WAKE_UP, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- x50-hdmi (HdmiHal), values fixed
    @Override public boolean switchInputSource(int source) throws RemoteException {
        if (source < HdmiHal.SOURCE_MEDIA || source > HdmiHal.SOURCE_HDMI3) {
            throw new IllegalArgumentException("switchInputSource " + source + " is not a stock X50 source (0..3)");
        }
        return call(GmpfCall.SWITCH_INPUT_SOURCE, p -> p.writeInt(source), Parcel::readBoolean);
    }

    @Override public int currentInputSource() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_INPUT_SOURCE, null, Parcel::readInt);
    }

    @Override public void audioOutput(int path) throws RemoteException {
        if (!HdmiRules.isStockPath(path)) {
            throw new IllegalArgumentException("setAudioOutput " + path + " is not a stock path (0, 1, 2, 3, 4, 6, 100)");
        }
        call(GmpfCall.SET_AUDIO_OUTPUT, p -> p.writeByte((byte) path), p -> null);
    }

    @Override public int audioOutputRead() throws RemoteException {
        return call(GmpfCall.GET_AUDIO_OUTPUT, null, Parcel::readByte) & 0xff;
    }

    /** The Dolby Vision start of the stock system UI (VideoFormatAdapter): DisplayManager 139. */
    int dolbyDefaultMode() throws RemoteException {
        return call(GmpfCall.GET_DOLBY_DEFAULT_MODE, null, Parcel::readInt);
    }

    /** DisplayManager 138 with 0 or 1 only (stock DolbyHelper: 1 on Dolby Vision, 0 after it). */
    void dolbyDefaultModeSet(int mode) throws RemoteException {
        if (mode != 0 && mode != 1) throw new IllegalArgumentException("setDolbyDefaultMode " + mode);
        call(GmpfCall.SET_DOLBY_DEFAULT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    @Override public int edidVersion() throws RemoteException {
        return call(GmpfCall.GET_EDID_VERSION, null, Parcel::readInt);
    }

    /** GmTvManager 106 getSignalStatus: the HDMI picture on screen, 3 = stable (lumen-hdmi HdmiLink). Read only. */
    public int signalStatus() throws RemoteException {
        return call(GmpfCall.GET_SIGNAL_STATUS, null, Parcel::readInt);
    }

    @Override public boolean edidVersionSet(int v) throws RemoteException {
        if (!HdmiHal.EDID.writable(v)) {
            throw new IllegalArgumentException("setEdidVersion " + v + " is not a stock HDMI mode value (0, 1)");
        }
        return call(GmpfCall.SET_EDID_VERSION, p -> p.writeInt(v), Parcel::readBoolean);
    }

    @Override public int hdmiRange() throws RemoteException {
        return call(GmpfCall.GET_HDMI_RANGE, null, Parcel::readByte);
    }

    @Override public boolean hdmiRangeSet(int r) throws RemoteException {
        if (r < HdmiHal.RANGE_AUTO || r > HdmiHal.RANGE_LIMITED) {
            throw new IllegalArgumentException("setHdmiRange " + r + " is not a stock value (0..2)");
        }
        return call(GmpfCall.SET_HDMI_RANGE, p -> p.writeByte((byte) r), Parcel::readBoolean);
    }

    @Override public boolean earc() throws RemoteException {
        return call(GmpfCall.GET_EARC_ENABLE_STATE, null, Parcel::readBoolean);
    }

    @Override public boolean earcSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_EARC_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int earcStatus() throws RemoteException {
        return call(GmpfCall.GET_EARC_STATUS, null, Parcel::readInt);
    }

    @Override public boolean allm() throws RemoteException {
        return call(GmpfCall.GET_ALLM_ENABLE_STATE, null, Parcel::readBoolean);
    }

    @Override public boolean allmSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_ALLM_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int gameOption() throws RemoteException {
        return call(GmpfCall.GET_GAME_MODE_OPTION, null, Parcel::readInt);
    }

    @Override public boolean gameOptionSet(int option) throws RemoteException {
        if (option < 0 || option > HdmiHal.GAME_OPTION_MAX) {
            throw new IllegalArgumentException("setGameModeOption " + option + " is not a stock value (0..3)");
        }
        return call(GmpfCall.SET_GAME_MODE_OPTION, p -> p.writeInt(option), Parcel::readBoolean);
    }

    @Override public boolean gameStateSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_GAME_MODE_STATE, p -> p.writeInt(on ? 0 : 1), Parcel::readBoolean);
    }

    @Override public boolean gameTypeSet(int type) throws RemoteException {
        if (type != HdmiHal.GAME_TYPE_MANUAL && type != HdmiHal.GAME_TYPE_AUTO) {
            throw new IllegalArgumentException("setGameModeType " + type + " is not a stock value (0, 1)");
        }
        return call(GmpfCall.SET_GAME_MODE_TYPE, p -> p.writeInt(type), Parcel::readBoolean);
    }

    /**
     * 148 getGameModeProp(out GameModeProp_st): reply = boolean, then the out parcelable (int non-null, int size,
     * int state, int type, int gameModeOpt; a newer, longer parcelable is skipped by its size).
     */
    @Override public int[] gameProp() throws RemoteException {
        return call(GmpfCall.GET_GAME_MODE_PROP, null, p -> {
            boolean ok = p.readBoolean();
            if (p.readInt() == 0) throw new IllegalStateException("getGameModeProp: null parcelable");
            int start = p.dataPosition();
            int size = p.readInt();
            if (size < 16) throw new IllegalStateException("GameModeProp_st of " + size + " bytes");
            int[] v = {p.readInt(), p.readInt(), p.readInt()};
            p.setDataPosition(start + size);
            if (!ok) throw new IllegalStateException("getGameModeProp returned false");
            return v;
        });
    }

    /** GmTvManager 36 getAspectRatio(): the HDMI aspect ratio row's read (XgimiService MtkVideo.getVideoArcType). */
    @Override public int aspect() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, "aspect");
        return call(GmpfCall.GET_ASPECT_RATIO, null, Parcel::readInt);
    }

    /** GmTvManager 35 setAspectRatio(value): only the four values the stock HDMI aspect ratio row sends. */
    @Override public boolean aspectSet(int value) throws RemoteException {
        if (X50HdmiRows.aspectToken(value) == null) throw new IllegalArgumentException("setAspectRatio " + value);
        return aspectSend(value, "aspectSet");
    }

    /** The one send of 35, behind the model's aspect row (both the HDMI row and the game menu's item). */
    private boolean aspectSend(int value, String caller) throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, caller);
        return call(GmpfCall.SET_ASPECT_RATIO, p -> p.writeInt(value), Parcel::readBoolean);
    }
    /** GmTvManager 35 setAspectRatio(value) for the game menu's aspect item: auto 2, 16:9 1, 21:9 5, 32:9 6 only. */
    @Override public boolean aspectGameSet(int value) throws RemoteException {
        if (value != 1 && value != 2 && value != 5 && value != 6) throw new IllegalArgumentException("game aspect " + value);
        return aspectSend(value, "aspectGameSet");
    }

    /**
     * GmTvManager 151 getDisplayArea(out stDisplayArea): {left, top, width, height} in panel pixels (stock
     * GmDisplayManager.getDisplayArea), null when the vendor answered false. The game menu's screen shift only.
     */
    @Override public int[] displayArea() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, "displayArea");
        int[] v = call(GmpfCall.GET_DISPLAY_AREA, null, p -> readInts(p, "getDisplayArea", 4));
        return v[0] == 0 ? null : new int[] {v[1], v[2], v[3], v[4]};
    }

    /** GmTvManager 41 setDisplayArea(left, top, width, height): the screen shift's move, inside the 4K panel. */
    @Override public boolean displayAreaSet(int left, int top, int width, int height) throws RemoteException {
        if (left < 0 || left > 3840 || top < 0 || top > 2160 || width < 1 || width > 3840 || height < 1 || height > 2160) {
            throw new IllegalArgumentException("setDisplayArea " + left + "," + top + "," + width + "," + height);
        }
        extraGuard(FeatureId.PICTURE_ASPECT, "displayAreaSet");
        return call(GmpfCall.SET_DISPLAY_AREA, p -> {
            p.writeInt(left);
            p.writeInt(top);
            p.writeInt(width);
            p.writeInt(height);
        }, Parcel::readBoolean);
    }

    /**
     * GmTvManager 171 restoreWinByAspRatio(ratio), a 36 value only (0..2, 4..6): the screen shift's reset (21:9 5, 32:9 6)
     * and the stock player start's display area check (lumen-hdmi AreaReset, X50AreaReset: the value 36 reads).
     */
    @Override public boolean restoreWin(int ratio) throws RemoteException {
        if (ratio < 0 || ratio > 6 || ratio == 3) throw new IllegalArgumentException("restoreWinByAspRatio " + ratio);
        extraGuard(FeatureId.PICTURE_ASPECT, "restoreWin");
        return call(GmpfCall.RESTORE_WIN_BY_ASP_RATIO, p -> p.writeInt(ratio), Parcel::readBoolean);
    }

    /** DisplayManager 57 disp_height (stock MTK.getTimingInfo().displayHeight, the vOffset of the screen shift). */
    @Override public int panelHeight() throws RemoteException {
        int[] t = outputTiming();
        if (t[0] == 0) throw new IllegalStateException("getOutputTimingInfo returned false");
        return t[3];
    }


    // ---------------------------------------------------------------- core-menu-x50game (GameHal), values fixed
    // Layouts as the stock proxies of com.xgimi.middle.jar (xgimi/hardware/gmpf/IGmTvManager, IGmAudioManager,
    // IDisplayManager Stub$Proxy); each method checks its arguments against the stock values before anything is sent.
    private static void source(String what, int s) {
        if (s < GameHal.SOURCE_MIN || s > GameHal.SOURCE_MAX) {
            throw new IllegalArgumentException(what + " source " + s + " is not a stock X50 HDMI source (1..3)");
        }
    }

    private static void picture(String what, int m) {
        if (m < GameHal.PICTURE_MIN || m > GameHal.PICTURE_MAX) {
            throw new IllegalArgumentException(what + " game picture " + m + " is not a stock value (0..4)");
        }
    }

    @Override public int vrr(int source) throws RemoteException {
        source("getVRREnableState", source);
        return call(GmpfCall.GET_VRR_ENABLE_STATE, p -> p.writeInt(source), Parcel::readInt);
    }

    @Override public int vrrSet(boolean on, int source) throws RemoteException {
        source("setVRRModeEnable", source);
        return call(GmpfCall.SET_VRR_MODE_ENABLE, p -> { p.writeInt(on ? 1 : 0); p.writeInt(source); }, Parcel::readInt);
    }

    @Override public int gamePicture(int source) throws RemoteException {
        source("getGamePictureMode", source);
        return call(GmpfCall.GET_GAME_PICTURE_MODE, p -> p.writeInt(source), Parcel::readInt);
    }

    @Override public int gamePictureSet(int mode, int source) throws RemoteException {
        picture("setGamePictureMode", mode);
        source("setGamePictureMode", source);
        return call(GmpfCall.SET_GAME_PICTURE_MODE, p -> { p.writeInt(mode); p.writeInt(source); }, Parcel::readInt);
    }

    @Override public boolean darkBoost(int picture, int source) throws RemoteException {
        picture("getDarkBoostState", picture);
        source("getDarkBoostState", source);
        return call(GmpfCall.GET_DARK_BOOST_STATE, p -> { p.writeInt(picture); p.writeInt(source); }, Parcel::readBoolean);
    }

    @Override public int darkBoostSet(boolean on, int picture, int source) throws RemoteException {
        picture("setDarkBoostOnoff", picture);
        source("setDarkBoostOnoff", source);
        return call(GmpfCall.SET_DARK_BOOST_ONOFF, p -> { p.writeBoolean(on); p.writeInt(picture); p.writeInt(source); },
                Parcel::readInt);
    }

    @Override public int aisr() throws RemoteException {
        return call(GmpfCall.GET_AISR_TYPE, null, Parcel::readInt);
    }

    @Override public boolean aisrSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_AISR_TYPE, p -> p.writeInt(on ? GameHal.AISR_ON : GameHal.AISR_OFF), Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the family rows (PictureHal), RS30 head (PanTiltHal)
    /**
     * The family picture rows, the HDMI aspect ratio, the RS30's screen displacement and head only where ModelMenu names
     * the feature (ModelMenu.extras): on any other model these calls are refused here, before any transact, whoever asks.
     */
    private static void extraGuard(FeatureId f, String what) {
        String m = App.bootModel();
        if (!ModelMenu.of(m).has(f)) throw new IllegalStateException(what + " refused on model " + m + " (" + f.id + ")");
    }

    /** The Dolby Vision picture mode calls, only where this model's picture mode list has those modes (ModelMenu). */
    private static void dolbyGuard(String what) {
        String m = App.bootModel();
        if (!ModelMenu.of(m).dolbyModes) throw new IllegalStateException(what + " refused on model " + m + " (Dolby Vision modes)");
    }

    @Override public int memcLevel() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "memcLevel");
        return call(GmpfCall.GET_MEMC_LEVEL, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean memcLevelSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "memcLevelSet");
        if (level < PictureHal.MEMC_OFF || level > PictureHal.MEMC_MAX) throw new IllegalArgumentException("memc " + level);
        return call(GmpfCall.SET_MEMC_LEVEL, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int fdBoost() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoost");
        return call(GmpfCall.GET_FD_BOOST_STATUS, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean fdBoostOff() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoostOff");
        return call(GmpfCall.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(0); }, Parcel::readBoolean);
    }

    @Override public boolean fdBoostOn() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoostOn");
        return call(GmpfCall.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(1); }, Parcel::readBoolean);
    }

    /** RealCinema.timingStep of the boot model, read once (one feature.xml read, no vendor call). */
    private volatile Boolean timingStep;

    @Override public boolean originalTimingStep() {
        Boolean t = timingStep;
        if (t == null) timingStep = t = RealCinema.timingStep(App.bootModel());
        return t;
    }

    /**
     * The original frame's timing step calls only on a unit whose original frame needs it (originalTimingStep: the
     * TITAN v1.2.99) and with the motion row: refused before any transact on the X50s, the RS30 Ultra Max, the TITAN
     * v1.3.38 and every other model.
     */
    private void timingGuard(String what) {
        extraGuard(FeatureId.PICTURE_MEMC, what);
        if (!originalTimingStep()) throw new IllegalStateException(what + " refused on model " + App.bootModel() + " (no timing step)");
    }

    /** 49 setOutputTiming(6): the stock timing step after 160(0, 1) (PictureSequences.originalWrite), the value 6 only. */
    @Override public boolean outputTimingDefault() throws RemoteException {
        timingGuard("outputTimingDefault");
        return call(GmpfCall.SET_OUTPUT_TIMING, p -> p.writeInt(PictureSequences.TIMING_DEFAULT), Parcel::readBoolean);
    }

    /** 132 getImaxType(): the stock toast's choice after a refused timing step (PictureSequences.timingImaxNote). */
    @Override public int imaxType() throws RemoteException {
        timingGuard("imaxType");
        return call(GmpfCall.GET_IMAX_TYPE, null, Parcel::readInt);
    }

    @Override public int aiContrast() throws RemoteException {
        extraGuard(FeatureId.PICTURE_AI_CONTRAST, "aiContrast");
        return call(GmpfCall.GET_AI_CONTRAST_STATUS, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean aiContrastSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_AI_CONTRAST, "aiContrastSet");
        return call(GmpfCall.TOGGLE_AI_CONTRAST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(on ? 1 : 0); },
                Parcel::readBoolean);
    }

    @Override public int antiRbe() throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_ANTI_RBE, GmpfFirmware.RAINBOW_REDUCTION, GmpfIface.DISPLAY, "antiRbe");
        return call(GmpfCall.GET_RAINBOW_REDUCTION_STATUS, null, Parcel::readInt);
    }

    @Override public boolean antiRbeSet(boolean on) throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_ANTI_RBE, GmpfFirmware.RAINBOW_REDUCTION, GmpfIface.DISPLAY, "antiRbeSet");
        return call(GmpfCall.SET_RAINBOW_REDUCTION_STATUS, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    @Override public int antiRbeMode() throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_ANTI_RBE_MODE, GmpfFirmware.RAINBOW_REDUCTION, GmpfIface.DISPLAY, "antiRbeMode");
        return call(GmpfCall.GET_RAINBOW_REDUCTION_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean antiRbeModeSet(int mode) throws RemoteException {
        firmwareGuard(FeatureId.PICTURE_ANTI_RBE_MODE, GmpfFirmware.RAINBOW_REDUCTION, GmpfIface.DISPLAY, "antiRbeModeSet");
        if (mode != PictureHal.RBE_STANDARD && mode != PictureHal.RBE_ENHANCED) {
            throw new IllegalArgumentException("setRainbowReductionLevel " + mode);
        }
        return call(GmpfCall.SET_RAINBOW_REDUCTION_LEVEL, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    @Override public int gamut(int source, int pictureMode) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMUT, "gamut");
        if (source < PictureHal.SOURCE_NONE || source > PictureHal.SOURCE_MAX) throw new IllegalArgumentException("gamut source " + source);
        if (pictureMode < PictureHal.PICTURE_MODE_MIN || pictureMode > PictureHal.PICTURE_MODE_MAX) {
            throw new IllegalArgumentException("gamut picture mode " + pictureMode);
        }
        return call(GmpfCall.GET_DISP_COLOR_SPACE, p -> { p.writeInt(source); p.writeInt(pictureMode); }, Parcel::readInt);
    }

    @Override public int gamutSet(int value) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMUT, "gamutSet");
        if (PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value) == null) {
            throw new IllegalArgumentException("gamut " + value);
        }
        return call(GmpfCall.SWITCH_DISP_COLOR_SPACE, p -> p.writeInt(value), Parcel::readInt);
    }

    // ---------------------------------------------------------------- the family's stock picture rows (ProPictureHal)
    private static final int W = ProPictureHal.WINDOW;
    /** TemperatureManager sensor 5: the red laser (xgimiconfig tempctrl_pid.json, LumenSensors X50HalSource). */
    private static final byte RED_LASER_SENSOR = 5;
    /** TemperatureManager sensor 2: the DMD (entry 2 "DMD" of tempctrl_pid.json on every MT9681 model, 36 C on G0111). */
    private static final byte DMD_SENSOR = 2;

    @Override public boolean userLight(int mode, int sys, int all) throws RemoteException {
        stockGuard(FeatureId.LAMP, "userLight");
        boolean level = sys >= 0 && sys <= 10 && all == 0, thousand = sys == -1 && all >= 0 && all <= 1000;
        if (mode < 0 || mode > 31 || !(level || thousand)) throw new IllegalArgumentException("userLight " + mode + " " + sys + " " + all);
        int[] w = GmpfParcels.userLight(mode, sys, all);
        return call(GmpfCall.SET_USER_LUMENS_MODE_AND_LEVEL, p -> write(p, w), Parcel::readBoolean);
    }

    @Override public int lightMode() throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_TEMP, "lightMode");
        return call(GmpfCall.GET_DLP_LUMENS_MODE, null, Parcel::readByte);
    }

    @Override public void lightModeSet(int mode) throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_TEMP, "lightModeSet");
        if (PictureSequences.token(ProPictureSequences.COLOR_TEMP_TOKENS, ProPictureSequences.COLOR_TEMP_VALUES, mode) == null) {
            throw new IllegalArgumentException("light mode " + mode);
        }
        call(GmpfCall.SET_DLP_LUMENS_MODE, p -> p.writeByte((byte) mode), r -> null);
    }

    @Override public int noise() throws RemoteException {
        extraGuard(FeatureId.PICTURE_NOISE, "noise");
        return call(GmpfCall.GET_3DNR, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean noiseSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_NOISE, "noiseSet");
        if (ProPictureSequences.at(ProPictureSequences.NOISE_TOKENS, level) == null) throw new IllegalArgumentException("noise " + level);
        return call(GmpfCall.SET_3DNR, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int localContrast() throws RemoteException {
        extraGuard(FeatureId.PICTURE_LOCAL_CONTRAST, "localContrast");
        return call(GmpfCall.GET_UCD_LEVEL, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean localContrastSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_LOCAL_CONTRAST, "localContrastSet");
        if (ProPictureSequences.at(ProPictureSequences.LOCAL_CONTRAST_TOKENS, level) == null) {
            throw new IllegalArgumentException("local contrast " + level);
        }
        return call(GmpfCall.SET_UCD_LEVEL, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int gamma() throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMMA, "gamma");
        return call(GmpfCall.GET_TV_GAMMA_LEVEL, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean gammaSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMMA, "gammaSet");
        if (ProPictureSequences.gammaToken(level) == null) throw new IllegalArgumentException("gamma " + level);
        return call(GmpfCall.SET_TV_GAMMA_LEVEL, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public boolean colorOpt() throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_OPT, "colorOpt");
        return call(GmpfCall.GET_HSY_PICTURE_MODE_ENABLE, p -> p.writeInt(W), Parcel::readBoolean);
    }

    @Override public boolean colorOptSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_OPT, "colorOptSet");
        return call(GmpfCall.SET_HSY_PICTURE_MODE_ENABLE, p -> { p.writeInt(W); p.writeBoolean(on); }, Parcel::readBoolean);
    }

    @Override public int hdrMapping() throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR_MAPPING, "hdrMapping");
        return call(GmpfCall.GET_HDRDY_TONE_MAPPING_STATUS, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean hdrMappingSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR_MAPPING, "hdrMappingSet");
        return call(GmpfCall.TOGGLE_HDRDY_TONE_MAPPING, p -> { p.writeInt(W); p.writeInt(on ? 1 : 0); }, Parcel::readBoolean);
    }

    @Override public int elderTone() throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderTone");
        return call(GmpfCall.GET_ELDER_COLOR_TONE, null, Parcel::readInt);
    }

    @Override public boolean elderToneSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderToneSet");
        return call(GmpfCall.SET_ELDER_COLOR_TONE, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    @Override public int elderLevel() throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderLevel");
        return call(GmpfCall.GET_ELDER_COLOR_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean elderLevelSet(int level) throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderLevelSet");
        if (level < 0 || level > ElderColorRule.MAX_LEVEL) throw new IllegalArgumentException("senior colour " + level);
        return call(GmpfCall.SET_ELDER_COLOR_LEVEL, p -> p.writeInt(level), Parcel::readBoolean);
    }

    @Override public boolean pictureReset(int mode, int paramClass) throws RemoteException {
        boolean all = mode == -8 && paramClass == 0;
        if (!all && !(mode == 0 && (paramClass == 1 || paramClass == 2))) {
            throw new IllegalArgumentException("picture reset " + mode + "," + paramClass);
        }
        extraGuard(all ? FeatureId.PICTURE_RESET_ALL : FeatureId.PICTURE_RESET, "pictureReset");
        return call(GmpfCall.RESET_PICTURE_TO_DEFAULT, p -> { p.writeInt(W); p.writeInt(mode); p.writeInt(paramClass); },
                Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the family's colour and screen pages (ColorHal)
    /** The argument words as they are: the parcelable, array and string layouts of GmpfParcels, one writeInt each. */
    private static void write(Parcel p, int[] words) {
        for (int w : words) p.writeInt(w);
    }

    /** Up to {@code n} reply words after the return value's start (fewer when the reply ends). */
    private static int[] words(Parcel r, int n) {
        int[] w = new int[Math.min(n, r.dataAvail() / 4)];
        for (int i = 0; i < w.length; i++) w[i] = r.readInt();
        return w;
    }

    private static void wb2Guard(int item, String what) {
        if (item < 0 || item >= ColorSequences.WB2_ROWS.length) throw new IllegalArgumentException(what + " item " + item);
        extraGuard(ColorSequences.WB2_ROWS[item], what);
    }

    @Override public int wb2(int item) throws RemoteException {
        wb2Guard(item, "wb2");
        switch (item) {
            case 0: return wb2Get(GmpfCall.GET_COLOR_TEMP_RED_GAIN);
            case 1: return wb2Get(GmpfCall.GET_COLOR_TEMP_GREEN_GAIN);
            case 2: return wb2Get(GmpfCall.GET_COLOR_TEMP_BLUE_GAIN);
            case 3: return wb2Get(GmpfCall.GET_COLOR_TEMP_RED_OFFSET);
            case 4: return wb2Get(GmpfCall.GET_COLOR_TEMP_GREEN_OFFSET);
            default: return wb2Get(GmpfCall.GET_COLOR_TEMP_BLUE_OFFSET);
        }
    }

    @Override public boolean wb2Set(int item, int value) throws RemoteException {
        wb2Guard(item, "wb2Set");
        if (!ColorSequences.inRange(value)) throw new IllegalArgumentException("white balance " + value);
        switch (item) {
            case 0: return wb2Put(GmpfCall.SET_COLOR_TEMP_RED_GAIN, value);
            case 1: return wb2Put(GmpfCall.SET_COLOR_TEMP_GREEN_GAIN, value);
            case 2: return wb2Put(GmpfCall.SET_COLOR_TEMP_BLUE_GAIN, value);
            case 3: return wb2Put(GmpfCall.SET_COLOR_TEMP_RED_OFFSET, value);
            case 4: return wb2Put(GmpfCall.SET_COLOR_TEMP_GREEN_OFFSET, value);
            default: return wb2Put(GmpfCall.SET_COLOR_TEMP_BLUE_OFFSET, value);
        }
    }

    private int wb2Get(GmpfCall c) throws RemoteException {
        return call(c, p -> p.writeInt(ColorHal.WINDOW), Parcel::readInt);
    }

    private boolean wb2Put(GmpfCall c, int value) throws RemoteException {
        return call(c, p -> { p.writeInt(ColorHal.WINDOW); p.writeInt(value); }, Parcel::readBoolean);
    }

    @Override public int[] wbPoint(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_WB11, "wbPoint");
        if (!ColorSequences.contains(ColorSequences.WB_LEVELS, level)) throw new IllegalArgumentException("grey level " + level);
        return call(GmpfCall.GET_ONE_OF_MULTI_POINT_WB, p -> p.writeInt(level),
                r -> GmpfParcels.wbPointRead(words(r, GmpfParcels.WB_POINT_REPLY)));
    }

    @Override public boolean wbPointSet(int level, int red, int green, int blue) throws RemoteException {
        extraGuard(FeatureId.PICTURE_WB11, "wbPointSet");
        if (!ColorSequences.contains(ColorSequences.WB_LEVELS, level) || !ColorSequences.inRange(red)
                || !ColorSequences.inRange(green) || !ColorSequences.inRange(blue)) {
            throw new IllegalArgumentException("11-point " + level + " " + red + " " + green + " " + blue);
        }
        int[] w = GmpfParcels.wbPoint(level, red, green, blue);
        return call(GmpfCall.SET_ONE_OF_MULTI_POINT_WB, p -> write(p, w), Parcel::readBoolean);
    }

    @Override public byte[] hsy(int type) throws RemoteException {
        extraGuard(FeatureId.PICTURE_CC, "hsy");
        if (type < 0 || type >= ColorSequences.CC_ROWS.length) throw new IllegalArgumentException("HSY type " + type);
        int[] w = GmpfParcels.hsyGet(type);
        return call(GmpfCall.GET_HSY_COLOR_MODEL, p -> write(p, w), r -> GmpfParcels.hsyRead(words(r, GmpfParcels.HSY_REPLY)));
    }

    @Override public boolean hsySet(int type, byte[] values) throws RemoteException {
        extraGuard(FeatureId.PICTURE_CC, "hsySet");
        if (type < 0 || type >= ColorSequences.CC_ROWS.length || values == null || values.length != GmpfParcels.HSY_BYTES) {
            throw new IllegalArgumentException("HSY type " + type);
        }
        for (byte b : values) if (!ColorSequences.inRange(b)) throw new IllegalArgumentException("HSY value " + b);
        int[] w = GmpfParcels.hsySet(type, values);
        return call(GmpfCall.SET_HSY_COLOR_MODEL, p -> write(p, w), Parcel::readBoolean);
    }

    @Override public boolean colorReset(int paramClass) throws RemoteException {
        FeatureId row;
        if (paramClass == ColorSequences.RESET_WB2) row = FeatureId.PICTURE_WB2_RESET;
        else if (paramClass == ColorSequences.RESET_WB11) row = FeatureId.PICTURE_WB11_RESET;
        else if (paramClass == ColorSequences.RESET_CC) row = FeatureId.PICTURE_CC_RESET;
        else throw new IllegalArgumentException("colour reset " + paramClass);
        extraGuard(row, "colorReset");
        return call(GmpfCall.RESET_PICTURE_TO_DEFAULT, p -> { p.writeInt(ColorHal.WINDOW); p.writeInt(0); p.writeInt(paramClass); },
                Parcel::readBoolean);
    }

    @Override public int[] screen() throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR, "screen");
        return call(GmpfCall.GET_SCREEN_META_DATA, null, r -> GmpfParcels.screenRead(words(r, GmpfParcels.SCREEN_REPLY)));
    }

    @Override public int screenSet(int gain, int size) throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR, "screenSet");
        if (!ColorSequences.gain(gain) || !ColorSequences.contains(ColorSequences.HDR_SIZES, size)) {
            throw new IllegalArgumentException("screen " + gain + " " + size);
        }
        int[] w = GmpfParcels.screenMeta(gain, size);
        return call(GmpfCall.SET_SCREEN_META_DATA, p -> write(p, w), Parcel::readInt);
    }

    @Override public int dvSize() throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvSize");
        return call(GmpfCall.GET_DOLBY_VISION_TMAX_SIZE, null, Parcel::readInt);
    }

    @Override public int dvGain() throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvGain");
        return call(GmpfCall.GET_DOLBY_VISION_TMAX_GAIN, null, Parcel::readInt);
    }

    @Override public boolean dvSet(int gain, int size) throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvSet");
        if (!ColorSequences.gain(gain) || !ColorSequences.contains(ColorSequences.DV_SIZES, size)) {
            throw new IllegalArgumentException("Dolby Vision " + gain + " " + size);
        }
        return call(GmpfCall.SET_DOLBY_VISION_TMAX, p -> { p.writeInt(gain); p.writeInt(size); }, Parcel::readBoolean);
    }

    @Override public int dvMode() throws RemoteException {
        dolbyGuard("dvMode");
        return dolbyVisionPicMode();
    }

    @Override public boolean dvModeSet(int mode) throws RemoteException {
        dolbyGuard("dvModeSet");
        if (!ColorSequences.dvMode(mode)) throw new IllegalArgumentException("Dolby Vision picture mode " + mode);
        return call(GmpfCall.SET_DOLBY_VISION_PIC_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the signal panel (X50SignalReader): reads only

    /** GmTvManager 75 getDolbyVisionPicMode(): 0 bright, 1 dark. */
    int dolbyVisionPicMode() throws RemoteException {
        return call(GmpfCall.GET_DOLBY_VISION_PIC_MODE, null, Parcel::readInt);
    }

    /** GmTvManager 131 getAllmStatus(source 1..3): the ALLM flag the source sends now. */
    boolean allmStatus(int source) throws RemoteException {
        source("getAllmStatus", source);
        return call(GmpfCall.GET_ALLM_STATUS, p -> p.writeInt(source), Parcel::readBoolean);
    }

    /** GmTvManager 153 getHdmiHwConfig(source 1..3) -> {hwPortId, cecEnable, arcEnable, physicalAddr}, null for none. */
    int[] hdmiHwConfig(int source) throws RemoteException {
        source("getHdmiHwConfig", source);
        return call(GmpfCall.GET_HDMI_HW_CONFIG, p -> p.writeInt(source), p -> {
            if (p.readInt() != GmpfParcels.NON_NULL) return null;
            p.readInt();                                             // SIZE
            int[] f = new int[GmpfParcels.HDMI_HW_FIELDS];
            for (int i = 0; i < f.length; i++) f[i] = p.readInt();
            return f;
        });
    }

    /** GmTvManager 173 getAmdFreeSyncState(). */
    @Override public boolean freeSync() throws RemoteException {
        return call(GmpfCall.GET_AMD_FREE_SYNC_STATE, null, Parcel::readBoolean);
    }

    /** GmTvManager 172 setAmdFreeSyncState(on): the game menu's FreeSync item only (stock OtherViewModel.setAmdFreeSync). */
    @Override public boolean freeSyncSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_AMD_FREE_SYNC_STATE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    /** GmTvManager 192 getHGiGMode(). */
    @Override public boolean hgig() throws RemoteException {
        return call(GmpfCall.GET_HGIG_MODE, null, Parcel::readBoolean);
    }

    /** GmTvManager 191 setHGiGMode(on): the game menu's HDR item only (stock OtherViewModel.setHdrMode). */
    @Override public boolean hgigSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_HGIG_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int imaxContent() throws RemoteException {
        return contentFlag(GmpfParcels.IMAX_KEY);
    }

    /** GmTvManager 163 getExtDecInfo(IMAX_KEY | FILMMAKER_KEY): 1 when the content has it. No other key here. */
    int contentFlag(String key) throws RemoteException {
        if (!GmpfParcels.IMAX_KEY.equals(key) && !GmpfParcels.FILMMAKER_KEY.equals(key)) {
            throw new IllegalArgumentException("ext dec key " + key);
        }
        int[] w = GmpfParcels.string(key);
        return call(GmpfCall.GET_EXT_DEC_INFO, p -> write(p, w), Parcel::readInt);
    }

    /** TemperatureManager 7 getTemperatureFromSensor(5): the red laser in degrees C (LumenSensors X50HalSource). */
    int laserTemperature() throws RemoteException {
        return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(RED_LASER_SENSOR), Parcel::readByte);
    }

    /** TemperatureManager 7 getTemperatureFromSensor(2): the DMD in degrees C, the sensor the vendor's fan loop follows. */
    int dmdTemperature() throws RemoteException {
        return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(DMD_SENSOR), Parcel::readByte);
    }

    @Override public int autoSwitch() throws RemoteException {
        extraGuard(FeatureId.PICTURE_AUTO_SWITCH, "autoSwitch");
        int[] w = GmpfParcels.string(GmpfParcels.AUTO_SWITCH_KEY);
        return call(GmpfCall.GET_EXT_DEC_INFO, p -> write(p, w), Parcel::readInt);
    }

    @Override public boolean autoSwitchSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_AUTO_SWITCH, "autoSwitchSet");
        return call(GmpfCall.TOGGLE_AUTO_MODE, p -> { p.writeInt(ColorHal.WINDOW); p.writeBoolean(on); }, Parcel::readBoolean);
    }

    @Override public String lut() throws RemoteException {
        extraGuard(FeatureId.PICTURE_STYLE_FILTER, "lut");
        return call(GmpfCall.GET_CUSTOMIZED_3D_LUT, null, Parcel::readString);
    }

    @Override public boolean lutOriginalSet() throws RemoteException {
        extraGuard(FeatureId.PICTURE_STYLE_FILTER, "lutOriginalSet");
        int[] w = GmpfParcels.string(ColorSequences.lutOriginal(App.bootModel()));
        return call(GmpfCall.SET_CUSTOMIZED_3D_LUT, p -> write(p, w), Parcel::readBoolean);
    }

    @Override public int translate(int direction, boolean onlyCheck) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "translate");
        if (direction < PanTiltHal.UP || direction > PanTiltHal.RIGHT) throw new IllegalArgumentException("direction " + direction);
        return call(GmpfCall.TRANSLATION_KST, p -> { p.writeInt(direction); p.writeBoolean(onlyCheck); }, Parcel::readInt);
    }

    @Override public boolean headMove(int cmd) throws RemoteException {
        extraGuard(FeatureId.ZOOM_MOVE, "headMove");
        if (cmd < PanTiltHal.HEAD_LEFT || cmd > PanTiltHal.HEAD_STOP_TILT) throw new IllegalArgumentException("head " + cmd);
        return call(GmpfCall.PANTILT_ELECTRIC_MOVE, p -> { p.writeInt(cmd); p.writeFloat(0f); }, Parcel::readBoolean);
    }

    @Override public boolean moveAk() throws RemoteException {
        return get(HalToggle.MOVE_AK);
    }

    @Override public int gameSound() throws RemoteException {
        return call(GmpfCall.GET_GAMING_SOUND_EFFECT_MODE, null, Parcel::readInt);
    }

    @Override public boolean gameSoundSet(int mode) throws RemoteException {
        if (mode < GameHal.SOUND_OFF || mode > GameHal.SOUND_SEND_MAX) {
            throw new IllegalArgumentException("setGamingSoundEffectMode " + mode + " is not a value Lumen sends (190..194)");
        }
        return call(GmpfCall.SET_GAMING_SOUND_EFFECT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    /**
     * 122 getVideoInfo(out stVideoInfo): reply = boolean, int (0 = no struct), then stVideoInfo.readFromParcel = int
     * size, width, height, frameRate, bHdmiOrDvi, videoType (each read only while inside size), position moved to
     * start + size. Returns {ok, width, height, frameRate, bHdmiOrDvi, videoType}, null without a struct.
     */
    @Override public int[] videoInfo() throws RemoteException {
        return call(GmpfCall.GET_VIDEO_INFO, null, Gmpf::readVideoInfo);
    }

    static int[] readVideoInfo(Parcel p) {
        boolean ok = p.readBoolean();
        if (p.readInt() == 0) return null;
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("stVideoInfo too small");
        int[] v = new int[6];
        v[0] = ok ? 1 : 0;
        for (int k = 1; k < v.length && p.dataPosition() - start < size; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    @Override public int outputFps() throws RemoteException {
        return call(GmpfCall.GET_DISP_OUTPUT_FPS, null, Parcel::readInt);
    }

    // ---------------------------------------------------------------- quick-3d-x50: the stock 3D (ThreeDHal, X50ThreeD)
    // Layouts as the stock proxies of com.xgimi.middle.jar (xgimi/hardware/gmpf/IDisplayManager, IGmTvManager
    // Stub$Proxy); the format is checked against the stock values before anything is sent, as the Call's range does.

    @Override public boolean enable3d(int format) throws RemoteException {
        if (format < FORMAT_OFF || format > FORMAT_FRAME_PACKING) {
            throw new IllegalArgumentException("enable3D " + format + " is not a stock format (1..4)");
        }
        return call(GmpfCall.ENABLE_3D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    @Override public boolean enable3dTo2d(int format) throws RemoteException {
        if (format != FORMAT_SBS && format != FORMAT_TB) {
            throw new IllegalArgumentException("enable3DTo2D " + format + " is not a stock format (2, 3)");
        }
        return call(GmpfCall.ENABLE_3D_TO_2D, p -> p.writeByte((byte) format), Parcel::readBoolean);
    }

    @Override public int format3d() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_3D_FORMAT, null, Parcel::readByte);
    }

    @Override public boolean to2d() throws RemoteException {
        return call(GmpfCall.IS_3D_TO_2D_ENABLED, null, Parcel::readBoolean);
    }

    @Override public boolean videoPlaying() throws RemoteException {
        return call(GmpfCall.IS_VIDEO_PLAYING, null, Parcel::readBoolean);
    }

    /** 48 is3DFormatSupported((byte) 0): stock GmDisplayManager.isSupport3DIn4K on gmui API 300 and later. */
    @Override public boolean format3dSupported() throws RemoteException {
        return call(GmpfCall.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 0), Parcel::readBoolean);
    }

    /**
     * 57 getOutputTimingInfo(out OutputTimingInfo): reply = boolean, then the out parcelable (int non-null, int size,
     * user_timing_idx, ...; a newer, longer one is skipped by its size). Stock reads the field whatever the boolean says.
     */
    @Override public int userTiming() throws RemoteException {
        return outputTiming()[1];
    }

    /** DisplayManager 57 {disp_width, disp_height} (stock MTK.getTimingInfo, the player start's area check). */
    int[] dispSize() throws RemoteException {
        int[] t = outputTiming();
        return new int[] {t[2], t[3]};
    }

    /** the 57 read of {@link #userTiming} and {@link #dispSize}: {boolean, user_timing_idx, disp_width, disp_height} */
    private int[] outputTiming() throws RemoteException {
        return outputTiming(3);
    }

    /**
     * The one place that sends 57 (PictureHal and ThreeDHal share it through {@link #userTiming}; the signal panel's
     * Panel timing line reads further, {@link #panelTimingHz}): {boolean, the first {@code ints} ints of the out parcelable}.
     * A parcel shorter than {@code ints} fails that caller only, so the mutex read stays at 3.
     */
    private int[] outputTiming(int ints) throws RemoteException {
        return call(GmpfCall.GET_OUTPUT_TIMING_INFO, null, p -> readInts(p, "getOutputTimingInfo", ints));
    }

    /**
     * One read for ThreeDHal (the 3D HDR refusal) and ProPictureHal (the gamma curves and the HDR10 tone mapping rule of
     * the family picture rows): a read only, unguarded, as every family model has both.
     */
    @Override public int hdrType() throws RemoteException {
        return call(GmpfCall.GET_HDR_TYPE, null, Parcel::readInt);
    }

    /** 38 getHdmiInfo(): the stHdmiInfo return (int non-null, int size, width, height, interlace, hdmi mode, frame rate). */
    @Override public int hdmiFrameRate() throws RemoteException {
        return HdmiInfo.rate(hdmiInfo());
    }

    /** 38 getHdmiInfo() whole, the fields of HdmiInfo (the signal panel's HDMI or DVI). */
    public int[] hdmiInfo() throws RemoteException {
        return call(GmpfCall.GET_HDMI_INFO, null, Gmpf::readHdmiInfo);
    }

    static int[] readHdmiInfo(Parcel p) {
        if (p.readInt() == 0) throw new IllegalStateException("getHdmiInfo: null parcelable");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 24) throw new IllegalStateException("stHdmiInfo of " + size + " bytes");
        int[] v = new int[HdmiInfo.FIELDS];
        for (int k = 0; k < v.length; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    // ---------------------------------------------------------------- the stock KstPoint parcel (xgimi.hardware.gmpf.IDisplayType)
    // writeTypedObject(KstPoint): int 1, then KstPoint.writeToParcel = int size, byte kstMode, writeTypedArray(81 x
    // PointCoordinate) = int count, per point int 1 + (int size, int S16X, int S16Y); sizes patched as the stock does.
    private static void writeGrid(Parcel p, Keystone.Grid g) {
        p.writeInt(1);
        int start = p.dataPosition();
        p.writeInt(0);
        p.writeByte((byte) g.mode);
        p.writeInt(Keystone.POINTS);
        for (int i = 0; i < Keystone.POINTS; i++) {
            p.writeInt(1);
            int s = p.dataPosition();
            p.writeInt(0);
            p.writeInt(g.x[i]);
            p.writeInt(g.y[i]);
            patch(p, s);
        }
        patch(p, start);
    }

    private static void patch(Parcel p, int start) {
        int end = p.dataPosition();
        p.setDataPosition(start);
        p.writeInt(end - start);
        p.setDataPosition(end);
    }

    private static Keystone.Grid readGrid(Parcel p) {
        if (p.readInt() == 0) throw new IllegalStateException("getCorrectKeystoneFullPiont returned null");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("KstPoint too small");
        int mode = p.readByte();
        int n = p.readInt();
        if (n != Keystone.POINTS) throw new IllegalStateException("KstPoint with " + n + " points, 81 expected");
        Keystone.Grid g = new Keystone.Grid(mode);
        for (int i = 0; i < n; i++) {
            if (p.readInt() == 0) throw new IllegalStateException("KstPoint point " + i + " null");
            int s = p.dataPosition();
            int sz = p.readInt();
            g.x[i] = p.readInt();
            g.y[i] = p.readInt();
            p.setDataPosition(s + sz);
        }
        p.setDataPosition(start + size);
        return g;
    }

    /** GmFactoryManager setPowerOnMode / getPowerOnMode: start on mains (1) or stay in standby (0). */
    private static final byte POWER_ON_MODE_ON = 1, POWER_ON_MODE_OFF = 0;

    @Override public boolean get(HalToggle t) throws RemoteException {
        switch (t) {
            case SMART_AF: return call(GmpfCall.GET_POWER_ON_AF_USE_DISTANCE, null, Parcel::readBoolean);
            case MOVE_AK: return call(GmpfCall.GET_ACC_TRIGGER_AK, null, Parcel::readBoolean);
            case POWER_ON_AK: return call(GmpfCall.GET_POWER_ON_AK_FLAG, null, Parcel::readBoolean);
            case OBSTACLE: return call(GmpfCall.GET_PROJ_SCREEN_ADP, null, Parcel::readBoolean);
            case SCREEN_ALIGN: return call(GmpfCall.GET_PROJ_CURTAIN_ADP, null, Parcel::readBoolean);
            case POWER_ON_AC: return call(GmpfCall.GET_POWER_ON_MODE, null, Parcel::readByte) == POWER_ON_MODE_ON;
            default: throw new IllegalArgumentException(String.valueOf(t));
        }
    }

    @Override public void set(HalToggle t, boolean on) throws RemoteException {
        switch (t) {
            case SMART_AF: call(GmpfCall.SET_POWER_ON_AF_USE_DISTANCE, p -> p.writeBoolean(on), Parcel::readBoolean); return;
            case MOVE_AK: call(GmpfCall.SET_ACC_TRIGGER_AK, p -> p.writeBoolean(on), Parcel::readBoolean); return;
            case POWER_ON_AK: call(GmpfCall.SAVE_POWER_ON_AK_FLAG, p -> p.writeBoolean(on), p -> null); return;
            case OBSTACLE: call(GmpfCall.SET_PROJ_SCREEN_ADP, p -> p.writeBoolean(on), p -> null); return;
            case SCREEN_ALIGN: call(GmpfCall.SET_PROJ_CURTAIN_ADP, p -> p.writeBoolean(on), p -> null); return;
            case POWER_ON_AC:
                call(GmpfCall.SET_POWER_ON_MODE, p -> p.writeByte(on ? POWER_ON_MODE_ON : POWER_ON_MODE_OFF), p -> null);
                return;
            default: throw new IllegalArgumentException(String.valueOf(t));
        }
    }

    // ---------------------------------------------------------------- the stock sleep (SleepHal), values fixed
    @Override public void vendorSleep() throws RemoteException {
        call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_STR); p.writeInt(SleepHal.TYPE_PREPARE); }, p -> null);
    }

    @Override public void lightSleep() throws RemoteException {
        call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_LIGHT); p.writeInt(SleepHal.TYPE_LIGHT); }, p -> null);
    }

    @Override public void lightWake() throws RemoteException {
        call(GmpfCall.WAKE_UP, p -> p.writeInt(SleepHal.WAKE_LIGHT), Parcel::readInt);
    }

    @Override public boolean pjlinkOn() throws RemoteException {
        return call(GmpfCall.GET_PJLINK_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean consoleOn() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public int bootMode() throws RemoteException {
        return call(GmpfCall.GET_BOOT_MODE, null, Parcel::readInt);
    }

    @Override public int consoleType() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_TYPE, null, Parcel::readInt);
    }

    // ---------------------------------------------------------------- the light (LightHal), values fixed
    @Override public boolean shutScreen() throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(false); p.writeInt(LightHal.SCREEN_ACTION_ON_OFF); }, Parcel::readBoolean);
    }

    /**
     * DisplayManager 168 setScreenOnOffWithAction(on, 4): the stock HDMI player's screen blank around a source switch
     * (lumen-hdmi SwitchBlank, xhplayer checkInSignal / signalIn / signal out / exitSignal), action 4 only.
     */
    boolean switchScreen(boolean on) throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(on); p.writeInt(org.lumen.hdmi.SwitchBlank.ACTION_SWITCH_SOURCE); }, Parcel::readBoolean);
    }

    @Override public void setScreen(boolean on) throws RemoteException {
        call(GmpfCall.SET_SCREEN_ON_OFF, p -> p.writeBoolean(on), p -> null);
    }

    @Override public boolean screenOn() throws RemoteException {
        return call(GmpfCall.GET_SCREEN_ON_OFF, null, Parcel::readBoolean);
    }

    @Override public boolean eyeScreenOn() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_SCREEN_ON_OFF, null, Parcel::readBoolean);
    }

    @Override public void eyeScreenBack() throws RemoteException {
        call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the manual geometry pages (GeometryHal; moveAk above)
    /**
     * 142 getScreenRotationInfo(out ScreenRotationInfo_st): reply = boolean, then the out parcelable (int non-null, int
     * size, float minAng, maxAng, curAng, startAng; a longer one is skipped by its size). Null when the vendor says false.
     */
    @Override public float[] rotationInfo() throws RemoteException {
        return call(GmpfCall.GET_SCREEN_ROTATION_INFO, null, p -> {
            boolean ok = p.readBoolean();
            if (p.readInt() == 0) return null;
            int start = p.dataPosition();
            int size = p.readInt();
            if (size < 20) throw new IllegalStateException("ScreenRotationInfo_st of " + size + " bytes");
            float[] v = {p.readFloat(), p.readFloat(), p.readFloat(), p.readFloat()};
            p.setDataPosition(start + size);
            return ok ? v : null;
        });
    }

    /** 134 setScreenRotation(5 clockwise | 6 counter-clockwise, a multiple of 0.5 degree up to ROTATE_MAX). */
    @Override public boolean rotate(int direction, float angle) throws RemoteException {
        if (direction != GeometryHal.ROTATE_CLOCKWISE && direction != GeometryHal.ROTATE_COUNTER) {
            throw new IllegalArgumentException("setScreenRotation direction " + direction);
        }
        float steps = angle / GeometryHal.ROTATE_STEP;
        if (!(angle >= GeometryHal.ROTATE_STEP && angle <= GeometryHal.ROTATE_MAX) || steps != Math.round(steps)) {
            throw new IllegalArgumentException("setScreenRotation angle " + angle);
        }
        return call(GmpfCall.SET_SCREEN_ROTATION, p -> { p.writeInt(direction); p.writeFloat(angle); }, Parcel::readBoolean);
    }

    // ---------------------------------------------------------------- the lens memory (LensMemoryHal)
    // only on a gmpf hash whose firmware has the calls (GmpfFirmware.LENS_MEMORY: the X50, TITAN and RS30 Flagship
    // tables, not the RS30 Ultra v1.2.5, the RS30 old line or the MIRA ones); where the row shows is the menu layer's
    private static void lensId(String what, int id) {
        if (id < LensMemoryHal.ID_MIN || id > LensMemoryHal.ID_MAX) throw new IllegalArgumentException(what + " id " + id);
    }

    private static void lensJson(String what, String json) {
        if (json == null || json.length() > LensMemoryHal.JSON_MAX) throw new IllegalArgumentException(what + " text");
    }

    @Override public String lensList() throws RemoteException {
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensList");
        return call(GmpfCall.GET_NIMBLE_OPTICAL_POS_LIST, null, Parcel::readString);
    }

    @Override public String lensStatus() throws RemoteException {
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensStatus");
        return call(GmpfCall.GET_CUR_NIMBLE_OPTICAL_STATUS, null, Parcel::readString);
    }

    @Override public boolean lensCreate(int id, String json) throws RemoteException {
        lensId("lensCreate", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensCreate");
        lensJson("lensCreate", json);
        return call(GmpfCall.CREATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensUpdate(int id, String json) throws RemoteException {
        lensId("lensUpdate", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensUpdate");
        lensJson("lensUpdate", json);
        return call(GmpfCall.UPDATE_NIMBLE_OPTICAL_POS, p -> { p.writeInt(id); p.writeString(json); }, Parcel::readBoolean);
    }

    @Override public boolean lensDelete(int id) throws RemoteException {
        lensId("lensDelete", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensDelete");
        return call(GmpfCall.DELETE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }

    @Override public boolean lensApply(int id) throws RemoteException {
        lensId("lensApply", id);
        firmwareGuard(null, GmpfFirmware.LENS_MEMORY, GmpfIface.FOCUS, "lensApply");
        return call(GmpfCall.EXECUTE_NIMBLE_OPTICAL_POS, p -> p.writeInt(id), Parcel::readBoolean);
    }

    /** The call log shows a keystone grid as "corners" (81 points); the rest as the shared transport does. */
    @Override protected String show(Object v) {
        if (v instanceof Keystone.Grid) return "corners";
        return super.show(v);
    }
}

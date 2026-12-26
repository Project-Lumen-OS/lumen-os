// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.modules.DbleSwitch;
import org.lumen.projector.panel.MenuTokens;

import java.util.function.LongConsumer;

/**
 * What the stock sends for the light level, the iris, the picture mode, the dynamic black and the dynamic contrast, in its order. Plain Java, one sequence at a time,
 * never on the main thread.
 */
public final class PicturePageSequences {
    private PicturePageSequences() {}

    /** The vendor id of the stock performance picture mode (res raw/picture "图像模式-性能(5)"). */
    public static final int PERFORMANCE_MODE = 5;

    /** X50 picture modes in which the vendor refuses the dynamic black enhancement: PC 6, office 25, HDR Vivid 26. */
    static final int[] NO_DYNAMIC_BLACK_MODES = {6, 25, 26};

    /** How often 34 is read after 33 until it reports the new mode, and the gap between two reads. */
    public static final int PICTURE_READ_TRIES = 8;
    public static final long PICTURE_READ_GAP_MS = 150;

    /** The vendor id of IMAX Enhanced (res raw/picture, stock PictureUtils.isIMAXImageMode: getPictureMode() == 2). */
    static final int IMAX_MODE = 2;

    /**
     * The reads after 33 into or out of IMAX Enhanced (24 reads, 150 ms apart: about 3.5 s). libxgimi applies neither
     * at once: Gmhal_TvCtrl::setPictureMode hands both to ImaxScene::HandlePictureModeSet, whose gm_imax_thread sleeps
     * 200 ms, waits 500 ms, then (into IMAX on HDR10 content) sends TV event 18 IMAX_LOGO_OFF and sets mode 2 only when
     * switchDisplayImax(true) answers it ({@link #imaxEventAnswered}, ImaxAnswer); out of IMAX it closes by itself after its
     * 200 ms and restores the saved mode. Eight reads (about 1 s) ended before, the menu said the write failed.
     */
    static final int IMAX_READ_TRIES = 24;

    /**
     * Stock PictureRepository.setImageMode for the mode picked in the list: the mode read (GmDisplayManager.getPictureMode
     * = 34(0)), nothing sent when it is already that one (or a mode this menu does not offer), else choiceLedMode =
     * GmDisplayManager.setPictureMode -> XgimiService MtkVideo setPictureMode = 33(0, id), then 34 read back until it
     * reports the new mode (at most PICTURE_READ_TRIES reads, PICTURE_READ_GAP_MS apart): t14 live showed the old
     * mode once right after a change (29 twice in a row), so one read is not the truth; into or out of IMAX Enhanced
     * {@link #IMAX_READ_TRIES} reads (the vendor's IMAX thread). Returns the last read.
     */
    public static int pictureModeChoose(PicturePageHal h, ModelMenu m, int id, LongConsumer pause) throws Exception {
        int cur = h.pictureMode();
        if (cur == id || !m.offered(id)) return cur;
        h.pictureModeSet(id);
        h.pictureModeWritten(id);
        int now = h.pictureMode();
        int tries = id == IMAX_MODE || cur == IMAX_MODE ? IMAX_READ_TRIES : PICTURE_READ_TRIES;
        for (int i = 1; i < tries && now != id; i++) {
            pause.accept(PICTURE_READ_GAP_MS);
            now = h.pictureMode();
        }
        return now;
    }

    /** Stock PictureViewModel / PictureFactory: the switch is on only when 174 reads 1. */
    public static boolean dynamicBlackOn(int read) {
        return read == 1;
    }

    /**
     * Whether the dynamic black row can act in this picture mode (34): the vendor refuses it in the office / PC mode
     * and in HDR Vivid (libxgimi "office_mode_not_support_black_enhancement", "HDR Vivid ... 动态黑位增强"); the row
     * is greyed there and nothing is sent.
     */
    public static boolean dynamicBlackAllowed(int pictureMode) {
        for (int m : NO_DYNAMIC_BLACK_MODES) if (m == pictureMode) return false;
        return true;
    }

    /**
     * Stock PictureViewModel switch case PICTURE_IMAGE_DYNAMIC_BLACK_BIT_ENHANCEMENT: setDynamicBlackType(on ? 1 : 0)
     * (DisplayManager 172; the vendor keeps it per input source and picture mode: t14 live, after 10 -> 9 the vendor
     * reported m_bEnable:0 for the new mode) and the switch from 174 read back. Stock never stores or re-applies the
     * user's choice per mode itself: after a mode change PictureRepository only re-reads 174 (refreshBlackEnhance), the
     * vendor restores the state of the new mode (libxgimi "currPicMode=%d, targetPicMode=%d; check and %s
     * dynamicblack state"); so this menu re-reads it too and sends nothing. No level (173): the X50 dynamicBlack.ini
     * forces level 1 and the stock switch never writes it. Returns the read-back state.
     */
    public static boolean dynamicBlackSet(PicturePageHal h, boolean on) throws Exception {
        h.dynamicBlackSet(on);
        return dynamicBlackOn(h.dynamicBlack());
    }

    /**
     * The user's own write of the DBLE row (the picture settings row, the dynamic black page's switch; the quick menu and the favourite keys write the same rows): stock's write and read back
     * ({@link #dynamicBlackSet}), then DbleSwitch.user on the family's shared switch, so his on pauses Dynamic laser and
     * his choice is the one given back. The vendor's own re-applies and Lumen's picture holds write DBLE without this.
     * Returns the read-back state.
     */
    public static boolean dynamicBlackUserSet(PicturePageHal h, boolean on) throws Exception {
        boolean now = dynamicBlackSet(h, on);           // the one 172 site outside the adapter
        DbleSwitch.SHARED.user(now);
        return now;
    }

    /**
     * Stock PictureViewModel case PICTURE_IMAGE_MODE_DYNAMIC_CONTRAST: setTvDynamicContrastEnable(0, isCheck)
     * (GmTvManager 113), then getTvDynamicContrastEnable(0) (114) for the switch.
     */
    public static boolean dynamicContrastSet(PicturePageHal h, boolean on) throws Exception {
        h.dynamicContrastSet(on);
        return h.dynamicContrast();
    }

    /**
     * The light source level, stock newsettings brightness_adjustment (X50 tree projector_brightness_title, page
     * brightness_adjustment_progress, type 54, itemListMin 1, itemListMax 10): BrightnessManager.getLedLevel = 11 when
     * the boost is on (feature support_brightness_boost 2, isBoostMode = DisplayManager 152 getLensDispMode() == 1),
     * else DisplayManager 7 getDlpLumensLevel(). A model without the Boost (StockLight.boost false: the RS30,
     * support_brightness_boost 0) never reads 152, as stock BrightnessCell. -1 = unknown (a value outside 1..10): the
     * row then changes nothing.
     */
    public static int lightRead(PicturePageHal h, boolean boost) throws Exception {
        if (boost && h.lensDispMode() == PicturePageHal.LENS_DISP_BOOST) return PicturePageHal.LIGHT_BOOST;
        int v = h.lightLevel();
        return v >= PicturePageHal.LIGHT_MIN && v <= PicturePageHal.LIGHT_MAX ? v : -1;
    }

    /** Stock jobDelay (BrightnessRepository C05252): the level is sent 200 ms after the last LEFT / RIGHT. */
    public static final long LIGHT_SEND_DELAY_MS = 200;

    /**
     * The send after the delay: BrightnessManager.setLedLight(level) = DisplayManager 6 setDlpLumensLevel((byte) level),
     * only for 1..10 and, on a model with the Boost, only while 152 still reads it off, then the level is read back for
     * the row. Not sent:
     * MiddlewareManager.syncBrightness (SystemManager 230 setConsoleCmd(5, level), the RS232 mirror; Lumen sends no
     * RS232 sync) and setBrightnessAdapt(false) (the ambient light switch DisplayManager 59, banned; the owner keeps
     * the ambient light out).
     */
    public static int lightSend(PicturePageHal h, int level, boolean boost) throws Exception {
        if (level < PicturePageHal.LIGHT_MIN || level > PicturePageHal.LIGHT_MAX) return lightRead(h, boost);
        if (boost && h.lensDispMode() == PicturePageHal.LENS_DISP_BOOST) return PicturePageHal.LIGHT_BOOST;
        h.lightLevelSet(level);
        return lightRead(h, boost);
    }

    /**
     * The dynamic black level tuning as the stock slider shows it (VibrantCorrectDialog.getCurValue:
     * getVibrantHDRXCoeff() * 2000, a two-way slider -40..40): the step, or null outside it (no value invented).
     */
    public static Integer blackTuningRead(PicturePageHal h) throws Exception {
        double d = h.blackTuning() * PicturePageHal.BLACK_TUNING_SCALE;
        if (Double.isNaN(d) || d < PicturePageHal.BLACK_TUNING_MIN - 0.5 || d > PicturePageHal.BLACK_TUNING_MAX + 0.5) return null;
        return (int) Math.round(d);
    }

    /**
     * One step of the tuning slider sent as stock does on each LEFT / RIGHT (setValue(step / 2000)), then read back.
     * Steps outside -40..40 are not sent.
     */
    public static Integer blackTuningSend(PicturePageHal h, int step) throws Exception {
        if (step < PicturePageHal.BLACK_TUNING_MIN || step > PicturePageHal.BLACK_TUNING_MAX) return blackTuningRead(h);
        h.blackTuningSet(step / PicturePageHal.BLACK_TUNING_SCALE);
        return blackTuningRead(h);
    }

    /**
     * The stock iris values (picture.json map of the iris tree nodes picture_iris_ring_adjustment_diana and _athena3ultramax,
     * the same keys, StockLight holds each model's order): 0 dynamic, f/2.0, f/3.0, f/4.0, f/5.5, f/7.0, then the
     * single iris of picture_iris_ring_adjustment_athena3 (f/2.0, f/3.5, f/5.0, dynamic): f/3.5, f/5.0. The vendor
     * keeps one value for every picture mode but performance and office
     * (pq database settings_sto_mapping aperture_f_num_general, settings_field_info), factory default 0.
     */
    public static final int[] IRIS_LEVELS = {0, 20, 30, 40, 55, 70, 35, 50};
    /** f/2.0, the iris every picture mode takes. */
    public static final int IRIS_F2 = 20, IRIS_F5_5 = 55, IRIS_F7 = 70;

    public static boolean isIrisLevel(int v) {
        for (int l : IRIS_LEVELS) if (l == v) return true;
        return false;
    }

    /**
     * A pick on the iris row, stock PictureViewModel ACTION_PICTURE_IRIS_RING_ADJUSTMENT_CHILD: PictureRepository
     * .setIrisRing(value) = GmTvManager 199 SetIrisLevel(value), then getIrisRing posts GetIrisLevel (200) for the row.
     * Only a stock value is sent.
     */
    public static int irisSend(PicturePageHal h, int level) throws Exception {
        if (!isIrisLevel(level)) return h.irisLevel();
        h.irisLevelSet(level);
        return h.irisLevel();
    }

    /** Stock PictureUtils.isOfficeImageMode (office and PC) and isPerformanceImageMode, by vendor picture mode. */
    static final int[] OFFICE_MODES = {6, 25};

    /**
     * Why the iris may not take {@code level} in {@code pictureMode}, or null. Stock newsettings SettingMutexManager.mutex
     * refuses every iris node in the office and the performance picture mode with its own toast (the same code in the
     * X50 1.2.64, TITAN 1.2.99 and RS30 1.1.42 builds). After that the model's vendor rule (StockLight.irisOnlyF2: the
     * RS30 pq database takes only f/2.0 in its picture modes 5, 25 and 40, SystemUI then shows
     * display_aperture_blocked_by_picmode_tip). Nothing is sent when a reason is given.
     */
    public static String irisRefusal(int pictureMode, int level, StockLight light) {
        for (int m : OFFICE_MODES) if (m == pictureMode) return MenuTokens.R_IRIS_OFFICE;
        if (pictureMode == PERFORMANCE_MODE) return MenuTokens.R_IRIS_PERFORMANCE;
        if (light != null && light.irisOnlyF2(pictureMode) && level != IRIS_F2) return MenuTokens.R_IRIS_PICTURE_MODE;
        return null;
    }

    /** {@link #irisLock}: no level in particular, the row as a whole. */
    private static final int ANY_IRIS = -1;

    /**
     * Why the iris row is closed as a whole in {@code pictureMode}, or null: stock SettingMutexManager.mutex refuses
     * every iris value in the office and the performance picture mode, and the model's vendor rule
     * (StockLight.irisOnlyF2, the RS30 bright mode 40) holds the iris at f/2.0. In each case the row (the page row and
     * the quick menu slider) is drawn closed and each press answers that toast (2026-11-18: greyed on the RS30
     * in the bright mode, never a step that snaps back).
     */
    public static String irisLock(int pictureMode, StockLight light) {
        return irisRefusal(pictureMode, ANY_IRIS, light);
    }
}

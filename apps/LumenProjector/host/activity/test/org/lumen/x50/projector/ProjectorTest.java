// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import org.lumen.hal.HalLog;
import org.lumen.menu.KeystoneStep;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.geometry.Way;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Host checks of LumenProjector (plain Java): the stock call sequences against a fake HAL that records every call and
 * refuses non-stock values like Gmpf does, the menu model and the eye-protection priority.
 *   java org.lumen.x50.projector.ProjectorTest APP_DIR
 */
public final class ProjectorTest {
    // lumen-testkit (apps/core/lumen-testkit): the counter, the summary line, exit 1 on a failure or when nothing ran
    private static final Check CHECK = new Check("ProjectorTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    /** Records "method(args)"; values outside the stock ones throw like Gmpf. */
    static final class Fake implements Hal {
        final List<String> log = HalTrace.list();
        int mode = 0;
        int put = 0;
        int sound = 20;
        boolean eye = true;
        int eyeMode = 0;
        boolean checkOk = true;
        /** checkTrapezoidCoordinate refuses a grid with a point right of this x (a corner near its limit). */
        int checkLimitX = Integer.MAX_VALUE;
        float[] attitude = {0f, 0f};
        Keystone.Grid grid = new Keystone.Grid(0);
        final Map<PictureItem, Integer> pic = new HashMap<>();
        final java.util.EnumMap<HalToggle, Boolean> sw = new java.util.EnumMap<>(HalToggle.class);

        /** manualFocus values that throw after being logged (a vendor call that fails), for the stop retry tests. */
        final java.util.Set<Integer> failing = new java.util.HashSet<>();
        int kst = 1;

        @Override public void manualFocus(int dir) {
            if (dir != 0 && dir != 1 && dir != 2 && dir != 17) throw new IllegalArgumentException("manualFocus " + dir);
            log.add("manualFocus(" + dir + ")");
            if (failing.contains(dir)) throw new IllegalStateException("vendor down");
        }
        @Override public void autoFocusKey() { log.add("sendFocusStatus(44)"); }
        @Override public void focusCardStatus(int s) {
            if (s != 3 && s != 4 && s != 5) throw new IllegalArgumentException("sendFocusStatus " + s);
            log.add("sendFocusStatus(" + s + ")");
        }
        @Override public void uiAkDisplay(int t) {
            // GmpfCall.UI_AK_DISPLAY's argument spec 106..109;113..116;118: the steps stock AK2Window acks
            if (!((t >= 106 && t <= 109) || (t >= 113 && t <= 116) || t == 118)) throw new IllegalArgumentException("uiAkDisplay " + t);
            log.add("uiAkDisplay(" + t + ")");
        }
        @Override public int autoKeystone() { log.add("autoKst()"); return kst; }
        @Override public void keystoneReset() { log.add("correctKeystoneReset(0)"); }
        @Override public int keystoneMode() { log.add("getCurrentKeystoneMode()"); return mode; }
        @Override public boolean keystoneModeNormal() { log.add("switchKeystoneMode(0,0)"); return true; }
        int light = 7;
        int lensDisp = 0;
        @Override public int keystoneLowDefault() { log.add("correctKeystone(50)"); return 0; }
        @Override public int zoomHome() { log.add("zoomControl(5,10)"); return 0; }
        @Override public boolean lensShiftHome() { log.add("setTiltShiftMove(13,0.0)"); return true; }
        @Override public int lightLevel() { log.add("getDlpLumensLevel()"); return light; }
        @Override public void lightLevelSet(int level) {
            // 11 only as the Boost step, right after a sent setLensDispMode(1) (stock BrightnessCell.startBoostMode)
            if ((level < 1 || level > 10) && !(level == 11 && lensDispSent == 1)) throw new IllegalArgumentException("setDlpLumensLevel " + level);
            lensDispSent = -1;
            log.add("setDlpLumensLevel(" + level + ")");
            if (!lightTakes) return;
            light = level;
            applied = level;
            traceLight();
        }
        // what the light does (no call is logged for it), the vendor's aperture chain when irisChain is
        // on (live X50 G0111 V1.3.38: f/5.5, f/7 and dynamic force level 10 without storing it, an open iris puts the
        // stored level on, a picture mode reload runs the chain again; 7 keeps reading the stored level)
        /** the level the lasers really run at */
        int applied = 7;
        /** the vendor's aperture chain on 199 (off: the iris moves nothing, as the fake did before) */
        boolean irisChain = false;
        /** what the vendor does with a 6 set: true = stores and applies it, false = keeps both */
        boolean lightTakes = true;

        /** The vendor's own reload (picture mode callback): the stored level, then the aperture chain again. */
        void reload() {
            applied = light;
            traceLight();
            chain();
        }

        private void chain() {
            if (!irisChain) return;
            if (iris == 55 || iris == 70 || iris == 0) applied = 10;
            else applied = light;
            traceLight();
        }

        /**
         * every light the lasers ran at, in order, as {iris, level} (the iris the vendor had when the
         * level was applied), for checks that a change never steps the light above where it starts and ends.
         */
        final java.util.List<int[]> lightTrace = new java.util.ArrayList<>();

        private void traceLight() { lightTrace.add(new int[]{iris, applied}); }
        @Override public int lensDispMode() { log.add("getLensDispMode()"); return lensDisp; }
        /** what the vendor does with a 151 set: true = takes it, false = keeps the old mode */
        boolean lensDispTakes = true;
        /** the last 151 value sent and not yet followed by a level (-1: none) */
        int lensDispSent = -1;
        boolean imax = false;
        @Override public boolean lensDispModeSet(int m) {
            if (m != 0 && m != 1) throw new IllegalArgumentException("setLensDispMode " + m);
            log.add("setLensDispMode(" + m + ")");
            lensDispSent = m;
            if (lensDispTakes) lensDisp = m;
            return lensDispTakes;
        }
        @Override public boolean imaxVideoPlaying() { log.add("isImaxVideoPlaying()"); return imax; }
        // the dynamic black level tuning (192 / 193): the vendor keeps a double, the stock slider shows it * 2000
        double tuning = 0.0;
        boolean tuningTakes = true;                        // false: the vendor keeps its coefficient
        @Override public double blackTuning() { log.add("getVibrantHDRXCoeff()"); return tuning; }
        @Override public boolean blackTuningSet(double v) {
            if (!(v >= -0.02 && v <= 0.02)) throw new IllegalArgumentException("setVibrantHDRXCoeff " + v);
            log.add("setVibrantHDRXCoeff(" + v + ")");
            if (tuningTakes) tuning = v;
            return true;
        }
        @Override public boolean eyeSwitch() { log.add("getHumanDetectOnOff()"); return eye; }
        @Override public int eyeMode() { log.add("getHumanDetectMode()"); return eyeMode; }
        @Override public boolean eyeSwitchSet(boolean on) { log.add("setHumanDetectOnOff(" + on + ")"); eye = on; return true; }
        @Override public boolean eyeModeSet(int m) {
            if (m != 0 && m != 1) throw new IllegalArgumentException("mode " + m);
            log.add("setHumanDetectMode(" + m + ")");
            eyeMode = m;
            return true;
        }
        @Override public int putMode() { log.add("getProjectorPutMode()"); return put; }
        int temperature = 41;
        @Override public int systemTemperature() { log.add("getSystemTemperature()"); return temperature; }
        int dbLevel = Hal.DYNAMIC_BLACK_LOW, maskResets, maskResetAnswer;
        @Override public int dynamicBlackLevel() { log.add("getDynamicBlackLevel()"); return dbLevel; }
        boolean dbLevelTakes = true;
        @Override public boolean dynamicBlackLevelSet(int level) {
            log.add("setDynamicBlackLevel(" + level + ")");
            if (dbLevelTakes) dbLevel = level;
            return true;
        }
        @Override public int subtitleMaskReset() {
            log.add("resetDynamicBlackSubtitleRegion()");
            maskResets++;
            return maskResetAnswer;
        }
        boolean highAltitude, highAltitudeTakes = true;    // false: the vendor keeps its mode
        @Override public boolean highAltitude() { log.add("getHighAltitudeMode()"); return highAltitude; }
        @Override public boolean highAltitudeSet(boolean on) {
            log.add("setHighAltitudeMode(" + on + ")");
            if (highAltitudeTakes) highAltitude = on;
            return true;
        }
        boolean serialOn;
        String serialId = "A,0";
        final java.util.EnumSet<SerialFlag> serialFlags = java.util.EnumSet.noneOf(SerialFlag.class);
        final List<String> serialSyncs = new ArrayList<>();
        @Override public boolean serialOn() { log.add("getConsoleEnable()"); return serialOn; }
        @Override public boolean serialOnSet(boolean on) { log.add("setConsoleEnable(" + on + ")"); serialOn = on; return true; }
        @Override public String serialId() { log.add("getConsoleID()"); return serialId; }
        @Override public boolean serialIdSet(String group, int number) {
            log.add("setConsoleID(" + group + ", " + number + ")");
            serialId = group + "," + number;
            return true;
        }
        @Override public boolean serialFlag(SerialFlag f) { log.add("get" + f + "()"); return serialFlags.contains(f); }
        @Override public boolean serialFlagSet(SerialFlag f, boolean on) {
            log.add("set" + f + "(" + on + ")");
            if (on) serialFlags.add(f); else serialFlags.remove(f);
            return true;
        }
        @Override public boolean serialSync(int cmd, int value) {
            log.add("setConsoleCmd(" + cmd + ", " + value + ")");
            serialSyncs.add(cmd + ":" + value);
            return true;
        }
        @Override public void putModeSet(int m) {
            if (m < 0 || m > 3) throw new IllegalArgumentException("put " + m);
            log.add("setProjectorPutMode(" + m + ")");
            put = m;
        }
        // t18 projection Auto (MotionDetectionManager 8 / 9): the vendor's flag, reads that still report the old value
        // after a set (autoLag), and a vendor that keeps the old value (autoTakes false)
        boolean auto = false;
        int autoLag = 0;
        boolean autoTakes = true;
        boolean autoOld = false;
        @Override public boolean autoReverseOff() {
            log.add("setAutoReverse(false)");
            autoOld = auto;
            if (autoTakes) auto = false;
            return autoTakes;
        }
        @Override public boolean autoReverseOn() {
            log.add("setAutoReverse(true)");
            autoOld = auto;
            if (autoTakes) auto = true;
            return autoTakes;
        }
        @Override public boolean autoReverse() {
            log.add("getAutoReverse()");
            if (autoLag > 0) {
                autoLag--;
                return autoOld;
            }
            return auto;
        }
        @Override public boolean pushPullScreenOff() { log.add("setPushPullScreenOnOff(false)"); return true; }
        @Override public Keystone.Grid keystoneGet() { log.add("getCorrectKeystoneFullPiont(0)"); return grid.copy(); }
        @Override public boolean keystoneCheck(Keystone.Grid g) {
            log.add("checkTrapezoidCoordinate");
            for (int x : g.x) if (x > checkLimitX) return false;
            return checkOk;
        }
        @Override public boolean keystoneApply(Keystone.Grid g) {
            log.add("setCorrectKeystoneFullPiont(0)");
            if (cornersTake) grid = g.copy();
            return false;
        }
        /**
         * 15 answers false for corners it took: the vendor's 0 for done arrives as the boolean. cornersTake false: the
         * corners stay as they were, with the same answer.
         */
        boolean cornersTake = true;
        @Override public float[] attitude() { log.add("getMotionAttitude()"); return attitude == null ? null : attitude.clone(); }
        @Override public int pictureGet(PictureItem p) { log.add("get" + p); return pic.getOrDefault(p, 50); }
        @Override public boolean pictureSet(PictureItem p, int v) {
            if (v < 0 || v > 100) throw new IllegalArgumentException(p + " " + v);
            log.add("set" + p + "(0," + v + ")");
            pic.put(p, v);
            return true;
        }
        @Override public int soundEffect() { log.add("getSoundeffect()"); return sound; }
        @Override public void soundEffectSet(int m) {
            if (!Sequences.isStockSoundMode(m)) throw new IllegalArgumentException("sound " + m);
            log.add("setSoundeffect(" + m + ")");
            sound = m;
        }
        @Override public boolean moveAfSet(boolean on) { log.add("setAngTriggerAF(" + on + ")"); return true; }
        // x50-iris: GmTvManager 199 / 200 (what the vendor does to the light level with it is not modelled: unmeasured)
        /** f/2.0, where the light level is free (the factory default is 0, dynamic: the tests that need it set it) */
        int iris = 20;
        /** what the vendor does with a 199 set: true = takes it, false = keeps the old value */
        boolean irisTakes = true;
        @Override public int irisLevel() { log.add("GetIrisLevel()"); return iris; }
        @Override public void irisLevelSet(int level) {
            if (!Sequences.isIrisLevel(level)) throw new IllegalArgumentException("SetIrisLevel " + level);
            log.add("SetIrisLevel(" + level + ")");
            if (irisTakes) iris = level;
            if (irisTakes && irisChain) chain();
            else if (irisTakes) traceLight();
        }
        @Override public boolean get(HalToggle t) { log.add("get " + t); return sw.getOrDefault(t, false); }
        @Override public void set(HalToggle t, boolean on) { log.add("set " + t + " " + on); sw.put(t, on); }
        // t14 picture page and the angle dialog calls
        int picMode = 10;
        /** the model whose picture modes the vendor takes (Gmpf's guard: ModelMenu.of the boot model) */
        ModelMenu menu = ModelMenu.X50;
        /** reads of 34 that still report the old mode after a 33 (t14 live: 29 shown twice); -1 = the vendor refuses */
        int picLag = 0;
        int picOld = -1;
        int black = 0;
        boolean dynContrast = false;
        /** what the vendor does with a 172 set: true = takes it, false = keeps the old value (refused) */
        boolean blackTakes = true;
        @Override public boolean motionCalSet(boolean on) { log.add("setMotionACalEnable(" + on + ")"); return true; }
        @Override public boolean moveAkTriggerSet(boolean on) { log.add("temporarySwitchTrigger(2," + on + ")"); return true; }
        @Override public int dynamicBlack() { log.add("getDynamicBlackType()"); return black; }
        @Override public boolean dynamicBlackSet(boolean on) {
            log.add("setDynamicBlackType(" + (on ? 1 : 0) + ")");
            if (blackTakes) black = on ? 1 : 0;
            return blackTakes;
        }
        @Override public boolean dynamicContrast() { log.add("getTvDynamicContrastEnable(0)"); return dynContrast; }
        /** what the vendor does with a 113 set: true = takes it, false = keeps the old value */
        boolean contrastTakes = true;
        @Override public boolean dynamicContrastSet(boolean on) {
            log.add("setTvDynamicContrastEnable(0," + on + ")");
            if (contrastTakes) dynContrast = on;
            return true;
        }
        @Override public int pictureMode() {
            log.add("getPictureMode(0)");
            if (picLag != 0 && picOld >= 0) {
                if (picLag > 0) picLag--;
                return picOld;
            }
            return picMode;
        }
        @Override public boolean pictureModeSet(int id) {
            if (!menu.offered(id)) throw new IllegalArgumentException("picture mode " + id);
            log.add("setPictureMode(0," + id + ")");
            picOld = picMode;
            picMode = id;
            return true;
        }
        /** ai-mode-stock: the app's own write handed to the stock AI picture quality (X50AiPq on the device). */
        @Override public void pictureModeWritten(int id) { log.add("aiPq(" + id + ")"); }
        // t20 zoom and lens shift (Zoom, LensHold): a vendor with optical 0..10, digital 0..6, a limit zone of 3
        int optMax = 10, digMin = 0, digMax = 6, opt = 3, dig = 0, limCount = 3, lim = 0, proMode = 0;
        /**
         * the vendor moves ONE step toward the asked one per call (libxgimi v1.3.44
         * Msrv_Zooming_Control::SetOpticalZoomStep -> one zoomControl(dir, 10, 1), SetDigitalZoomStep one step of its
         * direction, SetOpticalZoomLimitStep one zoomControl(8 | 9, 10, 1)); below shiftLimitStep a step down is refused
         * while the lens is shifted (isZoomOutShiftLimit, 0 = no such limit); zoomStuck: the motor answers and stays.
         */
        int shiftLimitStep = 0;
        boolean zoomStuck = false;
        /** the vendor moves the keystone corners along with every optical step */
        boolean zoomMovesCorners = false;
        /** 63(11, 10) the end ratio and 63(18, 1) the start ratio, as the vendor answers them. */
        int endRead = 125, startRead = 100;
        boolean shiftFailStop = false, shiftFailMove = false;
        @Override public int zoomStart() { log.add("zoomStart(0)"); return 0; }
        @Override public int zoomFinish() { log.add("zoomFinish(0)"); return 0; }
        @Override public int[] zoomRange() { log.add("getZoomStepRange()"); return new int[] {0, 0, optMax, digMin, digMax}; }
        @Override public int[] zoomStep() { log.add("getCurrentZoomStep2()"); return new int[] {0, opt, dig}; }
        @Override public int[] zoomLimitStep() { log.add("GetCurrentZoomLimitStep()"); return new int[] {0, lim, 0}; }
        @Override public int zoomOptical(int s) {
            if (s < 0 || s > Zoom.MAX_OPTICAL) throw new IllegalArgumentException("setOpticalZoomStep " + s);
            log.add("setOpticalZoomStep(" + s + ")");
            if (s > optMax || lim != 0) return -1;
            if (s < opt && s < shiftLimitStep && (hallH != 0 || hallV != 0)) return -1;   // isZoomOutShiftLimit
            if (!zoomStuck) opt += Integer.signum(s - opt);
            if (zoomMovesCorners) grid.x[0]++;
            return 0;
        }
        @Override public int zoomDigital(int s) {
            if (s < -Zoom.MAX_DIGITAL || s > Zoom.MAX_DIGITAL) throw new IllegalArgumentException("setDigitalZoomStep " + s);
            log.add("setDigitalZoomStep(" + s + ")");
            if (s < digMin || s > digMax) return -1;
            if (!zoomStuck) dig += Integer.signum(s - dig);
            return 0;
        }
        @Override public int zoomLimit(int s) {
            if (s < -Zoom.MAX_LIMIT || s > 0) throw new IllegalArgumentException("SetOpticalZoomLimitStep " + s);
            log.add("SetOpticalZoomLimitStep(" + s + ")");
            if (opt != 0 || s < -limCount) return -1;
            if (!zoomStuck) lim += Integer.signum(s - lim);
            return 0;
        }
        @Override public int zoomQuery(int q) {
            if (q != 11 && q != 12 && q != 13 && q != 18) throw new IllegalArgumentException("zoomControl " + q);
            log.add("zoomControl(" + q + "," + (q == 18 ? 1 : 10) + ")");
            return q == 12 ? limCount : q == 18 ? startRead : endRead;
        }
        @Override public boolean kstPrepare(boolean enter, int type) {
            if (type != 1 && type != 2) throw new IllegalArgumentException("setKstPrepare " + type);
            log.add("setKstPrepare(" + enter + "," + type + ")");
            return true;
        }
        @Override public void zoomAutoFocus() { log.add("autoFocus(47)"); }
        @Override public int shiftProMode() { log.add("getShiftProfessionalMode()"); return proMode; }
        @Override public boolean shiftMove(int type) {
            if (type < 1 || type > 5) throw new IllegalArgumentException("setTiltShiftMove " + type);
            log.add("setTiltShiftMove(" + type + ",0.0)");
            if (type == 5 && shiftFailStop) throw new IllegalStateException("vendor down");
            if (type != 5 && shiftFailMove) throw new IllegalStateException("vendor down");
            return true;
        }
        @Override public boolean shiftCompensation() { log.add("setTiltShiftCompensation()"); return true; }
        // the counted fine press (18..21, 20 steps) and the hall aims of the own lens memory restore (9 / 10)
        int hallH = 0, hallV = 0;
        /** The vendor takes an aim (false: answers false and the lens stays). */
        boolean aimTakes = true;
        /** 96 gives no hall values. */
        boolean noHalls = false;
        /** 96 reads that still show the old halls after an aim (the lens on its way), then the aims arrive. */
        int hallLag = 0;
        /**
         * How far each axis runs from one 96 read to the next (0: the aims arrive at once after the lag), and how far short
         * of its aim the lens stops (the vendor ends a run at 10 units, or at the hard end of the travel).
         */
        int hallPace = 0, hallShort = 0;
        private int lagLeft, aimH = Integer.MIN_VALUE, aimV = Integer.MIN_VALUE;

        /** One axis on its way to {@code aim}. */
        private int run(int hall, int aim) {
            if (aim == Integer.MIN_VALUE) return hall;
            int far = aim - hall, left = Math.max(0, Math.abs(far) - hallShort);
            return hall + Integer.signum(far) * (hallPace == 0 ? left : Math.min(hallPace, left));
        }
        @Override public boolean shiftSteps(int type, int steps) {
            if (type < 18 || type > 21 || steps != 20) throw new IllegalArgumentException("setTiltShiftMove " + type + "," + steps);
            log.add("setTiltShiftMove(" + type + "," + (float) steps + ")");
            if (shiftFailMove) throw new IllegalStateException("vendor down");
            return true;
        }
        @Override public boolean shiftAim(int type, int hall) {
            if ((type != 9 && type != 10) || hall < -5000 || hall > 5000) throw new IllegalArgumentException("setTiltShiftMove " + type + "," + hall);
            log.add("setTiltShiftMove(" + type + "," + (float) hall + ")");
            if (!aimTakes) return false;
            if (type == 9) aimH = hall; else aimV = hall;
            lagLeft = hallLag;
            return true;
        }
        @Override public String shiftHalls() {
            log.add("getTiltShiftCurPositionInfo()");
            if (lagLeft > 0) lagLeft--;
            else {
                hallH = run(hallH, aimH);
                hallV = run(hallV, aimV);
                if (hallH == aimH) aimH = Integer.MIN_VALUE;
                if (hallV == aimV) aimV = Integer.MIN_VALUE;
            }
            if (noHalls) return "";
            return "Hor hall " + hallH + ", step 3600; ver hall " + hallV + ", step 850";
        }
        @Override public boolean shiftKstAlgInfo() {
            log.add("setTiltShiftKstAlgInfo()");
            if (failScreenOpen) throw new IllegalStateException("vendor refused");
            return true;
        }
        @Override public void shiftPage(boolean on) {
            log.add("getUitiltShiftSwithStatus(" + on + ")");
            if (failScreenOpen) throw new IllegalStateException("vendor refused");
        }
        String[] shiftAt = {"0,0", "0,0"};
        @Override public String shiftPosition(int o) {
            log.add("getTiltShiftMovePositionPercentage(" + o + ")");
            return shiftAt[o];
        }
        @Override public boolean shiftMoving(int o) {
            log.add("getTiltShiftMoveStatus(" + o + ")");
            return false;
        }
        @Override public boolean pushPullScreenState(int s) {
            if (s != 0 && s != 1) throw new IllegalArgumentException("setPushPullScreenState " + s);
            log.add("setPushPullScreenState(" + s + ")");
            if (failScreenOpen) throw new IllegalStateException("vendor refused");
            return true;
        }
        /** LensOpen: the three lens shift calls of the screen opening (147, 104, 112) throw. */
        boolean failScreenOpen;
    }

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]);
        sequences();
        focusHold();
        stockT12();
        stockT14();
        pictureT14();
        angleWatchT14();
        zoomT20();
        zoomX50Ultra();
        directLens();
        focusPulse();
        lensOpen();
        lensT20();
        argSpecT20();
        irisRange(app);
        halLog();
        constants();
        menu();
        rules();
        stockLight();
        CHECK.done();
    }

    static void sequences() throws Exception {
        Fake f = new Fake();
        Sequences.autoFocus(f);
        ok("auto focus = sendFocusStatus(44) only", f.log.equals(List.of("sendFocusStatus(44)")));
        // one stock autofocus run with its card (RS30 Ultra Max v1.2.27 SystemUI FocusUIV2 + AutoMaticFA): the key's
        // 44, the vendor's card event 333 / 334 / 335, 4 once the card is drawn (the vendor's coarse and fine camera
        // passes wait for it), the vendor's end event 5, then 5 and 3 as the card goes (tester 2026-12-09: without 4
        // the vendor logs "wait ui open time out" and ends without its camera passes)
        f.log.clear();
        Sequences.autoFocus(f);
        Sequences.afCardOpen(f);
        Sequences.afCardClosed(f);
        ok("autofocus run with the card = 44, 4, 5, 3 (stock AutoMaticFA)", f.log.equals(List.of("sendFocusStatus(44)",
                "sendFocusStatus(4)", "sendFocusStatus(5)", "sendFocusStatus(3)")));
        f.log.clear();
        Sequences.autoFocus(f);
        Sequences.afCardOpen(f);
        Sequences.afStop(f);
        Sequences.afCardClosed(f);
        ok("autofocus stopped on the card = 44, 4, 3, 5, 3 (stock newVontrolAf, then hideAutoMaticFaView)",
                f.log.equals(List.of("sendFocusStatus(44)", "sendFocusStatus(4)", "sendFocusStatus(3)", "sendFocusStatus(5)",
                        "sendFocusStatus(3)")));
        boolean refused = false;
        try {
            f.focusCardStatus(44);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        ok("the card sends only 4, 5 and 3", refused);
        // the auto keystone screen's acks (core AkScreen through X50AkHost): one uiAkDisplay per drawn step, in the order
        // of a stock four-marker run (RS30 Ultra Max v1.2.27 SystemUI AK2Window: 106 curtain, 107 board, 109 corners, 113
        // fade, 116 white, 118 done, 114 end) and the 108 fade of the same screen; 110 and 105 are never acked
        f.log.clear();
        for (int t : new int[] {106, 107, 109, 113, 116, 118, 114, 108, 115}) Sequences.akShown(f, t);
        ok("auto keystone acks = uiAkDisplay of each drawn step", f.log.equals(List.of("uiAkDisplay(106)", "uiAkDisplay(107)",
                "uiAkDisplay(109)", "uiAkDisplay(113)", "uiAkDisplay(116)", "uiAkDisplay(118)", "uiAkDisplay(114)",
                "uiAkDisplay(108)", "uiAkDisplay(115)")));
        int akRefused = 0;
        for (int t : new int[] {105, 110, 111, 112, 117, 119, 120, 121, 122, 0}) {
            try {
                Sequences.akShown(f, t);
            } catch (IllegalArgumentException expected) {
                akRefused++;
            }
        }
        ok("uiAkDisplay refuses every type stock never acks", akRefused == 10);
        f.log.clear();
        ok("auto keystone = autoKst() only (stock KeyStoneManager.autoKeystone: no focus call before or after), its byte "
                + "returned", Sequences.autoKeystone(f) == 1 && f.log.equals(List.of("autoKst()")));
        f.kst = 0;
        f.log.clear();
        ok("auto keystone byte 0 returned as is", Sequences.autoKeystone(f) == 0 && f.log.equals(List.of("autoKst()")));
        f.log.clear();
        f.mode = 0;
        ok("reset without switch back", !Sequences.keystoneReset(f)
                && f.log.equals(List.of("correctKeystoneReset(0)", "getCurrentKeystoneMode()", "correctKeystone(50)",
                        "zoomControl(5,10)", "setTiltShiftMove(13,0.0)")));
        f.log.clear();
        f.mode = 6;
        ok("reset with switch back after mode 6", Sequences.keystoneReset(f) && f.log.equals(List.of(
                "correctKeystoneReset(0)", "getCurrentKeystoneMode()", "switchKeystoneMode(0,0)", "correctKeystone(50)",
                "zoomControl(5,10)", "setTiltShiftMove(13,0.0)")));
        // t20: the chip half alone (corner screen reset key, top speed): no 11 / 63 / 88
        f.log.clear();
        f.mode = 0;
        ok("chip reset alone", !Sequences.iChipReset(f)
                && f.log.equals(List.of("correctKeystoneReset(0)", "getCurrentKeystoneMode()")));
        f.log.clear();
        f.mode = 6;
        ok("chip reset alone after mode 6", Sequences.iChipReset(f) && f.log.equals(List.of(
                "correctKeystoneReset(0)", "getCurrentKeystoneMode()", "switchKeystoneMode(0,0)")));
        f.log.clear();
        f.mode = 0;
        Sequences.cornerReset(f);
        ok("corner reset key = chip reset only (stock KeyStoneWind 82)", f.log.equals(List.of(
                "correctKeystoneReset(0)", "getCurrentKeystoneMode()")));
        // t20: the light source level (stock brightness_adjustment_progress 1..10, boost 11)
        f.log.clear();
        f.light = 7;
        f.lensDisp = 0;
        ok("light read 7", Sequences.lightRead(f, true) == 7 && f.log.equals(List.of("getLensDispMode()", "getDlpLumensLevel()")));
        f.log.clear();
        f.lensDisp = 1;
        ok("light read boost = 11, 7 not read", Sequences.lightRead(f, true) == 11 && f.log.equals(List.of("getLensDispMode()")));
        f.log.clear();
        ok("light read on a model without the Boost (RS30): 152 never read, the level from 7",
                Sequences.lightRead(f, false) == 7 && f.log.equals(List.of("getDlpLumensLevel()")));
        f.lensDisp = 0;
        for (int bad : new int[] {0, 11, -1, 255}) {
            f.light = bad;
            ok("light read " + bad + " = unknown", Sequences.lightRead(f, true) == -1 && Sequences.lightRead(f, false) == -1);
        }
        ok("light next", Sequences.lightNext(5, 1) == 6 && Sequences.lightNext(5, -1) == 4
                && Sequences.lightNext(10, 1) == 10 && Sequences.lightNext(1, -1) == 1
                && Sequences.lightNext(11, -1) == 11 && Sequences.lightNext(11, 1) == 11
                && Sequences.lightNext(-1, 1) == -1 && Sequences.lightNext(0, 1) == 0);
        ok("light send delay = stock 200 ms", Sequences.LIGHT_SEND_DELAY_MS == 200);
        f.log.clear();
        f.light = 4;
        ok("light send 5", Sequences.lightSend(f, 5, true) == 5 && f.log.equals(List.of("getLensDispMode()",
                "setDlpLumensLevel(5)", "getLensDispMode()", "getDlpLumensLevel()")));
        f.log.clear();
        f.lensDisp = 1;
        ok("light send refused while boost", Sequences.lightSend(f, 6, true) == 11 && f.log.equals(List.of("getLensDispMode()")));
        f.log.clear();
        f.light = 4;
        ok("light send without the Boost (RS30): no 152, 6(5), read back from 7", Sequences.lightSend(f, 5, false) == 5
                && f.log.equals(List.of("setDlpLumensLevel(5)", "getDlpLumensLevel()")));
        f.lensDisp = 0;
        for (int bad : new int[] {0, 11, -1}) {
            for (boolean boost : new boolean[] {true, false}) {
                f.log.clear();
                Sequences.lightSend(f, bad, boost);
                ok("light send " + bad + " sends nothing (boost " + boost + ")", f.log.stream().noneMatch(x -> x.startsWith("setDlpLumensLevel")));
            }
        }
        // rs30-menu: without the Boost step (RS30 support_brightness_boost 0) stock never reads 152
        f.log.clear();
        f.light = 6;
        f.lensDisp = 1;
        ok("no Boost step: light read = 7 only, 152 never read", Sequences.lightRead(f, false) == 6
                && f.log.equals(List.of("getDlpLumensLevel()")));
        f.log.clear();
        ok("no Boost step: light send 3 = 6(3), read back, 152 never read", Sequences.lightSend(f, 3, false) == 3
                && f.log.equals(List.of("setDlpLumensLevel(3)", "getDlpLumensLevel()")));
        f.lensDisp = 0;
        ok("the Boost step: the X50 yes, the RS30 no (StockLight)", StockLight.X50.boost
                && !StockLight.RS30_IRIS.boost && !StockLight.RS30_SINGLE_IRIS.boost);
        // x50-picture-stock: the stock Boost switch (BrightnessCell.startBoostMode / exitBoostMode, version 2): 151, the
        // 200 ms job delay, 6 with 11 / 10, then 152 read back; 11 never without a 151(1) right before it
        f.log.clear();
        f.light = 10;
        Sequences.Pause logged = ms -> f.log.add("pause " + ms);
        ok("Boost on = 151(1), 200 ms, 6(11), 152 read back", Sequences.boostSet(f, true, logged)
                && f.log.equals(List.of("setLensDispMode(1)", "pause 200", "setDlpLumensLevel(11)", "getLensDispMode()")));
        f.log.clear();
        ok("Boost off = 151(0), 200 ms, 6(10), 152 read back", !Sequences.boostSet(f, false, logged)
                && f.log.equals(List.of("setLensDispMode(0)", "pause 200", "setDlpLumensLevel(10)", "getLensDispMode()"))
                && f.light == 10 && f.lensDisp == 0);
        f.log.clear();
        f.lensDispTakes = false;
        ok("Boost on, the vendor keeps the mode: the read back says off", !Sequences.boostSet(f, true, logged)
                && f.log.equals(List.of("setLensDispMode(1)", "pause 200", "setDlpLumensLevel(11)", "getLensDispMode()")));
        f.lensDispTakes = true;
        f.lensDisp = 0;
        f.light = 7;
        boolean threw = false;
        try { f.lightLevelSet(11); } catch (IllegalArgumentException e) { threw = true; }
        ok("the fake holds 11 to the Boost order (no 151(1) right before it: refused)", threw);
        // the dynamic black level tuning (VibrantCorrectDialog): the vendor double * 2000 = the step -40..40
        f.log.clear();
        f.tuning = -0.006;
        ok("tuning read = getVibrantHDRXCoeff * 2000, rounded", Integer.valueOf(-12).equals(Sequences.blackTuningRead(f))
                && f.log.equals(List.of("getVibrantHDRXCoeff()")));
        f.tuning = 0.006999;
        ok("tuning read rounds to the nearest step (13.998 = 14)", Integer.valueOf(14).equals(Sequences.blackTuningRead(f)));
        f.tuning = -0.020249;
        ok("tuning read: half a step past the end still the end (-40.498 = -40)", Integer.valueOf(-40).equals(Sequences.blackTuningRead(f)));
        for (double odd : new double[] {0.03, -0.0203, Double.NaN, Double.POSITIVE_INFINITY}) {
            f.tuning = odd;
            ok("tuning read " + odd + " outside the slider: no value invented", Sequences.blackTuningRead(f) == null);
        }
        f.tuning = 0;
        for (int step : new int[] {-40, -1, 0, 7, 40}) {
            f.log.clear();
            ok("tuning step " + step + " = 193(step / 2000), read back", Integer.valueOf(step).equals(Sequences.blackTuningSend(f, step))
                    && f.log.equals(List.of("setVibrantHDRXCoeff(" + (step / 2000.0) + ")", "getVibrantHDRXCoeff()")));
        }
        for (int bad : new int[] {-41, 41, Integer.MIN_VALUE}) {
            f.log.clear();
            Sequences.blackTuningSend(f, bad);
            ok("tuning step " + bad + " sends nothing", f.log.equals(List.of("getVibrantHDRXCoeff()")));
        }
        f.tuning = 0;
        ok("light texts", "7".equals(Menu.lightText(7)) && "light_boost".equals(Menu.lightText(11))
                && Menu.lightText(0) == null && Menu.lightText(-1) == null && Menu.lightText(12) == null);
        for (int m : new int[] {1, 5, 7, -1}) {
            f.log.clear();
            f.mode = m;
            ok("no switch back after mode " + m, !Sequences.keystoneReset(f) && !f.log.contains("switchKeystoneMode(0,0)"));
        }
        f.log.clear();
        ok("toggle reads back", Sequences.toggle(f, HalToggle.OBSTACLE, true)
                && f.log.equals(List.of("set OBSTACLE true", "get OBSTACLE")));
        f.log.clear();
        Sequences.toggle(f, HalToggle.SMART_AF, true);
        ok("smart AF = setPowerOnAFUseDistance then setAngTriggerAF (stock FocusRepository)", f.log.equals(List.of(
                "set SMART_AF true", "setAngTriggerAF(true)", "get SMART_AF")));
        f.log.clear();
        Sequences.toggle(f, HalToggle.SMART_AF, false);
        ok("smart AF off = both off", f.log.equals(List.of("set SMART_AF false", "setAngTriggerAF(false)", "get SMART_AF")));
        // t17 (X50_T16_PARITY B2): the X50 tree focus_tab has only smart AF; the AF-when-moved call goes with it alone
        for (HalToggle t : HalToggle.values()) {
            if (t == HalToggle.SMART_AF) continue;
            f.log.clear();
            Sequences.toggle(f, t, true);
            ok("toggle " + t + " never sends setAngTriggerAF", !f.log.contains("setAngTriggerAF(true)"));
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        for (HalToggle t : HalToggle.values()) names.add(t.name());
        ok("t17: no power-on AF or separate AF-when-moved switch (X50 tree)", names.equals(java.util.Set.of(
                "SMART_AF", "MOVE_AK", "POWER_ON_AK", "OBSTACLE", "SCREEN_ALIGN", "POWER_ON_AC")));
    }

    /** The focus motor as Focuser drives it. */
    static HeldMotor focusMotor(Fake f) {
        return new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int way) throws Exception { f.manualFocus(way); }

            @Override public void stop() throws Exception { f.manualFocus(Hal.FOCUS_STOP); }
        }, GeometryOwed.memory().mark("focus"), HeldMotor.Written.AFTER_THE_START);
    }

    /** The stock remote overlay's lens moves (SystemUI FocusAdjust): 17 at open, 1 / 0 at DOWN, 2 at UP. */
    static void focusHold() throws Exception {
        Fake f = new Fake();
        HeldMotor h = focusMotor(f);
        f.manualFocus(Hal.FOCUS_ENTER);
        f.log.clear();
        h.press(Hal.FOCUS_NEAR);
        ok("LEFT held = manualFocus(1), moving", f.log.equals(List.of("manualFocus(1)")) && h.moving());
        h.press(Hal.FOCUS_NEAR);
        ok("the same direction again sends nothing (the motor already runs)", f.log.equals(List.of("manualFocus(1)")));
        ok("UP = manualFocus(2), stopped", h.stop() && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")) && !h.moving());
        ok("a stop with nothing moving sends nothing (a 2 would end a running auto focus)", !h.stop()
                && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")));
        f.log.clear();
        h.press(Hal.FOCUS_FAR);
        h.press(Hal.FOCUS_NEAR);
        h.stop();
        ok("RIGHT = 0; the other direction while moving is sent at once (stock), then 2",
                f.log.equals(List.of("manualFocus(0)", "manualFocus(1)", "manualFocus(2)")));
        // a stop that fails stays pending; the next stop sends 2 again
        f.log.clear();
        h.press(Hal.FOCUS_FAR);
        f.failing.add(2);
        boolean threw = false;
        try {
            h.stop();
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("a failed stop keeps the move pending", threw && h.moving());
        f.failing.clear();
        ok("the retry sends 2 again and clears it", h.stop() && !h.moving()
                && f.log.equals(List.of("manualFocus(0)", "manualFocus(2)", "manualFocus(2)")));
        // a move call that fails half way still gets its stop
        f.log.clear();
        f.failing.add(1);
        threw = false;
        try {
            h.press(Hal.FOCUS_NEAR);
        } catch (IllegalStateException e) {
            threw = true;
        }
        f.failing.clear();
        ok("a failed move call is still stopped", threw && h.moving() && h.stop()
                && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")));
    }

    /** The t12 stock sequences: eye switch / mode, projection, four corners, picture, sound. */
    static void stockT12() throws Exception {
        Fake f = new Fake();
        Map<String, String> props = new HashMap<>();
        List<String> order = f.log;
        Sequences.Props p = (k, v) -> { props.put(k, v); order.add("setProp(" + k + "," + v + ")"); };
        ok("eye off = 61(false), persist prop false, 127, 62 (stock MoreRepository.setHumandetect), the read published for the installer",
                !Sequences.eyeSet(f, p, false) && f.log.equals(List.of("setHumanDetectOnOff(false)",
                        "setProp(persist.sys.humandetect.enable,false)", "getHumanDetectMode()", "getHumanDetectOnOff()",
                        "setProp(sys.lumen.eye,0)")));
        f.log.clear();
        ok("eye on = 61(true) then the prop true", Sequences.eyeSet(f, p, true)
                && f.log.get(0).equals("setHumanDetectOnOff(true)") && "true".equals(props.get(Sequences.EYE_PROP)));
        Map<String, String> pub = new HashMap<>();
        Sequences.Props refusing = (k, v) -> { if (Sequences.EYE_STATE_PROP.equals(k)) throw new IllegalStateException("denied"); pub.put(k, v); };
        f.eye = true;
        ok("a refused installer copy never fails the switch read", Sequences.eyeSwitch(f, refusing) && pub.isEmpty());
        ok("installer copy name", "sys.lumen.eye".equals(Sequences.EYE_STATE_PROP));
        f.log.clear();
        // the eye switch dialog (t13 live trap): nothing before the answer, off only on an explicit "turn off"
        ok("was on: confirm = off", Boolean.FALSE.equals(Menu.eyeAfter(true, ConfirmAnswer.CONFIRM)));
        for (ConfirmAnswer a : new ConfirmAnswer[] {ConfirmAnswer.CANCEL, ConfirmAnswer.BACK, ConfirmAnswer.DISMISS}) {
            ok("was on: " + a + " sends nothing (protection never left on)", Menu.eyeAfter(true, a) == null);
            ok("was off: " + a + " = off again as stock", Boolean.FALSE.equals(Menu.eyeAfter(false, a)));
        }
        ok("was off: confirm = on", Boolean.TRUE.equals(Menu.eyeAfter(false, ConfirmAnswer.CONFIRM)));
        // the boot sync: persist.sys.humandetect.enable follows 62 (each system's /data has its own copy)
        ok("prop fix: stale false with 62 on -> true", "true".equals(Sequences.eyePropFix(true, "false")));
        ok("prop fix: absent with 62 on -> true", "true".equals(Sequences.eyePropFix(true, "")));
        ok("prop fix: true with 62 off -> false", "false".equals(Sequences.eyePropFix(false, "true")));
        ok("prop fix: already equal or 62 unknown -> nothing", Sequences.eyePropFix(true, "true") == null
                && Sequences.eyePropFix(false, "false") == null && Sequences.eyePropFix(null, "false") == null
                && Sequences.eyePropFix(true, " true ") == null);
        f.log.clear();
        props.clear();
        f.eye = true;
        ok("boot follow: 62 on, prop false -> 62 read, prop true, no 61 / 126",
                Sequences.eyePropFollow(f, p, "false") && f.log.equals(List.of("getHumanDetectOnOff()",
                        "setProp(sys.lumen.eye,1)", "setProp(persist.sys.humandetect.enable,true)")));
        f.log.clear();
        ok("boot follow: prop already right -> 62 read only (and published)", Sequences.eyePropFollow(f, p, "true")
                && f.log.equals(List.of("getHumanDetectOnOff()", "setProp(sys.lumen.eye,1)")));
        f.log.clear();
        f.eye = false;
        ok("boot follow: 62 off, prop true -> prop false, never 61", !Sequences.eyePropFollow(f, p, "true")
                && f.log.equals(List.of("getHumanDetectOnOff()", "setProp(sys.lumen.eye,0)",
                        "setProp(persist.sys.humandetect.enable,false)")));
        f.eye = true;
        f.log.clear();
        ok("eye mode = 126(m), read back 127", Sequences.eyeMode(f, 1) == 1
                && f.log.equals(List.of("setHumanDetectMode(1)", "getHumanDetectMode()")));
        boolean refused = false;
        try {
            Sequences.eyeMode(f, 2);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        ok("eye mode 2 refused", refused);
        // projection (put mode 0 front desk, 1 front ceiling, 2 rear desk, 3 rear ceiling)
        int[][] v5 = {{0, 0, 1}, {1, 0, 1}, {2, 2, 3}, {3, 2, 3}};
        for (int[] c : v5) {
            f.log.clear();
            f.put = c[0];
            int desk = Sequences.placement(f, false);
            ok("V5 desk from " + c[0] + " -> " + c[1] + " (read, setAutoReverse(false), set, read)", desk == c[1]
                    && f.log.equals(List.of("getProjectorPutMode()", "setAutoReverse(false)", "setProjectorPutMode(" + c[1] + ")",
                    "getProjectorPutMode()")));
            f.put = c[0];
            ok("V5 ceiling from " + c[0] + " -> " + c[2], Sequences.placement(f, true) == c[2]);
        }
        f.log.clear();
        f.put = 0;
        ok("ceiling from the desk needs the stock confirm", Sequences.ceilingNeedsConfirm(0) && Sequences.ceilingNeedsConfirm(2)
                && !Sequences.ceilingNeedsConfirm(1) && !Sequences.ceilingNeedsConfirm(3));
        ok("confirmed ceiling = V5(11) then setPushPullScreenOnOff(false), no setAccTriggerAK",
                Sequences.ceilingConfirmed(f) == 1 && f.log.get(f.log.size() - 1).equals("setPushPullScreenOnOff(false)")
                        && !f.log.contains("set MOVE_AK false"));
        int[][] rear = {{0, 1, 2}, {0, 0, 0}, {2, 1, 2}, {2, 0, 0}, {1, 1, 3}, {1, 0, 1}, {3, 1, 3}, {3, 0, 1}};
        for (int[] c : rear) {
            f.log.clear();
            f.put = c[0];
            ok("rear(" + (c[1] == 1) + ") from " + c[0] + " -> " + c[2], Sequences.rear(f, c[1] == 1) == c[2]
                    && f.log.equals(List.of("getProjectorPutMode()", "setProjectorPutMode(" + c[2] + ")", "getProjectorPutMode()")));
        }
        // t18: the projection Auto radio, stock ProjectionViewModel / ProjectionRepository
        ok("OK on the Auto radio flips its check (ChoiceCell): off -> on, on -> off", Sequences.autoTurnTarget(false)
                && !Sequences.autoTurnTarget(true));
        List<Long> autoPauses = new ArrayList<>();
        Sequences.Pause autoRec = autoPauses::add;
        f.log.clear();
        f.auto = false;
        f.put = 2;
        ok("Auto on = setAutoReverse(true) only (no put mode), 9 read back", Sequences.autoTurn(f, true, autoRec)
                && f.log.equals(List.of("setAutoReverse(true)", "getAutoReverse()")) && f.put == 2 && autoPauses.isEmpty());
        f.log.clear();
        ok("Auto off (OK on a checked Auto) = setAutoReverse(false) only, 9 read back", !Sequences.autoTurn(f, false, autoRec)
                && f.log.equals(List.of("setAutoReverse(false)", "getAutoReverse()")) && f.put == 2);
        f.log.clear();
        f.auto = false;
        f.autoLag = 2;
        ok("a stale 9 after the set is read again (pause between reads) until it reports the target",
                Sequences.autoTurn(f, true, autoRec) && autoPauses.size() == 2
                && f.log.stream().filter(s -> s.equals("getAutoReverse()")).count() == 3
                && autoPauses.stream().allMatch(ms -> ms == Sequences.AUTO_READ_GAP_MS));
        f.log.clear();
        autoPauses.clear();
        f.auto = false;
        f.autoLag = 0;
        f.autoTakes = false;
        ok("a refused Auto: read AUTO_READ_TRIES times, the vendor's value returned", !Sequences.autoTurn(f, true, autoRec)
                && f.log.stream().filter(s -> s.equals("getAutoReverse()")).count() == Sequences.AUTO_READ_TRIES
                && autoPauses.size() == Sequences.AUTO_READ_TRIES - 1);
        f.autoTakes = true;
        ok("Auto read back for at most about a second", Sequences.AUTO_READ_TRIES * Sequences.AUTO_READ_GAP_MS <= 1200
                && Sequences.AUTO_READ_TRIES >= 4);
        for (int pm = 0; pm <= 3; pm++) {
            f.log.clear();
            f.auto = true;
            f.put = pm;
            int d = Sequences.placement(f, false);
            ok("leaving Auto by desk from put " + pm + ": 3, setAutoReverse(false), 2, 3 (stock V5(10))", !f.auto
                    && f.log.equals(List.of("getProjectorPutMode()", "setAutoReverse(false)", "setProjectorPutMode(" + d + ")",
                    "getProjectorPutMode()")));
            f.log.clear();
            f.auto = true;
            f.put = pm;
            int c = Sequences.placement(f, true);
            ok("leaving Auto by ceiling from put " + pm + ": setAutoReverse(false) then put mode " + c, !f.auto && Placement.isCeiling(c)
                    && f.log.indexOf("setAutoReverse(false)") >= 0
                    && f.log.indexOf("setAutoReverse(false)") < f.log.indexOf("setProjectorPutMode(" + c + ")"));
            ok("ceiling under Auto: the confirm rule reads the put mode only (" + pm + ")",
                    Sequences.ceilingNeedsConfirm(pm) == !Placement.isCeiling(pm));
        }
        // MD 8 true only from the Auto choice: every other sequence of this app, run against the fake, never sends it
        f.log.clear();
        f.auto = false;
        f.put = 0;
        Sequences.placement(f, false);
        Sequences.placement(f, true);
        Sequences.ceilingConfirmed(f);
        Sequences.rear(f, true);
        Sequences.rear(f, false);
        Sequences.keystoneReset(f);
        for (HalToggle t : HalToggle.values()) {
            Sequences.toggle(f, t, true);
            Sequences.toggle(f, t, false);
        }
        Sequences.autoTurn(f, false, autoRec);
        ok("setAutoReverse(true) never sent outside the Auto choice", !f.log.contains("setAutoReverse(true)") && !f.auto);
        ok("placement texts: Auto / desk / ceiling, unreadable = not available", Menu.placementKey(true, 1).equals("put_auto")
                && Menu.placementKey(true, 0).equals("put_auto") && Menu.placementKey(false, 0).equals("put_desk")
                && Menu.placementKey(false, 2).equals("put_desk") && Menu.placementKey(false, 3).equals("put_ceiling")
                && Menu.placementKey((Boolean) null, 0).equals("unavailable") && Menu.placementKey(false, 9).equals("unavailable"));
        ok("placement row: OK / RIGHT open the radio list, LEFT nothing (no blind stepping into the ceiling dialog)",
                MenuRow.PLACEMENT.kind == RowKind.LIST && Menu.act(MenuRow.PLACEMENT, MenuKey.OK) == MenuAct.PICK
                && Menu.act(MenuRow.PLACEMENT, MenuKey.RIGHT) == MenuAct.PICK && Menu.act(MenuRow.PLACEMENT, MenuKey.LEFT) == null);
        f.log.clear();
        f.auto = false;
        f.put = 0;
        // four corners
        f.log.clear();
        f.grid = new Keystone.Grid(0);
        f.grid.x[0] = 100;
        f.grid.y[0] = 100;
        f.grid.x[10] = 1000;
        KeystoneStep st = KeystoneStep.stock();
        ok("corner move = probe (16, 64) then 16, 15, 64", Sequences.cornerMove(f, 0, Way.RIGHT, st.x(), st.y()) == CornerResult.MOVED
                && f.log.equals(List.of("getCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate",
                "getCorrectKeystoneFullPiont(0)", "setCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate")));
        ok("right = +6 on x of [0][0], nothing else", f.grid.x[0] == 106 && f.grid.y[0] == 100 && f.grid.x[10] == 1000);
        Sequences.cornerMove(f, 0, Way.UP, st.x(), st.y());
        ok("up = -3.375 rounded on y", f.grid.y[0] == 97);
        Sequences.cornerMove(f, 0, Way.DOWN, st.x(), st.y());
        ok("down = +3.375 rounded on y", f.grid.y[0] == 100);
        Sequences.cornerMove(f, 2, Way.LEFT, st.x(), st.y());
        ok("corner 2 = grid [1][1] (index 10)", f.grid.x[10] == 994);
        ok("corner order 0, 1, 10, 9 (stock focus points)", java.util.Arrays.equals(Keystone.CORNER, new int[] {0, 1, 10, 9}));
        f.log.clear();
        f.checkOk = false;
        ok("limit: no apply", Sequences.cornerMove(f, 1, Way.LEFT, st.x(), st.y()) == CornerResult.LIMIT
                && !f.log.contains("setCorrectKeystoneFullPiont(0)"));
        f.checkOk = true;
        refused = false;
        try {
            Keystone.move(new Keystone.Grid(1), 0, Way.UP, st.x(), st.y());
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        ok("only the four-point grid (kstMode 0)", refused);
        ok("next corner wraps", Keystone.next(3) == 0 && Keystone.next(0) == 1);
        cornerPixelSteps(f);
        // picture
        f.log.clear();
        f.pic.put(PictureItem.BRIGHTNESS, 100);
        ok("picture at 100: no set past the range", Sequences.pictureStep(f, PictureItem.BRIGHTNESS, 1) == 100
                && f.log.equals(List.of("getBRIGHTNESS", "getBRIGHTNESS")));
        f.log.clear();
        ok("picture step = get, set(0, v - 1), get", Sequences.pictureStep(f, PictureItem.CONTRAST, -1) == 49
                && f.log.equals(List.of("getCONTRAST", "setCONTRAST(0,49)", "getCONTRAST")));
        // sound (t17, X50_T16_PARITY B1): the X50 tree sound_effect list in its order, AI 3 first
        ok("sound modes = X50 tree sound_effect: AI 3, music 2, movie 1, karaoke 4, sports 12, standard 20",
                java.util.Arrays.equals(Sequences.SOUND_MODES, new int[] {3, 2, 1, 4, 12, 20}));
        for (int m : new int[] {5, 21, 22, 0, 6, 99, -1}) {
            ok("sound " + m + " is not an X50 mode (never sent)", !Sequences.isStockSoundMode(m));
        }
        f.log.clear();
        f.sound = 20;
        ok("sound next of standard = AI (3), read back", Sequences.soundStep(f, 1) == 3
                && f.log.equals(List.of("getSoundeffect()", "setSoundeffect(3)", "getSoundeffect()")));
        f.sound = 3;
        ok("sound previous of AI = standard (20)", Sequences.soundStep(f, -1) == 20);
        f.sound = 1;
        ok("sound next of movie = karaoke (4)", Sequences.soundStep(f, 1) == 4);
        // a whole walk both ways from every value the vendor may report, also the non-X50 ones older builds wrote
        java.util.List<Integer> walk = new java.util.ArrayList<>();
        f.sound = 3;
        for (int i = 0; i < 6; i++) walk.add(Sequences.soundStep(f, 1));
        ok("a walk right visits the X50 list in tree order", walk.equals(List.of(2, 1, 4, 12, 20, 3)));
        for (int start : new int[] {3, 2, 1, 4, 12, 20, 5, 21, 22, 0, 99}) {
            for (int dir : new int[] {1, -1}) {
                f.sound = start;
                f.log.clear();
                int got = Sequences.soundStep(f, dir);
                boolean only = true;
                for (String l : f.log) if (l.startsWith("setSoundeffect(")) only &= Sequences.isStockSoundMode(
                        Integer.parseInt(l.substring(15, l.length() - 1)));
                ok("sound step " + dir + " from " + start + " sends an X50 mode only", only && Sequences.isStockSoundMode(got));
            }
        }
        f.sound = 22;
        ok("from a non-X50 mode (game 22): next = the first (AI 3)", Sequences.soundStep(f, 1) == 3);
        f.sound = 5;
        ok("from a non-X50 mode (news 5): previous = the last (standard 20)", Sequences.soundStep(f, -1) == 20);
        ok("sound names: AI for 3, karaoke for 4, non-X50 values only named", "sound_ai".equals(Menu.soundKey(3))
                && "sound_karaoke".equals(Menu.soundKey(4)) && "sound_game".equals(Menu.soundKey(22))
                && "unavailable".equals(Menu.soundKey(99)));
        for (int m : Sequences.SOUND_MODES) ok("X50 sound mode " + m + " has a name", !"unavailable".equals(Menu.soundKey(m)));
    }

    /** t14: the stock corner reset key and the read-only level angles. */
    static void stockT14() throws Exception {
        Fake f = new Fake();
        f.mode = 0;
        ok("corner reset = setIChipReset: 38(0), 84, nothing else", !Sequences.cornerReset(f)
                && f.log.equals(List.of("correctKeystoneReset(0)", "getCurrentKeystoneMode()")));
        f.log.clear();
        f.mode = Hal.KEYSTONE_MODE_SWITCH_BACK;
        ok("corner reset after mode 6 switches back (85(0,0))", Sequences.cornerReset(f) && f.log.equals(List.of(
                "correctKeystoneReset(0)", "getCurrentKeystoneMode()", "switchKeystoneMode(0,0)")));
        f.log.clear();
        f.grid = new Keystone.Grid(0);
        f.grid.x[0] = 120;
        Sequences.cornerReset(f);
        ok("corner reset never writes the corners itself (no 15 / 64)", f.grid.x[0] == 120
                && !f.log.contains("setCorrectKeystoneFullPiont(0)") && !f.log.contains("checkTrapezoidCoordinate"));
        ok("reset key: MENU (82) released only", Menu.cornerResetKey(82, 1) && !Menu.cornerResetKey(82, 0)
                && !Menu.cornerResetKey(176, 1) && !Menu.cornerResetKey(23, 1) && !Menu.cornerResetKey(257, 1));
        // level angles
        f.log.clear();
        f.attitude = new float[] {359.5f, 2.25f};
        float[] a = Sequences.levelAngles(f);
        ok("angles: one read of 25 only", f.log.equals(List.of("getMotionAttitude()")));
        ok("angles: roll above 180 shown as negative (stock -360)", a != null && a[0] == -0.5f && a[1] == 2.25f);
        f.attitude = new float[] {180f, 181f};
        a = Sequences.levelAngles(f);
        ok("angles: 180 stays, 181 is -179", a[0] == 180f && a[1] == -179f);
        f.attitude = null;
        ok("angles: vendor false = no reading", Sequences.levelAngles(f) == null);
        ok("angle text: one decimal and a degree sign", "-0.5°".equals(Menu.angleText(-0.5f))
                && "3.1°".equals(Menu.angleText(3.14159f)) && "0.0°".equals(Menu.angleText(0f)));
        ok("angles re-read every 500 ms like the stock dialog", Menu.ANGLE_REFRESH_MS == 500);
    }

    /** t14 picture page (stock analysis): picture mode list, dynamic black, dynamic contrast. */
    static void pictureT14() throws Exception {
        ok("X50 tree picture modes in stock order", java.util.Arrays.equals(Sequences.PICTURE_MODES,
                new int[] {10, 9, 24, 2, 27, 38, 39, 29, 25}));
        for (int m : new int[] {5, 26, 0, 1, 7, 4, 3, 6, -1, 30, 31, 40}) {
            ok("not offered: " + m, !ModelMenu.X50.offered(m));
        }
        ok("RS30 tree picture modes in stock order (IMAX Enhanced 2, movice_v3 1, light_athena3 40, performance 5 last)",
                java.util.Arrays.equals(Sequences.RS30_PICTURE_MODES, new int[] {10, 9, 2, 1, 29, 40, 5})
                && java.util.Arrays.equals(ModelMenu.RS30.pictureModes(), Sequences.RS30_PICTURE_MODES)
                && java.util.Arrays.equals(ModelMenu.X50.pictureModes(), Sequences.PICTURE_MODES));
        for (int m : new int[] {26, 24, 27, 38, 39, 25, 7, 0, -1}) {
            ok("RS30 not offered: " + m, !ModelMenu.RS30.offered(m));
        }
        ok("the boot model picks the table: G0155 the RS30, every other model the X50", ModelMenu.of("G0155") == ModelMenu.RS30
                && ModelMenu.of(" G0155 ") == ModelMenu.RS30 && ModelMenu.of("G0111") == ModelMenu.X50
                && ModelMenu.of("G0100") == ModelMenu.X50 && ModelMenu.of("g0155") == ModelMenu.X50 && ModelMenu.of(null) == ModelMenu.X50
                && ModelMenu.of("") == ModelMenu.X50);
        // the eye switch or its modes is the model's menu layer (eye options), not the model table: the x50 line has the
        // modes, every RS30 and MIRA the switch (G0171 live a user report: the RS30 3.5 detector runs no follow mode)
        ok("eye modes from the menu layers: the X50 and TITAN models, a switch on every RS30 (no follow on its detector)",
                X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0111")) && X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0100"))
                && X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("H0063")) && !X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0155"))
                && !X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0171")) && !X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0170"))
                && !X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0115")) && !X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("G0125"))
                && !X50MenuTokens.eyeModes(null) && !X50MenuTokens.eyeModes(java.util.List.of("off", "on"))
                && X50MenuTokens.eyeModes(java.util.List.of("off", "rest")) && X50MenuTokens.eyeModes(java.util.List.of("off", "follow")));
        // TITAN Noir Pro H0062: its own tree (dianahypro), the X50 eye page
        ok("TITAN tree picture modes in stock order (standard_hw 35, movie_oversea_xw 29, sport, Filmmaker, IMAX Enhanced 2, ISF day / night, performance)",
                java.util.Arrays.equals(Sequences.TITAN_PICTURE_MODES, new int[] {35, 29, 9, 27, 2, 38, 39, 5})
                && java.util.Arrays.equals(ModelMenu.TITAN.pictureModes(), Sequences.TITAN_PICTURE_MODES));
        for (int m : new int[] {10, 24, 25, 26, 1, 0, 40, -1}) {
            ok("TITAN not offered: " + m, !ModelMenu.TITAN.offered(m));
        }
        ok("H0061, H0062 and H0063 pick the TITAN table, their codenames or another code do not", ModelMenu.of("H0062") == ModelMenu.TITAN
                && ModelMenu.of(" H0062 ") == ModelMenu.TITAN && ModelMenu.of("h0062") == ModelMenu.X50
                && ModelMenu.of("H0063") == ModelMenu.TITAN && ModelMenu.of("h0063") == ModelMenu.X50
                && ModelMenu.of("H0061") == ModelMenu.TITAN && ModelMenu.of("h0061") == ModelMenu.X50
                && ModelMenu.of("H0060") == ModelMenu.X50 && ModelMenu.of("H0064") == ModelMenu.X50);
        ok("TITAN performance is the stock id 5 behind the warning", ModelMenu.TITAN.pictureId("performance") == Sequences.PERFORMANCE_MODE
                && "pm_performance_desc".equals(Mt9681Features.question(org.lumen.menu.FeatureId.PICTURE_MODE, "performance", null, null, 29).message));
        ok("one vendor id, the model's own name: 29 is movie on the TITAN, colour accuracy on the X50",
                "movie".equals(ModelMenu.TITAN.pictureToken(29)) && "color_accuracy".equals(ModelMenu.X50.pictureToken(29))
                && "standard".equals(ModelMenu.TITAN.pictureToken(35)) && ModelMenu.X50.pictureToken(35) == null
                && ModelMenu.TITAN.pictureId("ai") == -1 && ModelMenu.TITAN.pictureId("office") == -1);
        ok("TITAN eye protection has the X50 modes (more_eye_state)", X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("H0061"))
                && X50MenuTokens.eyeModes(Mt9681FeaturesTest.eyeOptions("H0062")));
        Fake f = new Fake();
        List<Long> pauses = new ArrayList<>();
        Sequences.Pause rec = pauses::add;
        f.picMode = 10;
        ok("pick: 34 read, 33(0, id), 34 read back", Sequences.pictureModeChoose(f, ModelMenu.X50, 9, rec) == 9
                && f.log.equals(List.of("getPictureMode(0)", "setPictureMode(0,9)", "aiPq(9)", "getPictureMode(0)")) && pauses.isEmpty());
        f.log.clear();
        ok("pick AI (10, the factory default) back from sport", Sequences.pictureModeChoose(f, ModelMenu.X50, 10, rec) == 10
                && f.log.contains("setPictureMode(0,10)"));
        ok("AI: the AI picture quality gets the app's own write right after 33, before the read back (AI scene 16)",
                f.log.indexOf("aiPq(10)") == f.log.indexOf("setPictureMode(0,10)") + 1 && f.log.indexOf("aiPq(10)") > 0
                && f.log.lastIndexOf("aiPq(10)") == f.log.indexOf("aiPq(10)"));
        f.log.clear();
        f.menu = ModelMenu.RS30;
        f.log.clear();
        ok("RS30 pick movie: 33(0, 1)", Sequences.pictureModeChoose(f, ModelMenu.RS30, 1, rec) == 1 && f.log.contains("setPictureMode(0,1)"));
        f.log.clear();
        ok("RS30 pick bright: 33(0, 40)", Sequences.pictureModeChoose(f, ModelMenu.RS30, 40, rec) == 40 && f.log.contains("setPictureMode(0,40)"));
        f.log.clear();
        ok("RS30: an X50-only mode (soft 24) is never sent", Sequences.pictureModeChoose(f, ModelMenu.RS30, 24, rec) == 40
                && f.log.equals(List.of("getPictureMode(0)")));
        f.log.clear();
        ok("RS30 pick performance: 33(0, 5)", Sequences.pictureModeChoose(f, ModelMenu.RS30, 5, rec) == 5
                && f.log.contains("setPictureMode(0,5)") && "performance".equals(ModelMenu.RS30.pictureToken(5)));
        ok("RS30 back to AI", Sequences.pictureModeChoose(f, ModelMenu.RS30, 10, rec) == 10);
        f.menu = ModelMenu.X50;
        f.log.clear();
        ok("pick the current mode: nothing sent (stock setImageMode)", Sequences.pictureModeChoose(f, ModelMenu.X50, 10, rec) == 10
                && f.log.equals(List.of("getPictureMode(0)")));
        f.log.clear();
        f.picMode = 5;
        ok("pick a mode not offered here (performance): nothing sent", Sequences.pictureModeChoose(f, ModelMenu.X50, 5, rec) == 5
                && f.log.equals(List.of("getPictureMode(0)")));
        f.log.clear();
        f.picMode = 10;
        boolean sent;
        try {
            sent = Sequences.pictureModeChoose(f, ModelMenu.X50, 26, rec) != 10 || !f.log.equals(List.of("getPictureMode(0)"));
        } catch (IllegalArgumentException e) {
            sent = true;
        }
        ok("a mode outside the list (HDR Vivid 26) is never sent from another mode", !sent);
        f.log.clear();
        f.picMode = 39;
        f.picOld = -1;
        f.picLag = 2;
        pauses.clear();
        ok("t14 live 29 twice: the old mode read back twice, then the new one", Sequences.pictureModeChoose(f, ModelMenu.X50, 29, rec) == 29
                && f.log.equals(List.of("getPictureMode(0)", "setPictureMode(0,29)", "aiPq(29)", "getPictureMode(0)",
                "getPictureMode(0)", "getPictureMode(0)")) && pauses.equals(List.of(Sequences.PICTURE_READ_GAP_MS, Sequences.PICTURE_READ_GAP_MS)));
        f.log.clear();
        f.picOld = -1;
        f.picLag = -1;
        pauses.clear();
        ok("a refused mode: read back PICTURE_READ_TRIES times, the vendor's mode shown",
                Sequences.pictureModeChoose(f, ModelMenu.X50, 25, rec) == 29 && pauses.size() == Sequences.PICTURE_READ_TRIES - 1
                && f.log.stream().filter(s -> s.equals("getPictureMode(0)")).count() == 1 + Sequences.PICTURE_READ_TRIES);
        f.picLag = 0;
        ok("read back for at most about a second", Sequences.PICTURE_READ_TRIES * Sequences.PICTURE_READ_GAP_MS <= 1200
                && Sequences.PICTURE_READ_TRIES >= 4);
        ok("list: the stock modes, AI first", java.util.Arrays.equals(Sequences.pickerModes(ModelMenu.X50, 10), Sequences.PICTURE_MODES)
                && Sequences.pickerModes(ModelMenu.X50, 29)[0] == 10 && Sequences.pickerModes(ModelMenu.X50, -1).length == Sequences.PICTURE_MODES.length);
        ok("list: the RS30's own modes", java.util.Arrays.equals(Sequences.pickerModes(ModelMenu.RS30, 1), Sequences.RS30_PICTURE_MODES));
        int[] withCur = Sequences.pickerModes(ModelMenu.X50, 5);
        ok("list: a current mode outside the stock list is added last", withCur.length == Sequences.PICTURE_MODES.length + 1
                && withCur[withCur.length - 1] == 5 && withCur[0] == 10);
        ok("list: a copy (the stock list cannot be changed through it)", Sequences.pickerModes(ModelMenu.X50, 10) != Sequences.PICTURE_MODES
                && ModelMenu.RS30.pictureModes() != Sequences.RS30_PICTURE_MODES);
        ok("picture mode row: OK / RIGHT open the list, LEFT nothing, no blind stepping",
                Menu.act(MenuRow.PICTURE_MODE, MenuKey.OK) == MenuAct.PICK && Menu.act(MenuRow.PICTURE_MODE, MenuKey.RIGHT) == MenuAct.PICK
                && Menu.act(MenuRow.PICTURE_MODE, MenuKey.LEFT) == null && MenuRow.PICTURE_MODE.kind == RowKind.LIST);
        for (MenuRow r : Menu.rows()) {
            ok(r + ": PICK only on the picture mode and placement rows (t18)", (Menu.act(r, MenuKey.OK) == MenuAct.PICK)
                    == (r == MenuRow.PICTURE_MODE || r == MenuRow.PLACEMENT));
        }
        ok("no contrast enhancement row (the X50 settings tree has no such node)", Menu.rowOf("CONTRAST_ENHANCE") == null);
        // names
        for (int m : Sequences.PICTURE_MODES) ok("mode " + m + " has its own name", !Menu.pictureModeKey(ModelMenu.X50, m).equals("pm_other"));
        ok("X50 names unchanged", Menu.pictureModeKey(ModelMenu.X50, 10).equals("pm_ai") && Menu.pictureModeKey(ModelMenu.X50, 24).equals("pm_soft")
                && Menu.pictureModeKey(ModelMenu.X50, 29).equals("pm_color_accuracy") && Menu.pictureModeKey(ModelMenu.X50, 25).equals("pm_office"));
        ok("raw numbers never shown", Menu.pictureModeKey(ModelMenu.X50, 31).equals("pm_other") && Menu.pictureModeKey(ModelMenu.X50, -1).equals("pm_other")
                && Menu.pictureModeKey(ModelMenu.X50, 40).equals("pm_other"));
        ok("an id of another stock tree has no name here", Menu.pictureModeKey(ModelMenu.X50, 1).equals("pm_other")
                && Menu.pictureModeKey(ModelMenu.X50, 7).equals("pm_other") && Menu.pictureModeKey(ModelMenu.X50, 5).equals("pm_other"));
        ok("HDR Vivid and the game picture have a name on every tree", Menu.pictureModeKey(ModelMenu.X50, 26).equals("pm_hdr_vivid")
                && Menu.pictureModeKey(ModelMenu.X50, 4).equals("pm_game"));
        ok("RS30 names: 1 is Movie and 40 Bright there", Menu.pictureModeKey(ModelMenu.RS30, 1).equals("pm_movie")
                && Menu.pictureModeKey(ModelMenu.RS30, 40).equals("pm_bright") && Menu.pictureModeKey(ModelMenu.RS30, 24).equals("pm_other"));
        // dynamic black
        f.log.clear();
        f.black = 0;
        ok("dynamic black on = 172(1), 174 read back", Sequences.dynamicBlackSet(f, true)
                && f.log.equals(List.of("setDynamicBlackType(1)", "getDynamicBlackType()")));
        f.log.clear();
        ok("dynamic black off = 172(0), 174 read back", !Sequences.dynamicBlackSet(f, false)
                && f.log.equals(List.of("setDynamicBlackType(0)", "getDynamicBlackType()")));
        f.log.clear();
        f.blackTakes = false;
        f.black = 0;
        ok("refused by the vendor: the row shows the read-back (off), not the request", !Sequences.dynamicBlackSet(f, true));
        ok("on only when 174 reads 1", Sequences.dynamicBlackOn(1) && !Sequences.dynamicBlackOn(0)
                && !Sequences.dynamicBlackOn(2) && !Sequences.dynamicBlackOn(-1));
        ok("no dynamic black in PC 6, office 25, HDR Vivid 26", !Sequences.dynamicBlackAllowed(6)
                && !Sequences.dynamicBlackAllowed(25) && !Sequences.dynamicBlackAllowed(26));
        for (int m : new int[] {10, 9, 24, 27, 38, 39, 29, 1, 7, 5}) ok("dynamic black allowed in mode " + m, Sequences.dynamicBlackAllowed(m));
        ok("greyed reason: office text in 6 / 25, plain not available in 26", Menu.dynamicBlackBlockedKey(25).equals("black_not_office")
                && Menu.dynamicBlackBlockedKey(6).equals("black_not_office") && Menu.dynamicBlackBlockedKey(26).equals("unavailable"));
        // dynamic contrast
        f.log.clear();
        ok("dynamic contrast = 113(0, z), 114(0) read back", Sequences.dynamicContrastSet(f, true)
                && f.log.equals(List.of("setTvDynamicContrastEnable(0,true)", "getTvDynamicContrastEnable(0)")));
    }

    /** t14: stock AngleMonitorDialog's calls around the level angles (approved): 7, 15(2, false), 24 beats, 24(false), 15(2, true). */
    static void angleWatchT14() throws Exception {
        Fake f = new Fake();
        f.sw.put(HalToggle.MOVE_AK, true);
        Sequences.AngleWatch w = new Sequences.AngleWatch(f);
        w.start();
        ok("show with move AK on: read 7, pause it (15(2, false)), then 24(true)", f.log.equals(List.of(
                "get MOVE_AK", "temporarySwitchTrigger(2,false)", "setMotionACalEnable(true)")) && w.active());
        f.log.clear();
        w.start();
        ok("a second start sends nothing", f.log.isEmpty());
        w.beat();
        w.beat();
        ok("heartbeat = 24(true) each time", f.log.equals(List.of("setMotionACalEnable(true)", "setMotionACalEnable(true)")));
        f.log.clear();
        w.stop();
        ok("dismiss: 24(false), then the move AK back (15(2, true))", f.log.equals(List.of(
                "setMotionACalEnable(false)", "temporarySwitchTrigger(2,true)")) && !w.active());
        f.log.clear();
        w.stop();
        w.beat();
        ok("stopped: no more calls", f.log.isEmpty());
        f.sw.put(HalToggle.MOVE_AK, false);
        w.start();
        w.stop();
        ok("move AK off: never paused or resumed (stock mAkStatus false)", f.log.equals(List.of(
                "get MOVE_AK", "setMotionACalEnable(true)", "setMotionACalEnable(false)")));
        ok("stock heartbeat period 5 s", Sequences.ANGLE_HEARTBEAT_MS == 5_000);
        ok("the angle trigger index is 2", Hal.MOVE_AK_TRIGGER == 2);
    }

    /** The paced INFO line of every vendor call (HalLog, both apps). */
    static void halLog() {
        HalLog l = new HalLog();
        ok("first call logged", "hal getPictureMode(0) -> 10".equals(l.line("getPictureMode", "0", "10", 1000)));
        ok("same text within the heartbeat skipped", l.line("getPictureMode", "0", "10", 2000) == null
                && l.line("getPictureMode", "0", "10", 3000) == null);
        ok("a getter's changed result within the gap skipped (500 ms angle reads)", l.line("getPictureMode", "0", "9", 3500) == null);
        ok("a getter's changed result logged after the gap, with the skipped count", "hal getPictureMode(0) -> 8 [3 skipped]"
                .equals(l.line("getPictureMode", "0", "8", 1000 + HalLog.GETTER_GAP_MS)));
        ok("same text again after the heartbeat", l.line("getPictureMode", "0", "8", 1000 + HalLog.GETTER_GAP_MS + HalLog.HEARTBEAT_MS) != null);
        ok("methods paced separately", l.line("getDynamicBlackType", "", "0", 3600) != null);
        ok("a setter with other arguments logged at once", l.line("setDynamicBlackType", "1", "true", 4000) != null
                && l.line("setDynamicBlackType", "0", "true", 4100) != null && l.line("setDynamicBlackType", "1", "true", 4200) != null);
        ok("the same setter call again within the heartbeat skipped (the 5 s heartbeat)",
                l.line("setMotionACalEnable", "1", "true", 0) != null && l.line("setMotionACalEnable", "1", "true", 5000) == null);
        ok("getter gap 5 s, heartbeat 1 min", HalLog.GETTER_GAP_MS == 5_000 && HalLog.HEARTBEAT_MS == 60_000);
        ok("args words", "0, 24".equals(HalLog.args(new int[] {0, 24})) && "".equals(HalLog.args(new int[0]))
                && "...".equals(HalLog.args(null)));
    }

    /**
     * The light rows (StockLight, 2026-11-14: where each model's stock has them): every family model keeps the
     * light and dynamic black rows of the old menu, a model without a StockLight row has neither (fail closed), and the
     * transport refuses the calls on such a model, the Boost read 152 where the stock has no Boost.
     */
    /** Whether the model's stock facts name {@code row} absent from its tree ("tree absent ROW" rows of stock_*.tsv). */
    static boolean hasAbsent(String model, String row) {
        for (String f : FamilyModels.absent(model)) if (f.equals(row)) return true;
        return false;
    }

    static void stockLight() {
        List<MenuRow> unlit = new ArrayList<>(Menu.rows());
        unlit.remove(MenuRow.LIGHT);
        unlit.remove(MenuRow.DYNAMIC_BLACK);
        for (org.lumen.hal.GmpfModel g : org.lumen.hal.GmpfModel.values()) {
            List<MenuRow> r = Menu.rows(g.model);
            if (StockLight.of(g.model) == null) {
                // a model row whose stock light data is unread (the Dangbei G0153: its own pq database): only as a light
                // gap of test/family_gaps.tsv, and then neither light nor dynamic black (fail closed)
                boolean gap = java.util.Arrays.stream(FamilyModels.of("light")).noneMatch(p -> p[0].equals(g.codename));
                List<MenuRow> wantG = new ArrayList<>(unlit);
                wantG.removeIf(m -> Menu.feature(m) != null && ModelMenu.lacks(g.model, Menu.feature(m)));
                ok("stock light: " + g.model + " without a StockLight row is a light gap and has no light and no dynamic black",
                        gap && r.equals(wantG) && Menu.rows(" " + g.model + "\n").equals(r));
                continue;
            }
            // the dynamic black of the old menu where the model's stock tree has the family switch (FamilyModels.tree:
            // the AURA 3 Max has a four step list instead, its stock facts say it)
            boolean db = !hasAbsent(g.model, "picture.dynamic_black");
            List<MenuRow> want = new ArrayList<>(Menu.rows());
            if (!db) want.remove(MenuRow.DYNAMIC_BLACK);
            // and the geometry and projection rows the model has (Menu.feature, ModelMenu.lacks)
            want.removeIf(m -> Menu.feature(m) != null && ModelMenu.lacks(g.model, Menu.feature(m)));
            ok("stock light: " + g.model + " keeps every row of the old menu its stock has", r.equals(want) && r.contains(MenuRow.LIGHT)
                    && r.contains(MenuRow.DYNAMIC_BLACK) == db && Menu.rows(" " + g.model + "\n").equals(r));
        }
        List<MenuRow> rest = new ArrayList<>(Menu.rows());
        rest.remove(MenuRow.LIGHT);
        rest.remove(MenuRow.DYNAMIC_BLACK);
        for (String m : new String[] {"", null, "G0082", "g0111", "G01110", "H0064", "G0112", "h0062"}) {
            ok("stock light: model " + m + " without a row has no light and no dynamic black, the rest in order",
                    Menu.rows(m).equals(rest));
        }
        ok("stock light: the Boost read only where the stock reads it (not the RS30, not an unknown model)",
                StockLight.boost("G0111") && StockLight.boost("G0100") && StockLight.boost(" H0062 ") && StockLight.boost("H0063") && StockLight.boost("H0061")
                        && !StockLight.boost("G0155") && !StockLight.boost("") && !StockLight.boost(null) && !StockLight.boost("G0082"));
    }

    /**
     * an earlier change (AVS 2026-12-11, two stacked TITAN Noir Max): pixel steps on the corner screen. The same stock
     * calls (16, 64 probe, 16, 15, 64), the corner moves by 1 whole output pixel of 3840 x 2160 on each axis (the
     * smallest move DisplayManager 15 carries: S16 corners, written as 16-bit FPGA warp registers); the probe asks for
     * the pixel move, so a corner one stock step from the limit still moves; standard steps after the toggle again.
     */
    static void cornerPixelSteps(Fake f) throws Exception {
        f.log.clear();
        f.checkOk = true;
        f.grid = new Keystone.Grid(0);
        f.grid.x[1] = 3700;
        f.grid.y[1] = 50;
        f.grid.x[10] = 3600;
        f.grid.y[10] = 2100;
        KeystoneStep s = KeystoneStep.stock();
        s.toggle();
        ok("pixel: corner 1 right = +1 on x, the same stock calls", Sequences.cornerMove(f, 1, Way.RIGHT, s.x(), s.y())
                == CornerResult.MOVED && f.grid.x[1] == 3701 && f.grid.y[1] == 50 && f.log.equals(List.of(
                "getCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate", "getCorrectKeystoneFullPiont(0)",
                "setCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate")));
        Sequences.cornerMove(f, 1, Way.UP, s.x(), s.y());
        ok("pixel: up = -1 on y (stock: 3 or 4)", f.grid.y[1] == 49 && f.grid.x[1] == 3701);
        Sequences.cornerMove(f, 2, Way.LEFT, s.x(), s.y());
        Sequences.cornerMove(f, 2, Way.DOWN, s.x(), s.y());
        ok("pixel: corner 2 left / down = -1 x, +1 y of grid [1][1], nothing else",
                f.grid.x[10] == 3599 && f.grid.y[10] == 2101 && f.grid.x[1] == 3701 && f.grid.y[1] == 49);
        // a vendor that accepts a 1 px move but not 6 px (the corner a stock step from its limit)
        f.checkLimitX = 3703;
        f.log.clear();
        ok("pixel probe asks for the pixel move: 1 px still moves", Sequences.cornerCanMove(f, 1, Way.RIGHT, s.x(), s.y()));
        s.toggle();
        ok("standard probe at the same place: the limit", !Sequences.cornerCanMove(f, 1, Way.RIGHT, s.x(), s.y())
                && Sequences.cornerMove(f, 1, Way.RIGHT, s.x(), s.y()) == CornerResult.LIMIT && f.grid.x[1] == 3701);
        f.checkLimitX = Integer.MAX_VALUE;
        Sequences.cornerMove(f, 1, Way.RIGHT, s.x(), s.y());
        ok("toggled back: standard +6 again", f.grid.x[1] == 3707);
        ok("pixel steps never change another point", f.grid.x[0] == 0 && f.grid.y[0] == 0 && f.grid.x[9] == 0);
        f.checkLimitX = Integer.MAX_VALUE;
    }

    static void constants() {
        ok("stock values: near 1, far 0, stop 2, open 17 (FocusAdjust), AF 44 (FocusUIV2), reset switch-back at 6",
                Hal.FOCUS_NEAR == 1 && Hal.FOCUS_FAR == 0 && Hal.FOCUS_STOP == 2 && Hal.FOCUS_ENTER == 17
                        && Hal.FOCUS_STATUS_REMOTE_AF == 44 && Hal.KEYSTONE_MODE_SWITCH_BACK == 6);
        ok("stock keystone steps 6.0 / 3.375", KeystoneStep.STOCK_X == 6.0f && KeystoneStep.STOCK_Y == 3.375f
                && KeystoneStep.stock().x() == 6.0f && KeystoneStep.stock().y() == 3.375f);
        ok("stock eye prop", "persist.sys.humandetect.enable".equals(Sequences.EYE_PROP));
        ok("stock picture source 0, range 0..100", Hal.PICTURE_SOURCE == 0 && Hal.PICTURE_MIN == 0 && Hal.PICTURE_MAX == 100);
    }

    static void menu() {
        ok("the legacy projector activity has no statistics switch", Menu.rowOf("STATS") == null);
        ok("t20: light level right after the rear switch, a slider opening the picture section (stock image page)",
                Menu.rows().indexOf(MenuRow.LIGHT) == Menu.rows().indexOf(MenuRow.REAR) + 1
                        && MenuRow.LIGHT.kind == RowKind.SLIDER && MenuRow.LIGHT.section == MenuSection.PICTURE
                        && MenuRow.LIGHT.picture() == null);
        ok("t19: game speed right after the ALLM choice, a CHOICE row of the HDMI section (stock game_enhance_mode page order)",
                MenuRow.GAME_SPEED.ordinal() == MenuRow.ALLM.ordinal() + 1 && MenuRow.GAME_SPEED.kind == RowKind.CHOICE
                        && MenuRow.GAME_SPEED.section == MenuSection.HDMI);
        List<MenuRow> rows = Menu.rows();
        java.util.List<MenuRow> focus = new java.util.ArrayList<>();
        for (MenuRow r : rows) if (r.section == MenuSection.FOCUS) focus.add(r);
        ok("focus rows = the X50 tree focus_tab: auto, manual, smart AF", focus.equals(List.of(MenuRow.AUTO_FOCUS,
                MenuRow.MANUAL_FOCUS, MenuRow.SMART_AF)));
        ok("no POWER_ON_AF / MOVE_AF row (t17)", Menu.rowOf("POWER_ON_AF") == null && Menu.rowOf("MOVE_AF") == null);
        int ri = rows.indexOf(MenuRow.KEYSTONE_RESET);
        ok("level angles right after the keystone reset (stock tree: reset_keystone, angle_monitor)",
                rows.get(ri + 1) == MenuRow.HORIZONTAL_ANGLE && rows.get(ri + 2) == MenuRow.VERTICAL_ANGLE);
        for (MenuRow r : new MenuRow[] {MenuRow.HORIZONTAL_ANGLE, MenuRow.VERTICAL_ANGLE}) {
            ok(r + " is read only in the keystone section", r.kind == RowKind.INFO && r.section == MenuSection.KEYSTONE
                    && !Menu.focusable(r) && Menu.act(r, MenuKey.OK) == null && Menu.act(r, MenuKey.LEFT) == null);
        }
        for (MenuRow r : Menu.rows()) {
            ok(r + " toggle iff TOGGLE", (r.kind == RowKind.TOGGLE) == (r.toggle != null));
            ok(r + " picture iff SLIDER", (r.kind == RowKind.SLIDER && r != MenuRow.LIGHT) == (r.picture() != null));
        }
        ok("info rows take no focus", !Menu.focusable(MenuRow.PERMISSIONS) && Menu.focusable(MenuRow.EYE));
        ok("eye switch flips on OK / left / right", Menu.act(MenuRow.EYE, MenuKey.OK) == MenuAct.FLIP
                && Menu.act(MenuRow.EYE, MenuKey.LEFT) == MenuAct.FLIP);
        ok("manual focus row opens the overlay on OK, left and right (stock newsettings MANUAL_FOCUS)",
                Menu.act(MenuRow.MANUAL_FOCUS, MenuKey.OK) == MenuAct.OPEN
                && Menu.act(MenuRow.MANUAL_FOCUS, MenuKey.LEFT) == MenuAct.OPEN
                && Menu.act(MenuRow.MANUAL_FOCUS, MenuKey.RIGHT) == MenuAct.OPEN
                && MenuRow.MANUAL_FOCUS.kind == RowKind.LINK);
        ok("other links open on OK only", Menu.act(MenuRow.MANUAL_KEYSTONE, MenuKey.OK) == MenuAct.OPEN
                && Menu.act(MenuRow.MANUAL_KEYSTONE, MenuKey.LEFT) == null);
        ok("auto keystone byte 1 = running text", "ak_running".equals(Menu.akResultKey(1)));
        for (int v : new int[] {0, 2, -1, 127, -128}) {
            ok("auto keystone byte " + v + " = did not start, never the number", "ak_not_started".equals(Menu.akResultKey(v)));
        }
        ok("actions only on OK", Menu.act(MenuRow.KEYSTONE_RESET, MenuKey.OK) == MenuAct.RUN
                && Menu.act(MenuRow.KEYSTONE_RESET, MenuKey.LEFT) == null);
        ok("sliders: left dec, right inc, OK nothing", Menu.act(MenuRow.BRIGHTNESS, MenuKey.LEFT) == MenuAct.DEC
                && Menu.act(MenuRow.BRIGHTNESS, MenuKey.RIGHT) == MenuAct.INC && Menu.act(MenuRow.BRIGHTNESS, MenuKey.OK) == null);
        ok("choices: left prev, right / OK next", Menu.act(MenuRow.SOUND_MODE, MenuKey.LEFT) == MenuAct.PREV
                && Menu.act(MenuRow.SOUND_MODE, MenuKey.OK) == MenuAct.NEXT);
        ok("permissions row is read only", Menu.act(MenuRow.PERMISSIONS, MenuKey.OK) == null);
        ok("eye text", "eye_off".equals(Menu.eyeKey(false, 0)) && "eye_on_follow".equals(Menu.eyeKey(true, 0))
                && "eye_on_full".equals(Menu.eyeKey(true, 1)) && "eye_unknown".equals(Menu.eyeKey(null, null))
                && "eye_on".equals(Menu.eyeKey(true, 5)) && "eye_on".equals(Menu.eyeKey(true, null)));
        ok("rows by name", Menu.rowOf("MANUAL_FOCUS") == MenuRow.MANUAL_FOCUS && Menu.rowOf("x") == null && Menu.rowOf(null) == null);
        ok("menu over the eye-protection cover, on its eye row (t13: the gear was refused there, a dead end)",
                Menu.mayOpenOver("org.lumen.x50.eyeguard") && Menu.rowOver("org.lumen.x50.eyeguard", null) == MenuRow.EYE
                && Menu.rowOver("org.lumen.x50.eyeguard", MenuRow.AUTO_KEYSTONE) == MenuRow.EYE);
        ok("elsewhere the asked row", Menu.rowOver("org.lumen.home", MenuRow.MANUAL_FOCUS) == MenuRow.MANUAL_FOCUS
                && Menu.rowOver("org.lumen.home", null) == null);
        ok("long gear: Android settings, but not over the cover", Menu.longGearOpensSettings("org.lumen.home")
                && !Menu.longGearOpensSettings("org.lumen.x50.eyeguard"));
        ok("no menu when the front is unknown (fail closed)", !Menu.mayOpenOver(null) && !Menu.mayOpenOver(""));
        ok("menu over other apps", Menu.mayOpenOver("org.lumen.home") && Menu.mayOpenOver("com.android.tv.settings")
                && Menu.mayOpenOver("org.lumen.setup"));
        ok("the gear closes the menu in front only", Menu.gearCloses("org.lumen.x50.projector", "org.lumen.x50.projector")
                && !Menu.gearCloses("org.lumen.home", "org.lumen.x50.projector") && !Menu.gearCloses(null, "org.lumen.x50.projector"));
    }

    /** A file, a strings file as the APK resolves it (aliases of lumen-common-strings followed, Check.strings). */
    static String read(File f) throws Exception {
        return f.getParentFile().getName().startsWith("values") && f.getName().endsWith(".xml") ? Check.strings(f) : Check.read(f);
    }

    /** The rules of the shared tables: which firmware a model accepts, when the sleep timer may press, the rows of each model. */
    static void rules() {
        ok("hash rule per model of the shared table (RS30 its own, X50 Ultra and Ultra Max the X50 one)",
                org.lumen.hal.GmpfModel.ruleOf("G0155").accepted(org.lumen.hal.GmpfHash.RS30, "v1.1.42")
                && org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50, "v1.2.64")
                && org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.2.54")
                && !org.lumen.hal.GmpfModel.ruleOf("G0155").accepted(org.lumen.hal.GmpfHash.X50, "v1.2.64")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.RS30, "v1.1.42")
                && org.lumen.hal.GmpfModel.ruleOf("G0082") == org.lumen.hal.HashRule.NONE
                && org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.99")
                && org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.2.54")
                && !org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.64")
                && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.99")
                && org.lumen.hal.GmpfModel.ruleOf("H0061").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.99")
                && org.lumen.hal.GmpfModel.ruleOf("H0061").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.2.54")
                && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && org.lumen.hal.GmpfModel.ruleOf("H0061").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.2.99")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.3.38")
                && org.lumen.hal.GmpfModel.of("h0061", "H0061", "") == org.lumen.hal.GmpfModel.TITAN_NOIR
                && org.lumen.hal.GmpfModel.of("h0062", "H0061", "") == null
                && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.2.54")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.99")
                && !org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.TITAN_V1299, "v1.2.99")
                && org.lumen.hal.GmpfModel.of("h0062", "H0062", "") == org.lumen.hal.GmpfModel.TITAN_NOIR_PRO
                && org.lumen.hal.GmpfModel.of("g0111", "H0062", "") == null && org.lumen.hal.GmpfModel.of("h0062", "G0111", "") == null
                && !org.lumen.hal.GmpfHash.RS30.equals(org.lumen.hal.GmpfHash.X50));
        // stock v1.3.38 (stock analysis): the v1.2.64 table plus 53 appended methods, its hash only on that firmware
        ok("GmpfHash: the v1.3.38 hash only through the firmware-bound X50 and TITAN rules (the overseas v1.3.38 has the X50 gmpf)",
                org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.2.64") && !org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.X50_V1338, "")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("G0155").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.2.99"));
        // the TITAN overseas v1.3.44 (stock analysis): the v1.3.38 table plus 10 appended methods, its own
        // hash only through the TITAN rule and only on v1.3.44 (the HAL closed on v1.3.44 before: every TITAN call refused)
        ok("GmpfHash: the TITAN v1.3.44 hash only through the TITAN rule, only on v1.3.44",
                org.lumen.hal.GmpfModel.ruleOf("H0061").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44"));
        org.lumen.hal.HashRule rule = new org.lumen.hal.HashRule("715affd032170b4d256c28c9bbc3c6cbaf5de492", "v1.2.54", "ecadd76e79d0cdf0ad9fd7237cba71c772d83729");
        String h64 = "715affd032170b4d256c28c9bbc3c6cbaf5de492", h54 = "ecadd76e79d0cdf0ad9fd7237cba71c772d83729";
        ok("HashRule: the v1.2.64 hash on every firmware", rule.accepted(h64, "v1.2.64") && rule.accepted(h64, "v1.2.54")
                && rule.accepted(h64, "") && rule.accepted(h64, null));
        ok("HashRule: the v1.2.54 hash only on v1.2.54", rule.accepted(h54, "v1.2.54") && rule.accepted(h54, "v1.2.54 ")
                && !rule.accepted(h54, "v1.2.64") && !rule.accepted(h54, "") && !rule.accepted(h54, null)
                && !rule.accepted(h54, "v1.2.5") && !rule.accepted(h54, "v1.2.540") && !rule.accepted(h54, "1.2.54"));
        ok("HashRule: any other hash nowhere", !rule.accepted("908de964b7da427ad21df846e629b80ffdc183ab", "v1.2.54")
                && !rule.accepted(null, "v1.2.54") && !rule.accepted("", "v1.2.64") && !rule.accepted(h54.toUpperCase(), "v1.2.54"));
        ok("HashRule: malformed rules refused", ruleRefused("x") && ruleRefused(h64, "v1.2.54") && ruleRefused(h64, "1.2.54", h54)
                && ruleRefused(h64, "v1.2.54", h64) && ruleRefused(h64, "v1.2.54", h54.toUpperCase()) && ruleRefused(null));
        ok("lens memory: where the firmware has its calls (the X50s, the TITANs on every firmware, the RS30 Flagships), not on"
                + " the RS30 Ultra v1.2.5, the old line or the MIRA line; no model table names it", !ModelMenu.X50.has(org.lumen.menu.FeatureId.ZOOM_MEMORY)
                && !ModelMenu.TITAN.has(org.lumen.menu.FeatureId.ZOOM_MEMORY) && !ModelMenu.RS30.has(org.lumen.menu.FeatureId.ZOOM_MEMORY)
                && X50FirmwareRows.firmwareOf(org.lumen.menu.FeatureId.ZOOM_MEMORY) == org.lumen.hal.GmpfFirmware.LENS_MEMORY
                && java.util.stream.Stream.of("G0111", "G0100", "H0061", "H0062", "H0063", "G0155", "G0171").allMatch(m ->
                        Mt9681Features.featuresOf(m).contains(org.lumen.menu.FeatureId.ZOOM_MEMORY))
                && java.util.stream.Stream.of("v1.2.54", "v1.2.99", "v1.3.38").allMatch(fw ->
                        Mt9681Features.featuresOf("H0062", fw).contains(org.lumen.menu.FeatureId.ZOOM_MEMORY)
                        && Mt9681Features.featuresOf("G0111", fw).contains(org.lumen.menu.FeatureId.ZOOM_MEMORY))
                && java.util.stream.Stream.of("G0170", "G0114", "G0115", "G0124", "G0125", "G0109", "G0110", "G0104").noneMatch(m ->
                        Mt9681Features.featuresOf(m).contains(org.lumen.menu.FeatureId.ZOOM_MEMORY)));
        ok("rotation on every model, the focus picture is the shared menu's own row",
                Mt9681Features.featuresOf("G0155").contains(org.lumen.menu.FeatureId.KEYSTONE_ROTATION)
                && Mt9681Features.featuresOf("G0111").contains(org.lumen.menu.FeatureId.KEYSTONE_ROTATION)
                && !Mt9681Features.featuresOf("G0155").contains(org.lumen.menu.FeatureId.FOCUS_GUIDE)
                && org.lumen.menu.FeatureId.FOCUS_GUIDE.own());
        java.util.List<org.lumen.menu.FeatureId> family = java.util.Arrays.asList(org.lumen.menu.FeatureId.PICTURE_MEMC,
                org.lumen.menu.FeatureId.PICTURE_COLOR_TEMP, org.lumen.menu.FeatureId.PICTURE_GAMUT, org.lumen.menu.FeatureId.PICTURE_COLOR_OPT,
                org.lumen.menu.FeatureId.PICTURE_GAMMA, org.lumen.menu.FeatureId.PICTURE_GAMMA_INDEX, org.lumen.menu.FeatureId.PICTURE_HDR_MAPPING,
                org.lumen.menu.FeatureId.PICTURE_LOCAL_CONTRAST, org.lumen.menu.FeatureId.PICTURE_AI_CONTRAST, org.lumen.menu.FeatureId.PICTURE_NOISE,
                org.lumen.menu.FeatureId.PICTURE_SUPER_RES, org.lumen.menu.FeatureId.PICTURE_RESET, org.lumen.menu.FeatureId.PICTURE_RESET_ALL,
                org.lumen.menu.FeatureId.PICTURE_ANTI_RBE, org.lumen.menu.FeatureId.PICTURE_ASPECT, org.lumen.menu.FeatureId.EYE_ELDER_COLOR,
                org.lumen.menu.FeatureId.PICTURE_WB, org.lumen.menu.FeatureId.PICTURE_WB2, org.lumen.menu.FeatureId.PICTURE_WB2_RED_GAIN,
                org.lumen.menu.FeatureId.PICTURE_WB2_GREEN_GAIN, org.lumen.menu.FeatureId.PICTURE_WB2_BLUE_GAIN,
                org.lumen.menu.FeatureId.PICTURE_WB2_RED_OFFSET, org.lumen.menu.FeatureId.PICTURE_WB2_GREEN_OFFSET,
                org.lumen.menu.FeatureId.PICTURE_WB2_BLUE_OFFSET, org.lumen.menu.FeatureId.PICTURE_WB2_RESET, org.lumen.menu.FeatureId.PICTURE_WB11,
                org.lumen.menu.FeatureId.PICTURE_WB11_LEVEL, org.lumen.menu.FeatureId.PICTURE_WB11_RED, org.lumen.menu.FeatureId.PICTURE_WB11_GREEN,
                org.lumen.menu.FeatureId.PICTURE_WB11_BLUE, org.lumen.menu.FeatureId.PICTURE_WB11_RESET, org.lumen.menu.FeatureId.PICTURE_CC,
                org.lumen.menu.FeatureId.PICTURE_CC_COLOR, org.lumen.menu.FeatureId.PICTURE_CC_HUE, org.lumen.menu.FeatureId.PICTURE_CC_SATURATION,
                org.lumen.menu.FeatureId.PICTURE_CC_LIGHTNESS, org.lumen.menu.FeatureId.PICTURE_CC_RESET, org.lumen.menu.FeatureId.PICTURE_HDR,
                org.lumen.menu.FeatureId.PICTURE_HDR_SCREEN_SIZE, org.lumen.menu.FeatureId.PICTURE_HDR_SCREEN_GAIN,
                org.lumen.menu.FeatureId.PICTURE_DV_SCREEN,
                org.lumen.menu.FeatureId.PICTURE_DV_SCREEN_SIZE,
                org.lumen.menu.FeatureId.PICTURE_DV_SCREEN_GAIN, org.lumen.menu.FeatureId.PICTURE_AUTO_SWITCH,
                org.lumen.menu.FeatureId.PICTURE_STYLE_FILTER);
        java.util.List<org.lumen.menu.FeatureId> rs30 = new java.util.ArrayList<>(family);
        rs30.add(org.lumen.menu.FeatureId.ZOOM_MOVE);
        java.util.List<org.lumen.menu.FeatureId> x50 = new java.util.ArrayList<>(family);
        // the lens memory is no model table row any more: the firmware row X50FirmwareRows, shown by the menu layer
        x50.add(org.lumen.menu.FeatureId.SETTINGS_HIGH_ALTITUDE);
        // rs232-parental: the stock serial port control page (serial_port_control_state_diana)
        x50.addAll(java.util.List.of(org.lumen.menu.FeatureId.SETTINGS_SERIAL, org.lumen.menu.FeatureId.SERIAL_SWITCH,
                org.lumen.menu.FeatureId.SERIAL_ID_GROUP, org.lumen.menu.FeatureId.SERIAL_ID_NUMBER,
                org.lumen.menu.FeatureId.SERIAL_ACK_GROUP, org.lumen.menu.FeatureId.SERIAL_ACK_ALL,
                org.lumen.menu.FeatureId.SERIAL_MASTER));
        // x50-1338-menu: the dynamic black page of the v1.3.38 tree (offered only on that firmware)
        x50.addAll(java.util.List.of(org.lumen.menu.FeatureId.PICTURE_DB_PAGE, org.lumen.menu.FeatureId.PICTURE_DB_SWITCH,
                org.lumen.menu.FeatureId.PICTURE_DB_LEVEL, org.lumen.menu.FeatureId.PICTURE_DB_SUBTITLE_TOP,
                org.lumen.menu.FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, org.lumen.menu.FeatureId.PICTURE_DB_RESET));
        // x50-1338-menu2: the keystone page's colour uniformity adjustment (on every firmware whose hash has its calls)
        x50.add(org.lumen.menu.FeatureId.KEYSTONE_COLOR_UNIFORMITY);
        ok("model rows: the family's 46 on both, the X50 its high altitude, the RS30 screen displacement more",
                java.util.Arrays.asList(ModelMenu.X50.extras()).equals(x50)
                && java.util.Arrays.asList(ModelMenu.RS30.extras()).equals(rs30)
                && !ModelMenu.of("G0111").has(org.lumen.menu.FeatureId.ZOOM_MOVE) && ModelMenu.of("G0100").has(org.lumen.menu.FeatureId.PICTURE_MEMC)
                && ModelMenu.of("G0155").has(org.lumen.menu.FeatureId.ZOOM_MOVE)
                && ModelMenu.RS30.colorTemp("balanced") && !ModelMenu.X50.colorTemp("balanced") && ModelMenu.X50.colorTemp("d65"));
        ok("gamut values: the X50 and TITAN diana map without Adobe RGB, the RS30 athenaultra map with it, in the stock order",
                java.util.Arrays.asList(ModelMenu.X50.gamuts()).equals(java.util.List.of("native", "bt2020", "p3", "bt709"))
                        && java.util.Arrays.asList(ModelMenu.TITAN.gamuts()).equals(java.util.List.of("native", "bt2020", "p3", "bt709"))
                        && java.util.Arrays.asList(ModelMenu.RS30.gamuts()).equals(java.util.List.of("native", "bt2020", "adobe", "p3", "bt709"))
                        && !ModelMenu.X50.gamut("adobe") && ModelMenu.RS30.gamut("adobe"));
        ok("light rows: the RS30 without Boost, every family model with its rows, none on another model",
                StockLight.has("G0155", org.lumen.menu.FeatureId.LAMP) && !StockLight.boost("G0155") && StockLight.boost("G0111")
                && StockLight.has("G0111", org.lumen.menu.FeatureId.LAMP) && StockLight.has("G0100", org.lumen.menu.FeatureId.LAMP)
                && !StockLight.has(null, org.lumen.menu.FeatureId.LAMP) && !StockLight.has("G0082", org.lumen.menu.FeatureId.LAMP));
    }

    static List<String[]> tsv(File f) throws Exception {
        List<String[]> out = new ArrayList<>();
        for (String line : read(f).split("\n")) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            out.add(line.split("\t"));
        }
        return out;
    }
    // ------------------------------------------------------------------ t20 zoom (stock ZoomStateView)
    static final List<String> OPEN_READS = List.of("getZoomStepRange()", "getCurrentZoomStep2()", "zoomControl(12,10)",
            "GetCurrentZoomLimitStep()", "zoomControl(11,10)", "zoomControl(18,1)");

    static List<String> openLog() {
        List<String> l = new ArrayList<>();
        l.add("zoomStart(0)");
        l.addAll(OPEN_READS);
        return l;
    }

    static void zoomT20() throws Exception {
        Fake f = new Fake();
        Zoom z = new Zoom(f);
        z.open();
        ok("zoom open: zoomStart(0) then the stock reads (97, 98, 63(12,10), 190, 63(11,10), 63(18,1))", f.log.equals(openLog()));
        ok("zoom ready, dial 0..19 (limit 3 + optical 10 + digital 6), optical 3 at position 6",
                z.ready() && z.max() == 19 && z.position() == 6);
        ok("stock ratios: 125 -> 1.25, 100 -> 1.0", z.endRatio() == 1.25f && z.startRatio() == 1.0f);
        ok("ratio rules: end <= 100 -> 1.25, > 400 -> 4.0, start <= 0 -> 1.0",
                Zoom.ratio(90, true) == 1.25f && Zoom.ratio(500, true) == 4.0f && Zoom.ratio(0, false) == 1.0f
                        && Zoom.ratio(150, false) == 1.5f);
        f.log.clear();
        z.open();
        List<String> again = new ArrayList<>();
        again.add("zoomFinish(0)");
        again.addAll(openLog());
        ok("zoom reopen: zoomFinish(0) first (stock initZoom(true))", f.log.equals(again));
        f.log.clear();
        ok("LEFT in the optical part: setKstPrepare(true, 2) first, reads, setOpticalZoomStep(opt + 1), reads",
                z.step(1) == ZoomResult.MOVED && f.opt == 4 && f.log.get(0).equals("setKstPrepare(true,2)")
                        && f.log.contains("setOpticalZoomStep(4)") && f.log.indexOf("setOpticalZoomStep(4)") > f.log.indexOf("getCurrentZoomStep2()"));
        f.log.clear();
        ok("second key: no second setKstPrepare", z.step(-1) == ZoomResult.MOVED && f.opt == 3
                && !f.log.contains("setKstPrepare(true,2)") && f.log.contains("setOpticalZoomStep(3)"));
        for (int k = 0; k < 3; k++) z.step(-1);
        ok("RIGHT down to optical 0", f.opt == 0 && f.lim == 0 && z.position() == 3);
        f.log.clear();
        ok("RIGHT at optical 0 enters the limit zone: SetOpticalZoomLimitStep(-1), no 95", z.step(-1) == ZoomResult.MOVED
                && f.lim == -1 && f.log.contains("SetOpticalZoomLimitStep(-1)") && !f.log.toString().contains("setOpticalZoomStep"));
        z.step(-1);
        z.step(-1);
        ok("limit zone to -3 = position 0", f.lim == -3 && z.position() == 0);
        f.log.clear();
        ok("RIGHT at position 0: the biggest picture, nothing sent", z.step(-1) == ZoomResult.AT_MAX
                && !f.log.toString().contains("setOpticalZoomStep") && !f.log.toString().contains("SetOpticalZoomLimitStep")
                && !f.log.toString().contains("setDigitalZoomStep"));
        f.log.clear();
        ok("LEFT in the limit zone: SetOpticalZoomLimitStep(limit + 1)", z.step(1) == ZoomResult.MOVED && f.lim == -2
                && f.log.contains("SetOpticalZoomLimitStep(-2)"));
        z.step(1);
        z.step(1);
        f.log.clear();
        ok("LEFT at limit 0: the optical step again", z.step(1) == ZoomResult.MOVED && f.opt == 1
                && f.log.contains("setOpticalZoomStep(1)"));
        while (f.opt < 10) z.step(1);
        f.log.clear();
        ok("LEFT at optical max: setDigitalZoomStep(dig + 1), no 95 beyond the range", z.step(1) == ZoomResult.MOVED
                && f.dig == 1 && f.log.contains("setDigitalZoomStep(1)") && !f.log.contains("setOpticalZoomStep(11)"));
        while (f.dig < 6) z.step(1);
        ok("digital end = the last position", z.position() == z.max());
        f.log.clear();
        ok("LEFT at the end: the smallest picture, nothing sent", z.step(1) == ZoomResult.AT_MIN
                && !f.log.toString().contains("setDigitalZoomStep") && !f.log.toString().contains("setOpticalZoomStep"));
        f.log.clear();
        ok("RIGHT in the digital part: setDigitalZoomStep(dig - 1)", z.step(-1) == ZoomResult.MOVED && f.dig == 5
                && f.log.contains("setDigitalZoomStep(5)"));
        ok("zoom: after a key setKstPrepare(false, 2) is owed (GeometryOwed)", GeometryOwed.owed(GeometryOwed.prepare(2)));
        f.log.clear();
        z.hide();
        ok("page hide after a key: setKstPrepare(false, 2) only", f.log.equals(List.of("setKstPrepare(false,2)")));
        ok("zoom: nothing owed after the hide", !GeometryOwed.owed(GeometryOwed.prepare(2)));
        f.log.clear();
        z.hide();
        ok("page hide again: nothing", f.log.isEmpty());
        f.log.clear();
        z.close();
        ok("close after an optical change: 98 read, getShiftProfessionalMode, autoFocus(47), zoomFinish(0)",
                f.log.equals(List.of("getCurrentZoomStep2()", "getShiftProfessionalMode()", "autoFocus(47)", "zoomFinish(0)")));
        f.log.clear();
        z.close();
        ok("close twice: nothing", f.log.isEmpty());
        // the next screen of the same Zoom (LensActivity keeps one for the process): its own entry position, so a screen
        // left at once after an earlier screen moved the lens starts no autofocus (stock: a new ZoomStateView per
        // window, isOpticalCurStep taken when it is attached; a tester's X50 beta32: autofocus after every zoom screen)
        z.open();
        f.log.clear();
        z.close();
        ok("the next screen, left without a key: 98 read, no auto focus, zoomFinish(0)",
                f.log.equals(List.of("getCurrentZoomStep2()", "zoomFinish(0)")));
        z.open();
        while (f.dig > 0) z.step(-1);
        int before = f.opt;
        z.step(-1);
        ok("the next screen: one optical step back", f.opt == before - 1);
        f.log.clear();
        z.close();
        ok("the next screen with an optical step: auto focus again", f.log.contains("autoFocus(47)"));

        Fake g = new Fake();
        Zoom y = new Zoom(g);
        y.open();
        y.step(1);
        y.step(-1);
        g.log.clear();
        y.close();
        ok("close with the optical position as at open: no auto focus; prepare off after zoomFinish (stock release)",
                g.log.equals(List.of("getCurrentZoomStep2()", "zoomFinish(0)", "setKstPrepare(false,2)")));
        Fake p = new Fake();
        Zoom x = new Zoom(p);
        x.open();
        x.step(1);
        p.proMode = 1;
        p.log.clear();
        x.close();
        ok("professional shift mode 1: no auto focus", !p.log.contains("autoFocus(47)") && p.log.contains("zoomFinish(0)"));

        Fake b = new Fake();
        b.optMax = Zoom.MAX_OPTICAL + 1;
        Zoom w = new Zoom(b);
        w.open();
        b.log.clear();
        ok("an optical range past the bound: not ready, a key sends no step", !w.ready() && w.step(1) == ZoomResult.UNKNOWN
                && !b.log.toString().contains("setOpticalZoomStep") && !b.log.toString().contains("setDigitalZoomStep"));
        Fake b2 = new Fake();
        b2.optMax = Zoom.MAX_OPTICAL;
        Zoom w2 = new Zoom(b2);
        w2.open();
        ok("an optical range at the bound: ready", w2.ready() && w2.max() == 3 + Zoom.MAX_OPTICAL + 6);
        Fake c = new Fake();
        c.lim = -5;
        Zoom v = new Zoom(c);
        v.open();
        ok("a limit read past the 63(12,10) count: not ready", !v.ready());
        Fake d = new Fake();
        Zoom u = new Zoom(d);
        ok("a key without a session: nothing sent", u.step(1) == ZoomResult.UNKNOWN && d.log.isEmpty());
        boolean threw = false;
        try {
            u.step(2);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        ok("zoom direction other than +-1 refused", threw);
        Fake e2 = new Fake();
        e2.limCount = 0;
        e2.opt = 0;
        Zoom t = new Zoom(e2);
        t.open();
        e2.log.clear();
        ok("no limit count: 190 never read, RIGHT at optical 0 = the biggest picture", !e2.log.contains("GetCurrentZoomLimitStep()")
                && t.position() == 0 && t.step(-1) == ZoomResult.AT_MAX && !e2.log.toString().contains("LimitStep("));
        ok("stock debounce 220 ms", Zoom.DEBOUNCE_MS == 220);
    }

    /**
     * The zoom page with the reads of the X50 Ultra on Lumen x50-1.0.10-beta4 (2026-11-14, read only over adb service
     * call): 97 getZoomStepRange = optical 0..94, digital 0..40, 98 getCurrentZoomStep2 = optical 37, digital 0,
     * 63(12, 10) = 1, 190 GetCurrentZoomLimitStep = 0, 63(11, 10) = 207, 63(18, 1) = 0. The optical bound 64 of beta3
     * and beta4 left this page not ready ("not available now"), so no key sent anything.
     */
    static void zoomX50Ultra() throws Exception {
        Fake f = new Fake();
        f.optMax = 94;
        f.digMax = 40;
        f.opt = 37;
        f.limCount = 1;
        f.endRead = 207;
        f.startRead = 0;
        Zoom z = new Zoom(f);
        z.open();
        ok("X50 Ultra: zoomStart(0) then the stock reads", f.log.equals(openLog()));
        ok("X50 Ultra: ready, dial 0..135 (limit 1 + optical 94 + digital 40), optical 37 at position 38",
                z.ready() && z.problem() == null && z.max() == 135 && z.position() == 38);
        ok("X50 Ultra ratios 1.00x .. 2.07x", z.startRatio() == 1.0f && z.endRatio() == 2.07f);
        f.log.clear();
        ok("X50 Ultra LEFT: setKstPrepare(true, 2), then 95 setOpticalZoomStep(38)", z.step(1) == ZoomResult.MOVED
                && f.log.get(0).equals("setKstPrepare(true,2)") && f.log.contains("setOpticalZoomStep(38)") && f.opt == 38);
        f.log.clear();
        ok("X50 Ultra RIGHT: 95 setOpticalZoomStep(37)", z.step(-1) == ZoomResult.MOVED
                && f.log.contains("setOpticalZoomStep(37)") && f.opt == 37);
        for (int k = 0; k < 100 && f.opt < 64; k++) z.step(1);
        f.log.clear();
        ok("X50 Ultra LEFT past 64: 95 setOpticalZoomStep(65)", z.step(1) == ZoomResult.MOVED
                && f.log.contains("setOpticalZoomStep(65)") && f.opt == 65);
        for (int k = 0; k < 100 && f.opt < 94; k++) z.step(1);
        f.log.clear();
        ok("X50 Ultra LEFT at optical 94: 96 setDigitalZoomStep(1), no 95", z.step(1) == ZoomResult.MOVED
                && f.dig == 1 && f.log.contains("setDigitalZoomStep(1)") && !f.log.toString().contains("setOpticalZoomStep"));
        for (int k = 0; k < 100 && f.dig < 40; k++) z.step(1);
        f.log.clear();
        ok("X50 Ultra LEFT at digital 40: the smallest picture, nothing sent", z.position() == z.max()
                && z.step(1) == ZoomResult.AT_MIN && !f.log.toString().contains("ZoomStep("));
        for (int k = 0; k < 200 && z.position() > 1; k++) z.step(-1);
        f.log.clear();
        ok("X50 Ultra RIGHT at optical 0: 189 SetOpticalZoomLimitStep(-1), the biggest picture next",
                z.step(-1) == ZoomResult.MOVED && f.lim == -1 && f.log.contains("SetOpticalZoomLimitStep(-1)")
                        && z.position() == 0 && z.step(-1) == ZoomResult.AT_MAX);
    }

    // ------------------------------------------------------------------ the network API's lens steps

    /** The zoom and lens shift steps (DirectLens): the zoom and lens shift screen's own session for N presses and BACK. */
    static void directLens() throws Exception {
        List<Long> slept = new ArrayList<>();
        org.lumen.menu.LensPulse.Sleeper rec = slept::add;
        List<String> open = new ArrayList<>(List.of("setPushPullScreenState(1)", "setTiltShiftKstAlgInfo()",
                "getUitiltShiftSwithStatus(false)"));
        open.addAll(openLog());
        // zoom: two presses of LEFT (smaller), then the close with its autofocus after the optical change
        Fake f = new Fake();
        Zoom z = new Zoom(f);
        DirectLens d = new DirectLens(f, z, new LensOpen(f, z), new LensHold(f), rec);
        org.lumen.menu.ProjectorFeatures.Result r = d.zoom("smaller", 2);
        List<String> tail = List.of("getCurrentZoomStep2()", "getShiftProfessionalMode()", "autoFocus(47)", "zoomFinish(0)",
                "setKstPrepare(false,2)", "setPushPullScreenState(0)");
        ok("API zoom smaller x2: the screen's open, two optical steps, the close with 47, zoomFinish, 185(false, 2), 147(0)",
                r.kind == org.lumen.menu.ResultKind.DONE && f.opt == 5 && f.log.subList(0, open.size()).equals(open)
                        && f.log.indexOf("setOpticalZoomStep(4)") > f.log.indexOf("setKstPrepare(true,2)")
                        && f.log.indexOf("setOpticalZoomStep(5)") > f.log.indexOf("setOpticalZoomStep(4)")
                        && java.util.Collections.frequency(f.log, "setKstPrepare(true,2)") == 1
                        && f.log.subList(f.log.size() - tail.size(), f.log.size()).equals(tail) && d.problems().isEmpty());
        ok("API zoom: one press per 220 ms as the screen's debounce", slept.equals(List.of(Zoom.DEBOUNCE_MS)));
        f.log.clear();
        slept.clear();
        ok("API zoom bigger x1: 95 setOpticalZoomStep(4)", d.zoom("bigger", 1).kind == org.lumen.menu.ResultKind.DONE
                && f.opt == 4 && f.log.contains("setOpticalZoomStep(4)") && slept.isEmpty());
        // at the end of the dial: nothing moves, AT_END, the session still closes
        Fake e = new Fake();
        e.opt = e.optMax;
        e.dig = e.digMax;
        Zoom ze = new Zoom(e);
        r = new DirectLens(e, ze, new LensOpen(e, ze), new LensHold(e), rec).zoom("smaller", 3);
        ok("API zoom at the smallest picture: at_end, no zoom call, the close and 147(0) still go",
                r.kind == org.lumen.menu.ResultKind.REFUSED && "at_end".equals(r.reason) && !e.log.toString().contains("ZoomStep(")
                        && e.log.contains("zoomFinish(0)") && e.log.get(e.log.size() - 1).equals("setPushPullScreenState(0)"));
        // a dial that cannot be read: nothing moves, failed, the session closes
        Fake u = new Fake();
        u.dig = 9;
        Zoom zu = new Zoom(u);
        DirectLens du = new DirectLens(u, zu, new LensOpen(u, zu), new LensHold(u), rec);
        r = du.zoom("bigger", 1);
        ok("API zoom with an unreadable dial: failed, no step, closed", r.kind == org.lumen.menu.ResultKind.FAILED
                && !u.log.toString().contains("ZoomStep(") && u.log.contains("zoomFinish(0)") && !du.problems().isEmpty());
        Fake n = new Fake();
        Zoom zn = new Zoom(n);
        ok("API zoom: an unknown direction sends nothing", new DirectLens(n, zn, new LensOpen(n, zn), new LensHold(n), rec)
                .zoom("in", 1).kind == org.lumen.menu.ResultKind.FAILED && n.log.isEmpty());
        ok("API zoom: words", DirectLens.zoomDir("bigger") == -1 && DirectLens.zoomDir("smaller") == 1 && DirectLens.zoomDir(null) == 0);

        // lens shift: the shift page, two short presses of UP (400 ms each, 150 ms apart), then the close
        Fake s = new Fake();
        Zoom zs = new Zoom(s);
        slept.clear();
        r = new DirectLens(s, zs, new LensOpen(s, zs), new LensHold(s), rec).shift("up", 2);
        List<String> want = new ArrayList<>(open);
        want.addAll(List.of("getUitiltShiftSwithStatus(true)", "getProjectorPutMode()", "getTiltShiftMovePositionPercentage(0)",
                "getTiltShiftMovePositionPercentage(1)", "getTiltShiftMoveStatus(0)", "getTiltShiftMoveStatus(1)",
                "setKstPrepare(true,1)", "getProjectorPutMode()",
                "setTiltShiftMove(1,0.0)", "setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()", "getProjectorPutMode()",
                "setTiltShiftMove(1,0.0)", "setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()", "getCurrentZoomStep2()",
                "zoomFinish(0)", "setKstPrepare(false,1)", "setPushPullScreenState(0)"));
        ok("API shift up x2: the screen's open, the shift page, where the lens stands, two presses with their stops, the close", r.kind
                == org.lumen.menu.ResultKind.DONE && s.log.equals(want));
        ok("API shift: each press held 400 ms, 150 ms apart", slept.equals(List.of(org.lumen.menu.LensPulse.SHIFT_MS,
                org.lumen.menu.LensPulse.GAP_MS, org.lumen.menu.LensPulse.SHIFT_MS)));
        Fake c = new Fake();
        c.put = 1;
        Zoom zc = new Zoom(c);
        new DirectLens(c, zc, new LensOpen(c, zc), new LensHold(c), rec).shift("left", 1);
        ok("API shift on a ceiling mount: the picture's left is the stock RIGHT move (4)", c.log.contains("setTiltShiftMove(4,0.0)")
                && !c.log.contains("setTiltShiftMove(3,0.0)"));
        Fake b = new Fake();
        b.shiftFailMove = true;
        Zoom zb = new Zoom(b);
        DirectLens db = new DirectLens(b, zb, new LensOpen(b, zb), new LensHold(b), rec);
        r = db.shift("down", 3);
        ok("API shift refused by the vendor: failed after one press, its stop sent, the close still goes",
                r.kind == org.lumen.menu.ResultKind.FAILED && java.util.Collections.frequency(b.log, "setTiltShiftMove(2,0.0)") == 1
                        && b.log.contains("setTiltShiftMove(5,0.0)") && b.log.get(b.log.size() - 1).equals("setPushPullScreenState(0)")
                        && !db.problems().isEmpty());
        Fake k = new Fake();
        Zoom zk = new Zoom(k);
        ok("API shift: an unknown direction sends nothing", new DirectLens(k, zk, new LensOpen(k, zk), new LensHold(k), rec)
                .shift("north", 1).kind == org.lumen.menu.ResultKind.FAILED && k.log.isEmpty());
        ok("API shift: words", DirectLens.shiftKey("up") == Way.UP && DirectLens.shiftKey("down") == Way.DOWN
                && DirectLens.shiftKey("left") == Way.LEFT && DirectLens.shiftKey("right") == Way.RIGHT
                && DirectLens.shiftKey(null) == null);
    }

    /** The focus steps (Focuser.pulse over HeldMotor): the stock settings' pulse, 1 or 0, 400 ms, 2, no 17. */
    static void focusPulse() throws Exception {
        List<Long> slept = new ArrayList<>();
        Fake f = new Fake();
        HeldMotor h = focusMotor(f);
        org.lumen.menu.LensPulse.Motor near = new org.lumen.menu.LensPulse.Motor() {
            @Override public void start() throws Exception { h.press(Hal.FOCUS_NEAR); }

            @Override public void stop() throws Exception { h.stop(); }
        };
        int n = org.lumen.menu.LensPulse.run(near, 3, org.lumen.menu.LensPulse.FOCUS_MS, slept::add);
        ok("API focus near x3: manualFocus(1) then 2, three times, no 17", n == 3 && f.log.equals(List.of("manualFocus(1)",
                "manualFocus(2)", "manualFocus(1)", "manualFocus(2)", "manualFocus(1)", "manualFocus(2)")) && !h.moving());
        ok("API focus: 400 ms each, 150 ms apart", slept.equals(List.of(400L, 150L, 400L, 150L, 400L)));
        f.log.clear();
        org.lumen.menu.LensPulse.run(new org.lumen.menu.LensPulse.Motor() {
            @Override public void start() throws Exception { h.press(Hal.FOCUS_FAR); }

            @Override public void stop() throws Exception { h.stop(); }
        }, 1, org.lumen.menu.LensPulse.FOCUS_MS, slept::add);
        ok("API focus far x1: manualFocus(0) then 2", f.log.equals(List.of("manualFocus(0)", "manualFocus(2)")));
        // a cut wait still stops the motor and keeps the interrupt
        f.log.clear();
        int cut = org.lumen.menu.LensPulse.run(near, 2, 400, ms -> { throw new InterruptedException(); });
        boolean flag = Thread.interrupted();
        ok("API focus cut: the stop goes, no pulse counted, the interrupt kept", cut == 0 && flag
                && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")) && !h.moving());
        // a cut pause between two pulses: the first counted, the second never starts
        f.log.clear();
        int[] calls = {0};
        cut = org.lumen.menu.LensPulse.run(near, 3, 400, ms -> { if (calls[0]++ == 1) throw new InterruptedException(); });
        flag = Thread.interrupted();
        ok("API focus cut between pulses: one counted, nothing more sent", cut == 1 && flag
                && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")));
        // a stop the vendor refuses: the run ends with it, the move stays pending for the family's retry
        f.log.clear();
        f.failing.add(2);
        boolean threw = false;
        try {
            org.lumen.menu.LensPulse.run(near, 2, 400, ms -> { });
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("API focus: a failed stop ends the run, the move pending", threw && h.moving()
                && f.log.equals(List.of("manualFocus(1)", "manualFocus(2)")));
        f.failing.clear();
        h.stop();
        // a start the vendor refuses: its stop still goes, the run ends with the failure
        Fake g = new Fake();
        HeldMotor gh = focusMotor(g);
        g.failing.add(1);
        threw = false;
        try {
            org.lumen.menu.LensPulse.run(new org.lumen.menu.LensPulse.Motor() {
                @Override public void start() throws Exception { gh.press(Hal.FOCUS_NEAR); }

                @Override public void stop() throws Exception { gh.stop(); }
            }, 2, 400, ms -> { });
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("API focus: a refused start still gets its stop, one try only", threw && g.log.equals(List.of("manualFocus(1)",
                "manualFocus(2)")) && !gh.moving());
        ok("the stock settings' focus step is 400 ms", org.lumen.menu.LensPulse.FOCUS_MS == 400 && org.lumen.menu.LensPulse.GAP_MS == 150
                && org.lumen.menu.LensPulse.SHIFT_MS == 400);
    }

    // ------------------------------------------------------------------ t20 lens shift (stock TiltShiftLensViewModel)
    /** LensOpen: the screen opening, every stock call on its own (stock gmpf wrappers return a default on failure). */
    static void lensOpen() throws Exception {
        Fake f = new Fake();
        Zoom z = new Zoom(f);
        LensOpen s = new LensOpen(f, z);
        ok("lens screen before any open: nothing to leave", s.leave() == null && f.log.isEmpty() && !s.onVendor());
        List<String> failed = s.open();
        List<String> first = new ArrayList<>(List.of("setPushPullScreenState(1)", "setTiltShiftKstAlgInfo()",
                "getUitiltShiftSwithStatus(false)"));
        first.addAll(openLog());
        ok("lens screen open: 147(1), 104, 112(false), then the zoom page", failed.isEmpty() && f.log.equals(first)
                && z.ready() && z.problem() == null && s.onVendor());
        f.log.clear();
        s.open();
        List<String> again = new ArrayList<>(List.of("getUitiltShiftSwithStatus(false)", "zoomFinish(0)"));
        again.addAll(openLog());
        ok("lens screen back in front: no second 147(1) / 104, the zoom page again", f.log.equals(again));
        f.log.clear();
        ok("lens screen leaves: 147(0) once", s.leave() == null && f.log.equals(List.of("setPushPullScreenState(0)"))
                && !s.onVendor());
        f.log.clear();
        ok("lens screen leaves twice: nothing", s.leave() == null && f.log.isEmpty());

        Fake g = new Fake();
        g.failScreenOpen = true;
        Zoom y = new Zoom(g);
        LensOpen t = new LensOpen(g, y);
        List<String> bad = t.open();
        ok("lens shift calls refused: the zoom page still opens and is ready", y.ready() && y.session()
                && g.log.containsAll(openLog()) && g.log.indexOf("zoomStart(0)") > g.log.indexOf("getUitiltShiftSwithStatus(false)"));
        ok("lens shift calls refused: each failure is named for the log", bad.size() == 3
                && bad.get(0).startsWith("setPushPullScreenState(1): ") && bad.get(1).startsWith("setTiltShiftKstAlgInfo: ")
                && bad.get(2).startsWith("getUitiltShiftSwithStatus(false): "));
        g.log.clear();
        String left = t.leave();
        ok("147(0) refused at close: named, sent once", left != null && left.startsWith("setPushPullScreenState(0): ")
                && g.log.equals(List.of("setPushPullScreenState(0)")) && t.leave() == null);

        Fake h = new Fake();
        h.dig = 9;                                                   // outside the digital range 0..6
        Zoom x = new Zoom(h);
        new LensOpen(h, x).open();
        ok("zoom reads out of range: not ready, the log names the read", !x.ready() && x.problem() != null
                && x.problem().startsWith("98 step [0, 3, 9] outside 97 range"));
        Fake k = new Fake();
        k.lim = 1;
        Zoom w = new Zoom(k);
        w.open();
        ok("limit position out of range: not ready, the log names 190", !w.ready() && "190 limit 1 of 3".equals(w.problem()));
    }

    static void lensT20() throws Exception {
        ok("front (put 0 / 2): UP 1, DOWN 2, LEFT 3, RIGHT 4",
                LensHold.direction(Way.UP, 0) == 1 && LensHold.direction(Way.DOWN, 0) == 2
                        && LensHold.direction(Way.LEFT, 2) == 3 && LensHold.direction(Way.RIGHT, 2) == 4);
        ok("ceiling (put 1 / 3): UP 2, DOWN 1, LEFT 4, RIGHT 3",
                LensHold.direction(Way.UP, 1) == 2 && LensHold.direction(Way.DOWN, 3) == 1
                        && LensHold.direction(Way.LEFT, 1) == 4 && LensHold.direction(Way.RIGHT, 3) == 3);
        Fake f = new Fake();
        LensHold h = new LensHold(f);
        h.press(Way.UP);
        ok("first press: setKstPrepare(true, 1), the put mode read, setTiltShiftMove(1, 0)",
                f.log.equals(List.of("setKstPrepare(true,1)", "getProjectorPutMode()", "setTiltShiftMove(1,0.0)")) && h.moving());
        ok("shift: after the first press setKstPrepare(false, 1) is owed (GeometryOwed)", GeometryOwed.owed(GeometryOwed.prepare(1)));
        f.log.clear();
        h.press(Way.UP);
        ok("the same direction while moving: no second move", f.log.equals(List.of("getProjectorPutMode()")));
        f.log.clear();
        ok("stop: setTiltShiftMove(5, 0) then setTiltShiftCompensation()", h.stop()
                && f.log.equals(List.of("setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()")) && !h.moving());
        f.log.clear();
        ok("stop when nothing moves: nothing sent", !h.stop() && f.log.isEmpty());
        h.press(Way.LEFT);
        f.log.clear();
        h.press(Way.RIGHT);
        ok("another direction while moving: the stop first, then the move",
                f.log.equals(List.of("getProjectorPutMode()", "setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()",
                        "setTiltShiftMove(4,0.0)")));
        f.shiftFailStop = true;
        boolean threw = false;
        try {
            h.stop();
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("a failed stop stays pending (moving) for the retry", threw && h.moving());
        f.shiftFailStop = false;
        f.log.clear();
        h.hide();
        ok("page hide: the stop, then setKstPrepare(false, 1)", f.log.equals(List.of("setTiltShiftMove(5,0.0)",
                "setTiltShiftCompensation()", "setKstPrepare(false,1)")) && !h.moving() && !h.prepared());
        ok("shift: nothing owed after the hide", !GeometryOwed.owed(GeometryOwed.prepare(1)));
        f.put = 1;
        f.log.clear();
        h.press(Way.UP);
        ok("ceiling: UP sends 2", f.log.contains("setTiltShiftMove(2,0.0)"));
        h.stop();
        f.shiftFailMove = true;
        boolean threw2 = false;
        try {
            h.press(Way.DOWN);
        } catch (IllegalStateException e) {
            threw2 = true;
        }
        f.shiftFailMove = false;
        f.log.clear();
        ok("a move that fails half way still counts as moving and gets its stop", threw2 && h.moving() && h.stop()
                && f.log.equals(List.of("setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()")));
        Fake r = new Fake();
        r.digMin = 6;
        r.digMax = 0;
        r.dig = 6;
        r.opt = 10;
        Zoom q = new Zoom(r);
        q.open();
        r.log.clear();
        ok("a reversed digital range has no digital steps: LEFT at the lens end sends nothing", q.step(1) == ZoomResult.AT_MIN
                && !r.log.toString().contains("setDigitalZoomStep"));
    }

    // ------------------------------------------------------------------ t20 argument ranges (lumen-hal ArgSpec)
    /** g0170: every iris value any model's stock offers passes the transport's argument range of 199 (GmpfCall source) */
    static void irisRange(File app) throws Exception {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"SetIrisLevel\", \"([^\"]+)\"\\)")
                .matcher(read(new File(app, "src/org/lumen/x50/projector/GmpfCall.java")));
        String spec = m.find() ? m.group(1) : "";
        for (String model : new String[] {"G0111", "G0100", "G0155", "G0170", "H0061", "H0062", "H0063"}) {
            for (String t : StockLight.of(model).irisTokens()) {
                ok(model + " iris " + t + ": " + X50MenuTokens.irisValue(t) + " is in the SetIrisLevel range " + spec,
                        org.lumen.hal.ArgSpec.matches(spec, new int[] {X50MenuTokens.irisValue(t)}));
            }
        }
    }

    static void argSpecT20() {
        int f0 = Float.floatToIntBits(0f), f1 = Float.floatToIntBits(1f);
        ok("ArgSpec single value", org.lumen.hal.ArgSpec.matches("50", new int[] {50})
                && !org.lumen.hal.ArgSpec.matches("50", new int[] {49}) && !org.lumen.hal.ArgSpec.matches("50", new int[] {}));
        ok("ArgSpec alternatives", org.lumen.hal.ArgSpec.matches("5,10;11,10;18,1", new int[] {18, 1})
                && !org.lumen.hal.ArgSpec.matches("5,10;11,10;18,1", new int[] {18, 10})
                && !org.lumen.hal.ArgSpec.matches("5,10;11,10", new int[] {5}));
        ok("ArgSpec ranges, bounds inclusive", org.lumen.hal.ArgSpec.matches("1..10", new int[] {1})
                && org.lumen.hal.ArgSpec.matches("1..10", new int[] {10}) && !org.lumen.hal.ArgSpec.matches("1..10", new int[] {0})
                && !org.lumen.hal.ArgSpec.matches("1..10", new int[] {11})
                && org.lumen.hal.ArgSpec.matches("-16..0", new int[] {-16}) && !org.lumen.hal.ArgSpec.matches("-16..0", new int[] {1}));
        ok("ArgSpec float word by its bits", org.lumen.hal.ArgSpec.matches("1..5,f:0;13,f:0", new int[] {5, f0})
                && org.lumen.hal.ArgSpec.matches("1..5,f:0;13,f:0", new int[] {13, f0})
                && !org.lumen.hal.ArgSpec.matches("1..5,f:0;13,f:0", new int[] {3, f1})
                && !org.lumen.hal.ArgSpec.matches("1..5,f:0;13,f:0", new int[] {6, f0}));
        // a float range below zero by value (the lens memory restore's hall aims)
        int fm1 = Float.floatToIntBits(-1f), fmax = Float.floatToIntBits(-5000f), fout = Float.floatToIntBits(-5000.5f);
        ok("ArgSpec float range below zero: by value, finite, bounds inclusive", org.lumen.hal.ArgSpec.error("9..10,f:-5000..5000") == null
                && org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, fm1})
                && org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {10, fmax})
                && org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {10, Float.floatToIntBits(5000f)})
                && org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, Float.floatToIntBits(-0f)})
                && !org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, fout})
                && !org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, Float.floatToIntBits(5000.5f)})
                && !org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, Float.floatToIntBits(Float.NaN)})
                && !org.lumen.hal.ArgSpec.matches("9..10,f:-5000..5000", new int[] {9, Float.floatToIntBits(Float.NEGATIVE_INFINITY)})
                && !org.lumen.hal.ArgSpec.matches("f:-5..-1", new int[] {Float.floatToIntBits(-0.5f)})
                && org.lumen.hal.ArgSpec.matches("f:-5..-1", new int[] {Float.floatToIntBits(-3f)})
                && org.lumen.hal.ArgSpec.error("f:-1..-2") != null && org.lumen.hal.ArgSpec.error("f:-0..1") != null
                && !org.lumen.hal.ArgSpec.matches("f:0..1", new int[] {Float.floatToIntBits(-0f)}));
        ok("ArgSpec float literals other than 0 by their bits", org.lumen.hal.ArgSpec.matches("f:1", new int[] {f1})
                && !org.lumen.hal.ArgSpec.matches("f:1", new int[] {1})
                && org.lumen.hal.ArgSpec.matches("2,f:0.5", new int[] {2, Float.floatToIntBits(0.5f)})
                && !org.lumen.hal.ArgSpec.matches("2,f:0.5", new int[] {2, 0}));
        ok("ArgSpec '-' = no argument word", org.lumen.hal.ArgSpec.matches("-", new int[] {})
                && !org.lumen.hal.ArgSpec.matches("-", new int[] {0}));
        ok("ArgSpec malformed: empty, reversed range, junk, empty alternative; matches nothing",
                org.lumen.hal.ArgSpec.error("") != null && org.lumen.hal.ArgSpec.error("3..1") != null
                        && org.lumen.hal.ArgSpec.error("x") != null && org.lumen.hal.ArgSpec.error("1;") != null
                        && !org.lumen.hal.ArgSpec.matches("3..1", new int[] {2}) && !org.lumen.hal.ArgSpec.matches("1", null)
                        && org.lumen.hal.ArgSpec.error("0..1,1..2") == null);
    }

    /** the HashRule constructor refuses these arguments */
    static boolean ruleRefused(String base, String... pairs) {
        try {
            new org.lumen.hal.HashRule(base, pairs);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}

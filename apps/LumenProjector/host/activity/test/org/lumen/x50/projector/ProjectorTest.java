// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import org.lumen.hal.HalLog;
import org.lumen.menu.KeystoneStep;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Host checks of LumenProjector (plain Java): the stock call sequences against a fake HAL that records every call and
 * refuses non-stock values like Gmpf does, the menu model, the eye-protection priority and static checks of the
 * sources, the manifest, the allow list and the 18 string folders.
 *   java org.lumen.x50.projector.ProjectorTest APP_DIR GSI_DIR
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
        @Override public boolean pushPullScreenState(int s) {
            if (s != 0 && s != 1) throw new IllegalArgumentException("setPushPullScreenState " + s);
            log.add("setPushPullScreenState(" + s + ")");
            if (failScreenOpen) throw new IllegalStateException("vendor refused");
            return true;
        }
        /** LensOpen: the three lens shift calls of the screen opening (147, 104, 112) throw. */
        boolean failScreenOpen;
    }

    /** A Z9X text file: apps/LumenProjector/core when the projector apps share it, else apps/LumenProjector/core. */
    static File z9xRes(File gsi, String dir, String file) {
        File shared = new File(gsi, "apps/LumenProjector/core/res/" + dir + "/" + file);
        return shared.isFile() ? shared : new File(gsi, "apps/LumenProjector/core/res/" + dir + "/" + file);
    }

    /** apps: the folders next to the app (the app itself is the layered copy test/run.sh makes) */
    static File APPS;

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]);
        File gsi = new File(a[1]);
        APPS = new File(gsi, "apps");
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
        afCard(app, gsi);
        statics(app, gsi);
        staticsT20(app, gsi);
        stockLight(app);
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

    /** The stock remote overlay's lens moves (SystemUI FocusAdjust): 17 at open, 1 / 0 at DOWN, 2 at UP. */
    static void focusHold() throws Exception {
        Fake f = new Fake();
        FocusHold h = new FocusHold(f);
        h.enter();
        ok("overlay open = manualFocus(17) (stock showFocusAdjust)", f.log.equals(List.of("manualFocus(17)")) && !h.moving());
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
        for (int bad : new int[] {2, 3, 7, 14, 17, -1}) {
            f.log.clear();
            boolean r = false;
            try {
                h.press(bad);
            } catch (IllegalArgumentException e) {
                r = true;
            }
            ok("focus direction " + bad + " refused, nothing sent", r && f.log.isEmpty() && !h.moving());
        }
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
        ok("Lumen overlay times: watchdog 700 ms, retry 200 ms x 10 (no idle close: 2026-11-28)",
                FocusHold.WATCHDOG_MS == 700 && FocusHold.STOP_RETRY_MS == 200
                        && FocusHold.STOP_RETRIES == 10);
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
        ok("placement radios in the X50 tree order: Auto, desk, ceiling", java.util.Arrays.equals(Sequences.PLACEMENTS,
                new Placement[] {Placement.AUTO, Placement.DESK, Placement.CEILING}));
        for (int pm = 0; pm <= 3; pm++) {
            ok("Auto checked whatever the put mode " + pm + " (desk / ceiling unchecked)",
                    Sequences.shownPlacement(true, pm) == Placement.AUTO);
            ok("no Auto: put mode " + pm + " = " + (Sequences.isCeiling(pm) ? "ceiling" : "desk"), Sequences.shownPlacement(false, pm)
                    == (Sequences.isCeiling(pm) ? Placement.CEILING : Placement.DESK));
        }
        ok("no radio for a put mode outside 0..3", Sequences.shownPlacement(false, 7) == null && Sequences.shownPlacement(false, -1) == null);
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
            ok("leaving Auto by ceiling from put " + pm + ": setAutoReverse(false) then put mode " + c, !f.auto && Sequences.isCeiling(c)
                    && f.log.indexOf("setAutoReverse(false)") >= 0
                    && f.log.indexOf("setAutoReverse(false)") < f.log.indexOf("setProjectorPutMode(" + c + ")"));
            ok("ceiling under Auto: the confirm rule reads the put mode only (" + pm + ")",
                    Sequences.ceilingNeedsConfirm(pm) == !Sequences.isCeiling(pm));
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
        ok("corner move = probe (16, 64) then 16, 15, 64", Sequences.cornerMove(f, 0, KeystoneDir.RIGHT, st.x(), st.y()) == CornerResult.MOVED
                && f.log.equals(List.of("getCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate",
                "getCorrectKeystoneFullPiont(0)", "setCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate")));
        ok("right = +6 on x of [0][0], nothing else", f.grid.x[0] == 106 && f.grid.y[0] == 100 && f.grid.x[10] == 1000);
        Sequences.cornerMove(f, 0, KeystoneDir.UP, st.x(), st.y());
        ok("up = -3.375 rounded on y", f.grid.y[0] == 97);
        Sequences.cornerMove(f, 0, KeystoneDir.DOWN, st.x(), st.y());
        ok("down = +3.375 rounded on y", f.grid.y[0] == 100);
        Sequences.cornerMove(f, 2, KeystoneDir.LEFT, st.x(), st.y());
        ok("corner 2 = grid [1][1] (index 10)", f.grid.x[10] == 994);
        ok("corner order 0, 1, 10, 9 (stock focus points)", java.util.Arrays.equals(Keystone.CORNER, new int[] {0, 1, 10, 9}));
        f.log.clear();
        f.checkOk = false;
        ok("limit: no apply", Sequences.cornerMove(f, 1, KeystoneDir.LEFT, st.x(), st.y()) == CornerResult.LIMIT
                && !f.log.contains("setCorrectKeystoneFullPiont(0)"));
        f.checkOk = true;
        refused = false;
        try {
            Keystone.move(new Keystone.Grid(1), 0, KeystoneDir.UP, st.x(), st.y());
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
                && "pm_performance_desc".equals(Mt9681Features.confirmFor(org.lumen.menu.FeatureId.PICTURE_MODE, "performance", null, null, 29)));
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
        ok("read-back names of stock ids outside the list", Menu.pictureModeKey(ModelMenu.X50, 1).equals("pm_standard")
                && Menu.pictureModeKey(ModelMenu.X50, 7).equals("pm_movie") && Menu.pictureModeKey(ModelMenu.X50, 5).equals("pm_performance")
                && Menu.pictureModeKey(ModelMenu.X50, 26).equals("pm_hdr_vivid"));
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

    static void stockLight(File app) throws Exception {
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
        String gm = gmpfView(new File(app, "src/org/lumen/x50/projector"));
        String[][] guarded = {{"lightLevel", "stockGuard(FeatureId.LAMP, \"lightLevel\");"},
                {"lightLevelSet", "stockGuard(FeatureId.LAMP, \"lightLevelSet\");"},
                {"lensDispMode", "boostGuard(\"lensDispMode\");"},
                {"dynamicBlack", "stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, \"dynamicBlack\");"},
                {"dynamicBlackSet", "stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, \"dynamicBlackSet\");"},
                {"irisLevel", "stockGuard(FeatureId.PICTURE_IRIS, \"irisLevel\");"},
                {"irisLevelSet", "stockGuard(FeatureId.PICTURE_IRIS, \"irisLevelSet\");"}};
        for (String[] f : guarded) {
            int at = gm.indexOf(" " + f[0] + "(");
            int body = at < 0 ? -1 : gm.indexOf("{", at);
            String first = body < 0 ? "" : gm.substring(body + 1, gm.indexOf("\n", gm.indexOf("\n", body) + 1)).trim();
            ok("stock light: Gmpf." + f[0] + " starts with " + f[1], first.equals(f[1]));
        }
        // x50-iris: only a stock iris value reaches 199 (the transport's ArgSpec checks again)
        int irisSet = gm.indexOf(" irisLevelSet(");
        ok("Gmpf.irisLevelSet: a value outside the stock map throws before the transact", irisSet > 0
                && gm.indexOf("if (!Sequences.isIrisLevel(level)) throw new IllegalArgumentException(", irisSet) > irisSet
                && gm.indexOf("if (!Sequences.isIrisLevel(level)) throw new IllegalArgumentException(", irisSet)
                        < gm.indexOf("call(Call.SET_IRIS_LEVEL", irisSet));
        // quick-3d-x50: only a stock 3D format reaches 22 / 23 (the transport's ArgSpec checks again)
        int en3 = gm.indexOf(" enable3d(int format)"), to2 = gm.indexOf(" enable3dTo2d(int format)");
        String en3If = "if (format < FORMAT_OFF || format > FORMAT_FRAME_PACKING) {", to2If = "if (format != FORMAT_SBS && format != FORMAT_TB) {";
        ok("Gmpf.enable3d: a format outside 1..4 throws before the transact", en3 > 0 && gm.indexOf(en3If, en3) > en3
                && gm.indexOf(en3If, en3) < gm.indexOf("call(Call.ENABLE_3D, p -> p.writeByte((byte) format), Parcel::readBoolean)", en3));
        ok("Gmpf.enable3dTo2d: only 2 and 3, before the transact", to2 > 0 && gm.indexOf(to2If, to2) > to2
                && gm.indexOf(to2If, to2) < gm.indexOf("call(Call.ENABLE_3D_TO_2D, p -> p.writeByte((byte) format), Parcel::readBoolean)", to2));
        ok("Gmpf.format3dSupported = stock isSupport3DIn4K: is3DFormatSupported((byte) 0)",
                gm.contains("call(Call.IS_3D_FORMAT_SUPPORTED, p -> p.writeByte((byte) 0), Parcel::readBoolean)"));
        ok("Gmpf implements the 3D HAL with the stock reads", gm.contains("call(Call.GET_CURRENT_3D_FORMAT, null, Parcel::readByte)")
                && gm.contains("call(Call.IS_3D_TO_2D_ENABLED, null, Parcel::readBoolean)") && gm.contains("call(Call.IS_VIDEO_PLAYING, null, Parcel::readBoolean)")
                && gm.contains("call(Call.GET_HDR_TYPE, null, Parcel::readInt)"));
        ok("stock light: the guards ask StockLight with ro.boot.xgimi.modelname", gm.contains("    private static void stockGuard("
                + "FeatureId row, String what) {\n        String m = App.bootModel();\n        if (!StockLight.has(m, row)) throw new "
                + "IllegalStateException(") && gm.contains("    private static void boostGuard(String what) {\n        String m = "
                + "App.bootModel();\n        if (!StockLight.boost(m)) throw new IllegalStateException("));
        String ma = new String(java.nio.file.Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/MenuActivity.java").toPath()), "UTF-8");
        // four row walks (list, toggles, sliders, the rows) and the placement read's gate
        ok("stock light: the old menu lists Menu.rows(App.bootModel()) only", !ma.contains("Menu.rows()") && ma.split("Menu\\.rows\\(App\\.bootModel\\(\\)\\)", -1).length == 5);
        ok("stock light: the old menu reads no dynamic black without the stock row",
                ma.contains("if (!StockLight.has(App.bootModel(), FeatureId.PICTURE_DYNAMIC_BLACK)) return;"));
        ok("stock light: the old menu reads and sends the light with the model's Boost rule",
                ma.contains("Sequences.lightRead(hal, StockLight.boost(App.bootModel()))")
                        && ma.contains("Sequences.lightSend(hal, want, StockLight.boost(App.bootModel()))"));
        String ap = new String(java.nio.file.Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/App.java").toPath()), "UTF-8");
        ok("stock light: App.bootModel reads ro.boot.xgimi.modelname", ap.contains("return SystemProperties.get(\"ro.boot.xgimi.modelname\", \"\");"));
        // the app (and with it the shared remote pairing, lumen-remote) runs only on an X50 family image: GmpfModel.of
        // over the image's codename and both model props, never the hash rule alone (gmpf_model_mutate remote_any_device)
        int x50 = ap.indexOf("static boolean isX50() {");
        String isX50 = x50 < 0 ? "" : ap.substring(x50, ap.indexOf("}", x50));
        ok("App.isX50 is GmpfModel.of(ro.lumen.device, ro.boot.xgimi.modelname, ro.xgimi.modelname) only",
                isX50.contains("return GmpfModel.of(SystemProperties.get(\"ro.lumen.device\", \"\"),") && !isX50.contains("ruleOf")
                        && !isX50.contains("||"));
        ok("the remote pairing starts after the X50 check", ap.indexOf("if (!isX50()) {") > 0
                && ap.indexOf("RemotePairing.install(this, new X50RemoteHost());") > ap.indexOf("if (!isX50()) {"));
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
        ok("pixel: corner 1 right = +1 on x, the same stock calls", Sequences.cornerMove(f, 1, KeystoneDir.RIGHT, s.x(), s.y())
                == CornerResult.MOVED && f.grid.x[1] == 3701 && f.grid.y[1] == 50 && f.log.equals(List.of(
                "getCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate", "getCorrectKeystoneFullPiont(0)",
                "setCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate")));
        Sequences.cornerMove(f, 1, KeystoneDir.UP, s.x(), s.y());
        ok("pixel: up = -1 on y (stock: 3 or 4)", f.grid.y[1] == 49 && f.grid.x[1] == 3701);
        Sequences.cornerMove(f, 2, KeystoneDir.LEFT, s.x(), s.y());
        Sequences.cornerMove(f, 2, KeystoneDir.DOWN, s.x(), s.y());
        ok("pixel: corner 2 left / down = -1 x, +1 y of grid [1][1], nothing else",
                f.grid.x[10] == 3599 && f.grid.y[10] == 2101 && f.grid.x[1] == 3701 && f.grid.y[1] == 49);
        // a vendor that accepts a 1 px move but not 6 px (the corner a stock step from its limit)
        f.checkLimitX = 3703;
        f.log.clear();
        ok("pixel probe asks for the pixel move: 1 px still moves", Sequences.cornerCanMove(f, 1, KeystoneDir.RIGHT, s.x(), s.y()));
        s.toggle();
        ok("standard probe at the same place: the limit", !Sequences.cornerCanMove(f, 1, KeystoneDir.RIGHT, s.x(), s.y())
                && Sequences.cornerMove(f, 1, KeystoneDir.RIGHT, s.x(), s.y()) == CornerResult.LIMIT && f.grid.x[1] == 3701);
        f.checkLimitX = Integer.MAX_VALUE;
        Sequences.cornerMove(f, 1, KeystoneDir.RIGHT, s.x(), s.y());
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
        ok("39 rows: the legacy projector activity has no statistics switch", Menu.rows().size() == 39
                && Menu.rowOf("STATS") == null);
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
        ok("sleep choices cycle 0 15 30 60 90 120", Menu.sleepStep(0, 1) == 15 && Menu.sleepStep(120, 1) == 0
                && Menu.sleepStep(0, -1) == 120 && Menu.sleepStep(42, 1) == 15);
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

    /**
     * rs30-parity-projection: what the host tests cannot reach (Gmpf, the adapter's refusal, the copied texts): the
     * value guards of the new calls, the lens memory model guard, the game refusal wiring and the rotation texts equal
     * to the Z9X app's.
     */
    static void projectionGuards(String gmpf, File src, File app) throws Exception {
        ok("185 types: zoom, shift and the keystone window only", gmpf.contains(
                "if (type != Hal.PREPARE_ZOOM && type != Hal.PREPARE_SHIFT && type != GeometryHal.PREPARE_KEYSTONE) {")
                && GeometryHal.PREPARE_KEYSTONE == 0 && Hal.PREPARE_ZOOM == 2 && Hal.PREPARE_SHIFT == 1);
        ok("134: direction 5 or 6 only", gmpf.contains(
                "if (direction != GeometryHal.ROTATE_CLOCKWISE && direction != GeometryHal.ROTATE_COUNTER) {")
                && GeometryHal.ROTATE_CLOCKWISE == 5 && GeometryHal.ROTATE_COUNTER == 6);
        ok("134: a multiple of 0.5 degree from 0.5 to the widest dial", gmpf.contains(
                "if (!(angle >= GeometryHal.ROTATE_STEP && angle <= GeometryHal.ROTATE_MAX) || steps != Math.round(steps)) {")
                && GeometryHal.ROTATE_STEP == 0.5f && GeometryHal.ROTATE_MAX == 90f);
        ok("134 writes the direction, then the float", gmpf.contains("p -> { p.writeInt(direction); p.writeFloat(angle); }"));
        ok("142 reads the stock parcelable: size, then min, max, cur, start", gmpf.contains(
                "float[] v = {p.readFloat(), p.readFloat(), p.readFloat(), p.readFloat()};")
                && gmpf.contains("if (size < 20) throw new IllegalStateException(\"ScreenRotationInfo_st of \""));
        // g0170: every call behind the firmware guard (GmpfFirmware.LENS_MEMORY); where the row shows is the menu layer's
        // (2026-12-04: the RS30 Flagships too), so no model table guard any more
        ok("lens memory: every call behind the firmware guard", countCode(gmpf, "extraGuard(FeatureId.ZOOM_MEMORY, ") == 0
                && countCode(gmpf, "firmwareGuard(FeatureId.ZOOM_MEMORY, ") == 0
                && countCode(gmpf, "firmwareGuard(null, GmpfFirmware.LENS_MEMORY, Iface.FOCUS, ") == 6
                && countCode(gmpf, "lensId(\"lens") == 4 && countCode(gmpf, "lensJson(\"lens") == 2
                && gmpf.contains("if (id < LensMemoryHal.ID_MIN || id > LensMemoryHal.ID_MAX) throw")
                && gmpf.contains("if (json == null || json.length() > LensMemoryHal.JSON_MAX) throw"));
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
                && org.lumen.menu.MenuSpec.module(org.lumen.menu.FeatureId.FOCUS_GUIDE));
        String f = read(new File(src, "Mt9681Features.java"));
        ok("game refusal: blocked() from the last read", f.contains(
                "if (gameFast && GAME_FAST_REFUSED.contains(feature)) return Note.toast(gameFastText(feature));")
                && countCode(f, "gameFast = gameFastNow();") == 1);
        ok("picture settings page: blocked() from the page reads of the last read, after the game refusal",
                f.contains("        return PictureSettingsRule.blocked(X50ProPictureRows.PICTURE_PAGES, feature, pageReads);")
                && countCode(f, "pageReads = proRows.readPage();") == 1 && f.contains("        return locked(feature, now);\n")
                && f.indexOf("return Note.toast(gameFastText(feature));") < f.indexOf("PictureSettingsRule.blocked(X50ProPictureRows"));
        ok("game refusal: Auto keystone now reads again before it runs", f.contains(
                "if (GAME_FAST_REFUSED.contains(action) && gameFastNow()) return Result.refused(gameFastText(action), null);"));
        String corner = read(new File(src, "CornerActivity.java")), rot = read(new File(src, "RotateActivity.java"));
        ok("game refusal: the corner and rotation pages check first", corner.contains("if (GeometrySession.gameFast(gmpf)) {")
                && rot.contains("if (GeometrySession.gameFast(HAL)) {")
                && rot.indexOf("GeometrySession.gameFast(HAL)") < rot.indexOf("SESSION.open();"));
        ok("game refusal: the stock toast of each page (manual keystone, rotation)",
                corner.contains("TvFocus.toast(this, R.string.game_fast_keystone, false);")
                && rot.contains("MAIN.post(() -> leave(R.string.game_fast_rotation));"));
        ok("corner page: drawn by the shared stock-like CornerView with every probed direction (no text overlay)",
                corner.contains("        view = new CornerView(this);\n") && corner.contains("        root.addView(view, ")
                && corner.contains("        setContentView(root);")
                && corner.contains("        view.show(corner, Boolean.TRUE.equals(can.get(KeystoneDir.UP)), Boolean.TRUE.equals(can.get(KeystoneDir.DOWN)),\n"
                        + "                Boolean.TRUE.equals(can.get(KeystoneDir.LEFT)), Boolean.TRUE.equals(can.get(KeystoneDir.RIGHT)));")
                && !corner.contains("TextView") && !corner.contains("IconText"));
        ok("corner page: the stock window session", corner.contains("new GeometrySession(gmpf, GeometrySession.Kind.KEYSTONE)")
                && countCode(corner, "session.open();") == 1 && countCode(corner, "session.close();") == 1
                && countCode(corner, "session.key();") == 1);
        // pixel steps on the corner page (org.lumen.menu.KeystoneStep)
        ok("corner page: the stock step of the unit's feature.xml (MIRA y 3.0), read off the main thread",
                corner.contains("        worker.execute(this::readStep);\n")
                && corner.contains("        KeystoneStep s = KeystoneStep.of(RealCinema.featureXml(model));\n")
                && corner.contains("    private KeystoneStep step = KeystoneStep.stock();\n"));
        ok("corner page: hold OK switches pixel steps, a short OK (released) is the next corner",
                corner.contains("                    == OkPress.HOLD) togglePixel();\n")
                && corner.contains("                    == OkPress.SHORT) {\n                corner = Keystone.next(corner);\n")
                && countCode(corner, "Keystone.next(corner)") == 1 && countCode(corner, "togglePixel();") == 1);
        ok("corner page: every move and every arrow probe takes the step of now",
                corner.contains("if (Sequences.cornerMove(hal, c, d, sx, sy) == CornerResult.LIMIT)")
                && corner.contains("ok = Sequences.cornerCanMove(hal, c, d, sx, sy);")
                && countCode(corner, "final float sx = step.x(), sy = step.y();") == 2);
        ok("corner page: the new step is probed again and shown", corner.contains("        boolean on = step.toggle();\n")
                && corner.indexOf("boolean on = step.toggle();") < corner.indexOf("        probe();\n    }\n\n    @Override protected void onNewIntent")
                && corner.contains("        view.setPixelSteps(step.pixel());\n"));
        String[] locs = {"", "-ar", "-be", "-de", "-es", "-fr", "-it", "-ja", "-kk", "-ko", "-pl", "-pt", "-pt-rBR", "-ru", "-tr",
                "-uk", "-zh-rCN", "-zh-rTW"};
        for (String loc : locs) {
            String mine = read(new File(app, "res/values" + loc + "/strings_projection.xml"));
            String z9x = read(new File(APPS, "LumenProjector/core/res/values" + loc + "/strings_stock.xml"));
            for (String n : new String[]{"rot_title", "rot_unavailable", "rot_hint", "rot_limit", "rot_refused"}) {
                String k = "<string name=\"" + n + "\">";
                int a = mine.indexOf(k), b = z9x.indexOf(k);
                ok("rotation text " + n + loc + " = the Z9X app's", a > 0 && b > 0
                        && mine.substring(a, mine.indexOf("</string>", a)).equals(z9x.substring(b, z9x.indexOf("</string>", b))));
            }
            for (String n : new String[]{"game_fast_ak", "game_fast_keystone", "game_fast_zoom", "game_fast_rotation"}) {
                ok("game refusal text " + n + " in values" + loc, mine.contains("<string name=\"" + n + "\">"));
            }
            ok("no catch-all game refusal text in values" + loc, !mine.contains("game_fast_refused"));
        }
    }

    /** A file, a strings file as the APK resolves it (aliases of lumen-common-strings followed, Check.strings). */
    static String read(File f) throws Exception {
        return f.getParentFile().getName().startsWith("values") && f.getName().endsWith(".xml") ? Check.strings(f) : Check.read(f);
    }

    /** The module lines of an app recipe (*.layers), in order. */
    static java.util.List<String> moduleLines(String recipe) {
        java.util.List<String> m = new java.util.ArrayList<>();
        for (String l : recipe.split("\n")) if (l.startsWith("module ")) m.add(l.trim());
        return m;
    }

    /**
     * The autofocus card on the MT9681 app (2026-12-09): the vendor's focus callback from the app's start, one sink for
     * the wall colour messages and the card, the core card through X50AfCard, the recipe carrying the core files.
     */
    static void afCard(File app, File gsi) throws Exception {
        File src = new File(app, "src/org/lumen/x50/projector");
        String appSrc = read(new File(src, "App.java")), wall = read(new File(src, "X50WallColor.java")),
                ev = read(new File(src, "X50FocusEvents.java")), host = read(new File(src, "X50AfCard.java")),
                seq = read(new File(src, "Sequences.java")),
                recipe = read(new File(gsi, "vendors/xgimi/platforms/mt9681/app/LumenProjector.core"));
        int create = appSrc.indexOf("public void onCreate()"), inst = appSrc.indexOf("X50FocusEvents.install(this);");
        ok("af card: the focus callback is registered at the app's start", create >= 0 && inst > create
                && appSrc.indexOf("X50FocusEvents.install(this);", inst + 1) < 0);
        ok("af card: again at SCREEN_ON (new vendor binder)", appSrc.contains("X50FocusEvents.onScreenOn();"));
        ok("af card: the wall colour start keeps the one sink", wall.contains("g.focusCallbackSet(X50FocusEvents::onEvent)")
                && !wall.contains("focusCallbackSet(WallColor::onFocusEvent)"));
        ok("af card: wall colour messages first, every other event to the card",
                ev.indexOf("WallColor.onFocusEvent(type, value)") >= 0
                        && ev.indexOf("WallColor.onFocusEvent(type, value)") < ev.indexOf("AfCardOverlay.onFocusEvent(type)")
                        && ev.contains("AfCardOverlay.install(new X50AfCard(c));"));
        ok("af card: the three sends through Sequences", host.contains("Sequences.afCardOpen(new Gmpf())")
                && host.contains("Sequences.afCardClosed(new Gmpf())") && host.contains("Sequences.afStop(new Gmpf())")
                && seq.contains("h.focusCardStatus(Hal.FOCUS_STATUS_CARD_OPEN);"));
        ok("af card: the recipe takes the core card", recipe.contains("\nsrc/org/lumen/projector/AfCardOverlay.java\n")
                && recipe.contains("\nsrc/org/lumen/projector/AfCardHost.java\n")
                && recipe.contains("\nsrc/org/lumen/projector/AfAfter.java\n")
                && recipe.contains("\nsrc/org/lumen/projector/AfCardWindow.java\n"));
        // the auto keystone screen (2026-12-10): the core AkScreen takes 105 .. 118 before the card, answers through
        // X50AkHost (Sequences.akShown = uiAkDisplay), draws the boards; the card stays off it
        String ak = read(new File(src, "X50AkHost.java"));
        ok("ak screen: installed at the start with this app's host", ev.contains("AkScreen.install(c, new X50AkHost());")
                && ev.indexOf("AkScreen.install(c, new X50AkHost());") < ev.indexOf("register(0);"));
        ok("ak screen: wall colour first, then the screen, then the card", ev.indexOf("WallColor.onFocusEvent(type, value)")
                < ev.indexOf("if (AkScreen.onFocusEvent(type, value)) return;")
                && ev.indexOf("if (AkScreen.onFocusEvent(type, value)) return;") < ev.indexOf("AfCardOverlay.onFocusEvent(type)"));
        ok("ak screen: acks through Sequences on the HAL thread, boards, no standby", ak.contains("Sequences.akShown(g, type);")
                && ak.contains("HalThread.post(") && ak.contains("@Override public boolean boards() { return true; }")
                && ak.contains("@Override public boolean standby() { return false; }")
                && seq.contains("    static void akShown(Hal h, int type) throws Exception {\n        h.uiAkDisplay(type);\n    }"));
        ok("ak screen: no autofocus card over it", host.contains("@Override public boolean akActive() { return AkScreen.isActive(); }")
                && host.contains("@Override public boolean screenTaken() { return AkScreen.isActive(); }"));
        for (String f : new String[] {"AkHost", "AkSteps", "AkLayout", "AkBoards", "AkPatternSpec", "AkPatternRenderer",
                "AkWarpView", "AkNotices", "AkScreen"}) {
            ok("ak screen: the recipe takes ak/" + f, recipe.contains("\nsrc/org/lumen/projector/ak/" + f + ".java\n"));
        }
        String bridge = read(new File(src, "X50SetupBridge.java"));
        ok("ak screen: Setup's picture step sees it and waits (first-run auto keystone)",
                bridge.contains("b.putBoolean(\"akOverlay\", AkScreen.isActive());")
                        && bridge.contains("if (AkScreen.isActive() || !KST_RUNNING.compareAndSet(false, true)) return err(\"busy\");")
                        && countCode(bridge, "AkScreen.isActive()") == 4);
        ok("no four-corner screen on a model without the row (G0153): neither the Setup bridge nor the activity opens it",
                bridge.contains("                if (ModelMenu.lacks(App.bootModel(), org.lumen.menu.FeatureId.KEYSTONE_MANUAL)) {\n"
                        + "                    return err(\"unsupported\");")
                && read(new File(src, "CornerActivity.java")).contains("        if (ModelMenu.lacks(App.bootModel(), org.lumen.menu.FeatureId.KEYSTONE_MANUAL)) {\n"
                        + "            finish();"));
        ok("ak screen: not the HalController host", !recipe.contains("ControllerAkHost") && !recipe.contains("ak/AkOverlay.java"));
        ok("ak screen: its texts in every locale of the app", recipe.contains("\nres/values/strings_ak.xml\n")
                && recipe.contains("\nres/values-zh-rTW/strings_ak.xml\n") && recipe.split("/strings_ak.xml\n", -1).length == 19);
        ok("af card: the adapter has no window of its own (the core's AfCardWindow)", !host.contains("addView(")
                && !host.contains("import android.view."));
        // the idle time starts the screensaver on this family too (no IdleOwner here): lumen-system ScreensaverIdle once
        ok("screensaver: the idle path is set once at the app's start", appSrc.contains(
                "if (org.lumen.system.ScreensaverIdle.apply(this)) p.edit().putBoolean(\"idle_v1\", true).apply();")
                && appSrc.indexOf("new Thread(this::screensaverAtIdleOnce, \"lumen-screensaver-idle\").start();") > create);
    }

    static void statics(File app, File gsi) throws Exception {
        File src = new File(app, "src/org/lumen/x50/projector");
        String gmpf = gmpfView(src);
        String seq0 = read(new File(src, "Sequences.java"));
        StringBuilder rest = new StringBuilder();
        for (File f : src.listFiles()) if (!f.getName().matches("Gmpf.java|GmpfCall.java|GmpfIface.java|HalCodes.java")) rest.append(read(f));
        String r = rest.toString();
        // the shared menu's adapter (Mt9681Features with its sections X50*Rows and X50MenuTokens, apps/core/lumen-menu, and
        // the table of the option Same contrast and DBLE everywhere, PictureHoldTable)
        // is the second sender of a few stock sequences: the one-call-site checks below count the old menu without it
        // and hold the adapter to exactly one site each
        StringBuilder adapter = new StringBuilder();
        String rNoAd = r;
        for (File f : src.listFiles()) {
            if (!f.getName().matches("Mt9681Features\\.java|X50MenuTokens\\.java|X50\\w*Rows\\w*\\.java|PictureHoldTable\\.java")) continue;
            String t = read(f);
            adapter.append(t);
            rNoAd = rNoAd.replace(t, "");
        }
        String adapterSrc = adapter.toString();
        ok("only Gmpf names the transport", !r.contains("ServiceManager") && !r.contains("transact(")
                && !java.util.regex.Pattern.compile("\\bParcel\\b").matcher(r).find());
        for (String m : new String[] {"setHumanDetectOnOffEx", "uiHeartBeat", "getAmbientLight",
                "getCurHwCurrent", "setDlpLumensComponent", "setCommonCmd", "setLightOnOff",
                "setALOnOff", "getALOnOff",
                "setTiltShiftSpeed", "caliTiltShiftPosition", "setShiftProfessionalMode", "generateLogoByTrapezoid",
                "setDynamicBlackTypeEx", "setDispLumensLevel"}) {
            ok("never names " + m, !gmpf.contains(m) || gmpf.contains("Never here") && countCode(gmpf, m) == 0);
        }
        {
            // rs232-parental (2026-11-19, RS-232 exactly as stock): setConsoleCmd only as the stock report of a menu
            // change to the port, sent from one place (X50SerialRows.reported), never from a feature row
            ok("setConsoleCmd only through serialSync", countCode(gmpf, "Call.SET_CONSOLE_CMD") == 1);
        }
        {
            // PowerManager goToSleep only as stock xgimiPrepareSleep's gotoSleep(0, 0) and the stock light
            // standby's gotoSleep(4, 2), wakeUp only as its end wakeUp(2): one call site each
            ok("goToSleep only as the stock (0, 0) of SleepHal.vendorSleep and (4, 2) of SleepHal.lightSleep",
                    countCode(gmpf, "Call.GO_TO_SLEEP") == 2
                    && gmpf.contains("call(Call.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_STR); p.writeInt(SleepHal.TYPE_PREPARE); }, p -> null);")
                    && gmpf.contains("call(Call.GO_TO_SLEEP, p -> { p.writeInt(SleepHal.MODE_LIGHT); p.writeInt(SleepHal.TYPE_LIGHT); }, p -> null);"));
            ok("wakeUp only as the stock light standby's wakeUp(2) of SleepHal.lightWake", countCode(gmpf, "Call.WAKE_UP") == 1
                    && gmpf.contains("call(Call.WAKE_UP, p -> p.writeInt(SleepHal.WAKE_LIGHT), Parcel::readInt);"));
        }
        // rs30-parity-picture: the light-source mode only as the stock colour temperature row sends it (BrightnessRepository
        // choiceLedMode): one Call, behind the colour temperature guard, one of the four stock modes, never anything else
        int lightModeSet = gmpf.indexOf(" lightModeSet(int mode)");
        ok("4 setDlpLumensMode: only the colour temperature, one of its stock modes", countCode(gmpf, "Call.SET_DLP_LUMENS_MODE") == 1
                && lightModeSet > 0 && gmpf.indexOf("extraGuard(FeatureId.PICTURE_COLOR_TEMP, \"lightModeSet\")", lightModeSet) > lightModeSet
                && gmpf.indexOf("COLOR_TEMP_VALUES, mode) == null", lightModeSet) > lightModeSet
                && gmpf.indexOf("COLOR_TEMP_VALUES, mode) == null", lightModeSet) < gmpf.indexOf("call(Call.SET_DLP_LUMENS_MODE", lightModeSet)
                && java.util.Arrays.equals(ProPictureSequences.COLOR_TEMP_VALUES, new int[]{0, 16, 24, 17, 17, 17})
                && java.util.Arrays.equals(ProPictureSequences.COLOR_TEMP_TOKENS, new String[]{"standard", "movie", "d65", "balanced", "warm", "fresh"}));
        // the family picture calls of GmTvManager take the window 0 first, as stock sends them; the senior colour strength 0..2
        ok("the family picture calls: window 0, eleven of them", ProPictureHal.WINDOW == 0
                && gmpf.contains("    private static final int W = ProPictureHal.WINDOW;") && countCode(gmpf, "p.writeInt(W)") == 11);
        ok("182 setElderColorLevel: the three stock strengths only",
                gmpf.contains("if (level < 0 || level > ElderColorRule.MAX_LEVEL) throw new IllegalArgumentException(\"senior colour \" + level);")
                && ProPictureSequences.ELDER_TOKENS.length == 4 && org.lumen.menu.ElderColorRule.MAX_LEVEL == 2);
        // rs30-power: the light of the stock Turn off screen and of the power key's relight, the only screen on / off calls:
        // 168 (false, 1), 27 (a false only as 168's fallback, LightSequences), 66 with true only, the reads 28 / 67;
        // 168 also as the stock HDMI player's source switch blank (on, 4) of X50SwitchScreen
        ok("the screen calls: exactly the five light Calls, 66 true only", countCode(gmpf, "\"setHumanDetectScreenOnOff\", \"1\")") == 1
                && countCode(gmpf, "Call.SET_HUMAN_DETECT_SCREEN_ON_OFF") == 1
                && gmpf.contains("call(Call.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);")
                && countCode(gmpf, "\"setScreenOnOffWithAction\", \"0,1;0..1,4\")") == 1 && countCode(gmpf, "\"setScreenOnOff\", \"0..1\")") == 1
                && countCode(gmpf, "Call.SET_SCREEN_ON_OFF_WITH_ACTION") == 2
                && gmpf.contains("p -> { p.writeBoolean(on); p.writeInt(org.lumen.hdmi.SwitchBlank.ACTION_SWITCH_SOURCE); }")
                && countCode(gmpf, "Call.SET_SCREEN_ON_OFF,") == 1
                && countCode(gmpf, "Call.GET_SCREEN_ON_OFF,") == 1 && countCode(gmpf, "Call.GET_HUMAN_DETECT_SCREEN_ON_OFF,") == 1);
        // t20 decision: the stock reset's 11 / 63 / 88 and the light level 6 / 7 / 152, each with fixed arguments
        ok("t20 rows", gmpf.contains("CORRECT_KEYSTONE(Iface.DISPLAY, 11, \"correctKeystone\", \"50\")")
                && gmpf.contains("ZOOM_CONTROL(Iface.DISPLAY, 63, \"zoomControl\", \"5,10;11,10;12,10;13,10;18,1\")")
                && gmpf.contains("SET_TILT_SHIFT_MOVE(Iface.FOCUS, 88, \"setTiltShiftMove\", \"1..5,f:0;9..10,f:-5000..5000;13,f:0;18..21,f:20\")")
                && gmpf.contains("SET_DLP_LUMENS_LEVEL(Iface.DISPLAY, 6, \"setDlpLumensLevel\", \"1..11\")")
                && gmpf.contains("GET_DLP_LUMENS_LEVEL(Iface.DISPLAY, 7, \"getDlpLumensLevel\", \"-\")")
                && gmpf.contains("GET_LENS_DISP_MODE(Iface.DISPLAY, 152, \"getLensDispMode\", \"-\")"));
        // x50-picture-stock: the stock Boost switch (151 0 / 1, 127 read) and the dynamic black level tuning (192 / 193)
        ok("Boost and tuning rows", gmpf.contains("SET_LENS_DISP_MODE(Iface.DISPLAY, 151, \"setLensDispMode\", \"0..1\")")
                && gmpf.contains("IS_IMAX_VIDEO_PLAYING(Iface.TV, 127, \"isImaxVideoPlaying\", \"-\")")
                && gmpf.contains("GET_VIBRANT_HDRX_COEFF(Iface.DISPLAY, 192, \"getVibrantHDRXCoeff\", \"-\")")
                && gmpf.contains("SET_VIBRANT_HDRX_COEFF(Iface.DISPLAY, 193, \"setVibrantHDRXCoeff\", \"d:-0.02..0.02\")"));
        int lensSet = gmpf.indexOf(" lensDispModeSet(int mode)"), imaxAt = gmpf.indexOf(" imaxVideoPlaying()"),
                tuneSet = gmpf.indexOf(" blackTuningSet(double value)"), tuneGet = gmpf.indexOf(" blackTuning()");
        ok("151 only 0 / 1, behind the Boost guard, one site", lensSet > 0 && countCode(gmpf, "Call.SET_LENS_DISP_MODE,") == 1
                && gmpf.indexOf("boostGuard(\"lensDispModeSet\");", lensSet) > lensSet
                && gmpf.indexOf("if (mode != Hal.LENS_DISP_BOOST && mode != Hal.LENS_DISP_NORMAL) throw", lensSet) > lensSet
                && gmpf.indexOf("if (mode != Hal.LENS_DISP_BOOST && mode != Hal.LENS_DISP_NORMAL) throw", lensSet)
                        < gmpf.indexOf("call(Call.SET_LENS_DISP_MODE, p -> p.writeInt(mode), Parcel::readBoolean);", lensSet)
                && Hal.LENS_DISP_NORMAL == 0
                && gmpf.contains("        if (!StockLight.boost(m)) throw new IllegalStateException(what + \" refused on model \" + m + \" (no Boost)\");"));
        ok("127 read only behind the Boost guard", imaxAt > 0 && countCode(gmpf, "Call.IS_IMAX_VIDEO_PLAYING,") == 1
                && gmpf.indexOf("boostGuard(\"imaxVideoPlaying\");", imaxAt) > imaxAt
                && gmpf.indexOf("boostGuard(\"imaxVideoPlaying\");", imaxAt) < gmpf.indexOf("call(Call.IS_IMAX_VIDEO_PLAYING,", imaxAt));
        ok("192 / 193 behind the tuning guard, 193 only within +-40 / 2000", tuneSet > 0 && tuneGet > 0
                && countCode(gmpf, "Call.SET_VIBRANT_HDRX_COEFF,") == 1 && countCode(gmpf, "Call.GET_VIBRANT_HDRX_COEFF,") == 1
                && gmpf.indexOf("stockGuard(FeatureId.PICTURE_BLACK_TUNING, \"blackTuningSet\");", tuneSet) > tuneSet
                && gmpf.indexOf("stockGuard(FeatureId.PICTURE_BLACK_TUNING, \"blackTuning\");", tuneGet) > tuneGet
                && gmpf.indexOf("if (!(value >= -lim && value <= lim)) throw new IllegalArgumentException(\"black tuning \" + value);", tuneSet)
                        > tuneSet
                && gmpf.indexOf("if (!(value >= -lim && value <= lim)) throw", tuneSet)
                        < gmpf.indexOf("call(Call.SET_VIBRANT_HDRX_COEFF, p -> p.writeDouble(value), Parcel::readBoolean);", tuneSet)
                && Hal.BLACK_TUNING_MIN == -40 && Hal.BLACK_TUNING_MAX == 40 && Hal.BLACK_TUNING_SCALE == 2000.0);
        ok("zoom read bounds = the argument ranges of 95 / 96 / 189", gmpf.contains("SET_OPTICAL_ZOOM_STEP(Iface.DISPLAY, 95, "
                + "\"setOpticalZoomStep\", \"0.." + Zoom.MAX_OPTICAL + "\")")
                && gmpf.contains("SET_DIGITAL_ZOOM_STEP(Iface.DISPLAY, 96, \"setDigitalZoomStep\", \"-" + Zoom.MAX_DIGITAL + ".."
                        + Zoom.MAX_DIGITAL + "\")")
                && gmpf.contains("SET_OPTICAL_ZOOM_LIMIT_STEP(Iface.DISPLAY, 189, \"SetOpticalZoomLimitStep\", \"-"
                        + Zoom.MAX_LIMIT + "..0\")"));
        ok("11 only with 50", gmpf.contains("call(Call.CORRECT_KEYSTONE, p -> p.writeByte((byte) Hal.KEYSTONE_LOW_DEFAULT), Parcel::readInt)")
                && countCode(gmpf, "Call.CORRECT_KEYSTONE,") == 1 && Hal.KEYSTONE_LOW_DEFAULT == 50);
        ok("63 as (5, 10) and the four stock reads only", gmpf.contains("call(Call.ZOOM_CONTROL, p -> { p.writeInt(Hal.ZOOM_HOME); p.writeInt(Hal.ZOOM_HOME_STEPS); }, Parcel::readInt)")
                && gmpf.contains("final int steps = q == Hal.ZOOM_Q_START ? 1 : 10;")
                && countCode(gmpf, "Call.ZOOM_CONTROL,") == 2 && Hal.ZOOM_HOME == 5 && Hal.ZOOM_HOME_STEPS == 10
                && Hal.ZOOM_Q_END == 11 && Hal.ZOOM_Q_LIMIT_STEPS == 12 && Hal.ZOOM_Q_LIMIT_END == 13 && Hal.ZOOM_Q_START == 18);
        ok("88 as (13, 0f), the shift page's 1..5, its fine 18..21 with 20 steps and the lens memory aims 9 / 10 only",
                gmpf.contains("call(Call.SET_TILT_SHIFT_MOVE, p -> { p.writeInt(Hal.SHIFT_HOME); p.writeFloat(0f); }, Parcel::readBoolean)")
                && gmpf.contains("if (type < Hal.SHIFT_UP || type > Hal.SHIFT_STOP) throw new IllegalArgumentException(\"setTiltShiftMove type \" + type);")
                && gmpf.contains("if (type < Hal.SHIFT_STEPS_UP || type > Hal.SHIFT_STEPS_RIGHT || steps != Hal.SHIFT_FINE_STEPS) {")
                && gmpf.contains("if ((type != Hal.SHIFT_AIM_H && type != Hal.SHIFT_AIM_V) || hall < Hal.HALL_MIN || hall > Hal.HALL_MAX) {")
                && countCode(gmpf, "Call.SET_TILT_SHIFT_MOVE,") == 4 && Hal.SHIFT_HOME == 13 && Hal.SHIFT_UP == 1 && Hal.SHIFT_STOP == 5
                && Hal.SHIFT_STEPS_UP == 18 && Hal.SHIFT_STEPS_RIGHT == 21 && Hal.SHIFT_FINE_STEPS == 20 && Hal.SHIFT_AIM_H == 9
                && Hal.SHIFT_AIM_V == 10 && Hal.HALL_MIN == -5000 && Hal.HALL_MAX == 5000);
        ok("6 only inside 1..10, 11 only behind the Boost guard", gmpf.contains("        if (level == Hal.LIGHT_BOOST) boostGuard(\"lightLevelSet \" + level);")
                && gmpf.contains("        else if (level < Hal.LIGHT_MIN || level > Hal.LIGHT_MAX) throw new IllegalArgumentException(\"light level \" + level);\n        call(Call.SET_DLP_LUMENS_LEVEL,")
                && countCode(gmpf, "Call.SET_DLP_LUMENS_LEVEL,") == 1 && Hal.LIGHT_MIN == 1 && Hal.LIGHT_MAX == 10
                && Hal.LIGHT_BOOST == 11 && Hal.LENS_DISP_BOOST == 1);
        String hashes = read(new File(APPS, "../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java"));
        String models = read(new File(APPS, "../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java"));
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
        ok("hash guard is the model's one", gmpf.contains("GmpfModel.ruleOf(App.bootModel())")
                && hashes.contains("X50 = \"715affd032170b4d256c28c9bbc3c6cbaf5de492\"")
                && hashes.contains("RS30 = \"3a8aa5e6c42eb994e5922a154ac5a0bae146628f\"")
                && models.contains("RS30_ULTRA_MAX(\"g0155\", \"G0155\", GmpfHash.RS30_RULE, \"\")"));
        // 2026-11-10: the transport is the shared lumen-hal AidlTransport (the same code Gmpf held)
        String tport = read(new File(APPS, "../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java"));
        ok("main thread refused", tport.contains("if (Looper.getMainLooper().isCurrentThread()) throw"));
        ok("checkService only, never the blocking getService", tport.contains("b = ServiceManager.checkService(instance);")
                && !tport.contains("getService("));
        ok("Gmpf on the shared transport with the X50 guard", gmpf.contains("final class Gmpf extends AidlTransport<GmpfCall> implements Hal, HdmiHal, GameHal, LightHal, SleepHal, PictureHal, ProPictureHal,\n        ColorHal, PanTiltHal, ThreeDHal, SoundHal, CecHal, GeometryHal, LensMemoryHal,\n        CustomPictureHal, UniformityHal, CaptureHal, DimHal {")
                && gmpf.contains("super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), Call.GET_INTERFACE_VERSION,")
                && !gmpf.contains("transact(") && !gmpf.contains("ServiceManager") && !gmpf.contains("IBinder"));
        // stock v1.2.54 (stock analysis): its hash is accepted only on that firmware (HashRule)
        ok("GmpfHash: the v1.2.54 hash only through the firmware-bound X50 rule",
                hashes.contains("X50_V1254 = \"ecadd76e79d0cdf0ad9fd7237cba71c772d83729\";")
                && hashes.contains("X50_V1254_FIRMWARE = \"v1.2.54\";")
                && hashes.contains("X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);")
                && hashes.contains("RS30_RULE = new HashRule(RS30);")
                && models.contains("X50_ULTRA(\"g0111\", \"G0111\", GmpfHash.X50_RULE, \"hd_server2\")")
                && gmpf.contains("super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), Call.GET_INTERFACE_VERSION,"));
        String codes54 = read(new File(gsi, "devices/g0111/research/aidl_codes_v1254.tsv"));
        ok("aidl_codes_v1254: the v1.2.54 hash", codes54.contains("Interface hash ecadd76e79d0cdf0ad9fd7237cba71c772d83729"));
        // stock v1.3.38 (stock analysis): the v1.2.64 table plus 53 appended methods, its hash only on that firmware
        ok("GmpfHash: the v1.3.38 hash only through the firmware-bound X50 and TITAN rules (the overseas v1.3.38 has the X50 gmpf)",
                hashes.contains("X50_V1338 = \"dda0c216eced6e8f14cbda50c8d2156a5de168f5\";")
                && hashes.contains("X50_V1338_FIRMWARE = \"v1.3.38\";")
                && org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.2.64") && !org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.X50_V1338, "")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50_V1254, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.X50, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("G0155").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38") && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.2.99"));
        ok("aidl_codes_v1338: the v1.3.38 hash", read(new File(gsi, "devices/g0111/research/aidl_codes_v1338.tsv"))
                .contains("Interface hash dda0c216eced6e8f14cbda50c8d2156a5de168f5"));
        // the TITAN overseas v1.3.44 (stock analysis): the v1.3.38 table plus 10 appended methods, its own
        // hash only through the TITAN rule and only on v1.3.44 (the HAL closed on v1.3.44 before: every TITAN call refused)
        ok("GmpfHash: the TITAN v1.3.44 hash only through the TITAN rule, only on v1.3.44",
                hashes.contains("TITAN_V1344 = \"5eae3414edfad2e275214353aac2a3de4093d9bd\";")
                && hashes.contains("TITAN_V1344_FIRMWARE = \"v1.3.44\";")
                && org.lumen.hal.GmpfModel.ruleOf("H0061").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && org.lumen.hal.GmpfModel.ruleOf("H0062").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.38")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "")
                && !org.lumen.hal.GmpfModel.ruleOf("H0063").accepted(org.lumen.hal.GmpfHash.X50_V1338, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("G0111").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44")
                && !org.lumen.hal.GmpfModel.ruleOf("G0100").accepted(org.lumen.hal.GmpfHash.TITAN_V1344, "v1.3.44"));
        ok("aidl_codes_v1344: the v1.3.44 hash", read(new File(gsi, "vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv"))
                .contains("Interface hash 5eae3414edfad2e275214353aac2a3de4093d9bd"));
        ok("test/run.sh checks the allow list against the TITAN v1.3.44 code table too",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv\""));
        ok("test/run.sh checks the allow list against the v1.3.38 code table too",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/devices/g0111/research/aidl_codes_v1338.tsv\""));
        ok("test/run.sh checks the allow list against the v1.2.64 AND the v1.2.54 code table",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/devices/g0111/research/aidl_codes.tsv\" --codes \"$G/devices/g0111/research/aidl_codes_v1254.tsv\""));
        String hrule = read(new File(APPS, "../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java"));
        ok("HashRule reads the vendor firmware property", hrule.contains("FIRMWARE_PROP = \"ro.vendor.build.version.incremental\";"));
        ok("transport: the guard asks the rule with the running firmware",
                tport.contains("String fw = SystemProperties.get(HashRule.FIRMWARE_PROP, \"\");")
                && tport.contains("if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, fw)) {")
                && !tport.contains("hash.equals(h)"));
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
        ok("manualFocus values checked before sending", gmpf.indexOf("is not a stock value (0, 1, 2, 17)") > 0
                && gmpf.indexOf("is not a stock value (0, 1, 2, 17)") < gmpf.indexOf("call(Call.MANUAL_FOCUS"));
        ok("eye mode values checked before sending", gmpf.indexOf("is not a stock value (0, 1)\")") < gmpf.indexOf("call(Call.SET_HUMAN_DETECT_MODE"));
        ok("put mode values checked before sending", gmpf.indexOf("is not a stock value (0..3)") < gmpf.indexOf("call(Call.SET_PROJECTOR_PUT_MODE"));
        ok("sound values checked before sending", gmpf.indexOf("is not a stock SoundEnum value") < gmpf.indexOf("call(Call.SET_SOUNDEFFECT"));
        ok("picture range checked before sending", gmpf.indexOf("outside the stock range 0..100") < gmpf.indexOf("call(Call.SET_BRIGHTNESS"));
        for (String guard : new String[] {"if (mode != Hal.EYE_MODE_FOLLOW && mode != Hal.EYE_MODE_FULL) {",
                "if (mode < Hal.PUT_FRONT_DESK || mode > Hal.PUT_REAR_CEILING) {", "if (v < Hal.PICTURE_MIN || v > Hal.PICTURE_MAX) {",
                "if (!Sequences.isStockSoundMode(mode)) {",
                "if (mode != PictureHal.RBE_STANDARD && mode != PictureHal.RBE_ENHANCED) {",
                "if (dir != Hal.FOCUS_NEAR && dir != Hal.FOCUS_FAR && dir != Hal.FOCUS_STOP && dir != Hal.FOCUS_ENTER) {"}) {
            ok("Gmpf value guard: " + guard, countCode(gmpf, guard) == 1);
        }
        // t18: setAutoReverse has two fixed-value senders: autoReverseOff (false) and autoReverseOn (true, the Auto radio)
        int aro = gmpf.indexOf("@Override public boolean autoReverseOff() throws RemoteException {");
        int arn = gmpf.indexOf("@Override public boolean autoReverseOn() throws RemoteException {");
        ok("setAutoReverse: false from autoReverseOff, true from autoReverseOn, no other sender", aro > 0 && arn > 0
                && gmpf.indexOf("call(Call.SET_AUTO_REVERSE, p -> p.writeBoolean(false), Parcel::readBoolean);", aro)
                == gmpf.indexOf("call(Call.SET_AUTO_REVERSE", aro)
                && gmpf.indexOf("call(Call.SET_AUTO_REVERSE, p -> p.writeBoolean(true), Parcel::readBoolean);", arn)
                == gmpf.indexOf("call(Call.SET_AUTO_REVERSE", arn)
                && gmpf.indexOf("call(Call.SET_AUTO_REVERSE", aro) < arn
                && countCode(gmpf, "Call.SET_AUTO_REVERSE") == 2 && countCode(gmpf, "p.writeBoolean(true)") == 3
                && countCode(gmpf, "call(Call.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true)") == 1    // + the 66 relight
                && countCode(gmpf, "call(Call.SWITCH_DISPLAY_IMAX, p -> p.writeBoolean(true)") == 1);   // + the 124 IMAX answer
        ok("getAutoReverse (9): read only, no argument", gmpf.contains("return call(Call.GET_AUTO_REVERSE, null, Parcel::readBoolean);")
                && countCode(gmpf, "Call.GET_AUTO_REVERSE") == 1);
        ok("setAutoReverse(true) only inside Sequences.autoTurn (Hal + one call)", countCode(r, "autoReverseOn(") == 2
                && countCode(seq0, "h.autoReverseOn();") == 1
                && seq0.indexOf("        if (on) h.autoReverseOn();\n        else h.autoReverseOff();")
                > seq0.indexOf("static boolean autoTurn(Hal h, boolean on, Pause pause) throws Exception {")
                && seq0.indexOf("static boolean autoTurn(Hal h, boolean on, Pause pause) throws Exception {") > 0
                && seq0.indexOf("        if (on) h.autoReverseOn();") < seq0.indexOf("\n    }\n",
                seq0.indexOf("static boolean autoTurn(Hal h, boolean on, Pause pause) throws Exception {")));
        ok("setPushPullScreenOnOff sends false only", gmpf.contains("call(Call.SET_PUSH_PULL_SCREEN_ON_OFF, p -> p.writeBoolean(false)")
                && countCode(gmpf, "Call.SET_PUSH_PULL_SCREEN_ON_OFF") == 1);
        ok("keystone grid read / written in four-point mode only", gmpf.contains("p.writeByte((byte) Keystone.MODE_FOUR_POINT)")
                && countCode(gmpf, "Keystone.requireFourPoint(g)") == 2);
        ok("sendFocusStatus sends 44 (focus key) and the card's 4, 5, 3 only", gmpf.contains("p.writeByte((byte) Hal.FOCUS_STATUS_REMOTE_AF)")
                && gmpf.contains("if (status != Hal.FOCUS_STATUS_CARD_OPEN && status != Hal.FOCUS_STATUS_CARD_CLOSED\n"
                        + "                && status != Hal.FOCUS_STATUS_CARD_DONE) {\n            throw new IllegalArgumentException(")
                && countCode(gmpf, "Call.SEND_FOCUS_STATUS") == 2);
        ok("uiAkDisplay sends the step as an int, only through Hal.uiAkDisplay, under its argument spec",
                gmpf.contains("call(Call.UI_AK_DISPLAY, p -> p.writeInt(type), p -> null);")
                        && countCode(gmpf, "Call.UI_AK_DISPLAY") == 1);
        ok("correctKeystoneReset sends 0 only", gmpf.contains("call(Call.CORRECT_KEYSTONE_RESET, p -> p.writeByte((byte) 0)")
                && countCode(gmpf, "Call.CORRECT_KEYSTONE_RESET") == 1);
        ok("switchKeystoneMode sends (0, 0) only", gmpf.contains("call(Call.SWITCH_KEYSTONE_MODE, p -> { p.writeInt(0); p.writeInt(0); }")
                && countCode(gmpf, "Call.SWITCH_KEYSTONE_MODE") == 1);
        ok("no generic call entry outside Gmpf", !r.contains("Call."));
        // the eye-protection setters: only Sequences sends them, only the menu's eye rows call those sequences
        ok("61 only inside Sequences.eyeSet (Hal + one call)", countCode(r, "eyeSwitchSet(") == 2);
        ok("126 only inside Sequences.eyeMode (Hal + one call)", countCode(r, "eyeModeSet(") == 2);
        ok("62 read only inside Sequences.eyeSwitch (Hal + one call), so the installer copy follows every read",
                countCode(r, "eyeSwitch()") == 2 && countCode(r, "EYE_STATE_PROP") == 2);
        String seq = read(new File(src, "Sequences.java"));
        ok("the persist prop right after 61", seq.indexOf("h.eyeSwitchSet(on);") < seq.indexOf("p.set(EYE_PROP, String.valueOf(on));")
                && seq.indexOf("p.set(EYE_PROP") - seq.indexOf("h.eyeSwitchSet(on);") < 60);
        for (String n : new String[] {"App.java", "BootReceiver.java", "KeyReceiver.java", "X50SetupBridge.java",
                "CornerActivity.java", "TimerHost.java", "LauncherActivity.java", "PanelReceiver.java"}) {
            String s = read(new File(src, n));
            ok(n + " never sets eye protection", !s.contains("eyeSet(") && !s.contains("Sequences.eyeMode(") && !s.contains("eyeSwitchSet")
                    && !s.contains("eyeModeSet"));
        }
        String menuAct = read(new File(src, "MenuActivity.java"));
        ok("eye switch in the menu: one eyeSet, after the dialog answer", countCode(menuAct, "Sequences.eyeSet(") == 1
                && menuAct.contains("if (r == MenuRow.EYE) eyeFlip();")
                && menuAct.contains("Boolean v = Menu.eyeAfter(wasOn, a);")
                && menuAct.contains("if (v != null) bg(MenuRow.EYE, () -> eyeApply(v));"));
        int ef = menuAct.indexOf("private void eyeFlip() {"), ed = menuAct.indexOf("dialog(", ef);
        ok("eye switch: nothing sent before the dialog", ef > 0 && ed > ef && !menuAct.substring(ef, ed).contains("bg("));
        ok("dialogs: answer once, dismiss counted, TvFocus colours, focus on cancel",
                menuAct.contains("if (once.compareAndSet(false, true)) done.on(a);")
                && menuAct.contains(".setOnDismissListener(x -> one.on(ConfirmAnswer.DISMISS))")
                && menuAct.contains("TvFocus.dialog(d);") && menuAct.contains("d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();"));
        ok("no eye-on receiver: the eye guard's cover asks for nothing (stock keeps the picture on when off)",
                !new File(src, "EyeOnReceiver.java").exists());
        ok("boot: the prop follows 62 (App start + BootReceiver), no 61", countCode(read(new File(src, "App.java")),
                "Sequences.eyePropFollow(hal(), SystemProperties::set, before)") == 1
                && read(new File(src, "App.java")).contains("new Thread(() -> followEyeSwitch(\"process start\")")
                && read(new File(src, "BootReceiver.java")).contains("App.followEyeSwitch(\"boot completed\");")
                && !read(new File(src, "BootReceiver.java")).contains("goAsync()"));
        ok("no system text toast (unreadable light fill on this image): TvFocus.toast only", !r.contains("Toast.makeText(")
                && countCode(r, "TvFocus.toast(") >= 5);
        // the TV look lives in the shared module lumen-ui (tools/arch/README.md, decision D3 for the accent)
        File ui = new File(gsi, "apps/core/lumen-ui/src/org/lumen/ui");
        String tvf = read(new File(ui, "TvFocus.java")), tok = read(new File(ui, "theme/Theme.java"));
        ok("lumen-ui TvFocus never sets eye protection", !tvf.contains("eyeSet(") && !tvf.contains("eyeSwitchSet"));
        ok("no own TvFocus copy; the recipe names lumen-ui; the users import it", !new File(src, "TvFocus.java").exists()
                && Check.recipe(gsi, "g0111", "LumenProjector").contains("\nmodule    lumen-ui\n")
                && menuAct.contains("import org.lumen.ui.TvFocus;") && read(new File(src, "KeyReceiver.java")).contains("import org.lumen.ui.TvFocus;"));
        ok("one accent (D3): Theme.Color.LUMEN_BLUE #3B78E7, the menu and the icons use it",
                tok.contains("LUMEN_BLUE = 0xFF3B78E7;") && tvf.contains("ACCENT = Theme.Color.LUMEN_BLUE")
                && menuAct.contains("static final int ACCENT = Theme.Color.LUMEN_BLUE;")
                && !read(new File(app, "res/drawable/icon_projector.xml")).contains("2F6BFF")
                && !read(new File(app, "res/drawable/banner_projector.xml")).contains("2F6BFF"));
        ok("TvFocus: dark card dialog + light texts + accent/white outline buttons, own toast view",
                tvf.contains("w.setBackgroundDrawable(card(PANEL") && tvf.contains("msg.setTextColor(BODY)")
                && tvf.contains("title.setTextColor(TITLE)") && tvf.contains("pill(ACCENT, r, w)") && tvf.contains("n.setView(t);")
                && tvf.contains("t.setTextColor(Theme.Color.WHITE);") && tvf.contains("t.setBackground(card(PANEL, "));
        ok("TvFocus.toast: a newer notice replaces the one on screen (the Boost hint right after the Boost note)",
                tvf.contains("        if (shown != null) shown.cancel();\n        shown = null;\n        ToastCard.hide();")
                && tvf.contains("        shown = n;\n        n.show();")
                && read(new File(ui, "ToastCard.java")).contains("    static boolean show(Context app, View card, int bottom, long ms) {\n        hide();"));
        // t15: the focused button's 1.04 scale is never cut by its parent's padding clip (t14 live: the cover button)
        int uc = tvf.indexOf("    public static void unclip(View b) {");
        String unclip = uc > 0 ? tvf.substring(uc, tvf.indexOf("\n    }\n", uc)) : "";
        ok("TvFocus.button unclips its parent and grandparent once in a window", tvf.contains("        scale(b, b.isFocused());\n        unclip(b);\n    }")
                && unclip.contains("g.setClipToPadding(false);") && unclip.contains("g.setClipChildren(false);")
                && unclip.contains("for (int i = 0; i < 2 && p instanceof android.view.ViewGroup; i++, p = p.getParent()) {")
                && unclip.contains("if (b.isAttachedToWindow()) {") && unclip.contains("b.addOnAttachStateChangeListener("));
        ok("unclip keeps a scroll container's clip", unclip.contains("if (g instanceof android.widget.ScrollView"));
        // Lumen Installer and the in-trial installer stay at their Z9X 1.0.10 versions (installer 0.5, own TvFocus with
        // the unclip fix) on the 1.1 line until their move onto lumen-ui is redone (core-menu merge of arch)
        for (String other : new String[] {"apps/eyeguard/src/org/lumen/x50/eyeguard/TvFocus.java",
                "vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard/TvFocus.java",
                "apps/LumenFlasher/src/org/lumen/flasher/TvFocus.java", "apps/LumenTvInput/src/org/lumen/tvinput/TvFocus.java"}) {
            ok(other + ": gone, the app uses lumen-ui", !new File(gsi, other).exists());
        }
        // the X50 TV input is the one HDMI input app (vendors/xgimi/platforms/mt9681/app/LumenTvInput.layers): no X50 copy and no
        // source picker, the inputs come from the Source key card (lumen-source) that the viewer and the SOURCE fallback open
        File zp = new File(gsi, "apps/tvinput/src/org/lumen/tvinput/InputPickerActivity.java");
        ok("no source picker: no X50 copy of the app, none in the base", !new File(gsi, "apps/LumenTvInput").exists() && !zp.exists());
        String tvm = read(new File(gsi, "apps/tvinput/AndroidManifest.xml"));
        ok("TV input manifest: no picker activity", !tvm.contains("InputPickerActivity"));
        String hi = read(new File(gsi, "apps/tvinput/src/org/lumen/tvinput/HdmiInputs.java"));
        int oip = hi.indexOf("static void openInputsPanel(Context c) {");
        String ops = oip > 0 ? hi.substring(oip, hi.indexOf("\n    }\n", oip)) : "";
        ok("SOURCE without the Google TV panel: the Source card", ops.endsWith("        openSourceOverlay(c);"));
        String pt = read(new File(gsi, "apps/tvinput/src/org/lumen/tvinput/PassthroughActivity.java"));
        ok("MENU in the viewer: the Source card", countCode(pt, "HdmiInputs.openSourceOverlay(this);") == 1);
        File rcp = new File(gsi, "vendors/xgimi/platforms/mt9681/app/LumenTvInput.layers");
        if (rcp.isFile()) {
            String rc = read(rcp);
            // the shared modules come from apps/tvinput/app.modules, the fragment the base recipe takes too
            String inc = "\ninclude   apps/tvinput/app.modules\n";
            String base = read(new File(gsi, "apps/tvinput/app.layers"));
            ok("LumenTvInput recipe: the base app with the base recipe's modules only (apps/tvinput/app.modules)",
                    rc.contains("\nbase      apps/tvinput\n") && rc.contains(inc) && base.contains(inc)
                    && moduleLines(rc).isEmpty() && moduleLines(base).isEmpty());
        }
        String mf = read(new File(app, "AndroidManifest.xml"));
        ok("manifest package", mf.contains("package=\"org.lumen.x50.projector\""));
        ok("not org.lumen.projector", !mf.contains("package=\"org.lumen.projector\""));
        ok("t12: a system uid app (framework re-signed with the g0111 platform key)", mf.contains("android:sharedUserId=\"android.uid.system\""));
        ok("no usesNonSdkApi leftover", !mf.contains("usesNonSdkApi"));
        ok("menu is a plain activity, not exported", mf.contains("android:name=\".MenuActivity\"\n            android:exported=\"false\""));
        ok("no overlay window permission", !mf.contains("SYSTEM_ALERT_WINDOW") && !mf.contains("INTERNAL_SYSTEM_WINDOW"));
        ok("gear key receiver", mf.contains("android.intent.action.GLOBAL_BUTTON"));
        ok("setup bridge provider guarded by SETUP_BRIDGE", mf.contains("android:authorities=\"org.lumen.projector.setupbridge\"")
                && mf.contains("android:permission=\"org.lumen.projector.permission.SETUP_BRIDGE\""));
        // the shared protocol of every projector (LumenProjector.core: core setup/SetupBridge), the X50 methods X50SetupBridge
        ok("bridge checks the permission itself", read(new File(app.getParentFile(), "LumenProjector/core/src/org/lumen/projector/setup/SetupBridge.java"))
                .contains("ctx.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED")
                && read(new File(src, "X50SetupBridge.java")).contains("public final class X50SetupBridge extends SetupBridge {"));
        ok("launcher tile", mf.contains("android.intent.category.LEANBACK_LAUNCHER"));
        ok("no overlay window in the menu", !menuAct.contains("TYPE_APPLICATION_OVERLAY") && !menuAct.contains("WindowManager"));
        ok("focused row: accent fill + outline + scale", menuAct.contains("focused.setColor(has ? ACCENT : Color.TRANSPARENT)")
                && menuAct.contains("setStroke(has ? dp(Theme.Stroke.W4 / 2) : 0")
                && menuAct.contains("scaleX(has ? Theme.Focus.MENU_LIST : 1f)"));
        ok("values re-read on every open", menuAct.contains("protected void onResume()") && menuAct.contains("protected void onNewIntent("));
        String key = read(new File(src, "KeyReceiver.java"));
        // core-menu-x50host: the gear and every menu request decide on the front first (Menu.gear / Menu.menuOver: the
        // quick menu D, the old menu only over the eye-protection cover, nothing when the front is unknown)
        ok("gear opens only past the front check", key.contains("GearAction a = Menu.gear(top, front == null ? null : front.getClassName(), c.getPackageName(), longPress);")
                && key.indexOf("GearAction a = Menu.gear(") < key.indexOf("X50Menu.gearShort(c);")
                && key.indexOf("GearAction a = Menu.gear(") < key.indexOf("startActivity(")
                && key.contains("switch (Menu.menuOver(top)) {") && key.indexOf("switch (Menu.menuOver(top)) {") < key.indexOf("X50Menu.show("));
        ok("menu over the cover lands on the eye row", key.contains("MenuRow row = Menu.rowOver(Menu.EYEGUARD_PKG, asked);")
                && key.contains("            case COVER_MENU:\n                openCoverMenu(c, null);")
                && key.contains("            case COVER:\n                openCoverMenu(c, asked);"));
        ok("no EYE_PROTECTION_ON permission or receiver left", !mf.contains("EYE_PROTECTION_ON") && !mf.contains("EyeOnReceiver"));
        File egm = new File(gsi, "apps/eyeguard/AndroidManifest.xml");
        if (egm.isFile()) ok("LumenEyeGuard asks for no EYE_PROTECTION_ON", !read(egm).contains("EYE_PROTECTION_ON"));
        ok("no menu key acts on a key begun with the screen off (the power key's rule is told and drops it)",
                key.contains("        boolean beganAsleep = i.getBooleanExtra(EXTRA_BEGAN_FROM_NON_INTERACTIVE, false);")
                && key.indexOf("        if (beganAsleep) return;") > key.indexOf("            X50Power.key(c, e, beganAsleep);")
                && key.indexOf("        if (beganAsleep) return;") < key.indexOf("switch (e.getKeyCode())"));
        for (String k : new String[] {"KEYCODE_SETTINGS", "KEYCODE_FOCUS", "KEYCODE_TV_CONTENTS_MENU", "KEYCODE_MEDIA_STEP_BACKWARD",
                "KEYCODE_MEDIA_STEP_FORWARD", "KEYCODE_TV_NETWORK", "KEYCODE_SEARCH", "KEYCODE_TV_SATELLITE_SERVICE",
                "KEYCODE_TV_TERRESTRIAL_ANALOG", "KEYCODE_TV_SATELLITE_CS", "KEYCODE_TV_AUDIO_DESCRIPTION"}) {
            ok("key handled: " + k, key.contains("case KeyEvent." + k + ":"));
        }
        // the remote's low battery report (lumen-remote LowBattery): dropped before every other rule, the notice limited
        int lb = key.indexOf("org.lumen.remote.keys.LowBattery.take(e.getKeyCode() == KeyEvent.KEYCODE_TV_DATA_SERVICE,");
        ok("low battery report: dropped first, the notice only on NOTICE", lb > 0 && lb < key.indexOf("X50Power.key(c, e, beganAsleep);")
                && key.contains("if (battery == org.lumen.remote.keys.LowBattery.NOTICE) TvFocus.toast(c, R.string.remote_battery_low, true);")
                && !key.contains("case KeyEvent.KEYCODE_TV_DATA_SERVICE:"));
        ok("X50 only", key.contains("!App.isX50()") && menuAct.contains("if (!App.isX50()) {"));
        // t17 (X50_T16_PARITY B4): stock MUSIC_SOUNDERMODE 64 = Bluetooth speaker mode (not ported): nothing sent
        int ad = key.indexOf("case KeyEvent.KEYCODE_TV_AUDIO_DESCRIPTION:");
        String adCase = ad > 0 ? key.substring(ad, key.indexOf("return;", ad)) : "";
        ok("speaker-mode key 64: a notice only, no vendor call", ad > 0 && adCase.contains("TvFocus.toast(c, R.string.unavailable, false);")
                && !adCase.contains("Gmpf") && !adCase.contains("Sequences.") && !adCase.contains("sound("));
        ok("no key steps the sound mode (only the menu row)", !key.contains("soundStep") && !key.contains("soundEffect")
                && countCode(r, "Sequences.soundStep(") == 1 && menuAct.contains("Sequences.soundStep(hal, d)"));
        // t13 live: the manual focus key (the focus key held) opened the menu; it opens the overlay, never the menu
        int cm = key.indexOf("case KeyEvent.KEYCODE_TV_CONTENTS_MENU:");
        ok("manual focus key = the overlay at its first DOWN", cm > 0 && key.indexOf(
                "if (down && e.getRepeatCount() == 0) FocusActivity.open(c);", cm) == key.indexOf("\n", cm) + 1 + 16);
        ok("no key opens the menu on the manual focus row", !key.contains("MenuRow.MANUAL_FOCUS"));
        ok("focus left / right keys: hold to move through the overlay", key.contains(
                "else if (FocusActivity.open(c)) Focuser.press(dir);") && key.contains("if (e.getRepeatCount() > 0) Focuser.feed();")
                && key.contains("} else if (e.getAction() == KeyEvent.ACTION_UP) {\n            Focuser.stop();"));
        // t17 (X50_T16_PARITY B6): stock FocusAdjust consumes the focus key: with the overlay up it only closes
        int fk = key.indexOf("case KeyEvent.KEYCODE_FOCUS:");
        ok("the focus key over the overlay only closes it (return before the toast and the auto focus)", fk > 0
                && key.indexOf("if (FocusActivity.closeOnFocusKey()) return;", fk) > fk
                && key.indexOf("if (FocusActivity.closeOnFocusKey()) return;", fk) < key.indexOf("focusNotice(c);", fk)
                && key.indexOf("focusNotice(c);", fk) < key.indexOf("autoFocus(c);\n", fk)
                && countCode(key, "FocusActivity.closeOnFocusKey()") == 1 && !key.contains("closeForAutofocus")
                && countCode(r, "FocusActivity.closeForAutofocus()") == 1);
        ok("auto focus: a held lens stopped first, on the focus thread", key.contains(
                "        Focuser.stop();\n        Focuser.run(\"auto\", () -> Sequences.autoFocus(new Gmpf()));"));
        ok("no 400 ms pulse left", !r.contains("focusStep") && !r.contains("Thread.sleep") && !r.contains("Thread::sleep"));
        String fa = read(new File(src, "FocusActivity.java"));
        int cf = fa.indexOf("    private static boolean close(String why) {");
        String cfs = cf > 0 ? fa.substring(cf, fa.indexOf("\n    }\n", cf)) : "";
        ok("closeOnFocusKey / closeForAutofocus: one close", fa.contains("    static boolean closeOnFocusKey() {\n        return close(")
                && fa.contains("    static void closeForAutofocus() {\n        close("));
        ok("close: true only for a shown overlay, which it finishes", cfs.contains(
                "if (!sShown || a == null || a.isFinishing()) return false;") && cfs.contains("a.finish();")
                && cfs.indexOf("a.finish();") < cfs.indexOf("return true;") && !cfs.contains("Focuser.run(")
                && !cfs.contains("autoFocus"));
        ok("overlay: a plain activity", !fa.contains("TYPE_APPLICATION_OVERLAY") && !fa.contains("WindowManager"));
        ok("overlay opens only past the eye-protection check", fa.indexOf("if (!Menu.mayOpenOver(top)) {") > 0
                && fa.indexOf("if (!Menu.mayOpenOver(top)) {") < fa.indexOf("Focuser.enter();")
                && fa.indexOf("Focuser.enter();") < fa.indexOf("c.startActivity("));
        ok("overlay: LEFT nearer, RIGHT farther, any UP stops", fa.contains("Focuser.press(near ? Hal.FOCUS_NEAR : Hal.FOCUS_FAR);")
                && fa.contains("boolean near = code == KeyEvent.KEYCODE_DPAD_LEFT;")
                && fa.contains("            if (!down) {\n                Focuser.stop();"));
        int op = fa.indexOf("@Override protected void onPause() {");
        ok("overlay: leaving the front stops the lens", op > 0 && fa.indexOf("Focuser.stop();", op) > op
                && fa.indexOf("Focuser.stop();", op) < fa.indexOf("super.onPause();", op)
                && fa.contains("if (!has) Focuser.stop();"));
        ok("overlay: other keys stop and close at DOWN, BACK closes at UP", fa.contains(
                "                if (down) {\n                    Focuser.stop();\n                    finish();")
                && fa.contains("                if (!down) {\n                    finish();"));
        int unk = fa.indexOf("            case KeyEvent.KEYCODE_UNKNOWN:\n");
        ok("overlay: an unmapped scancode (KEYCODE_UNKNOWN, stock never delivers keyCode 0) closes nothing", unk > 0
                && fa.indexOf("return true;", unk) < fa.indexOf("            default:", unk));
        ok("overlay: no idle close, no timer closes it (2026-11-28)", !fa.contains("postDelayed") && !fa.contains("IDLE_CLOSE"));
        String fz = read(new File(src, "Focuser.java"));
        ok("watchdog armed on every move", fz.contains("if (sMoving) H.postDelayed(WATCHDOG, FocusHold.WATCHDOG_MS);")
                && fz.contains("H.removeCallbacks(WATCHDOG);\n            H.postDelayed(WATCHDOG, FocusHold.WATCHDOG_MS);"));
        ok("failed stop retried", fz.contains(
                "if (HOLD.moving() && sRetries++ < FocusHold.STOP_RETRIES) H.postDelayed(RETRY, FocusHold.STOP_RETRY_MS);"));
        ok("17 only from FocusHold.enter", countCode(r, "Hal.FOCUS_ENTER") == 1
                && read(new File(src, "FocusHold.java")).contains("h.manualFocus(Hal.FOCUS_ENTER);"));
        ok("manual focus row opens the overlay from the menu", menuAct.contains("if (repeat == 0) FocusActivity.open(this, true);"));
        ok("auto keystone row: text from Menu.akResultKey, never the raw byte", menuAct.contains("show(r, str(Menu.akResultKey(v)));")
                && !menuAct.contains("vendor_result") && !menuAct.contains("R.string.done) : "));
        String bridge = read(new File(src, "X50SetupBridge.java"));
        ok("Setup's manual focus = the overlay, not over the auto keystone screen",
                bridge.contains("return !AkScreen.isActive() && FocusActivity.open(app) ? ok() : err(\"busy\");"));
        // t17 (X50_T16_PARITY B3): no power-on AF toggle offered to Setup (shared Z9X / HB Setup hides a missing name)
        ok("Setup bridge: MOVE_AK the only toggle, POWER_ON_AF neither offered nor accepted",
                bridge.contains("if (!\"MOVE_AK\".equals(name)) return err(\"denied\");")
                && countCode(bridge, "b.putBoolean(\"MOVE_AK\", hal.get(HalToggle.MOVE_AK));") == 1
                && countCode(bridge, "\"POWER_ON_AF\"") == 0 && countCode(bridge, "HalToggle.SMART_AF") == 1);
        ok("overlay in the manifest, not exported", mf.contains("android:name=\".FocusActivity\"\n            android:exported=\"false\""));
        // t14: corner reset routes
        ok("key handled: KEYCODE_TV_MEDIA_CONTEXT_MENU (the remote's gear hold, stock MENU) = the long gear press",
                key.contains("            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:\n                if (up) gear(c, true);\n"));
        ok("the gear hold never opens the app list (ALL_APPS is only the app slot keys)", !key.contains("heldGear")
                && countCode(key, "Intent.ACTION_ALL_APPS") == 1);
        ok("one hold = one long gear action (held SETTINGS and the MENU scancode together)",
                key.contains("        if (longPress && !firstLong(SystemClock.uptimeMillis())) {")
                && key.contains("        if (now - sLastLongAt < LONG_ONCE_MS) return false;\n        sLastLongAt = now;\n        return true;")
                && key.contains("static final long LONG_ONCE_MS = 1_200;"));
        int lp = key.indexOf("private static void gearLongFallback(Context c) {");
        ok("long gear: the profile's long action with the old long press as its fallback", key.contains(
                "            case LONG:\n                X50Menu.gearLong(c, () -> gearLongFallback(c));"));
        int ga = key.indexOf("        GearAction a = Menu.gear(top, front == null ? null : front.getClassName(), c.getPackageName(), longPress);");
        int gt = key.indexOf("        if (a != GearAction.NOTHING && a != GearAction.COVER_MENU && KeyTools.menuKey(longPress)) return;");
        ok("gear: a Lumen tool in front takes it (KeyTools) before any menu, never over the cover", lp > 0 && ga > 0
                && gt > ga && gt < key.indexOf("        switch (a) {", ga) && countCode(key, "KeyTools.menuKey(") == 1);
        String corner = read(new File(src, "CornerActivity.java"));
        ok("corner screen: a tool screen whose held gear (its menu key) resets, a short gear the test chart",
                corner.contains("public final class CornerActivity extends ToolActivity {")
                && corner.contains("    public void onMenuKey(boolean held) {\n        if (held) reset();\n        else toggleChart();\n    }"));
        ok("corner screen: MENU released resets", corner.contains("if (Menu.cornerResetKey(code, e.getAction())) {")
                && corner.contains("public boolean onKeyUp(int code, KeyEvent e)"));
        ok("corner screen: no reset by intent (the gear reaches it as its menu key)", countCode(corner, "EXTRA_RESET") == 0
                && countCode(key, "EXTRA_RESET") == 0);
        String lens = read(new File(src, "LensActivity.java")), focus = read(new File(src, "FocusActivity.java"));
        ok("lens screen: a tool screen whose held gear is the stock MENU (reset), a short gear the shift page's fine steps",
                lens.contains("public final class LensActivity extends ToolActivity {")
                && lens.contains("        if (closed) return;\n        if (!held) {\n")
                && lens.contains("            if (shiftPage) {\n                fine = !fine;")
                && lens.contains("            return;\n        }\n        firstKey();\n        reset();"));
        ok("manual focus: a tool screen the gear closes like any other key",
                focus.contains("public final class FocusActivity extends ToolActivity {")
                && focus.contains("    @Override public void onMenuKey(boolean held) {\n        Focuser.stop();\n        finish();"));        ok("corner reset = Sequences.cornerReset on the worker, then the probe", countCode(corner, "Sequences.cornerReset(hal);") == 1
                && corner.indexOf("Sequences.cornerReset(hal);") < corner.indexOf("probe();", corner.indexOf("Sequences.cornerReset(hal);")));
        ok("the manifest's CornerActivity is singleTask", mf.contains("android:name=\".CornerActivity\"")
                && mf.contains("android:launchMode=\"singleTask\""));
        // t14: level angles, getter only
        ok("getMotionAttitude sends no argument", gmpf.contains("call(Call.GET_MOTION_ATTITUDE, null, Gmpf::readAttitude)")
                && countCode(gmpf, "Call.GET_MOTION_ATTITUDE") == 1);
        ok("stAttitudeInfo read as stock: boolean, int, size, roll, pitch", gmpf.contains("boolean ok = p.readBoolean();")
                && gmpf.contains("if (p.readInt() == 0) return null;") && gmpf.contains("p.setDataPosition(start + size);"));
        for (String m : new String[] {"gyroscopeCorrection", "motionSensorAdjustReset"}) {
            ok("angles: never sends " + m, countCode(gmpf, m) == 0);
        }
        // t14 (approved): the stock angle dialog's 24 heartbeat and 15(2, z) move-AK pause, only through AngleWatch
        ok("24 sends the boolean only", gmpf.contains("call(Call.SET_MOTION_A_CAL_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean)")
                && countCode(gmpf, "Call.SET_MOTION_A_CAL_ENABLE") == 1);
        ok("15 sends index 2 only", gmpf.contains("call(Call.TEMPORARY_SWITCH_TRIGGER, p -> { p.writeInt(Hal.MOVE_AK_TRIGGER); p.writeBoolean(on); }")
                && countCode(gmpf, "Call.TEMPORARY_SWITCH_TRIGGER") == 1);
        ok("24 only from AngleWatch (Hal + start / beat / stop)", countCode(r, "motionCalSet(") == 4);
        String panTilt = read(new File(src, "PanTiltMove.java")), panTiltHal = read(new File(src, "PanTiltHal.java"));
        String geo = read(new File(src, "GeometrySession.java")), geoHal = read(new File(src, "GeometryHal.java"));
        String owed = read(new File(src, "GeometryOwed.java"));
        String rNoPan = r.replace(panTilt, "").replace(panTiltHal, "").replace(geo, "").replace(geoHal, "").replace(owed, "");
        ok("15 only from AngleWatch (Hal + start / stop)", countCode(rNoPan, "moveAkTriggerSet(") == 3);
        ok("15 from the corner and rotation windows: open (false) and close (true) of GeometrySession (GeometryHal + 2)",
                countCode(geo, "h.moveAkTriggerSet(false)") == 1 && countCode(geo, "h.moveAkTriggerSet(true)") == 1
                && countCode(geo, "moveAkTriggerSet(") == 2 && countCode(geoHal, "moveAkTriggerSet(") == 1);
        ok("15 from the closes a dead process owed: only the resume, 15(2, true) (GeometryOwed)",
                countCode(owed, "h.moveAkTriggerSet(true)") == 1 && countCode(owed, "moveAkTriggerSet(") == 1
                && countCode(owed, "h.kstPrepare(false, t)") == 1 && countCode(owed, "kstPrepare(") == 1
                && countCode(owed, "h.pushPullScreenState(0)") == 1 && countCode(owed, "pushPullScreenState(") == 1);
        ok("15 from the screen displacement: open, shift, head, close (PanTiltHal + 4)", countCode(panTilt, "h.moveAkTriggerSet(") == 4
                && countCode(panTiltHal, "moveAkTriggerSet(") == 1);
        rs30Guards(gmpf, src);
        projectionGuards(gmpf, src, app);
        ok("the menu drives the watch on its worker: start / stop / beat",
                menuAct.contains("                if (on) angleWatch.start();\n                else angleWatch.stop();")
                && menuAct.contains("                angleWatch.beat();") && countCode(menuAct, "angleWatch.") == 3);
        int op2 = menuAct.indexOf("@Override protected void onPause() {");
        ok("leaving the menu stops the watch (resumed false first)", op2 > 0
                && menuAct.indexOf("resumed = false;", op2) < menuAct.indexOf("angleVisibility();", op2)
                && menuAct.indexOf("angleVisibility();", op2) < menuAct.indexOf("super.onPause();", op2));
        ok("the watch runs only while the angle rows are on screen in a resumed menu", menuAct.contains(
                "boolean on = resumed && v != null && v.isShown() && v.getLocalVisibleRect(new Rect());"));
        // t14 picture page: values fixed in Gmpf
        ok("33 only for a mode of this model, checked before sending", countCode(gmpf, "if (!ModelMenu.of(App.bootModel()).offered(id)) {") == 1
                && gmpf.indexOf("if (!ModelMenu.of(App.bootModel()).offered(id)) {") < gmpf.indexOf("call(Call.SET_PICTURE_MODE"));
        ok("33 / 34 / 113 / 114 on source 0 only", gmpf.contains("call(Call.SET_PICTURE_MODE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(id); }")
                && gmpf.contains("call(Call.GET_PICTURE_MODE, p -> p.writeInt(Hal.PICTURE_SOURCE)")
                && gmpf.contains("call(Call.SET_TV_DYNAMIC_CONTRAST_ENABLE, p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeBoolean(on); }")
                && gmpf.contains("call(Call.GET_TV_DYNAMIC_CONTRAST_ENABLE, p -> p.writeInt(Hal.PICTURE_SOURCE)"));
        ok("172 sends 1 or 0 only", gmpf.contains("call(Call.SET_DYNAMIC_BLACK_TYPE, p -> p.writeInt(on ? 1 : 0)")
                && countCode(gmpf, "Call.SET_DYNAMIC_BLACK_TYPE") == 1);
        int db = menuAct.indexOf("private void dynamicBlackFlip() throws Exception {");
        ok("dynamic black: the mode read and refused modes checked before 172", db > 0
                && menuAct.indexOf("int mode = hal.pictureMode();", db) < menuAct.indexOf("if (!Sequences.dynamicBlackAllowed(mode)) {", db)
                && menuAct.indexOf("if (!Sequences.dynamicBlackAllowed(mode)) {", db) < menuAct.indexOf("Sequences.dynamicBlackUserSet(hal", db)
                && countCode(rNoAd, "Sequences.dynamicBlackSet(") == 1 && countCode(adapterSrc, "Sequences.dynamicBlackSet(") == 2
                && countCode(adapterSrc, "Sequences.dynamicBlackUserSet(hal, want)") == 2);
        // the third adapter site: the user's options Same contrast and DBLE everywhere and Turn off DBLE in 3D write the
        // dynamic black only behind the same refused modes (its gate, checked before any write) and only over a 174 value
        // the stock switch writes
        int kb = adapterSrc.indexOf("static PictureHold.Field dble(Hal h, ProPictureHal pro, boolean level) {");
        ok("dynamic black of the options: the refused modes in its gate, 172 only over 0 / 1", kb > 0
                && adapterSrc.indexOf("Sequences.dynamicBlackAllowed(h.pictureMode())", kb) > kb
                && adapterSrc.indexOf("Sequences.dynamicBlackAllowed(h.pictureMode())", kb) < adapterSrc.indexOf("Sequences.dynamicBlackSet(h", kb)
                && adapterSrc.contains("new PictureHold.Part(h::dynamicBlack, v -> Sequences.dynamicBlackSet(h, v == 1), 0, 1)"));
        // the fourth adapter site: Turn off rainbow reduction in 3D keeps the dynamic black through the vendor link
        // (settings_t_chain rainbow_reduction_status -> dynamic_black_sw), behind the same refused modes and only over 0 / 1
        int rb = adapterSrc.indexOf("private static void antiRbeBorrow(Hal h, PictureHal p, ProPictureHal pro, boolean on) throws Exception {");
        ok("dynamic black kept through the rainbow reduction in 3D: the refused modes, 172 only back to 0 / 1", rb > 0
                && adapterSrc.indexOf("!Sequences.dynamicBlackAllowed(h.pictureMode())", rb) < adapterSrc.indexOf("Sequences.dynamicBlackSet(h", rb)
                && adapterSrc.indexOf("if (black != 0 && black != 1) {", rb) < adapterSrc.indexOf("Sequences.dynamicBlackSet(h", rb)
                && adapterSrc.contains("Keep.across(h::dynamicBlack, v -> Sequences.dynamicBlackSet(h, v == 1), rbe);"));
        // x50-1338-menu: 173 setDynamicBlackLevel (banned from this app while v1.2.64 forced the low level) only on
        // v1.3.38, behind the firmware guard (DynamicBlackTest.statics), the page switch is the picture settings row's
        // setting, the same rules before its one 172 site (the adapter's second dynamicBlackSet)
        String dbRows = read(new File(src, "X50DynamicBlackRows.java"));
        int sw = dbRows.indexOf("case PICTURE_DB_SWITCH: {");
        ok("dynamic black page switch: the mode read and refused modes checked before 172", sw > 0
                && dbRows.indexOf("int mode = hal.pictureMode();", sw) < dbRows.indexOf("if (!Sequences.dynamicBlackAllowed(mode))", sw)
                && dbRows.indexOf("if (!Sequences.dynamicBlackAllowed(mode))", sw) < dbRows.indexOf("Sequences.dynamicBlackUserSet(hal", sw));
        ok("no contrast enhancement call or row left (166 / 167)", !gmpf.contains("CONTRAST_ENHANCE") && !r.contains("contrastEnhance")
                && !menuAct.contains("CONTRAST_ENHANCE"));
        ok("picture page read on every open", menuAct.contains("            readPicture();\n            showAngles();"));
        int pk = menuAct.indexOf("    private void pick(int id) {");
        // the game mode's driver of the held latency levels (core GamePicture) writes no picture mode since the option
        // Allow picture mode in game mode is gone
        String gamePic = read(new File(src, "X50GamePicture.java"));
        ok("a picked mode: stock setImageMode with the read-back pause, then the whole picture page again", pk > 0
                && menuAct.indexOf("int now = Sequences.pictureModeChoose(hal, stockMenu, id, SystemClock::sleep);", pk) > pk
                && menuAct.indexOf("readPicture();", pk) > menuAct.indexOf("Sequences.pictureModeChoose(", pk)
                && countCode(rNoAd.replace(gamePic, ""), "Sequences.pictureModeChoose(") == 1
                && countCode(adapterSrc, "Sequences.pictureModeChoose(") == 1
                && countCode(gamePic, "Sequences.pictureModeChoose(") == 0 && !r.contains("pictureModeStep"));
        ok("the list: every mode of pickerModes(current), the current one marked and focused",
                menuAct.contains("for (int m : Sequences.pickerModes(stockMenu, cur)) {")
                && menuAct.contains("LinearLayout item = choice(str(Menu.pictureModeKey(stockMenu, m)), m == cur);")
                && menuAct.contains("        Icons.radio(radio, on);")
                && menuAct.contains("View f = current != null ? current : first;"));
        ok("the list opens from PICK on the picture mode row, 34 read first on the worker",
                menuAct.contains("if (repeat == 0 && r == MenuRow.PICTURE_MODE) openPicker();")
                && menuAct.contains("            int cur = hal.pictureMode();\n            main.post(() -> showPicker(cur));"));
        int dk = menuAct.indexOf("@Override public boolean dispatchKeyEvent(KeyEvent e) {");
        ok("BACK on the list returns to the rows (at its UP), the menu stays", dk > 0
                && menuAct.indexOf("if (pickerShown && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {", dk) > dk
                && menuAct.indexOf("closePicker();", dk) < menuAct.indexOf("return super.dispatchKeyEvent(e);", dk));
        ok("a new open of the menu closes the list first", menuAct.contains("        if (pickerShown) closePicker();\n        focusRow(i);"));
        // t18: the placement radio list (stock projection_settings: Auto, desk, ceiling)
        ok("placement: PICK opens the radio list, 9 and 3 read first on the worker",
                menuAct.contains("else if (repeat == 0 && r == MenuRow.PLACEMENT) openPlacement();")
                && menuAct.contains("            boolean auto = hal.autoReverse();\n            int p = hal.putMode();\n"
                + "            showPlacement(auto, p);\n            main.post(() -> showPlacementList(auto, p));"));
        ok("placement list: the tree order, the radio stock shows checked marked and focused",
                menuAct.contains("for (Placement c : Sequences.PLACEMENTS) {")
                && menuAct.contains("Placement shown = Sequences.shownPlacement(auto, p);")
                && menuAct.contains("LinearLayout item = choice(str(Menu.placementKey(c)), c == shown);")
                && menuAct.contains("pickPlacement(c, auto);") && menuAct.contains("pickerRow = MenuRow.PLACEMENT;"));
        int pp = menuAct.indexOf("    private void pickPlacement(Placement c, boolean autoBefore) {");
        String pick = pp > 0 ? menuAct.substring(pp, menuAct.indexOf("\n    }\n", pp)) : "";
        ok("placement Auto: the flipped check (ChoiceCell), Sequences.autoTurn only here",
                pick.contains("boolean target = Sequences.autoTurnTarget(autoBefore);")
                && pick.contains("boolean now = Sequences.autoTurn(hal, target, SystemClock::sleep);")
                && countCode(rNoAd, "Sequences.autoTurn(") == 1 && countCode(r, "Sequences.autoTurnTarget(") == 1
                && countCode(adapterSrc, "Sequences.autoTurn(hal, true, host::pause)") == 1 && countCode(adapterSrc, "Sequences.autoTurn(") == 1);
        ok("placement desk: V5(10) every time", pick.contains(
                "bg(MenuRow.PLACEMENT, () -> showPlacement(false, Sequences.placement(hal, false)));"));
        int cc = pick.indexOf("case CEILING:");
        int cr = pick.indexOf("int cur = hal.putMode();", cc);
        ok("placement ceiling: the X50 hoist rule on the put mode read now, the dialog before the change, nothing on cancel",
                cc > 0 && cr > cc && pick.indexOf("if (!Sequences.ceilingNeedsConfirm(cur)) {", cr) > cr
                && pick.contains("if (a == ConfirmAnswer.CONFIRM) bg(MenuRow.PLACEMENT, () -> showPlacement(false, "
                + "Sequences.ceilingConfirmed(hal)));") && countCode(rNoAd, "Sequences.ceilingConfirmed(") == 1
                && countCode(rNoAd, "Sequences.placement(hal, true)") == 1 && countCode(adapterSrc, "Sequences.ceilingConfirmed(") == 1
                && countCode(adapterSrc, "Sequences.placement(hal, true)") == 1);
        ok("no old desk / ceiling flip left", !menuAct.contains("case PLACEMENT: placement(); return;")
                && !menuAct.contains("private void placement() {"));
        ok("menu open reads the auto flip (9) with the put mode for the placement row, only where the model has it",
                menuAct.contains("            if (Menu.rows(App.bootModel()).contains(MenuRow.PLACEMENT)) {")
                && menuAct.contains(
                "                    int p = hal.putMode();\n                    Boolean auto = null;\n                    try {\n"
                + "                        auto = hal.autoReverse();") && menuAct.contains(
                "show(MenuRow.PLACEMENT, str(Menu.placementKey(auto, p)));"));
        ok("BACK / a pick return the focus to the list's own row", menuAct.contains("View v = views.get(pickerRow);")
                && menuAct.contains("pickerRow = MenuRow.PICTURE_MODE;"));
        // t15 row layout (t14 live: vertical one-letter HDMI titles, a half-screen remote row)
        int ln = menuAct.indexOf("private LinearLayout line(String titleText, TextView value) {");
        String lineSrc = ln > 0 ? menuAct.substring(ln, menuAct.indexOf("\n    }\n", ln)) : "";
        ok("row: the title takes the room left (weight 1, two lines at most)", lineSrc.contains(
                "l.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));")
                && lineSrc.contains("title.setMaxLines(2);"));
        ok("row: the value is one line, capped, ending in an ellipsis", lineSrc.contains("value.setSingleLine(true);")
                && lineSrc.contains("value.setEllipsize(TextUtils.TruncateAt.END);") && lineSrc.contains("value.setMaxWidth(dp(VALUE_MAX_DP));"));
        int vmax = intConst(menuAct, "VALUE_MAX_DP"), panel = intConst(menuAct, "PANEL_DP");
        ok("row: the value cap leaves the title at least half the row", vmax > 0 && panel == 400
                && vmax * 2 <= panel - 2 * 20 - 2 * 12);
        ok("every menu row and list entry uses the one row layout (t18: + the placement list, both lists as radio rows)",
                countCode(menuAct, "line(") == 3 && countCode(menuAct, "choice(") == 3
                && menuAct.contains("LinearLayout l = line(str(r.key()), value);")
                && menuAct.contains(
                        "LinearLayout l = line(titleText, Ui.label(this, \"\", Theme.Text.VALUE_X50_CHOICE, VALUE));")
                && menuAct.contains("LinearLayout item = choice(str(Menu.pictureModeKey(stockMenu, m)), m == cur);")
                && menuAct.contains("LinearLayout item = choice(str(Menu.placementKey(c)), c == shown);"));
        ok("a row that opens a page ends in the chevron of the shared icon set, never a text glyph",
                menuAct.contains("if (r.kind == RowKind.LINK) end(l, Icons.chevron(this), Icons.tint(VALUE, Theme.Color.WHITE, VALUE));"));
        ok("pages: the focused row's scale is not clipped by the page padding", menuAct.contains(
                "        p.setClipToPadding(false);\n        p.setClipChildren(false);") && countCode(menuAct, "page()") == 4);
        // t15: manual focus from the menu keeps the menu (stock consumer X50) with the pill clear of the panel
        ok("overlay from the menu: pill left of the panel", fa.contains(
                "if (getIntent().getBooleanExtra(EXTRA_OVER_MENU, false)) lp.rightMargin = dp(MenuActivity.PANEL_DP);")
                && fa.contains(".putExtra(EXTRA_OVER_MENU, overMenu)") && menuAct.contains("dp(PANEL_DP), ViewGroup.LayoutParams.MATCH_PARENT"));
        ok("only the menu row opens the overlay over the menu", countCode(r, "FocusActivity.open(this, true)") == 1
                && countCode(r, "FocusActivity.open(c, true)") == 0 && countCode(r, "FocusActivity.open(app, true)") == 0);
        // t15: the corner screen opened from the menu returns to it (stock KeyStoneWind over the menu)
        String cor = read(new File(src, "CornerActivity.java"));
        ok("corner row opens the corner screen marked from the menu", menuAct.contains(
                "startActivity(new Intent(this, CornerActivity.class).putExtra(CornerActivity.EXTRA_FROM_MENU, true)"));
        int bk = cor.indexOf("private void back() {");
        ok("corner BACK: at its UP, into the menu on the corner row when opened from there, then close", bk > 0
                && cor.contains("if (code == KeyEvent.KEYCODE_BACK && !e.isCanceled()) {")
                && cor.indexOf("if (fromMenu) KeyReceiver.openMenu(this, MenuRow.MANUAL_KEYSTONE);", bk) > bk
                && cor.indexOf("finish();", bk) > cor.indexOf("KeyReceiver.openMenu(", bk));
        ok("corner: the from-menu mark survives a reset intent", cor.contains("if (i.getBooleanExtra(EXTRA_FROM_MENU, false)) fromMenu = true;")
                && cor.contains("fromMenu = getIntent().getBooleanExtra(EXTRA_FROM_MENU, false);"));
        // every vendor call gets a paced INFO line (both apps, one HalLog class)
        ok("Gmpf logs every call result", tport.contains("                logCall(c, args, show(v));\n                return v;")
                && countCode(tport, "logCall(c, args, \"error \" + e);") == 3 && tport.contains("logCall(c, args, \"unimplemented\");")
                && gmpf.contains("        if (v instanceof Keystone.Grid) return \"corners\";\n        return super.show(v);"));
        File eyeSrc = new File(gsi, "vendors/xgimi/apps/eyeguard/src/org/lumen/x50/eyeguard");   // the XGIMI half of LumenEyeGuard
        String eyeGmpf = read(new File(eyeSrc, "Gmpf.java"));
        ok("LumenEyeGuard Gmpf logs every call result through the same transport", eyeGmpf.contains("final class Gmpf extends AidlTransport<GmpfCall> {")
                && !eyeGmpf.contains("logCall(") && !eyeGmpf.contains("show(") && eyeGmpf.contains("private static final String TAG = \"LumenEye\";"));
        ok("HalLog: one class in lumen-hal, no app copy", new File(APPS, "../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HalLog.java").isFile()
                && !new File(src, "HalLog.java").exists() && !new File(eyeSrc, "HalLog.java").exists()
                && !new File(APPS, "eyeguard/src/org/lumen/x50/eyeguard/HalLog.java").exists());
        ok("LumenProj tag", gmpf.contains("private static final String TAG = \"LumenProj\";"));
        ok("angles refresh only while the menu is in front", menuAct.contains("main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);")
                && menuAct.contains("        resumed = false;\n        main.removeCallbacks(angleTick);")
                && menuAct.contains("if (showAngles() && resumed) main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);"));
        String sleep = read(new File(gsi, "apps/LumenProjector/core/src/org/lumen/projector/power/SleepAlarm.java")), timerHost = read(new File(src, "TimerHost.java"));
        String standby = read(new File(src, "Standby.java"));
        ok("sleep timer expiry = stock power key injection (Standby, the app's one copy)", sleep.contains("host.press(\"sleep timer\", goAsync());") && timerHost.contains("        Standby.press(why, r);")
                && standby.contains("new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER)")
                && standby.contains("                if (r != null) r.finish();"));
        int injections = 0;
        for (File f : src.listFiles()) if (f.getName().endsWith(".java")) injections += Check.countCode(read(f), "sendKeyDownUpSync(");
        ok("one power key injection in the app (Standby): sleep timer, Home sleep tile, power menu, held power key", injections == 1
                && read(new File(src, "PanelReceiver.java")).contains("Standby.press(\"home sleep tile\", goAsync());"));
        // standby cancels a pending timer; the expiry presses power only for a pending timer while the projector is on
        ok("sleep expiry presses for a pending timer while on", Menu.sleepMayPress(1, true));
        ok("no sleep press in standby (it would turn the projector back on)", !Menu.sleepMayPress(1, false));
        ok("no sleep press for a cancelled timer", !Menu.sleepMayPress(0, true) && !Menu.sleepMayPress(-1, true)
                && !Menu.sleepMayPress(0, false));
        int guard = sleep.indexOf("if (!host.mayPress(at, interactive)) {");
        int at = sleep.indexOf("long at = prefs(c).getLong(\"at\", 0);\n        clear(c);");
        ok("sleep expiry: pending time read before clear, interactive from PowerManager, guard before the key",
                at > 0 && guard > at && sleep.contains("boolean interactive = pm != null && pm.isInteractive();")
                && guard < sleep.indexOf("host.press(")
                && sleep.indexOf("return;", guard) < sleep.indexOf("host.press(", guard)
                && timerHost.contains("        return Menu.sleepMayPress(at, interactive);"));
        ok("the shared timer (core power/SleepAlarm) acts on the X50 image only, through the family's host",
                sleep.contains("        if (!host.active()) return;") && timerHost.contains("        return App.isX50();")
                && read(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java"))
                        .contains("        return new org.lumen.x50.projector.TimerHost();")
                && mf.contains("android:name=\"org.lumen.projector.power.SleepAlarm\""));
        int cb = sleep.indexOf("static void cancelOnScreenOff(Context c) {");
        int ce = sleep.indexOf("static void clear(Context c) {");
        ok("standby cancels the alarm (set 0 = AlarmManager.cancel)", cb > 0 && ce > cb
                && sleep.substring(cb, ce).contains("        set(c, 0);"));
        String appSrc = read(new File(src, "App.java"));
        // the wake (stock XgimiWindowManager mSystemActive / checkWakeUpStatus) and the stock sleep or power off
        // (getShutdownMode): App tells both, the light check reads getScreenOnOff on the HAL thread
        String x50Power = read(new File(src, "X50Power.java")), lampOffSrc = read(new File(src, "X50LampOff.java"));
        ok("wake: SCREEN_OFF tells the power key rule, then the vendor sleep (it asks the stock choice), SCREEN_ON starts the light checks",
                appSrc.contains("                    X50Power.onScreenOff(c);\n                    X50Sleep.onScreenOff(c);")
                && !appSrc.contains("Standby.onScreenOff")
                && appSrc.contains("                    X50Power.onScreenOn(c);") && appSrc.contains("            Standby.install(this);"));
        ok("wake: the light checks read getScreenOnOff (DM 28) on the HAL thread, 1 s apart",
                lampOffSrc.contains("l.halThread.execute(") && lampOffSrc.contains("                on = l.hal.screenOn();")
                && x50Power.contains("sMain.postDelayed(check, PowerPress.WAKE_CHECK_MS);")
                && x50Power.contains("long next = press(app).lightCheck(SystemClock.uptimeMillis(), on);")
                && x50Power.contains("press(app).onWake(SystemClock.uptimeMillis());") && x50Power.contains("press(c).onSleep();"));
        ok("wake: a key before the queued SCREEN_ON starts the wake",
                x50Power.contains("if (p.isAsleep() && c.getSystemService(PowerManager.class).isInteractive()) onScreenOn(c);")
                && x50Power.indexOf("onScreenOn(c);   // SCREEN_ON still queued") < x50Power.indexOf("switch (sPress.on("));
        // the stock sleep or power off is the core's one rule (power.SleepRule, Live and the counter there), asked by
        // X50Sleep where stock asks getShutdownMode: an STR sleep (no light standby), before its prepare
        String x50Sleep = read(new File(src, "X50Sleep.java"));
        String coreRule = read(new File(gsi, "apps/LumenProjector/core/src/org/lumen/projector/power/SleepRule.java"));
        int bs = x50Sleep.indexOf("static void beforeSleep(Context c)");
        int ask = x50Sleep.indexOf("if (stockPowerOff(c, \"before the sleep\")) return;", bs);
        ok("sleep or power off: Standby has no rule of its own, the power key only when no stock power off runs",
                !standby.contains("SleepRule.decide") && !standby.contains("powerOffReason") && !standby.contains("sSleeps")
                && !standby.contains("SystemProperties")
                && standby.indexOf("SleepSource.beforeSleep(sApp);") < standby.indexOf("if (X50Sleep.poweringOff())")
                && standby.contains("else new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_POWER);"));
        ok("sleep or power off: X50Sleep asks the core SleepRule after the light standby check, before the prepare",
                bs > 0 && ask > x50Sleep.indexOf("SleepSequences.lightStandby(g, temperatureErr, otaOnBoot) != null) return;", bs)
                && ask < x50Sleep.indexOf("SleepSequences.prepare(g);", bs)
                && x50Sleep.contains("SleepSequences.sleep(g, temperatureErr, otaOnBoot, () -> stockPowerOff(c, \"screen off\"))")
                && x50Sleep.contains("String off = SleepRule.decide(c);") && x50Sleep.contains("                Halt.powerOff(c, why);")
                && x50Sleep.indexOf("SleepRule.woke();") > x50Sleep.indexOf("static void onScreenOn("));
        ok("sleep or power off: never in Lumen OS Live (the core rule reads ro.gsid.image_running)",
                coreRule.contains("if (s != null && !in.live()) {")
                && coreRule.contains("return \"1\".equals(SystemProperties.get(\"ro.gsid.image_running\", \"\"));"));
        ok("sleep or power off: the recipe takes the core rule (LumenProjector.core), the X50-only copy in lumen-menu is gone",
                read(new File(gsi, "vendors/xgimi/platforms/mt9681/app/LumenProjector.core"))
                        .contains("src/org/lumen/projector/power/SleepRule.java\n")
                && !new File(gsi, "apps/core/lumen-menu/src/org/lumen/menu/SleepRule.java").exists());
        ok("the persistent process listens for standby and cancels the timer",
                appSrc.contains("new IntentFilter(Intent.ACTION_SCREEN_OFF)")
                && appSrc.contains("                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {\n                    SleepAlarm.cancelOnScreenOff(c);")
                && mf.contains("android:persistent=\"true\""));
        // the allow list: rows == Gmpf Call list, codes == the X50 table by method name
        List<String[]> allowed = tsv(new File(gsi, "devices/g0111/research/allowed_lumenprojector.tsv"));
        List<String[]> codes = tsv(new File(gsi, "devices/g0111/research/aidl_codes.tsv"));
        // x50-1338-menu: a fw: row (calls of only some firmwares) is checked against the table it names
        List<String[]> codes1338 = tsv(new File(gsi, "devices/g0111/research/aidl_codes_v1338.tsv"));
        // g0170: a row of only the RS30 Ultra v1.2.5 table (its 107 is the shift page flag) is checked against that table
        List<String[]> codes125 = tsv(new File(gsi, "devices/g0170/research/aidl_codes_v125.tsv"));
        // MediaTek's frame capture service is not gmpf, its rows are checked against its own V1 table
        List<String[]> codesVss = tsv(new File(gsi, "vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv"));
        for (String[] row : allowed) {
            if (row[0].equals("-")) continue;
            int hits = 0;
            boolean same = false;
            // the fw: column names one or more tables (g0155/aidl_codes.tsv: the RS30 Flagship's, checked by check_aidl_hal.py)
            boolean fw = java.util.Arrays.stream(row).anyMatch(x -> x.startsWith("fw:")
                    && java.util.Arrays.asList(x.substring(3).split(",")).contains("aidl_codes_v1338.tsv"));
            boolean fw125 = java.util.Arrays.stream(row).anyMatch(x -> x.equals("fw:aidl_codes_v125.tsv"));
            boolean vss = row[0].equals("MtkVssCapture");
            for (String[] c : vss ? codesVss : fw125 ? codes125 : fw ? codes1338 : codes) {
                if (c[0].equals(row[0]) && c[2].equals(row[2])) {
                    hits++;
                    same = c[1].equals(row[1]) && c[3].equals(row[3]);
                }
            }
            ok("X50 table by name: " + row[0] + " " + row[2] + " = " + row[1], hits == 1 && same);
            ok("Gmpf has " + row[0] + " " + row[1] + " " + row[2], gmpf.contains(", " + row[1] + ", \"" + row[2] + "\")")
                    || gmpf.contains(", " + row[1] + ", \"" + row[2] + "\", \""));
        }
        // t20: 11 (correctKeystone) is the maintainer's unban for this app; 59 / 60 the ambient light switch / getter stay out
        for (String forbidden : new String[] {"101", "99", "100", "56", "59", "60"}) {
            for (String[] row : allowed) {
                ok("DisplayManager " + forbidden + " not allowed", !(row[0].equals("DisplayManager") && row[1].equals(forbidden)));
            }
        }
        // rs30-power: 66 only as the stock power key's relight (kPPowerPress), with true only: never the vendor cover
        for (String[] row : allowed) {
            if (row[0].equals("DisplayManager") && row[1].equals("66")) ok("DisplayManager 66 with true only", row[4].equals("args:1"));
        }
        // x50-picture-stock: 151 only as the stock Boost switch (0 / 1), 6 up to the Boost step 11
        int boostRows = 0;
        for (String[] row : allowed) {
            if (!row[0].equals("DisplayManager")) continue;
            if (row[1].equals("151")) { boostRows++; ok("DisplayManager 151 with 0 / 1 only", row[4].equals("args:0..1")); }
            if (row[1].equals("6")) ok("DisplayManager 6 with 1..11 only", row[4].equals("args:1..11"));
        }
        ok("one 151 row", boostRows == 1);
        ok("272 allowed rows (t12 43 + level angles 1 + x50-hdmi 18 + angle dialog 2 + picture page 6 - t17 power-on AF 4 / 5 "
                + "and MotionDetectionManager 5 + t18 getAutoReverse 9 + t20 reset 11 / 63 / 88, light 6 / 7 / 152, zoom and "
                + "shift 15 + core-menu-x50game game menu 12 + rs30-power light 168 / 27 / 28 / 67 / 66 + rs30-menu the RS30 "
                + "picture rows, screen displacement and head 12 + x50-iris 199 / 200 + quick-3d-x50 3D 22 / 23 / 24 / 25 / 10 / "
                + "48 / 57, TV 78 / 38 + rs30-parity-picture the family picture rows 18 less 78, which quick-3d-x50 has "
                + "+ rs30-parity-system strong effect and volume balance 6 + rs30-parity-system2 system temperature 1 "
                + "+ cec-core HDMI-CEC wake 52 / 53 + rs30-parity-projection rotation 142 / 134 and lens memory "
                + "111 / 121 / 109 / 108 / 110 / 107 + x50-parity-gaps aspect ratio 35 / 36 + rs30-parity-picture2 the "
                + "colour and screen pages 25, its original frame's mutex reads 24 / 57 being quick-3d-x50's + x50-feedback1 "
                + "the shift position 98 + x50-picture-stock the Boost switch 151, its IMAX read GmTvManager 127 and the "
                + "dynamic black level tuning 192 / 193 + ai-mode-stock GmTvManager 1 setGmTvCallback + x50-parity-core the relink's "
                + "GmTvManager 106 getSignalStatus + signal-dev the signal panel's reads GmTvManager 75 / 131 / 153 / 173 / "
                + "192 and TemperatureManager 7 + power-on-ac the Power On Auto Boot row GmFactoryManager 36 / 37 "
                + "+ stock-gaps-1 the high altitude switch SystemManager 226 / 227 + wall-color the wall colour adaptation "
                + "DisplayManager 150 / 108 / 115 / 114 and ProjectorFocusManager 1 setFocusCallback + rs232-parental the "
                + "serial port control SystemManager 1 setSystemCallback, 208..213, 218..221 and 230 + user-picture-modes GmTvManager 195 / 196 / 197 / 198 "
                + "+ x50-1338-menu the v1.3.38 dynamic black page 173 / 175 / 233 / 234 / 235 and the signal colour space TV 204 + x50-1338-menu2 the colour uniformity "
                + "DisplayManager 217..223 and its entry check 207 + g0170 the shift page flag at ProjectorFocusManager 107 of the RS30 Ultra v1.2.5 + x50-live-1124 the About FPGA row DisplayManager 37) + x50-str-1126 the stock sleep's PowerManager 6 goToSleep(0, 0) / (4, 2), "
                + "the light standby's wakeUp 12 and its reads SystemManager 48 / 225 / 248 + x50-game-1128 the game menu's "
                + "HDR item GmTvManager 191 setHGiGMode + x50-game2-1128 the game menu's FreeSync item GmTvManager 172 + x50-game3-1128 the game menu's screen shift GmTvManager 151, 41, 171 + stamp-hdmi-1129 the vendor audio events GmAudioManager 1 setAudioCallback + x50fam-parity "
                + "the TITAN rainbow reduction mode DisplayManager 206 / 204 + of1299-1203 the original frame's timing step "
                + "of the TITAN v1.2.99 DisplayManager 49 and its toast read GmTvManager 132 + fftb-1207 the frame capture "
                + "MtkVssCapture 1 / 2 / 6 / 12 + ebl-1207 Dynamic laser DisplayManager 116 + rs30-ak-1210 the auto keystone "
                + "screen's ack DisplayManager 68 + dv-hours-1211 the About hours SystemManager 206 / DisplayManager 176 + dv-tips-1211 the Dolby Vision start DisplayManager 138 / 139 "
                + "+ imax-1211 the IMAX answer GmTvManager 124 + ux2-1213 the lens memory restore's hall read ProjectorFocusManager 96",
                allowed.size() == 272);
        boolean md8 = false, md9 = false;
        for (String[] row : allowed) {
            if (row[0].equals("MotionDetectionManager") && row[1].equals("8")) {
                md8 = row[4].startsWith("(false | true): ") && row[4].contains("true ONLY from the projection Auto radio");
            }
            if (row[0].equals("MotionDetectionManager") && row[1].equals("9")) md9 = row[4].startsWith("read only (t18)");
        }
        ok("t18 allow list: MD 8 true only from the Auto radio, MD 9 a read", md8 && md9);
        for (String[] row : allowed) {
            ok("t17: no power-on AF or AF-when-moved getter row: " + row[0] + " " + row[1], !(row[0].equals("ProjectorFocusManager")
                    && (row[1].equals("4") || row[1].equals("5"))) && !(row[0].equals("MotionDetectionManager") && row[1].equals("5")));
            if (row[0].equals("GmAudioManager") && row[1].equals("6")) {
                ok("setSoundeffect row names the X50 list", row[4].startsWith("the X50 tree sound_effect values only, in its order "
                        + "(3 AI, 2 music, 1 movie, 4 karaoke, 12 sports, 20 standard)"));
            }
        }
        for (String m : new String[] {"powerOnAFEnable", "isPowerOnAFEnabled", "getAngTriggerAF"}) {
            ok("Gmpf never names " + m + " (t17)", !gmpf.contains("\"" + m + "\""));
        }
        ok("setAngTriggerAF only through moveAfSet (Hal + Gmpf + Sequences.toggle)", countCode(gmpf, "Call.SET_ANG_TRIGGER_AF") == 1
                && countCode(r, "moveAfSet(") == 2 && seq.contains("if (t == HalToggle.SMART_AF) h.moveAfSet(on);"));
        String perms = read(new File(app, "image/x50-projector.xml"));
        ok("default permissions for this package only", perms.contains("package=\"org.lumen.x50.projector\"")
                && perms.contains("BLUETOOTH_SCAN") && perms.contains("BLUETOOTH_CONNECT"));
        // strings: every key in the default folder and in each of the 17 locales
        List<String> need = new ArrayList<>();
        for (MenuRow row : Menu.rows()) need.add(row.key());
        for (MenuSection s : MenuSection.values()) need.add(s.key());
        for (String k : new String[] {"eye_unknown", "eye_off", "eye_on", "eye_on_follow", "eye_on_full", "eye_mode_follow",
                "eye_mode_full", "put_auto", "put_desk", "put_ceiling", "sound_standard", "sound_movie", "sound_music", "sound_sports",
                "sound_news", "sound_game", "sound_vocal", "sound_ai", "sound_karaoke", "unavailable", "focusing", "failed", "ak_running", "ak_not_started", "perms_ok",
                "perms_missing", "remote_battery_low", "sleep_left", "hal_unreachable", "ceiling_title",
                "pm_ai", "pm_sport", "pm_soft", "pm_filmmaker", "pm_isf_day", "pm_isf_night", "pm_color_accuracy", "pm_office",
                "pm_standard", "pm_movie", "pm_game", "pm_user", "pm_performance", "pm_hdr_vivid", "pm_other", "black_not_office",
                "pm_performance_desc", "pm_performance_confirm",
                "speed_standard", "speed_top", "speed_switch", "speed_top_confirm"}) {
            need.add(k);
        }
        String[] locales = {"", "-ar", "-be", "-de", "-es", "-fr", "-it", "-ja", "-kk", "-ko", "-pl", "-pt", "-pt-rBR", "-ru",
                "-tr", "-uk", "-zh-rCN", "-zh-rTW"};
        // lumen-common-strings (tools/i18n/catalog.py adopt): a text shared with other apps is an alias in res/values
        // (<string name="k">@string/lumen_x</string>) and its translation lives once in the module; a key is present
        // in a locale when the app's file has it or the default file aliases it to a vocabulary text of that locale
        ok("vocabulary: every alias of this app names a text of lumen-common-strings, in every locale",
                aliasesResolve(app, gsi, locales));
        for (String loc : locales) {
            File sf = new File(app, "res/values" + loc + "/strings.xml");
            ok("strings folder values" + loc, sf.isFile());
            if (!sf.isFile()) continue;
            String s = read(sf) + aliasedNames(app);
            // x50-hdmi: the HDMI / sound rows live in strings_hdmi.xml (texts reused from LumenProjector / LumenProjector);
            // a translatable="false" text of the default folder (row_earc "eARC") counts for every locale
            File hf = new File(app, "res/values" + loc + "/strings_hdmi.xml");
            ok("strings_hdmi.xml texts in values" + loc, Check.strings(hf).contains("<string "));
            s += Check.strings(hf);
            for (String line : read(new File(app, "res/values/strings_hdmi.xml")).split("\n")) {
                if (line.contains("translatable=\"false\"")) s += line;
            }
            // t14 picture page: strings_picture.xml (texts reused from LumenProjector / LumenProjector / LumenProjector)
            File pf = new File(app, "res/values" + loc + "/strings_picture.xml");
            ok("strings_picture.xml texts in values" + loc, Check.strings(pf).contains("<string "));
            s += Check.strings(pf);
            for (String line : read(new File(app, "res/values/strings_picture.xml")).split("\n")) {
                if (line.contains("translatable=\"false\"")) s += line;
            }
            // t19 game speed row: strings_speed.xml, every text the Z9X panel's own (no new translation)
            File gf = new File(app, "res/values" + loc + "/strings_speed.xml");
            ok("strings_speed.xml texts in values" + loc, Check.strings(gf).contains("<string "));
            s += Check.strings(gf);
            for (String[] p : new String[][] {{"row_game_speed", "strings_panel.xml", "panel_game_speed"},
                    {"speed_standard", "strings_panel.xml", "panel_speed_standard"}, {"speed_top", "strings_panel.xml", "panel_speed_top"},
                    {"speed_switch", "strings_panel.xml", "panel_switch"},
                    {"speed_top_confirm", "strings_parity.xml", "game_top_speed_confirm"}}) {
                String v = stringOf(gf, p[0]);
                ok(p[0] + " = LumenProjector " + p[2] + " in values" + loc, v != null && v.equals(stringOf(
                        z9xRes(gsi, "values" + loc, p[1]), p[2])));
            }
            // RS30 performance warning: the stock RS30 dialog's meaning (vents, 25 °C, not for long, wears out) in
            // strings_picture.xml, its OK the shared "Turn on"
            String pd = stringOf(pf, "pm_performance_desc");
            ok("pm_performance_desc names the stock 25 °C in values" + loc, pd != null && pd.contains("25 °C"));
            String pc = resolved(app, gsi, loc, "strings_picture.xml", "pm_performance_confirm");
            ok("pm_performance_confirm = lumen-common-strings lumen_turn_on in values" + loc, pc != null && pc.equals(stringOf(
                    new File(gsi, "apps/core/lumen-common-strings/res/values" + loc + "/lumen_strings.xml"), "lumen_turn_on")));
            // t20 light row: strings_light.xml, the Z9X panel's texts
            File lf = new File(app, "res/values" + loc + "/strings_light.xml");
            ok("strings_light.xml texts in values" + loc, Check.strings(lf).contains("<string "));
            s += Check.strings(lf);
            for (String[] p : new String[][] {{"row_light", "panel_lamp"}, {"light_boost", "panel_boost"}}) {
                String v = resolved(app, gsi, loc, "strings_light.xml", p[0]);
                ok(p[0] + " = LumenProjector " + p[1] + " in values" + loc, v != null && v.equals(stringOf(
                        z9xRes(gsi, "values" + loc, "strings_panel.xml"), p[1])));
            }
            File zf = new File(app, "res/values" + loc + "/strings_zoom.xml");
            s += Check.strings(zf);
            // the statistics switch row: strings_stats.xml, the Z9X settings text (no new translation)
            File tf = new File(app, "res/values" + loc + "/strings_stats.xml");
            ok("strings_stats.xml texts in values" + loc, Check.strings(tf).contains("<string "));
            s += Check.strings(tf);
            String st = stringOf(tf, "row_stats");
            ok("row_stats = LumenProjector stats_row in values" + loc, st != null && st.equals(stringOf(
                    z9xRes(gsi, "values" + loc, "strings_stats.xml"), "stats_row")));
            for (String k : need) ok("string " + k + " in values" + loc, s.contains("name=\"" + k + "\""));
            // t15: the short row values reuse existing translations (t14 live: the long texts broke the row layout)
            String hd = resolved(app, gsi, loc, "strings_hdmi.xml", "hdmi_only");
            ok("hdmi_only = Play 6 projector (apps/LumenProjector/core) panel_tile_hdmi_only in values" + loc, hd != null && hd.equals(stringOf(
                    new File(gsi, "apps/LumenProjector/core/res/values" + loc + "/strings_panel.xml"), "panel_tile_hdmi_only")));
            // the value is one shared text now, so its length is held here (longest today: 13)
            ok("hdmi_only fits the row in values" + loc + " (one line, at most 20 characters)",
                    hd != null && hd.length() <= 20 && !hd.contains("\\n"));
            String rs = resolved(app, gsi, loc, "strings.xml", "remote_searching");
            ok("remote_searching = lumen-remote lumen_remote_pair_searching in values" + loc, rs != null && rs.equals(stringOf(
                    new File(gsi, "apps/core/lumen-remote/res/values" + loc + "/lumen_strings_remote.xml"), "lumen_remote_pair_searching")));
            // the module text is the row value, so the row keeps its one-line length here (longest today: ar, 34)
            ok("remote_searching fits the row in values" + loc + " (one line, at most 36 characters)",
                    rs != null && rs.length() <= 36 && !rs.contains("\\n"));
            // t16: the ALLM row values are the Z9X panel's texts for the same stock choice
            for (String[] p : new String[][] {{"allm_signal", "panel_allm_signal"}, {"allm_device", "panel_allm_device"}}) {
                String v = resolved(app, gsi, loc, "strings_hdmi.xml", p[0]);
                ok(p[0] + " = LumenProjector " + p[1] + " in values" + loc, v != null && v.equals(stringOf(
                        z9xRes(gsi, "values" + loc, "strings_panel.xml"), p[1])));
            }
            ok("no contrast enhancement text left in values" + loc, !s.contains("name=\"row_contrast_enhance\""));
            // t17: sound mode 3 is the stock AI mode, its text is the Z9X panel's "AI sound"
            String sa = resolved(app, gsi, loc, "strings.xml", "sound_ai");
            ok("sound_ai = LumenProjector panel_sound_ai in values" + loc, sa != null && sa.equals(stringOf(
                    z9xRes(gsi, "values" + loc, "strings_panel.xml"), "panel_sound_ai")));
            // t18: the Auto placement radio is the Z9X panel's projection "Auto" (panel_proj_auto)
            String pa = resolved(app, gsi, loc, "strings.xml", "put_auto");
            ok("put_auto = LumenProjector panel_proj_auto in values" + loc, pa != null && pa.equals(stringOf(
                    z9xRes(gsi, "values" + loc, "strings_panel.xml"), "panel_proj_auto")));
            for (String gone : new String[] {"sound_auto", "row_power_on_af", "row_move_af", "sound_now"}) {
                ok("no " + gone + " text left in values" + loc, !s.contains("name=\"" + gone + "\""));
            }
        }
    }

    /** The names aliased in res/values/*.xml to the vocabulary, as name="..." markers (they count in every locale). */
    static String aliasedNames(File app) throws Exception {
        StringBuilder b = new StringBuilder();
        File[] fs = new File(app, "res/values").listFiles();
        if (fs == null) return "";
        java.util.regex.Matcher m;
        for (File f : fs) {
            if (!f.getName().endsWith(".xml")) continue;
            m = java.util.regex.Pattern.compile("<string name=\"([^\"]+)\"[^>]*>@string/lumen_[a-z0-9_]+</string>").matcher(read(f));
            while (m.find()) b.append(" name=\"").append(m.group(1)).append("\"");
        }
        return b.toString();
    }

    /** The text of NAME in locale LOC: the app's own file, else the vocabulary text its default-file alias names. */
    static String resolved(File app, File gsi, String loc, String file, String name) throws Exception {
        File own = new File(app, "res/values" + loc + "/" + file);
        java.util.regex.Matcher def = java.util.regex.Pattern.compile("<string name=\"" + name + "\"[^>]*>@string/").matcher(
                Check.read(new File(app, "res/values/" + file)));
        // a copy next to an alias of a shared text: refused
        if (def.find() && !loc.isEmpty() && own.isFile() && Check.read(own).contains("<string name=\"" + name + "\"")) return null;
        return stringOf(own, name);
    }

    /** Every alias of res/values names a vocabulary (or lumen-remote) key present in every locale, with no app copy. */
    static boolean aliasesResolve(File app, File gsi, String[] locales) throws Exception {
        File[] fs = new File(app, "res/values").listFiles();
        if (fs == null) return false;
        int n = 0;
        for (File f : fs) {
            if (!f.getName().endsWith(".xml")) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"([^\"]+)\"[^>]*>@string/lumen_[a-z0-9_]+</string>")
                    .matcher(Check.read(f));
            while (m.find()) {
                n++;
                for (String loc : locales) if (resolved(app, gsi, loc, f.getName(), m.group(1)) == null) return false;
            }
        }
        return n > 0;
    }

    /** The text of string NAME in a strings file, null when the file or the string is missing. */
    static String stringOf(File f, String name) throws Exception {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"" + name + "\"[^>]*>(.*?)</string>",
                java.util.regex.Pattern.DOTALL).matcher(Check.strings(f));
        return m.find() ? m.group(1) : null;
    }

    /** The value of a `static final int NAME = n;` in a source, -1 when there is none. */
    static int intConst(String s, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("static final int " + name + " = (\\d+);").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** Occurrences outside comments (lines starting with '*' or '//'). */
    static int countCode(String s, String what) {
        return Check.countCode(s, what);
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
        want.addAll(List.of("getUitiltShiftSwithStatus(true)", "setKstPrepare(true,1)", "getProjectorPutMode()",
                "setTiltShiftMove(1,0.0)", "setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()", "getProjectorPutMode()",
                "setTiltShiftMove(1,0.0)", "setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()", "getCurrentZoomStep2()",
                "zoomFinish(0)", "setKstPrepare(false,1)", "setPushPullScreenState(0)"));
        ok("API shift up x2: the screen's open, the shift page, two presses with their stops, the close", r.kind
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
        ok("API shift: words", DirectLens.shiftKey("up") == LensKey.UP && DirectLens.shiftKey("down") == LensKey.DOWN
                && DirectLens.shiftKey("left") == LensKey.LEFT && DirectLens.shiftKey("right") == LensKey.RIGHT
                && DirectLens.shiftKey(null) == null);
    }

    /** The focus steps (Focuser.pulse over FocusHold): the stock settings' pulse, 1 or 0, 400 ms, 2, no 17. */
    static void focusPulse() throws Exception {
        List<Long> slept = new ArrayList<>();
        Fake f = new Fake();
        FocusHold h = new FocusHold(f);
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
        FocusHold gh = new FocusHold(g);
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
                LensHold.direction(LensKey.UP, 0) == 1 && LensHold.direction(LensKey.DOWN, 0) == 2
                        && LensHold.direction(LensKey.LEFT, 2) == 3 && LensHold.direction(LensKey.RIGHT, 2) == 4);
        ok("ceiling (put 1 / 3): UP 2, DOWN 1, LEFT 4, RIGHT 3",
                LensHold.direction(LensKey.UP, 1) == 2 && LensHold.direction(LensKey.DOWN, 3) == 1
                        && LensHold.direction(LensKey.LEFT, 1) == 4 && LensHold.direction(LensKey.RIGHT, 3) == 3);
        Fake f = new Fake();
        LensHold h = new LensHold(f);
        h.press(LensKey.UP);
        ok("first press: setKstPrepare(true, 1), the put mode read, setTiltShiftMove(1, 0)",
                f.log.equals(List.of("setKstPrepare(true,1)", "getProjectorPutMode()", "setTiltShiftMove(1,0.0)")) && h.moving());
        ok("shift: after the first press setKstPrepare(false, 1) is owed (GeometryOwed)", GeometryOwed.owed(GeometryOwed.prepare(1)));
        f.log.clear();
        h.press(LensKey.UP);
        ok("the same direction while moving: no second move", f.log.equals(List.of("getProjectorPutMode()")));
        f.log.clear();
        ok("stop: setTiltShiftMove(5, 0) then setTiltShiftCompensation()", h.stop()
                && f.log.equals(List.of("setTiltShiftMove(5,0.0)", "setTiltShiftCompensation()")) && !h.moving());
        f.log.clear();
        ok("stop when nothing moves: nothing sent", !h.stop() && f.log.isEmpty());
        h.press(LensKey.LEFT);
        f.log.clear();
        h.press(LensKey.RIGHT);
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
        h.press(LensKey.UP);
        ok("ceiling: UP sends 2", f.log.contains("setTiltShiftMove(2,0.0)"));
        h.stop();
        f.shiftFailMove = true;
        boolean threw2 = false;
        try {
            h.press(LensKey.DOWN);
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
        ok("a reversed digital range: LEFT past it sends nothing (UNKNOWN)", q.step(1) == ZoomResult.UNKNOWN
                && !r.log.toString().contains("setDigitalZoomStep"));
        ok("watchdog as the focus hold (700 ms), stop retry 200 ms x 10", LensHold.WATCHDOG_MS == 700
                && LensHold.STOP_RETRY_MS == 200 && LensHold.STOP_RETRIES == 10);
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

    static void staticsT20(File app, File gsi) throws Exception {
        String gm = gmpfView(new File(app, "src/org/lumen/x50/projector"));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\\b([A-Z][A-Z0-9_]*)\\((?:null|Iface\\.[A-Z]+), (?:0x[0-9A-F]+|\\d+), \"(\\w+)\"(?:, \"([^\"]*)\")?\\)").matcher(gm);
        int specs = 0, bad = 0;
        java.util.Set<String> withSpec = new java.util.HashSet<>();
        while (m.find()) {
            if (m.group(3) == null) continue;
            specs++;
            withSpec.add(m.group(1));
            if (org.lumen.hal.ArgSpec.error(m.group(3)) != null) bad++;
        }
        ok("every Gmpf argument spec well formed (" + specs + ")", specs >= 23 && bad == 0);
        for (String c : new String[] {"CORRECT_KEYSTONE", "ZOOM_CONTROL", "SET_TILT_SHIFT_MOVE", "SET_DLP_LUMENS_LEVEL",
                "GET_DLP_LUMENS_LEVEL", "GET_LENS_DISP_MODE", "ZOOM_START", "ZOOM_FINISH", "SET_OPTICAL_ZOOM_STEP",
                "SET_DIGITAL_ZOOM_STEP", "GET_ZOOM_STEP_RANGE", "GET_CURRENT_ZOOM_STEP2", "SET_KST_PREPARE",
                "SET_OPTICAL_ZOOM_LIMIT_STEP", "GET_CURRENT_ZOOM_LIMIT_STEP", "AUTO_FOCUS", "GET_SHIFT_PROFESSIONAL_MODE",
                "SET_TILT_SHIFT_KST_ALG_INFO", "SET_TILT_SHIFT_COMPENSATION", "GET_UITILT_SHIFT_SWITH_STATUS",
                "SET_PUSH_PULL_SCREEN_STATE", "SET_HUMAN_DETECT_ON_OFF", "SET_HUMAN_DETECT_MODE"}) {
            ok("t20 Call " + c + " carries an argument range", withSpec.contains(c));
        }
        ok("Gmpf: 11 sends (byte) 50 only", gm.contains("p -> p.writeByte((byte) Hal.KEYSTONE_LOW_DEFAULT)"));
        ok("Gmpf: 3 sends (byte) 47 only", gm.contains("p -> p.writeByte((byte) Hal.AF_AFTER_ZOOM)") && Hal.AF_AFTER_ZOOM == 47);
        ok("Gmpf: 88 writes the float 0 after the type", gm.contains("p.writeInt(type); p.writeFloat(0f);")
                && gm.contains("p.writeInt(Hal.SHIFT_HOME); p.writeFloat(0f);"));
        String tr = read(new File(gsi, "vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java"));
        int chk = tr.indexOf("ArgSpec.matches(spec, words(data, start))"), tx = tr.indexOf("b.transact(c.code()");
        ok("AidlTransport checks the argument range before the transact", chk > 0 && tx > chk
                && tr.indexOf("throw new IllegalArgumentException", chk) < tx && tr.contains("default String args() { return null; }"));
        // ai-mode-stock: the stock AI picture quality on the family (X50AiPq over org.lumen.aipq.AiPq)
        ok("AidlTransport: a callback once per vendor binder, again after a restart",
                tr.contains("if (state(c.iface()).callbacks.contains(descriptor)) return false;")
                && tr.contains("if (st.binder == b) st.callbacks.add(descriptor);")
                // a dropped binder (need, drop, forgetAll) forgets its callbacks, a vendor death (died) too
                && tr.split(java.util.regex.Pattern.quote("st.verified = false;\n                st.callbacks.clear();"), -1).length == 4
                && tr.contains("st.refused = false;\n                st.callbacks.clear();")
                && tr.contains("BinderArgs a = p -> p.writeStrongBinder(cb);") && tr.contains("st.hash = h;"));
        ok("AidlTransport: the callback answers as the stock stub (VINTF, the event, the two meta calls, the reply)",
                tr.contains("            markVintfStability();\n            attachInterface(this, descriptor);")
                && tr.contains("if ((flags & FLAG_ONEWAY) == 0 && reply != null) reply.writeNoException();")
                && tr.contains("if (code == META_VERSION) reply.writeInt(version); else reply.writeString(hash);")
                && tr.split(java.util.regex.Pattern.quote("data.enforceInterface(descriptor);"), -1).length == 3 && tr.contains("if (code != EVENT) return super.onTransact("));
        ok("Gmpf: the AI scene write 10..17 only, the TV callback on GmTvManager 1",
                gm.contains("static final int AI_SCENE_FIRST = 10, AI_SCENE_LAST = 17;")
                && gm.contains("if (scene < AI_SCENE_FIRST || scene > AI_SCENE_LAST) {")
                && gm.contains("p -> { p.writeInt(Hal.PICTURE_SOURCE); p.writeInt(scene); }")
                && gm.contains("return registerCallback(Call.SET_GM_TV_CALLBACK, TV_CALLBACK, sink);")
                && gm.contains("static final String TV_CALLBACK = \"xgimi.hardware.gmpf.IGmTvCallback\";")
                && gm.contains("    @Override public void pictureModeWritten(int id) {\n        X50AiPq.afterOwnWrite(this, id);"));
        String aiq = read(new File(app, "src/org/lumen/x50/projector/X50AiPq.java"));
        String appSrc = read(new File(app, "src/org/lumen/x50/projector/App.java"));
        // the GmTvManager callback is one sink since the signal panel (30acc000): the AI driver first, then the panel
        ok("X50AiPq: AiPq over the family's calls, the film default, started at boot and reset at SCREEN_ON",
                aiq.contains("@Override public void setPictureMode(int mode) throws Exception { g.aiSceneSet(mode); }")
                && aiq.contains("MODEL_SCENE = \"film\"") && aiq.contains("                g.tvCallbackSet(sink(d));")
                && aiq.contains("            if (g.tvCallbackSet(sink(d))) {")
                && aiq.contains("        return (type, msg) -> {\n            d.onTvEvent(type, msg);\n"
                        + "            org.lumen.signal.SignalPanel.onTvEvent(type, msg);")
                && aiq.contains("@Override public boolean videoPlaying() throws Exception { return g.videoPlaying(); }")
                && aiq.contains("@Override public int current3DFormat() throws Exception { return g.format3d(); }")
                && aiq.contains("@Override public int hdrType() throws Exception { return g.hdrType(); }")
                && appSrc.contains("X50AiPq.install(this);")
                && appSrc.contains("                    X50LampOff.onScreenOn(c);\n                    X50AiPq.onScreenOn();"));
        // the picture values of every input (lumen-menu InputCopy): the vendor's events reach it, the input is TV 4
        String feats = read(new File(app, "src/org/lumen/x50/projector/Mt9681Features.java"));
        ok("picture on all inputs: X50AiPq's events reach ProjectorMenu, App installs it, readInput reads TV 4 off main",
                aiq.contains("            X50NonGameClose.onTvEvent(type, msg);\n"
                        + "            org.lumen.projector.panel.ProjectorMenu.onTvEvent(type, msg);")
                && appSrc.contains("        org.lumen.projector.panel.ProjectorMenu.installInputs(this);")
                && feats.contains("    @Override public void readInput(Consumer<Integer> cb) {\n        halThread.execute(() -> {")
                && feats.contains("                s = hdmi == null ? null : hdmi.currentInputSource();")
                && feats.contains("            main.execute(() -> cb.accept(in));"));
        // the user's picture options (PictureHolds: Same
        // contrast and DBLE everywhere, Turn off DBLE in 3D, Turn off Original frame rate in 3D, Allow lowering brightness
        // at F5.5 and F7) are checked after the vendor's own reloads, each on its own
        ok("X50AiPq: the held values checked after a TV event, at SCREEN_ON and at boot, on the HAL thread later",
                aiq.contains("            PictureChecks.onTvEvent(type, msg, X50AiPq::holdCheck);\n")
                && aiq.contains("        d.screenOn();\n        PictureChecks.screenOn(X50AiPq::holdCheck);\n")
                && aiq.contains("            d.connected();\n            PictureChecks.screenOn(X50AiPq::holdCheck);")
                && aiq.contains("        HalThread.postDelayed(\"picture holds\", g -> {\n"
                        + "            if (PictureHolds.threeD().active()) PictureHoldTable.look(X50ThreeD.read(g), g, g, g);\n"
                        + "            if (PictureHolds.rbe3d().active()) logHold(\"rainbow reduction in 3d\", () -> PictureHoldTable.lookRbe(X50ThreeD.read(g), g, g, g, g));\n"
                        + "            if (PictureHolds.frame3d().owes()) logHold(\"original frame in 3d\", () -> PictureHoldTable.lookFrame(X50ThreeD.read(g), g));\n"
                        + "            logHold(\"contrast hold\", () -> PictureHolds.hold().checkAll(PictureHoldTable.table(g, g, g, g)));\n"
                        + "            logHold(\"iris light hold\", () -> IrisLight.check(g, StockLight.boost(App.bootModel())));\n"
                        + "        }, ms);\n")
                && aiq.contains("            int r = check.call();\n")
                && aiq.contains("        } catch (Exception e) {\n            Log.w(TAG, what + \": \" + e);"));
        String unb = read(new File(gsi, "devices/g0111/research/unbanned_lumenprojector.tsv"));
        int rows = 0;
        for (String l : unb.split("\n")) {
            if (l.startsWith("#") || l.trim().isEmpty()) continue;
            rows++;
            ok("unbanned row for LumenProjector only: " + l.split("\t")[2], l.startsWith("LumenProjector\t"));
        }
        ok("unbanned: exactly 11, 88, 3, 122, the lens memory 107-110 and the stock sleep's goToSleep and wakeUp", rows == 10
                && unb.contains("\tPowerManager\t6\tgoToSleep\targs:0,0;4,2\t")
                && unb.contains("\tPowerManager\t12\twakeUp\targs:2\t")
                && unb.contains("\tProjectorFocusManager\t107\texecuteNimbleOpticalPos\targs:1..999\t")
                && unb.contains("\tProjectorFocusManager\t108\tupdateNimbleOpticalPos\targs:1..999,s:512\t")
                && unb.contains("\tProjectorFocusManager\t109\tcreateNimbleOpticalPos\targs:1..999,s:512\t")
                && unb.contains("\tProjectorFocusManager\t110\tdeleteNimbleOpticalPos\targs:1..999\t")
                && unb.contains("\tDisplayManager\t11\tcorrectKeystone\targs:50\t")
                && unb.contains("\tProjectorFocusManager\t88\tsetTiltShiftMove\targs:1..5,f:0;9..10,f:-5000..5000;13,f:0;18..21,f:20\t")
                && unb.contains("\tProjectorFocusManager\t3\tautoFocus\targs:47\t")
                && unb.contains("\tSystemManager\t122\tpantiltElectricMove\targs:3..8,f:0\t"));
        String conf = "\n" + Check.descriptor(gsi, "devices/g0111/device.conf");
        ok("device.conf: hal_unbanned names the menu only",
                conf.contains("\nhal_unbanned=apps/LumenProjector/host/activity:devices/g0111/research/unbanned_lumenprojector.tsv\n"));
        String man = read(new File(app, "AndroidManifest.xml"));
        int la = man.indexOf("android:name=\".LensActivity\"");
        ok("manifest: LensActivity, not exported", la > 0 && man.indexOf("android:exported=\"false\"", la) > la
                && man.indexOf("android:exported=\"false\"", la) < man.indexOf("/>", la));
        int mva = man.indexOf("android:name=\".MoveActivity\"");
        ok("manifest: MoveActivity, not exported", mva > 0 && man.indexOf("android:exported=\"false\"", mva) > mva
                && man.indexOf("android:exported=\"false\"", mva) < man.indexOf("/>", mva));
        String act = read(new File(app, "src/org/lumen/x50/projector/LensActivity.java"));
        String gmpfSrc = read(new File(app, "src/org/lumen/x50/projector/Gmpf.java"));
        ok("LensActivity: focus loss stops the lens", act.contains("if (!has) stop();"));
        ok("LensActivity: onPause closes everything", act.contains("    @Override protected void onPause() {\n        closeAll();"));
        ok("LensActivity: key repeat feeds the watchdog, any UP stops", act.contains("        } else if (down) {\n            feed();\n        } else {\n            stop();"));
        ok("LensActivity: watchdog armed after a move", act.contains("if (LENS.moving()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);"));
        ok("LensActivity: the range picture reads when the shift page opens, after each stop and while the lens moves",
                act.contains("                    HAL.shiftPage(true);\n                    readShift();")
                && act.contains("            stop();                                                  // any UP, also a cancelled one\n"
                        + "            H.removeCallbacks(shiftRead);\n            H.post(shiftRead);")
                && act.contains("            press(k);\n            H.removeCallbacks(shiftRead);\n            H.postDelayed(shiftRead, SHIFT_READ_MS);")
                && act.contains("        if (LENS.moving() && !closed) H.postDelayed(shiftRead, SHIFT_READ_MS);")
                && act.contains("        H.removeCallbacks(shiftRead);\n        H.post(() -> {\n            sRetries = 0;"));
        ok("LensActivity: the range picture only on the shift page",
                act.contains("        range.setVisibility(shiftPage ? android.view.View.VISIBLE : android.view.View.GONE);"));
        ok("Gmpf: the shift position read takes only the two stock orientations",
                gmpfSrc.contains("if (orientation != 0 && orientation != 1) throw new IllegalArgumentException(\"getTiltShiftMovePositionPercentage \" + orientation);"));
        ok("LensActivity: the zoom debounce", act.contains("if (now - lastZoomKey < Zoom.DEBOUNCE_MS) return true;"));
        ok("LensActivity: the screen opens and closes through LensOpen (147(1) at open, 147(0) at close)",
                act.contains("for (String f : SCREEN.open()) Log.w(App.TAG, \"zoom open: \" + f);")
                        && act.contains("String left = SCREEN.leave();") && !act.contains("HAL.pushPullScreenState(")
                        && !act.contains("HAL.shiftKstAlgInfo("));
        ok("LensActivity: no long dash in the zoom text", !act.contains("\u2013") && !act.contains("\u2014"));
        ok("LensActivity: MENU = the whole keystone reset", act.contains("Sequences.keystoneReset(HAL);"));
        ok("LensActivity: the eye guard blocks it", act.contains("Menu.mayOpenOver(KeyReceiver.topPackage(this))"));
        ok("LensActivity: a model without the zoom row (G0153) never opens it",
                act.contains("                || ModelMenu.lacks(App.bootModel(), org.lumen.menu.FeatureId.ZOOM)) {"));
        String ma = read(new File(app, "src/org/lumen/x50/projector/MenuActivity.java"));
        ok("menu: the zoom row opens LensActivity", ma.contains("} else if (r == MenuRow.ZOOM_SHIFT) {")
                && ma.contains("new Intent(this, LensActivity.class)"));
        List<MenuRow> rows2 = Menu.rows();
        ok("zoom row after the manual keystone, before the reset (stock tree order)",
                rows2.indexOf(MenuRow.ZOOM_SHIFT) == rows2.indexOf(MenuRow.MANUAL_KEYSTONE) + 1
                        && rows2.indexOf(MenuRow.KEYSTONE_RESET) == rows2.indexOf(MenuRow.ZOOM_SHIFT) + 1
                        && MenuRow.ZOOM_SHIFT.kind == RowKind.LINK);
        ok("light row first on the picture page (stock image > brightness_adjustment)", MenuRow.LIGHT.section == MenuSection.PICTURE
                && rows2.indexOf(MenuRow.PICTURE_MODE) == rows2.indexOf(MenuRow.LIGHT) + 1);
        // strings: every zoom text the Z9X panel's own (no new translation)
        String[] keys = {"zs_title", "zs_mode_size", "zs_mode_shift", "zs_hint_size", "zs_hint_shift", "zs_refused",
                "zs_unavailable", "zoom_position", "zoom_limit_big", "zoom_limit_small", "zoom_wait"};
        for (File d : new File(app, "res").listFiles()) {
            if (!d.getName().startsWith("values") || !new File(d, "strings.xml").isFile()) continue;
            File zf = new File(d, "strings_zoom.xml");
            ok("strings_zoom.xml texts in " + d.getName(), Check.strings(zf).contains("<string "));
            String zs = read(zf);
            File z1 = z9xRes(gsi, d.getName(), "strings_stock.xml");
            File z2 = z9xRes(gsi, d.getName(), "strings_kst.xml");
            String zz = read(z1) + read(z2);
            for (String k : keys) {
                String mine = str(zs, k), theirs = str(zz, k);
                ok(d.getName() + "/" + k + " = LumenProjector's", mine != null && mine.equals(theirs));
            }
            ok(d.getName() + "/row_zoom_shift = zs_title", str(zs, "row_zoom_shift") != null && str(zs, "row_zoom_shift").equals(str(zs, "zs_title")));
        }
        for (String f : new String[] {"vendors/xgimi/apps/eyeguard/README.md", "apps/LumenProjector/host/activity/README.md"}) {
            ok(f + ": no \"never change(s) the user's eye-protection settings\"", !read(new File(gsi, f)).toLowerCase(java.util.Locale.ROOT)
                    .matches("(?s).*never change[s]? the user'?s eye-protection settings.*"));
        }
    }

    static String str(String xml, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"" + key + "\"[^>]*>(.*?)</string>",
                java.util.regex.Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : null;
    }


    /** Gmpf.java with its allow list (the top-level GmpfCall / GmpfIface) read back in the old nested form, every
     *  HalCodes constant as its number, so the source checks of this test read the calls as before
     *  (vendors/xgimi/tools/hal/check_codes.py holds the names to the stock table). */
    /** rs30-menu: the RS30's own calls, each in one guarded method of Gmpf (extraGuard first), with the stock values only. */
    static final String[][] RS30_CALLS = {{"SET_MEMC_LEVEL", "PICTURE_MEMC"}, {"GET_MEMC_LEVEL", "PICTURE_MEMC"},
            {"GET_FD_BOOST_STATUS", "PICTURE_MEMC"}, {"TOGGLE_AI_CONTRAST", "PICTURE_AI_CONTRAST"},
            {"GET_AI_CONTRAST_STATUS", "PICTURE_AI_CONTRAST"}, {"SET_RAINBOW_REDUCTION_STATUS", "PICTURE_ANTI_RBE"},
            {"GET_RAINBOW_REDUCTION_STATUS", "PICTURE_ANTI_RBE"}, {"SET_RAINBOW_REDUCTION_LEVEL", "PICTURE_ANTI_RBE_MODE"},
            {"GET_RAINBOW_REDUCTION_LEVEL", "PICTURE_ANTI_RBE_MODE"}, {"SWITCH_DISP_COLOR_SPACE", "PICTURE_GAMUT"},
            {"GET_DISP_COLOR_SPACE", "PICTURE_GAMUT"}, {"TRANSLATION_KST", "ZOOM_MOVE"}, {"PANTILT_ELECTRIC_MOVE", "ZOOM_MOVE"},
            {"SET_ASPECT_RATIO", "PICTURE_ASPECT"}, {"GET_ASPECT_RATIO", "PICTURE_ASPECT"},
            // rs30-parity-picture2: the colour and screen pages (ColorHal), one guarded method each
            {"GET_ONE_OF_MULTI_POINT_WB", "PICTURE_WB11"}, {"SET_ONE_OF_MULTI_POINT_WB", "PICTURE_WB11"},
            {"GET_HSY_COLOR_MODEL", "PICTURE_CC"}, {"SET_HSY_COLOR_MODEL", "PICTURE_CC"}, {"GET_SCREEN_META_DATA", "PICTURE_HDR"},
            {"SET_SCREEN_META_DATA", "PICTURE_HDR"}, {"GET_DOLBY_VISION_TMAX_SIZE", "PICTURE_DV_SCREEN"},
            {"GET_DOLBY_VISION_TMAX_GAIN", "PICTURE_DV_SCREEN"}, {"SET_DOLBY_VISION_TMAX", "PICTURE_DV_SCREEN"},
            {"TOGGLE_AUTO_MODE", "PICTURE_AUTO_SWITCH"},
            {"GET_CUSTOMIZED_3D_LUT", "PICTURE_STYLE_FILTER"}, {"SET_CUSTOMIZED_3D_LUT", "PICTURE_STYLE_FILTER"}};

    /** rs30-parity-picture2: the 2-point white balance calls, item order of ColorSequences.WB2_ROWS (getters, then setters). */
    static final String[] WB2_GET = {"GET_COLOR_TEMP_RED_GAIN", "GET_COLOR_TEMP_GREEN_GAIN", "GET_COLOR_TEMP_BLUE_GAIN",
            "GET_COLOR_TEMP_RED_OFFSET", "GET_COLOR_TEMP_GREEN_OFFSET", "GET_COLOR_TEMP_BLUE_OFFSET"};
    static final String[] WB2_SET = {"SET_COLOR_TEMP_RED_GAIN", "SET_COLOR_TEMP_GREEN_GAIN", "SET_COLOR_TEMP_BLUE_GAIN",
            "SET_COLOR_TEMP_RED_OFFSET", "SET_COLOR_TEMP_GREEN_OFFSET", "SET_COLOR_TEMP_BLUE_OFFSET"};

    static void rs30Guards(String gmpf, File src) throws Exception {
        for (String[] c : RS30_CALLS) {
            int at = gmpf.indexOf("call(Call." + c[0] + ",");
            int start = gmpf.lastIndexOf("@Override public", at);
            String body = at < 0 || start < 0 ? "" : gmpf.substring(start, at);
            ok("Gmpf sends " + c[0] + " once, after extraGuard(" + c[1] + ") or a firmwareGuard on that row", countCode(gmpf, "Call." + c[0] + ",") == 1
                    && (body.contains("        extraGuard(FeatureId." + c[1] + ", ") || body.contains("        firmwareGuard(FeatureId." + c[1] + ", GmpfFirmware."))
                    && !body.substring(1).contains("@Override"));
        }
        int dvAt = gmpf.indexOf("Call.SET_DOLBY_VISION_PIC_MODE,");
        ok("Gmpf sends SET_DOLBY_VISION_PIC_MODE once, after dolbyGuard (the model's picture mode list has the Dolby Vision modes)",
                countCode(gmpf, "Call.SET_DOLBY_VISION_PIC_MODE,") == 1
                        && gmpf.substring(gmpf.lastIndexOf("@Override public boolean dvModeSet(int mode)", dvAt), dvAt).contains("        dolbyGuard(\"dvModeSet\");")
                        && gmpf.contains("        if (!ModelMenu.of(m).dolbyModes) throw new IllegalStateException("));
        // signal-dev: GmTvManager 163 twice, the auto switch read (guarded) and the signal panel's two content keys only
        ok("Gmpf sends GET_EXT_DEC_INFO twice: the auto switch after extraGuard(PICTURE_AUTO_SWITCH), the signal panel's "
                + "IMAX and Filmmaker keys", countCode(gmpf, "Call.GET_EXT_DEC_INFO,") == 2
                && gmpf.contains("        extraGuard(FeatureId.PICTURE_AUTO_SWITCH, \"autoSwitch\");\n"
                        + "        int[] w = GmpfParcels.string(GmpfParcels.AUTO_SWITCH_KEY);")
                && gmpf.contains("        if (!GmpfParcels.IMAX_KEY.equals(key) && !GmpfParcels.FILMMAKER_KEY.equals(key)) {"));
        ok("the menu's IMAX Enhanced content read asks the signal panel's IMAX key (stock isPlayingImaxEnhanced)",
                gmpf.contains("    @Override public int imaxContent() throws RemoteException {\n"
                        + "        return contentFlag(GmpfParcels.IMAX_KEY);\n    }"));
        ok("the original frame's mutex reads 57 and 24 through the one 3D read each (PictureHal and ThreeDHal share them)",
                countCode(gmpf, "Call.GET_OUTPUT_TIMING_INFO,") == 1 && countCode(gmpf, "Call.GET_CURRENT_3D_FORMAT,") == 1);
        // the Panel timing line over the apps (panelTimingHz: verticalFreq, the 7th int of the out parcelable)
        // sends 57 through that one site as well, wider only by its argument; the shared read stays 3 ints (readInts throws on
        // a parcel under its width, so a wider shared read would make the mutex read the high frame rate as off)
        int ptAt = gmpf.indexOf("    int panelTimingHz() throws RemoteException {");
        String ptBody = ptAt < 0 ? "" : gmpf.substring(ptAt, gmpf.indexOf("\n    }\n", ptAt));
        ok("the Panel timing line reads 57 through the one send site with its own width; the mutex's shared read stays 3 ints",
                ptBody.contains("outputTiming(TIMING_FIELDS)") && !ptBody.contains("Call.GET_OUTPUT_TIMING_INFO")
                        && gmpf.contains("    private int[] outputTiming() throws RemoteException {\n        return outputTiming(3);\n    }\n")
                        && gmpf.contains("    private int[] outputTiming(int ints) throws RemoteException {\n"
                                + "        return call(Call.GET_OUTPUT_TIMING_INFO, null, p -> readInts(p, \"getOutputTimingInfo\", ints));\n    }\n")
                        && gmpf.contains("    private static final int TIMING_FIELDS = 7;"));
        ok("extraGuard refuses every model whose ModelMenu does not name the row", gmpf.contains(
                "        if (!ModelMenu.of(m).has(f)) throw new IllegalStateException(what + \" refused on model \" + m"));
        ok("122 writes a stock command and the float 0 only", gmpf.contains(
                "        if (cmd < PanTiltHal.HEAD_LEFT || cmd > PanTiltHal.HEAD_STOP_TILT) throw new IllegalArgumentException(\"head \" + cmd);")
                && gmpf.contains("p -> { p.writeInt(cmd); p.writeFloat(0f); }") && PanTiltHal.HEAD_LEFT == 3 && PanTiltHal.HEAD_STOP_TILT == 8);
        // 160: (0, 0) before every level, (0, 1) for the original frame only, each in its own guarded method
        String fdOff = "call(Call.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(0); }";
        String fdOn = "call(Call.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(1); }";
        int offAt = gmpf.indexOf(fdOff), onAt = gmpf.indexOf(fdOn);
        ok("160 sends (0, 0) or (0, 1) only, each once after extraGuard(PICTURE_MEMC)", countCode(gmpf, "Call.TOGGLE_FD_BOOST,") == 2
                && offAt > 0 && onAt > 0
                && gmpf.substring(gmpf.lastIndexOf("@Override public boolean fdBoostOff()", offAt), offAt).contains("        extraGuard(FeatureId.PICTURE_MEMC, ")
                && gmpf.substring(gmpf.lastIndexOf("@Override public boolean fdBoostOn()", onAt), onAt).contains("        extraGuard(FeatureId.PICTURE_MEMC, "));
        String allSrc = "";
        for (File f : src.listFiles()) if (f.getName().endsWith(".java") && !f.getName().equals("Gmpf.java")) allSrc += read(f);
        String seqs = read(new File(src, "PictureSequences.java"));
        int on = seqs.indexOf("        h.fdBoostOn();\n"), mutexes = seqs.indexOf("    static boolean originalWrite(PictureHal h)");
        ok("160 (0, 1) from the original frame alone (PictureSequences.originalWrite), behind the stock mutex in the rows",
                countCode(allSrc, "fdBoostOn()") == 2 && on > mutexes && mutexes > 0
                        && read(new File(src, "X50PictureRows.java")).contains("                if (PictureSequences.highFrameRate(p)) return Result.refused(R_ORIGINAL_120, readNow());\n"
                        + "                if (PictureSequences.in3d(p)) return Result.refused(R_ORIGINAL_3D, readNow());\n"
                        + "                return original(p);"));
        // 49 / 132: the original frame's stock timing step (the TITAN v1.2.99), each once behind timingGuard
        String tSet = "call(Call.SET_OUTPUT_TIMING, p -> p.writeInt(PictureSequences.TIMING_DEFAULT), Parcel::readBoolean)";
        String tImax = "call(Call.GET_IMAX_TYPE, null, Parcel::readInt)";
        int tAt = gmpf.indexOf(tSet), iAt = gmpf.indexOf(tImax);
        ok("49 sends 6 only and 132 reads, each once after timingGuard (RealCinema.timingStep of the boot model)",
                countCode(gmpf, "Call.SET_OUTPUT_TIMING,") == 1 && countCode(gmpf, "Call.GET_IMAX_TYPE,") == 1 && tAt > 0 && iAt > 0
                && gmpf.substring(gmpf.lastIndexOf("@Override public boolean outputTimingDefault()", tAt), tAt).contains("        timingGuard(")
                && gmpf.substring(gmpf.lastIndexOf("@Override public int imaxType()", iAt), iAt).contains("        timingGuard(")
                && gmpf.contains("        extraGuard(FeatureId.PICTURE_MEMC, what);\n        if (!originalTimingStep()) throw new IllegalStateException(")
                && gmpf.contains("timingStep = t = RealCinema.timingStep(App.bootModel());") && PictureSequences.TIMING_DEFAULT == 6);
        int step = seqs.indexOf("h.outputTimingDefault()");
        ok("49 only from the original frame's write after 160(0, 1) (PictureSequences.originalWrite), 132 only for its toast",
                countCode(allSrc, "outputTimingDefault()") == 2 && step > on && countCode(allSrc, "imaxType()") == 2
                && seqs.indexOf("h.imaxType()") > seqs.indexOf("    static boolean timingImaxNote(PictureHal h)"));
        // the 2-point white balance: twelve calls, one site each, only from wb2 / wb2Set behind wb2Guard
        for (int i = 0; i < WB2_GET.length; i++) {
            ok("Gmpf sends " + WB2_GET[i] + " and " + WB2_SET[i] + " once each, for item " + i,
                    countCode(gmpf, "Call." + WB2_GET[i] + ")") == 1 && countCode(gmpf, "Call." + WB2_SET[i] + ",") == 1
                            && gmpf.contains("            " + (i < 5 ? "case " + i : "default") + ": return wb2Get(Call." + WB2_GET[i] + ");")
                            && gmpf.contains("            " + (i < 5 ? "case " + i : "default") + ": return wb2Put(Call." + WB2_SET[i] + ", value);"));
        }
        ok("wb2 / wb2Set: the item's row guard first, wb2Get / wb2Put called from nowhere else", countCode(gmpf, "wb2Get(Call.") == 6
                && countCode(gmpf, "wb2Put(Call.") == 6 && gmpf.contains("    @Override public int wb2(int item) throws RemoteException {\n        wb2Guard(item, \"wb2\");\n")
                && gmpf.contains("    @Override public boolean wb2Set(int item, int value) throws RemoteException {\n        wb2Guard(item, \"wb2Set\");\n")
                && gmpf.contains("        extraGuard(ColorSequences.WB2_ROWS[item], what);")
                && gmpf.contains("    private int wb2Get(Call c) throws RemoteException {") && gmpf.contains("    private boolean wb2Put(Call c, int value) throws RemoteException {"));
        int reset = gmpf.indexOf("    @Override public boolean colorReset(int paramClass) throws RemoteException {");
        String resetBody = reset < 0 ? "" : gmpf.substring(reset, gmpf.indexOf("\n    }\n", reset));
        ok("164 from the colour pages: the three page classes only, each behind its reset row's guard", countCode(gmpf, "Call.RESET_PICTURE_TO_DEFAULT,") == 2
                && resetBody.contains("        else throw new IllegalArgumentException(\"colour reset \" + paramClass);\n        extraGuard(row, \"colorReset\");")
                && resetBody.contains("p.writeInt(ColorHal.WINDOW); p.writeInt(0); p.writeInt(paramClass);"));
        ok("ColorHal setters check their values before anything is sent", gmpf.contains(
                "        if (!ColorSequences.inRange(value)) throw new IllegalArgumentException(\"white balance \" + value);")
                && gmpf.contains("        if (!ColorSequences.contains(ColorSequences.WB_LEVELS, level) || !ColorSequences.inRange(red)\n"
                        + "                || !ColorSequences.inRange(green) || !ColorSequences.inRange(blue)) {")
                && gmpf.contains("        for (byte b : values) if (!ColorSequences.inRange(b)) throw new IllegalArgumentException(\"HSY value \" + b);")
                && gmpf.contains("        if (!ColorSequences.gain(gain) || !ColorSequences.contains(ColorSequences.HDR_SIZES, size)) {")
                && gmpf.contains("        if (!ColorSequences.gain(gain) || !ColorSequences.contains(ColorSequences.DV_SIZES, size)) {"));
        ok("154 sends the model's own original cube only (the other strings: the auto switch key, the signal panel's "
                + "content keys)", gmpf.contains("        int[] w = GmpfParcels.string(ColorSequences.lutOriginal(App.bootModel()));")
                && countCode(gmpf, "GmpfParcels.string(") == 3);
        ok("102 only one of the five stock gamut values", gmpf.contains(
                "        if (PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value) == null) {"));
        ok("35 only one of the four stock aspect ratio values", gmpf.contains(
                "        if (X50HdmiRows.aspectToken(value) == null) throw new IllegalArgumentException(\"setAspectRatio \" + value);"));
        ok("103 only for a stock picture mode id", gmpf.contains(
                "        if (pictureMode < PictureHal.PICTURE_MODE_MIN || pictureMode > PictureHal.PICTURE_MODE_MAX) {"));
        ok("152 only where the model has the Boost step", gmpf.contains(
                "        if (!StockLight.boost(m)) throw new IllegalStateException(what + \" refused on model \" + m + \" (no Boost)\");"));
        // x50-parity-gaps: motion compensation, gamut, AI contrast, super resolution, rainbow reduction and the aspect
        // ratio are family rows (the same nodes in the dianapro / dianamax / dianahy / athena35ultramax trees)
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
        String mv = read(new File(src, "MoveActivity.java"));
        ok("MoveActivity opens only where ModelMenu names zoom.move", mv.contains("|| !ModelMenu.of(App.bootModel()).has(FeatureId.ZOOM_MOVE)")
                && mv.indexOf("finish();") < mv.indexOf("setContentView(root);"));
        ok("MoveActivity: the watchdog armed while the head turns", mv.contains("if (MOVE.headMoving()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);"));
        ok("MoveActivity: the watchdog stops the head", mv.contains("        if (!MOVE.headMoving()) return;\n")
                && mv.contains("            MOVE.stopHead();\n"));
        ok("MoveActivity: every DPAD UP stops the head", mv.contains("        if (!down) H.post(() -> release(code));")
                && mv.contains("            MOVE.up(code);"));
        ok("MoveActivity: a repeat is posted only when no press waits (RepeatGate), the press takes its place first",
                mv.contains("        else if (REPEATS.offer(e.getRepeatCount())) H.post(() -> press(code));")
                && mv.contains("    private void press(int code) {\n        REPEATS.taken();\n") && countCode(mv, "H.post(() -> press(") == 1);
        ok("MoveActivity: a failed stop is tried again by the watchdog after the UP, the focus loss, the close and itself",
                mv.contains("        if (MOVE.retryStop()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);")
                && countCode(mv, "retryStop();") == 4
                && mv.contains("            MOVE.up(code);\n        } catch (Exception ex) {\n            Log.w(App.TAG, \"pan-tilt stop: \" + ex);\n        }\n        retryStop();")
                && mv.contains("                MOVE.close();\n            } catch (Exception ex) {\n                Log.w(App.TAG, \"screen displacement close: \" + ex);\n            }\n            retryStop();"));
        ok("MoveActivity: focus loss stops the head", mv.contains("if (!has) H.post(MoveActivity::stopHeadNow);"));
        ok("MoveActivity: onPause closes (stop, keystone back)", mv.contains("    @Override protected void onPause() {\n        closeAll();")
                && mv.contains("                MOVE.close();"));
        ok("MoveActivity: one HAL thread in key order", mv.contains("new HandlerThread(\"lumen-move\")") && countCode(mv, "HAL.") == 0);
        String key = read(new File(src, "KeyReceiver.java"));
        ok("picture keys (RS30 remote, the TITAN / X50 remote's PICTURE_MODE): mode popup, the professional settings page"
                + " (stock image/mode_setting), the light bar, each a remote key's place (BACK closes, as stock)", key.contains(
                "            case KeyEvent.KEYCODE_TV_ZOOM_MODE:\n                if (up) keyMenu(c, MenuRow.PICTURE_MODE);")
                && key.contains("            case KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING:\n                if (up) keyMenu(c, MenuRow.PICTURE_MODE, MenuRequest.PRO_PAGE);")
                && key.contains("            case KeyEvent.KEYCODE_TV_NUMBER_ENTRY:\n                if (up) keyMenu(c, MenuRow.LIGHT);")
                && key.contains("    static void keyMenu(Context c, MenuRow asked) {\n        keyMenu(c, asked, Menu.sectionOf(asked));")
                && key.contains("        openMenu(c, asked, MenuRequest.key(section), false);"));
    }

    static String gmpfView(File dir) throws Exception {
        String s = read(new File(dir, "Gmpf.java"))
                + read(new File(dir, "GmpfCall.java")).replaceAll("(?m)^(?=.)", "    ")
                + read(new File(dir, "GmpfIface.java")).replaceAll("(?m)^(?=.)", "    ");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("static final int (\\w+) = (0x[0-9A-Fa-f]+|\\d+);")
                .matcher(read(new File(dir, "HalCodes.java")));
        while (m.find()) s = s.replace("HalCodes." + m.group(1) + ",", m.group(2) + ",");
        return s.replace("AidlTransport<GmpfCall>", "\u0000").replace("GmpfCall", "Call").replace("GmpfIface", "Iface")
                .replace("\u0000", "AidlTransport<GmpfCall>");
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

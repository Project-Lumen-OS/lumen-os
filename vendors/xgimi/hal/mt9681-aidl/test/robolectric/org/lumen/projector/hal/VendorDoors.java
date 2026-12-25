// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.parts.altitude.AltitudeGmpf;
import org.lumen.projector.parts.boost.BoostGmpf;
import org.lumen.projector.parts.darkscene.DarkSceneGmpf;
import org.lumen.projector.parts.lensmemory.LensMemoryGmpf;
import org.lumen.projector.parts.pantilt.PanTiltGmpf;
import org.lumen.projector.parts.rotation.RotationGmpf;
import org.lumen.projector.parts.serial.SerialFlag;
import org.lumen.projector.parts.serial.SerialGmpf;
import org.lumen.projector.parts.uniformity.UniformityGmpf;
import org.lumen.projector.parts.zoom.ZoomGmpf;
import org.lumen.projector.picture.PictureItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import org.robolectric.shadows.ShadowSystemProperties;

/**
 * Every way of the app to the vendor of an MT9681 projector: the call that the vendor gets, what the stock sends with it, and the row that a
 * model must have for it. Written down from the stock, not read out of the client that {@link VendorGuardTest} asks.
 */
final class VendorDoors {
    /** The clients of one process of the app on one model. */
    static final class App {
        final Gmpf g = new Gmpf();
        final BoostGmpf boost = new BoostGmpf();
        final AltitudeGmpf altitude = new AltitudeGmpf();
        final DarkSceneGmpf dark = new DarkSceneGmpf();
        final ZoomGmpf zoom = new ZoomGmpf();
        final LensMemoryGmpf memory = new LensMemoryGmpf();
        final PanTiltGmpf head = new PanTiltGmpf();
        final RotationGmpf rotation = new RotationGmpf();
        final SerialGmpf serial = new SerialGmpf();
        final UniformityGmpf uniformity = new UniformityGmpf();

        /** A start on the unit that calls itself {@code model}, with the tables that are loaded. */
        static App on(String model) {
            ShadowSystemProperties.override("ro.boot.xgimi.modelname", model);
            return new App();
        }
    }

    interface Call { Object on(App a, int[] v) throws Exception; }

    /** Which numbers a call may carry. */
    interface Values {
        boolean has(int[] v);

        /** Some of them, the first and the last ones among them. */
        List<int[]> some();

        /** Whether a caller could give another number at all. */
        default boolean open() { return true; }
    }

    static final class Door {
        final String method, needs;
        private final String words;
        private final Supplier<Values> values;
        final Call call;

        Door(String method, String words, String needs, Supplier<Values> values, Call call) {
            this.method = method;
            this.words = words;
            this.needs = needs;
            this.values = values;
            this.call = call;
        }

        Values values() { return values.get(); }

        /** The arguments at the vendor: "#" and "~" are the numbers in their order, whole or as a float. */
        String words() { return words; }

        /** What the vendor writes down for these numbers. The end "*" stands for a text or a structure. */
        String expected(int[] v) {
            StringBuilder b = new StringBuilder(method);
            if (!words.isEmpty()) b.append(' ');
            int at = 0;
            for (char c : words.toCharArray()) {
                if (c == '#') b.append(v[at++]);
                else if (c == '~') b.append(Float.floatToIntBits(v[at++]));
                else b.append(c);
            }
            return b.toString();
        }

        @Override public String toString() { return method + (needs == null ? "" : " (" + needs + ")"); }
    }

    // ------------------------------------------------------------------ numbers
    static int[] to(int from, int to) {
        int[] v = new int[to - from + 1];
        for (int i = 0; i < v.length; i++) v[i] = from + i;
        return v;
    }

    static int[] or(int... v) { return v; }

    private static boolean in(int[] list, int v) {
        for (int x : list) if (x == v) return true;
        return false;
    }

    /** Every argument by itself, whatever the others are. */
    static Values each(int[]... args) {
        return new Values() {
            @Override public boolean has(int[] v) {
                for (int i = 0; i < args.length; i++) if (!in(args[i], v[i])) return false;
                return true;
            }

            @Override public List<int[]> some() {
                int[] first = new int[args.length], last = new int[args.length];
                for (int i = 0; i < args.length; i++) {
                    first[i] = args[i][0];
                    last[i] = args[i][args[i].length - 1];
                }
                return args.length == 0 ? List.of(first) : List.of(first, last);
            }
        };
    }

    /** These together and no others. */
    static Values only(int[]... sets) {
        return new Values() {
            @Override public boolean has(int[] v) { return Arrays.stream(sets).anyMatch(s -> Arrays.equals(s, v)); }

            @Override public List<int[]> some() { return List.of(sets); }
        };
    }

    /** A switch, or a call whose caller chooses nothing. */
    private static Values closed(int[]... sets) {
        Values v = only(sets);
        return new Values() {
            @Override public boolean has(int[] a) { return v.has(a); }

            @Override public List<int[]> some() { return v.some(); }

            @Override public boolean open() { return false; }
        };
    }

    // ------------------------------------------------------------------ the doors
    private static final List<Door> ALL = new ArrayList<>();

    static List<Door> all() { return ALL; }

    private static void door(String method, String words, String needs, Call call, int[]... args) {
        Values v = args.length == 0 ? closed(new int[0]) : each(args);
        ALL.add(new Door(method, words, needs, () -> v, call));
    }

    private static void sets(String method, String words, String needs, Values v, Call call) { ALL.add(new Door(method, words, needs, () -> v, call)); }

    private static void flag(String method, String words, String needs, Call call) { sets(method, words, needs, closed(or(1), or(0)), call); }

    private static boolean on(int[] v) { return v[0] == 1; }

    private static int[] stockModes() { return ModelMenu.of(Unit.model()).pictureModes(); }

    static final int[] LEVELS = {5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100}, PERCENT = to(0, 100), PORTS = to(1, 3),
            HDR_SIZES = {80, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300},
            DOLBY_SIZES = {80, 88, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300};

    static {
        focusAndGeometry();
        light();
        pictureAndSignal();
        picturePages();
        soundPowerAndSystem();
        motors();
        parts();
    }

    private static void focusAndGeometry() {
        door("manualFocus", "#", null, (a, v) -> { a.g.manualFocus(v[0]); return 0; }, or(0, 1, 2, 17));
        door("sendFocusStatus", "44", null, (a, v) -> { a.g.autoFocusKey(); return 0; });
        door("sendFocusStatus", "#", null, (a, v) -> { a.g.focusCardStatus(v[0]); return 0; }, or(3, 4, 5));
        door("uiAkDisplay", "#", null, (a, v) -> { a.g.uiAkDisplay(v[0]); return 0; }, or(106, 107, 108, 109, 113, 114, 115, 116, 118));
        door("autoKst", "", null, (a, v) -> a.g.autoKeystone());
        door("setFocusCallback", "(object)", null, (a, v) -> a.g.focusCallbackSet((t, m) -> { }));
        door("correctKeystoneReset", "0", "keystone.restore", (a, v) -> { a.g.keystoneReset(); return 0; });
        door("getCurrentKeystoneMode", "", null, (a, v) -> a.g.keystoneMode());
        door("switchKeystoneMode", "0,0", null, (a, v) -> a.g.keystoneModeNormal());
        door("correctKeystone", "50", null, (a, v) -> a.g.keystoneLowDefault());
        door("getCorrectKeystoneFullPiont", "0", "keystone.manual", (a, v) -> a.g.keystoneGet());
        door("checkTrapezoidCoordinate", "1,*", "keystone.manual", (a, v) -> a.g.keystoneCheck(new Keystone.Grid(v[0])), or(0));
        door("setCorrectKeystoneFullPiont", "#,1,*", "keystone.manual", (a, v) -> a.g.keystoneApply(new Keystone.Grid(v[0])), or(0));
        door("setKstPrepare", "1,#", null, (a, v) -> a.g.kstPrepare(true, v[0]), to(0, 2));
        door("setKstPrepare", "0,#", null, (a, v) -> a.g.kstPrepare(false, v[0]), to(0, 2));
        door("getProjectorPutMode", "", "projection.mode", (a, v) -> a.g.putMode());
        door("setProjectorPutMode", "#", "projection.mode", (a, v) -> { a.g.putModeSet(v[0]); return 0; }, to(0, 3));
        door("setAutoReverse", "0", "projection.rear", (a, v) -> a.g.autoReverseOff());
        door("setAutoReverse", "1", "projection.rear", (a, v) -> a.g.autoReverseOn());
        door("getAutoReverse", "", "projection.rear", (a, v) -> a.g.autoReverse());
        door("setPushPullScreenOnOff", "0", null, (a, v) -> a.g.pushPullScreenOff());
        door("setPushPullScreenState", "#", "zoom", (a, v) -> a.g.pushPullScreenState(v[0]), to(0, 1));
        door("getMotionAttitude", "", null, (a, v) -> a.g.attitude());
        flag("setMotionACalEnable", "#", null, (a, v) -> a.g.motionCalSet(on(v)));
        flag("temporarySwitchTrigger", "2,#", null, (a, v) -> a.g.moveAkTriggerSet(on(v)));
        flag("setAngTriggerAF", "#", null, (a, v) -> a.g.moveAfSet(on(v)));
        String[][] toggles = {{"SMART_AF", "setPowerOnAFUseDistance", "getPowerOnAFUseDistance"}, {"MOVE_AK", "setAccTriggerAK", "getAccTriggerAK"},
                {"POWER_ON_AK", "savePowerOnAKFlag", "getPowerOnAKFlag"}, {"OBSTACLE", "setProjScreenAdp", "getProjScreenAdp"},
                {"SCREEN_ALIGN", "setProjCurtainAdp", "getProjCurtainAdp"}, {"POWER_ON_AC", "setPowerOnMode", "getPowerOnMode"}};
        for (String[] t : toggles) {
            HalToggle which = HalToggle.valueOf(t[0]);
            flag(t[1], "#", null, (a, v) -> { a.g.set(which, on(v)); return 0; });
            door(t[2], "", null, (a, v) -> a.g.get(which));
        }
        door("startAutoColor", "", null, (a, v) -> a.g.autoColorStart());
        door("setAutoColorCalibration", "", null, (a, v) -> a.g.autoColorMatched());
        door("setAutoColorDefault", "", null, (a, v) -> a.g.autoColorOriginal());
        door("setAEOnOff", "0", null, (a, v) -> a.g.autoExposureOff());
    }

    private static void light() {
        door("getDlpLumensLevel", "", "lamp", (a, v) -> a.g.lightLevel());
        // 11 is the Boost, a door of its own
        door("setDlpLumensLevel", "#", "lamp", (a, v) -> { a.g.lightLevelSet(v[0] == 11 ? 12 : v[0]); return 0; }, to(1, 10));
        door("setDlpLumensLevel", "11", "boost", (a, v) -> { a.g.lightLevelSet(11); return 0; });
        door("getLensDispMode", "", "boost", (a, v) -> a.g.lensDispMode());
        door("setLensDispMode", "#", "boost", (a, v) -> a.boost.lensDispModeSet(v[0]), to(0, 1));
        door("isImaxVideoPlaying", "", "boost", (a, v) -> a.boost.imaxVideoPlaying());
        door("setUserLumensModeAndLevel", "#,1,80,1,52,#,0,1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0", "lamp", (a, v) -> a.g.userLight(v[0], v[1], 0), to(0, 31), to(-1, 10));
        door("setUserLumensModeAndLevel", "#,1,80,1,52,-1,#,1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0", "lamp", (a, v) -> a.g.userLight(v[0], -1, v[1]), to(0, 31), to(0, 1000));
        door("setUserLumensModeAndLevel", "10,1,80,1,52,5,#,1,36,-1,-1,-1,-1,-1,-1,-1,-1,0,0,0,0,0", "lamp", (a, v) -> a.g.userLight(10, 5, v[0]), or(0));
        door("GetIrisLevel", "", "picture.iris", (a, v) -> a.g.irisLevel());
        door("SetIrisLevel", "#", "picture.iris", (a, v) -> { a.g.irisLevelSet(v[0]); return 0; }, or(0, 20, 30, 35, 40, 50, 55, 70));
        door("getDynamicBlackType", "", "picture.dynamic_black", (a, v) -> a.g.dynamicBlack());
        flag("setDynamicBlackType", "#", "picture.dynamic_black", (a, v) -> a.g.dynamicBlackSet(on(v)));
        door("getVibrantHDRXCoeff", "", "picture.black_tuning", (a, v) -> a.g.blackTuning());
        sets("setVibrantHDRXCoeff", "*", "picture.black_tuning", each(to(-40, 40)), (a, v) -> a.g.blackTuningSet(v[0] / 2000.0));
        door("getDynamicBlackLevel", "", "picture.db_page.level", (a, v) -> a.g.dynamicBlackLevel());
        door("setDynamicBlackLevel", "#", "picture.db_page.level", (a, v) -> a.g.dynamicBlackLevelSet(v[0]), or(1, 3));
        door("getHumanDetectOnOff", "", null, (a, v) -> a.g.eyeSwitch());
        flag("setHumanDetectOnOff", "#", null, (a, v) -> a.g.eyeSwitchSet(on(v)));
        door("getHumanDetectMode", "", null, (a, v) -> a.g.eyeMode());
        door("setHumanDetectMode", "#", null, (a, v) -> a.g.eyeModeSet(v[0]), to(0, 1));
        door("getHumanDetectScreenOnOff", "", null, (a, v) -> a.g.eyeScreenOn());
        door("setHumanDetectScreenOnOff", "1", null, (a, v) -> { a.g.eyeScreenBack(); return 0; });
        door("setScreenOnOffWithAction", "0,1", null, (a, v) -> a.g.shutScreen());
        flag("setScreenOnOffWithAction", "#,4", null, (a, v) -> a.g.switchScreen(on(v)));
        flag("setScreenOnOff", "#", null, (a, v) -> { a.g.setScreen(on(v)); return 0; });
        door("getScreenOnOff", "", null, (a, v) -> a.g.screenOn());
        door("vssInit", "", null, (a, v) -> a.g.vssInit());
        door("prepare", "", null, (a, v) -> a.g.vssPrepare());
        door("clear", "7", null, (a, v) -> a.g.vssClear(7));
    }

    private static void pictureAndSignal() {
        door("getPictureMode", "0", null, (a, v) -> a.g.pictureMode());
        ALL.add(new Door("setPictureMode", "0,#", null, () -> each(stockModes()), (a, v) -> a.g.pictureModeSet(v[0])));
        door("setPictureMode", "0,#", null, (a, v) -> a.g.aiSceneSet(v[0]), to(10, 17));
        ALL.add(new Door("SwitchCustomImageModeMapping", "100,#", null, () -> each(stockModes()), (a, v) -> a.g.customBaseSet(100, v[0])));
        door("CreateNewCustomImageMode", "-1", null, (a, v) -> a.g.customCreate());
        // a mode of the user has any number but that of a stock mode: those go by pictureModeSet and are never deleted
        door("setPictureMode", "0,100", null, (a, v) -> a.g.customSelect(100));
        door("DeleteCustomImageMode", "100", null, (a, v) -> a.g.customDelete(100));
        door("GetCustomImageModeMapping", "100", null, (a, v) -> a.g.customBase(100));
        String[] items = {"Brightness", "Contrast", "Saturation", "Sharpness"};
        for (int i = 0; i < items.length; i++) {
            PictureItem item = PictureItem.values()[i];
            door("get" + items[i], "0", null, (a, v) -> a.g.pictureGet(item));
            door("set" + items[i], "0,#", null, (a, v) -> a.g.pictureSet(item, v[0]), PERCENT);
        }
        door("getTvDynamicContrastEnable", "0", null, (a, v) -> a.g.dynamicContrast());
        flag("setTvDynamicContrastEnable", "0,#", null, (a, v) -> a.g.dynamicContrastSet(on(v)));
        door("setGmTvCallback", "(object)", null, (a, v) -> a.g.tvCallbackSet((t, m) -> { }));
        door("switchDisplayImax", "1", null, (a, v) -> a.g.imaxDisplayOn());
        door("getHdmiColorSpaceInfo", "#", null, (a, v) -> a.g.hdmiColorSpace(v[0]), PORTS);
        door("switchInputSource", "#", null, (a, v) -> a.g.switchInputSource(v[0]), to(0, 3));
        door("getCurrentInputSource", "", null, (a, v) -> a.g.currentInputSource());
        door("getDolbyDefaultMode", "", null, (a, v) -> a.g.dolbyDefaultMode());
        door("setDolbyDefaultMode", "#", null, (a, v) -> { a.g.dolbyDefaultModeSet(v[0]); return 0; }, to(0, 1));
        door("getEdidVersion", "", null, (a, v) -> a.g.edidVersion());
        door("setEdidVersion", "#", null, (a, v) -> a.g.edidVersionSet(v[0]), to(0, 1));
        door("getSignalStatus", "", null, (a, v) -> a.g.signalStatus());
        door("getHdmiRange", "", null, (a, v) -> a.g.hdmiRange());
        door("setHdmiRange", "#", null, (a, v) -> a.g.hdmiRangeSet(v[0]), to(0, 2));
        door("getEARCEnableState", "", null, (a, v) -> a.g.earc());
        flag("setEARCEnable", "#", null, (a, v) -> a.g.earcSet(on(v)));
        door("getEARCStatus", "", null, (a, v) -> a.g.earcStatus());
        door("getAllmEnableState", "", null, (a, v) -> a.g.allm());
        flag("setAllmEnable", "#", null, (a, v) -> a.g.allmSet(on(v)));
        door("getAllmStatus", "#", null, (a, v) -> a.g.allmStatus(v[0]), PORTS);
        door("getHdmiHwConfig", "#", null, (a, v) -> a.g.hdmiHwConfig(v[0]), PORTS);
        door("getAmdFreeSyncState", "", null, (a, v) -> a.g.freeSync());
        flag("setAmdFreeSyncState", "#", null, (a, v) -> a.g.freeSyncSet(on(v)));
        door("getHGiGMode", "", null, (a, v) -> a.g.hgig());
        flag("setHGiGMode", "#", null, (a, v) -> a.g.hgigSet(on(v)));
        door("getHdrType", "", null, (a, v) -> a.g.hdrType());
        door("getHdmiInfo", "", null, (a, v) -> a.g.hdmiInfo());
        door("getVideoInfo", "", null, (a, v) -> a.g.videoInfo());
        door("getDispOutputFps", "", null, (a, v) -> a.g.outputFps());
        door("getOutputTimingInfo", "", null, (a, v) -> a.g.userTiming());
        door("getExtDecInfo", "13,7274598,*", null, (a, v) -> a.g.imaxContent());
        door("getExtDecInfo", "12,7274598,*", null, (a, v) -> a.g.contentFlag(GmpfParcels.FILMMAKER_KEY));
        door("setGameModeOption", "#", null, (a, v) -> a.g.gameOptionSet(v[0]), to(0, 3));
        door("getGameModeOption", "", null, (a, v) -> a.g.gameOption());
        door("setGameModeState", "0", null, (a, v) -> a.g.gameStateSet(true));
        door("setGameModeState", "1", null, (a, v) -> a.g.gameStateSet(false));
        flag("setGameModeType", "#", null, (a, v) -> a.g.gameTypeSet(on(v)));
        door("getGameModeProp", "", null, (a, v) -> a.g.gameProp());
        door("getVRREnableState", "#", null, (a, v) -> a.g.vrr(v[0]), PORTS);
        door("setVRRModeEnable", "1,#", null, (a, v) -> a.g.vrrSet(true, v[0]), PORTS);
        door("setVRRModeEnable", "0,#", null, (a, v) -> a.g.vrrSet(false, v[0]), PORTS);
        door("getGamePictureMode", "#", null, (a, v) -> a.g.gamePicture(v[0]), PORTS);
        door("setGamePictureMode", "#,#", null, (a, v) -> a.g.gamePictureSet(v[0], v[1]), to(0, 4), PORTS);
        door("getDarkBoostState", "#,#", null, (a, v) -> a.g.darkBoost(v[0], v[1]), to(0, 4), PORTS);
        door("setDarkBoostOnoff", "1,#,#", null, (a, v) -> a.g.darkBoostSet(true, v[0], v[1]), to(0, 4), PORTS);
        door("setDarkBoostOnoff", "0,#,#", null, (a, v) -> a.g.darkBoostSet(false, v[0], v[1]), to(0, 4), PORTS);
        door("getAisrType", "", null, (a, v) -> a.g.aisr());
        flag("setAisrType", "#", null, (a, v) -> a.g.aisrSet(on(v)));
        door("getAspectRatio", "", "picture.aspect", (a, v) -> a.g.aspect());
        door("setAspectRatio", "#", "picture.aspect", (a, v) -> a.g.aspectSet(v[0]), or(0, 1, 2, 4));
        door("setAspectRatio", "#", "picture.aspect", (a, v) -> a.g.aspectGameSet(v[0]), or(1, 2, 5, 6));
        door("getDisplayArea", "", "picture.aspect", (a, v) -> a.g.displayArea());
        door("setDisplayArea", "#,#,#,#", "picture.aspect", (a, v) -> a.g.displayAreaSet(v[0], v[1], v[2], v[3]), to(0, 3840), to(0, 2160), to(1, 3840), to(1, 2160));
        door("restoreWinByAspRatio", "#", "picture.aspect", (a, v) -> a.g.restoreWin(v[0]), or(0, 1, 2, 4, 5, 6));
        door("enable3D", "#", null, (a, v) -> a.g.enable3d(v[0]), to(1, 4));
        door("enable3DTo2D", "#", null, (a, v) -> a.g.enable3dTo2d(v[0]), to(2, 3));
        door("getCurrent3DFormat", "", null, (a, v) -> a.g.format3d());
        door("is3DTo2DEnabled", "", null, (a, v) -> a.g.to2d());
        door("isVideoPlaying", "", null, (a, v) -> a.g.videoPlaying());
        door("is3DFormatSupported", "0", null, (a, v) -> a.g.format3dSupported());
    }

    private static void picturePages() {
        door("getMemcLevel", "0", "picture.memc", (a, v) -> a.g.memcLevel());
        door("setMemcLevel", "0,#", "picture.memc", (a, v) -> a.g.memcLevelSet(v[0]), to(0, 3));
        door("getFDBoostStatus", "0", "picture.memc", (a, v) -> a.g.fdBoost());
        door("toggleFDBoost", "0,0", "picture.memc", (a, v) -> a.g.fdBoostOff());
        door("toggleFDBoost", "0,1", "picture.memc", (a, v) -> a.g.fdBoostOn());
        door("setOutputTiming", "6", "timing step", (a, v) -> a.g.outputTimingDefault());
        door("getImaxType", "", "timing step", (a, v) -> a.g.imaxType());
        door("getAIContrastStatus", "0", "picture.ai_contrast", (a, v) -> a.g.aiContrast());
        flag("toggleAIContrast", "0,#", "picture.ai_contrast", (a, v) -> a.g.aiContrastSet(on(v)));
        door("getRainbowReductionStatus", "", "picture.anti_rbe", (a, v) -> a.g.antiRbe());
        flag("setRainbowReductionStatus", "#", "picture.anti_rbe", (a, v) -> a.g.antiRbeSet(on(v)));
        door("getRainbowReductionLevel", "", "picture.anti_rbe_mode", (a, v) -> a.g.antiRbeMode());
        door("setRainbowReductionLevel", "#", "picture.anti_rbe_mode", (a, v) -> a.g.antiRbeModeSet(v[0]), to(0, 1));
        door("getDispColorSpace", "#,#", "picture.gamut", (a, v) -> a.g.gamut(v[0], v[1]), to(0, 3), to(0, 41));
        door("switchDispColorSpace", "#", "picture.gamut", (a, v) -> a.g.gamutSet(v[0]), or(1, 2, 3, 4, 7));
        door("getDlpLumensMode", "", "picture.color_temp", (a, v) -> a.g.lightMode());
        door("setDlpLumensMode", "#", "picture.color_temp", (a, v) -> { a.g.lightModeSet(v[0]); return 0; }, or(0, 16, 17, 24));
        door("get3DNR", "0", "picture.noise", (a, v) -> a.g.noise());
        door("set3DNR", "0,#", "picture.noise", (a, v) -> a.g.noiseSet(v[0]), to(0, 4));
        door("getUcdLevel", "0", "picture.local_contrast", (a, v) -> a.g.localContrast());
        door("setUcdLevel", "0,#", "picture.local_contrast", (a, v) -> a.g.localContrastSet(v[0]), to(0, 3));
        door("getTvGammaLevel", "0", "picture.gamma", (a, v) -> a.g.gamma());
        door("setTvGammaLevel", "0,#", "picture.gamma", (a, v) -> a.g.gammaSet(v[0]), or(0, 1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12));
        door("getHsyPictureModeEnable", "0", "picture.color_opt", (a, v) -> a.g.colorOpt());
        flag("setHsyPictureModeEnable", "0,#", "picture.color_opt", (a, v) -> a.g.colorOptSet(on(v)));
        door("GetHDRDyToneMappingStatus", "0", "picture.hdr_mapping", (a, v) -> a.g.hdrMapping());
        flag("ToggleHDRDyToneMapping", "0,#", "picture.hdr_mapping", (a, v) -> a.g.hdrMappingSet(on(v)));
        door("getElderColorTone", "", "eye.elder_color", (a, v) -> a.g.elderTone());
        flag("setElderColorTone", "#", "eye.elder_color", (a, v) -> a.g.elderToneSet(on(v)));
        door("getElderColorLevel", "", "eye.elder_color", (a, v) -> a.g.elderLevel());
        door("setElderColorLevel", "#", "eye.elder_color", (a, v) -> a.g.elderLevelSet(v[0]), to(0, 2));
        sets("ResetPictureToDefault", "0,#,#", "picture.reset", only(or(0, 1), or(0, 2)), (a, v) -> a.g.pictureReset(v[0], v[1]));
        door("ResetPictureToDefault", "0,-8,0", "picture.reset_all", (a, v) -> a.g.pictureReset(-8, 0));
        door("ResetPictureToDefault", "0,0,458752", "picture.wb2.reset", (a, v) -> a.g.colorReset(0x70000));
        door("ResetPictureToDefault", "0,0,393216", "picture.wb11.reset", (a, v) -> a.g.colorReset(0x60000));
        door("ResetPictureToDefault", "0,0,851968", "picture.cc.reset", (a, v) -> a.g.colorReset(0xD0000));
        String[] balance = {"RedGain", "GreenGain", "BlueGain", "RedOffset", "GreenOffset", "BlueOffset"},
                rows = {"red_gain", "green_gain", "blue_gain", "red_offset", "green_offset", "blue_offset"};
        for (int i = 0; i < balance.length; i++) {
            int item = i;
            door("getColorTemp" + balance[i], "0", "picture.wb2." + rows[i], (a, v) -> a.g.wb2(item));
            door("setColorTemp" + balance[i], "0,#", "picture.wb2." + rows[i], (a, v) -> a.g.wb2Set(item, v[0]), PERCENT);
        }
        door("getOneOfMultiPointWB", "#", "picture.wb11", (a, v) -> a.g.wbPoint(v[0]), LEVELS);
        door("setOneOfMultiPointWB", "50,1,20,50,#,#,#", "picture.wb11", (a, v) -> a.g.wbPointSet(50, v[0], v[1], v[2]), PERCENT, PERCENT, PERCENT);
        door("setOneOfMultiPointWB", "#,*", "picture.wb11", (a, v) -> a.g.wbPointSet(v[0], 50, 50, 50), LEVELS);
        door("getHsyColorModel", "0,#,7", "picture.cc", (a, v) -> a.g.hsy(v[0]), to(0, 2));
        door("setHsyColorModel", "0,#,7,*", "picture.cc", (a, v) -> a.g.hsySet(v[0], new byte[] {0, 100, 50, 50, 50, 50, 50}), to(0, 2));
        door("setHsyColorModel", "0,1,7,*", "picture.cc", (a, v) -> a.g.hsySet(1, new byte[] {50, 50, 50, 50, 50, 50, (byte) Math.max(-128, Math.min(127, v[0]))}), PERCENT);
        door("GetScreenMetaData", "", "picture.hdr", (a, v) -> a.g.screen());
        door("SetScreenMetaData", "1,88,0,0,#,#,0,0,54,0,0,0,0,0,0,0,0,0,0,0,0,0,0", "picture.hdr", (a, v) -> a.g.screenSet(v[0], v[1]), to(5, 20), HDR_SIZES);
        door("getDolbyVisionTmaxSize", "", "picture.dv_screen", (a, v) -> a.g.dvSize());
        door("getDolbyVisionTmaxGain", "", "picture.dv_screen", (a, v) -> a.g.dvGain());
        door("setDolbyVisionTmax", "#,#", "picture.dv_screen", (a, v) -> a.g.dvSet(v[0], v[1]), to(5, 20), DOLBY_SIZES);
        door("getDolbyVisionPicMode", "", "dolby_modes", (a, v) -> a.g.dvMode());
        door("getDolbyVisionPicMode", "", null, (a, v) -> a.g.dolbyVisionPicMode());
        door("setDolbyVisionPicMode", "#", "dolby_modes", (a, v) -> a.g.dvModeSet(v[0]), to(0, 1));
        door("getExtDecInfo", "22,7667814,*", "picture.auto_switch", (a, v) -> a.g.autoSwitch());
        flag("toggleAutoMode", "0,#", "picture.auto_switch", (a, v) -> a.g.autoSwitchSet(on(v)));
        door("getCustomized3DLut", "", "picture.style_filter", (a, v) -> a.g.lut());
        door("setCustomized3DLut", "45,7143471,*", "picture.style_filter", (a, v) -> a.g.lutOriginalSet());
    }

    private static void soundPowerAndSystem() {
        door("setAudioCallback", "(object)", null, (a, v) -> a.g.audioCallbackSet((t, m) -> { }));
        door("getSoundeffect", "", null, (a, v) -> a.g.soundEffect());
        door("setSoundeffect", "#", null, (a, v) -> { a.g.soundEffectSet(v[0]); return 0; }, or(1, 2, 3, 4, 12, 20));
        door("getDtsEffectsEnable", "", null, (a, v) -> a.g.dtsEffects());
        door("setDtsEffectsEnable", "0", null, (a, v) -> a.g.dtsEffectsOff());
        door("getSoundProcessType", "", null, (a, v) -> a.g.soundProcess());
        door("setSoundProcessType", "#", null, (a, v) -> a.g.soundProcessSet(v[0]), or(2, 5));
        door("getVolumeBalanceEnable", "", null, (a, v) -> a.g.volumeBalance());
        flag("setVolumeBalanceEnable", "#", null, (a, v) -> a.g.volumeBalanceSet(on(v)));
        door("getAudioOutput", "", null, (a, v) -> a.g.audioOutputRead());
        door("setAudioOutput", "#", null, (a, v) -> { a.g.audioOutput(v[0]); return 0; }, or(0, 1, 2, 3, 4, 6, 100));
        door("getGamingSoundEffectMode", "", null, (a, v) -> a.g.gameSound());
        door("setGamingSoundEffectMode", "#", null, (a, v) -> a.g.gameSoundSet(v[0]), to(190, 194));
        door("getCecWakeUpState", "", null, (a, v) -> a.g.cecWakeUp());
        flag("setCecWakeUp", "#", null, (a, v) -> a.g.cecWakeUpSet(on(v)));
        door("getWakeUpSource", "", null, (a, v) -> a.g.wakeUpSource());
        door("goToSleep", "0,0", null, (a, v) -> { a.g.vendorSleep(); return 0; });
        door("goToSleep", "4,2", null, (a, v) -> { a.g.lightSleep(); return 0; });
        door("wakeUp", "2", null, (a, v) -> { a.g.lightWake(); return 0; });
        door("getPJlinkEnable", "", null, (a, v) -> a.g.pjlinkOn());
        door("getConsoleEnable", "", null, (a, v) -> a.g.consoleOn());
        door("getBootMode", "", null, (a, v) -> a.g.bootMode());
        door("getConsoleType", "", null, (a, v) -> a.g.consoleType());
        door("getSystemTemperature", "", null, (a, v) -> a.g.systemTemperature());
        door("getTemperatureFromSensor", "5", null, (a, v) -> a.g.laserTemperature());
        door("getTemperatureFromSensor", "2", null, (a, v) -> a.g.dmdTemperature());
        door("getMachineUsageTime", "1", null, (a, v) -> a.g.machineMinutes());
        door("getLightUsageInfo", "", null, (a, v) -> a.g.lightUsageInfo());
        door("getDlpImageVersion", "", null, (a, v) -> a.g.dlpImageVersion());
    }

    private static void motors() {
        door("zoomControl", "5,10", "zoom", (a, v) -> a.g.zoomHome());
        // 18 asks with another second number, a door of its own
        door("zoomControl", "#,10", "zoom", (a, v) -> a.zoom.zoomQuery(v[0] == 18 ? 19 : v[0]), to(11, 13));
        door("zoomControl", "18,1", "zoom", (a, v) -> a.zoom.zoomQuery(18));
        door("zoomStart", "0", "zoom", (a, v) -> a.zoom.zoomStart());
        door("zoomFinish", "0", "zoom", (a, v) -> a.zoom.zoomFinish());
        door("getZoomStepRange", "", "zoom", (a, v) -> a.zoom.zoomRange());
        door("getCurrentZoomStep2", "", "zoom", (a, v) -> a.zoom.zoomStep());
        door("GetCurrentZoomLimitStep", "", "zoom", (a, v) -> a.zoom.zoomLimitStep());
        door("setOpticalZoomStep", "#", "zoom", (a, v) -> a.zoom.zoomOptical(v[0]), to(0, 200));
        door("setDigitalZoomStep", "#", "zoom", (a, v) -> a.zoom.zoomDigital(v[0]), to(-200, 200));
        door("SetOpticalZoomLimitStep", "#", "zoom", (a, v) -> a.zoom.zoomLimit(v[0]), to(-16, 0));
        door("autoFocus", "47", null, (a, v) -> { a.zoom.zoomAutoFocus(); return 0; });
        door("getShiftProfessionalMode", "", "zoom", (a, v) -> a.zoom.shiftProMode());
        door("setTiltShiftMove", "13,0", "zoom", (a, v) -> a.g.lensShiftHome());
        door("setTiltShiftMove", "#,0", "zoom", (a, v) -> a.zoom.shiftMove(v[0]), to(1, 5));
        door("setTiltShiftMove", "#,~", "zoom", (a, v) -> a.zoom.shiftSteps(v[0], v[1]), to(18, 21), or(20));
        door("setTiltShiftMove", "#,~", "zoom", (a, v) -> a.zoom.shiftAim(v[0], v[1]), to(9, 10), to(-5000, 5000));
        door("getTiltShiftCurPositionInfo", "", "zoom", (a, v) -> a.zoom.shiftHalls());
        door("setTiltShiftCompensation", "", "zoom", (a, v) -> a.zoom.shiftCompensation());
        door("setTiltShiftKstAlgInfo", "", "zoom", (a, v) -> a.zoom.shiftKstAlgInfo());
        flag("getUitiltShiftSwithStatus", "#", "zoom", (a, v) -> { a.zoom.shiftPage(on(v)); return 0; });
        door("getTiltShiftMovePositionPercentage", "#", "zoom", (a, v) -> a.zoom.shiftPosition(v[0]), to(0, 1));
        door("getTiltShiftMoveStatus", "#", "zoom", (a, v) -> a.zoom.shiftMoving(v[0]), to(0, 1));
        door("translationKst", "#,1", "zoom.move", (a, v) -> a.head.translate(v[0], true), to(1, 4));
        door("translationKst", "#,0", "zoom.move", (a, v) -> a.head.translate(v[0], false), to(1, 4));
        door("pantiltElectricMove", "#,0", "zoom.move", (a, v) -> a.head.headMove(v[0]), to(3, 8));
        door("getScreenRotationInfo", "", null, (a, v) -> a.rotation.rotationInfo());
        door("setScreenRotation", "#,1069547520", null, (a, v) -> a.rotation.rotate(v[0], 1.5f), to(5, 6));
        int[] halves = new int[180];
        for (int i = 0; i < halves.length; i++) halves[i] = 5 * (i + 1);
        door("setScreenRotation", "5,*", null, (a, v) -> a.rotation.rotate(5, v[0] / 10f), halves);
    }

    private static void parts() {
        door("getHighAltitudeMode", "", "settings.high_altitude", (a, v) -> a.altitude.highAltitude());
        flag("setHighAltitudeMode", "#", "settings.high_altitude", (a, v) -> a.altitude.highAltitudeSet(on(v)));
        door("resetDynamicBlackSubtitleRegion", "", "picture.db_page.reset", (a, v) -> a.dark.subtitleMaskReset());
        String[] masks = {"picture.db_page.subtitle_top", "picture.db_page.subtitle_bottom"};
        for (int i = 0; i < masks.length; i++) {
            int region = i;
            door("setDynamicBlackSubtitleRegion", region + ",2,1,12,230,86,1,12,1690,389", masks[i], (a, v) -> a.dark.subtitleMaskSet(region, new int[] {1690, 389, 230, 86}));
            door("getDynamicBlackSubtitleRegion", region + ",2", masks[i], (a, v) -> a.dark.subtitleMask(region));
        }
        door("getNimbleOpticalPosList", "", null, (a, v) -> a.memory.lensList());
        door("getCurNimbleOpticalStatus", "", null, (a, v) -> a.memory.lensStatus());
        door("createNimbleOpticalPos", "#,*", null, (a, v) -> a.memory.lensCreate(v[0], "{}"), to(1, 999));
        door("createNimbleOpticalPos", "1,#,*", null, (a, v) -> a.memory.lensCreate(1, text(v[0])), to(0, 512));
        door("updateNimbleOpticalPos", "#,*", null, (a, v) -> a.memory.lensUpdate(v[0], "{}"), to(1, 999));
        door("updateNimbleOpticalPos", "1,#,*", null, (a, v) -> a.memory.lensUpdate(1, text(v[0])), to(0, 512));
        door("deleteNimbleOpticalPos", "#", null, (a, v) -> a.memory.lensDelete(v[0]), to(1, 999));
        door("executeNimbleOpticalPos", "#", null, (a, v) -> a.memory.lensApply(v[0]), to(1, 999));
        door("isKeystoneAdjusted", "#", null, (a, v) -> a.uniformity.keystoneAdjusted(v[0]), or(0));
        String grid = "keystone.color_uniformity";
        door("getUserColorUniformityInfo", "", grid, (a, v) -> a.uniformity.uniformityInfo());
        door("getUserColorUniformityCell", "#,#,#", grid, (a, v) -> a.uniformity.uniformityCell(v[0], v[1], v[2]), to(0, 1), to(0, 8), to(0, 11));
        door("setUserColorUniformityCell", "#,1,32,#,#,1,16,1000,1000,1000", grid, (a, v) -> a.uniformity.uniformityCellSet(v[0], v[1], v[2], new int[] {1000, 1000, 1000}),
                to(0, 1), to(0, 8), to(0, 11));
        door("setUserColorUniformityCell", "0,1,32,0,0,1,16,#,#,#", grid, (a, v) -> a.uniformity.uniformityCellSet(0, 0, 0, v), to(0, 1023), to(0, 1023), to(0, 1023));
        door("getUserColorUniformityGrid", "#", grid, (a, v) -> a.uniformity.uniformityGrid(v[0]), to(0, 1));
        door("setUserColorUniformityGrid", "#,1,*", grid, (a, v) -> a.uniformity.uniformityGridSet(v[0], gains(v[0], 1000)), to(0, 1));
        door("setUserColorUniformityGrid", "0,1,*", grid, (a, v) -> a.uniformity.uniformityGridSet(0, gains(0, v[0])), to(0, 1023));
        door("switchUserColorUniformityMode", "#", grid, (a, v) -> a.uniformity.uniformityMode(v[0]), to(0, 1));
        door("resetUserColorUniformity", "#,#", grid, (a, v) -> a.uniformity.uniformityReset(v[0], v[1]), to(0, 1), or(0));
        String port = "serial.switch";
        door("setSystemCallback", "(object)", port, (a, v) -> a.serial.systemCallbackSet((t, m) -> { }));
        door("getConsoleEnable", "", port, (a, v) -> a.serial.serialOn());
        flag("setConsoleEnable", "#", port, (a, v) -> a.serial.serialOnSet(on(v)));
        door("getConsoleID", "", port, (a, v) -> a.serial.serialId());
        door("setConsoleID", "1,*", port, (a, v) -> a.serial.serialIdSet("B", v[0]), to(0, 20));
        door("setConsoleID", "1,*", port, (a, v) -> a.serial.serialIdSet(String.valueOf((char) v[0]), 7), to('A', 'Z'));
        String[] flags = {"ConsoleGroupAckEnable", "ConsoleAllAckEnable", "ConsoleSeriesHost"};
        for (int i = 0; i < flags.length; i++) {
            SerialFlag which = SerialFlag.values()[i];
            door("get" + flags[i], "", port, (a, v) -> a.serial.serialFlag(which));
            flag("set" + flags[i], "#", port, (a, v) -> a.serial.serialFlagSet(which, on(v)));
        }
        Values reports = new Values() {
            @Override public boolean has(int[] v) {
                return (v[0] == 3 || v[0] == 4) && v[1] >= 0 && v[1] <= 63 || v[0] == 5 && v[1] >= 1 && v[1] <= 10 || v[0] == 14 && v[1] >= 0 && v[1] <= 2;
            }

            @Override public List<int[]> some() { return List.of(or(3, 0), or(4, 63), or(5, 1), or(5, 10), or(14, 2)); }
        };
        sets("setConsoleCmd", "#,#", port, reports, (a, v) -> a.serial.serialSync(v[0], v[1]));
    }

    private static int[][] gains(int mode, int gain) {
        int[][] g = new int[mode == 1 ? 108 : 12][];
        for (int i = 0; i < g.length; i++) g[i] = new int[] {1000, gain, 1000};
        return g;
    }

    private static String text(int length) { return length < 0 ? null : "x".repeat(Math.min(length, 10_000)); }
}

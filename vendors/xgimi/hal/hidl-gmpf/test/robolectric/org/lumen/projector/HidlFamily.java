// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import org.lumen.menu.Model;
import org.lumen.projector.hal.OwnCalls;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.shadows.ShadowProcess;

/** The vendor of the Z9X, the RS 20 line and the T10: IGmpf, and IGmpf2 as "g2 51", with the numbers of the Z9X. */
final class HidlFamily implements GmpfFamily {
    private static final String T10 = "g0070";
    /** The struct of the HDR screen: 80 bytes, the gain is the third number and the size the fourth. */
    static final int SCREEN_WORDS = 20;

    static int[] hdrScreen(int gain, int size) {
        int[] all = new int[SCREEN_WORDS];
        all[2] = gain;
        all[3] = size;
        return all;
    }

    /** The file of a style filter, as the settings app of the stock leaves it. */
    static final String FILTER = "/data/lens7.cube";

    @Override public void clean() {
        ShadowProcess.setPid(4321);
        OwnCalls.ofTheT10(false);
    }

    @Override public void tables(Model model) {
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
        Vendor.second = true;
        OwnCalls.ofTheT10(T10.equals(model.code));
        GmpfSession.prop("ro.boot.xgimi.modelname", model.menu.model());         // the style filter of a model is a file of its own
    }

    @Override public void boot(GmpfSession s) {
        GmpfSession.prop("sys.boot_completed", "1");
        GmpfSession.prop("vendor.xgimi.ledOn", "true");
        GmpfSession.prop("init.svc.bootanim", "stopped");
        s.startProcess();
        Vendor.calls();
    }

    @Override public void report(int type, String value) { FakeHwBinder.event(type, value); }

    @Override public void die() {
        Vendor.up = false;
        Vendor.die(true);
    }

    @Override public String call(Get g) {
        switch (g) {
            case SOURCE: return "696";
            case HDR: return "620";
            case PICTURE_MODE: return "666";
            case LAMP: return "177";
            case LUMENS_MODE: return "175";
            case BOOST: return "g2 51";
            case DARK: return "g2 29";
            case OPTION: return "647";
            case GAME: return "g2 55";
            case FORMAT_3D: return "192";
            case TO_2D: return "193";
            case ASPECT: return "664";
            case RANGE: return "634";
            case EDID: return "661";
            case MEMC: return "668";
            case BRIGHTNESS: return "692";
            case CONTRAST: return "694";
            case SATURATION: return "690";
            case SHARPNESS: return "688";
            case SOUND: return "62";
            case PROCESS: return "26";
            case DTS: return "43";
            case PUT_MODE: return "173";
            case TEMPERATURE: return "438";
            case NATIVE_FPS: return "g2 283";
            case NEW_USER_MODE: return null;
            case HDMI: return "662";
            case TIMING: return "157";
            case GAMUT: return "111";
            case GAMMA: return "g2 326";
            case WB_POINT: return "g2 281";
            case COLORS: return "g2 324";
            case STYLE: return "g2 298";
            case RESET: return "g2 278";
            case SIGNAL: return "592";
            default: throw new AssertionError(g);
        }
    }

    @Override public String[] pairs() {
        return new String[] {"667", "666", "176", "177", "174", "175", "669", "668", "693", "692", "695", "694", "691", "690", "689", "688", "665", "664",
                "635", "634", "660", "661", "61", "62", "152", "151", "290", "289", "292", "291", "552", "553", "585", "586", "587", "588", "302", "303", "172", "173",
                "580", "579", "42", "41", "633", "632", "543", "544", "648", "647", "g2 52", "g2 51", "g2 31", "g2 29", "g2 288", "g2 287", "g2 322", "g2 321",
                "g2 312", "g2 311", "g2 91", "g2 90", "g2 280", "g2 279", "g2 117", "g2 116",
                "g2 123", "g2 122", "g2 125", "g2 124", "g2 131", "g2 130", "g2 133", "g2 132"};
    }

    @Override public int[] hdmi(int centiHz) { return new int[] {1920, 1080, 1 << 8, centiHz}; }

    @Override public void keepsAll() {
        String[] pairs = {"683", "682", "681", "680", "679", "678", "677", "676", "675", "674", "673", "672", "671", "670", "655", "651", "112", "111", "27", "26",
                "625", "622", "624", "623", "g2 290", "g2 289", "g2 30", "g2 28", "g2 15", "g2 16", "g2 270", "g2 269", "g2 284", "g2 283", "g2 323", "g2 330", "g2 327", "g2 326", "g2 329", "g2 328"};
        for (int i = 0; i < pairs.length; i += 2) Vendor.keeps(pairs[i], pairs[i + 1]);
        Map<Integer, int[]> points = new HashMap<>();
        Map<Integer, byte[]> colors = new HashMap<>();
        Vendor.ANSWERS.put("192", 1);
        Vendor.ANSWERS.put("g2 28", 2);
        Vendor.OTHERS.put("g2 16", 0.0);
        Vendor.OTHERS.put("g2 289", FILTER);
        Vendor.OTHERS.put("g2 134", "C,7");
        Vendor.STRUCTS.put("157", new int[] {6, 3840, 2160, 6, 3840, 2160, 60});
        Vendor.STRUCTS.put("g2 1280", hdrScreen(10, 100));
        Vendor.effect = call -> {
            switch (call.substring(0, call.indexOf('('))) {
                case "190":
                case "191":
                    Vendor.ANSWERS.put("192", GmpfFamily.argument(call, 0));
                    Vendor.ANSWERS.put("193", call.startsWith("191") ? 1 : 0);
                    break;
                case "161": Vendor.STRUCTS.get("157")[0] = GmpfFamily.argument(call, 0); break;
                case "625": Vendor.ANSWERS.put("621", GmpfFamily.argument(call, 0)); break;
                case "g2 15": Vendor.OTHERS.put("g2 16", Double.valueOf(text(call))); break;
                case "g2 135": Vendor.OTHERS.put("g2 134", text(call).replace(" ", "")); break;
                case "g2 290": Vendor.OTHERS.put("g2 289", text(call)); break;
                case "g2 35": Vendor.ANSWERS.put("196", 0); break;
                case "g2 281": Vendor.STRUCTS.put("g2 281", points.computeIfAbsent(GmpfFamily.argument(call, 0), level -> new int[] {level, 41, 42, 43})); break;
                case "g2 282": points.put(GmpfFamily.argument(call, 0), FakeHwParcel.sent.fields(4)); break;
                case "g2 1279": Vendor.STRUCTS.put("g2 1280", FakeHwParcel.sent.fields(SCREEN_WORDS)); break;
                case "g2 324": Vendor.BYTES.put("g2 324", colors.computeIfAbsent(GmpfFamily.argument(call, 1), type -> new byte[] {61, 62, 63, 64, 65, 66, 67})); break;
                case "g2 325": colors.put(GmpfFamily.argument(call, 1), FakeHwParcel.sent.bytes()); break;
                default: break;
            }
        };
    }

    /** The one argument of "g2 290(/data/a.cube)". */
    private static String text(String call) { return call.substring(call.indexOf('(') + 1, call.length() - 1); }
}

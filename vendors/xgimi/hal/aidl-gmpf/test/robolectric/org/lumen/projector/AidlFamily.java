// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import org.lumen.hal.AidlTransport;
import org.lumen.menu.Model;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The vendor of the Z9X HB and the Z6X Pro Flagship: the managers of its gmpf services, "GmTv 34". */
final class AidlFamily implements GmpfFamily {
    private final String unit;

    AidlFamily() { this(null); }

    /** {@code unit}: the code of a sister that runs the image of the model, null for the model itself. */
    AidlFamily(String unit) { this.unit = unit; }

    @Override public void clean() { ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear(); }

    @Override public void tables(Model model) throws IOException {
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows",
                ClassParameter.from(String.class, Files.readString(model.asset("lumen_hal/model_features.tsv"))));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, unit == null ? model.menu.model() : unit),
                ClassParameter.from(String.class, "<features><feature key=\"unsupported_inversion_functions\" value=\"1_1_1_0_1_1\"/></features>"));
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
    }

    @Override public void boot(GmpfSession s) {
        s.startProcess();
        GmpfSession.prop("init.svc.bootanim", "stopped");
        s.run(1_000);
        Vendor.calls();
    }

    @Override public void report(int type, String value) { FakeServices.event(type, value); }

    @Override public void die() {
        Vendor.up = false;
        FakeServices.die(true);
    }

    @Override public String call(Get g) {
        switch (g) {
            case SOURCE: return "GmTv 4";
            case HDR: return "GmTv 78";
            case PICTURE_MODE: return "GmTv 34";
            case LAMP: return "Display 7";
            case LUMENS_MODE: return "Display 5";
            case BOOST: return "Display 152";
            case DARK: return "Display 174";
            case OPTION: return "Display 77";
            case GAME: return "Display 148";
            case ASPECT: return "GmTv 36";
            case RANGE: return "GmTv 64";
            case EDID: return "GmTv 39";
            case MEMC: return "GmTv 32";
            case BRIGHTNESS: return "GmTv 8";
            case CONTRAST: return "GmTv 6";
            case SATURATION: return "GmTv 10";
            case SHARPNESS: return "GmTv 12";
            case SOUND: return "GmAudio 7";
            case PUT_MODE: return "Display 3";
            case TEMPERATURE: return "Temperature 6";
            case NEW_USER_MODE: return "GmTv 195";
            case HDMI: return "GmTv 38";
            case GAMUT: return "Display 103";
            case GAMMA: return "GmTv 116";
            case WB_POINT: return "GmTv 166";
            case COLORS: return "GmTv 118";
            case STYLE: return "GmTv 148";
            case RESET: return "GmTv 164";
            case SIGNAL: return "GmTv 106";
            case FORMAT_3D: return "Display 24";        // the 3D of Lumen Core: it has no row, and the keystone asks for it
            default: return null;                       // no sound enhancement, no Ultra 120 Hz
        }
    }

    @Override public String[] pairs() {
        return new String[] {"GmTv 33", "GmTv 34", "Display 6", "Display 7", "Display 4", "Display 5", "GmTv 31", "GmTv 32", "GmTv 7", "GmTv 8", "GmTv 5", "GmTv 6",
                "GmTv 9", "GmTv 10", "GmTv 11", "GmTv 12", "GmTv 35", "GmTv 36", "GmTv 63", "GmTv 64", "GmTv 40", "GmTv 39", "GmAudio 6", "GmAudio 7",
                "Display 61", "Display 62", "ProjectorFocus 35", "ProjectorFocus 36", "ProjectorFocus 33", "ProjectorFocus 34", "GmFactory 45", "GmFactory 46",
                "MotionDetection 6", "MotionDetection 7", "Display 2", "Display 3", "MotionDetection 8", "MotionDetection 9", "GmTv 65", "GmTv 66",
                "GmFactory 36", "GmFactory 37", "Display 151", "Display 152", "GmTv 129", "GmTv 130", "ProjectorFocus 85", "ProjectorFocus 86",
                "Display 76", "Display 77", "Display 205", "Display 203", "GmTv 180", "GmTv 179", "GmTv 182", "GmTv 181", "GmTv 197", "GmTv 198", "GmTv 162", "GmTv 163",
                "System 99", "System 100"};
    }

    @Override public int[] hdmi(int centiHz) { return new int[] {1920, 1080, 0, 1, centiHz}; }

    @Override public void keepsAll() {
        String[] pairs = {"GmTv 17", "GmTv 18", "GmTv 19", "GmTv 20", "GmTv 21", "GmTv 22", "GmTv 23", "GmTv 24", "GmTv 25", "GmTv 26", "GmTv 27", "GmTv 28", "GmTv 29", "GmTv 30",
                "GmTv 45", "GmTv 49", "GmTv 113", "GmTv 114", "GmTv 115", "GmTv 116", "GmTv 119", "GmTv 112", "GmTv 174", "GmTv 175", "Display 102", "Display 103",
                "Display 172", "Display 174"};
        for (int i = 0; i < pairs.length; i += 2) Vendor.keeps(pairs[i], pairs[i + 1]);
        Vendor.ANSWERS.put("System 100", 0);                       // power saving is off: with it there is no picture mode Performance
        Map<Integer, int[]> points = new HashMap<>();
        Map<Integer, byte[]> colors = new HashMap<>();
        Vendor.effect = call -> {
            switch (call.substring(0, call.indexOf('('))) {
                case "Display 168": Vendor.ANSWERS.put("Display 28", 0); break;
                case "GmTv 166": Vendor.STRUCTS.put("GmTv 166", points.computeIfAbsent(GmpfFamily.argument(call, 0), level -> new int[] {level, 41, 42, 43})); break;
                case "GmTv 165": {                         // the level, that a struct follows, its size, and the struct
                    int[] point = new int[4];
                    for (int i = 0; i < point.length; i++) point[i] = GmpfFamily.argument(call, 3 + i);
                    points.put(point[0], point);
                    break;
                }
                case "GmTv 118": Vendor.BYTES.put("GmTv 118", colors.computeIfAbsent(GmpfFamily.argument(call, 1), type -> new byte[] {61, 62, 63, 64, 65, 66, 67})); break;
                case "GmTv 117": {
                    byte[] all = new byte[7];
                    for (int i = 0; i < all.length; i++) all[i] = (byte) GmpfFamily.argument(call, 2 + i);
                    colors.put(GmpfFamily.argument(call, 1), all);
                    break;
                }
                default: break;
            }
        };
    }
}

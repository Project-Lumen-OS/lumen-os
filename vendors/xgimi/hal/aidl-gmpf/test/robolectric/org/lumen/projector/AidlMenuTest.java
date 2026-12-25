// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The menu of the Z9X HB, recorded: menu/g0130.txt. */
@Config(shadows = FakeServices.class)
public final class AidlMenuTest extends MenuTrace {
    @Before public void process() { ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear(); }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    @Override protected void projector(String model) throws Exception {
        Path data = Path.of(System.getProperty("lumen.gsi"), "devices", model, "hal");
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, Files.readString(data.resolve("model_features.tsv"))));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, model.toUpperCase(Locale.ROOT)),
                ClassParameter.from(String.class, "<features/>"));
        PictureModes.load(() -> Files.newInputStream(data.resolve("picture_modes.tsv")));
        boot();
    }

    @Override protected String call(Get g) {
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
            default: return null;                       // no 3D, no sound enhancement, no Ultra 120 Hz
        }
    }

    @Override protected String[] pairs() {
        return new String[] {"GmTv 33", "GmTv 34", "Display 6", "Display 7", "Display 4", "Display 5", "GmTv 31", "GmTv 32", "GmTv 7", "GmTv 8", "GmTv 5", "GmTv 6",
                "GmTv 9", "GmTv 10", "GmTv 11", "GmTv 12", "GmTv 35", "GmTv 36", "GmTv 63", "GmTv 64", "GmTv 40", "GmTv 39", "GmAudio 6", "GmAudio 7",
                "Display 61", "Display 62", "ProjectorFocus 35", "ProjectorFocus 36", "ProjectorFocus 33", "ProjectorFocus 34", "GmFactory 45", "GmFactory 46",
                "MotionDetection 6", "MotionDetection 7", "Display 2", "Display 3", "MotionDetection 8", "MotionDetection 9", "GmTv 65", "GmTv 66",
                "GmFactory 36", "GmFactory 37", "Display 151", "Display 152", "GmTv 129", "GmTv 130", "ProjectorFocus 85", "ProjectorFocus 86",
                "Display 76", "Display 77", "Display 205", "Display 203", "GmTv 180", "GmTv 179", "GmTv 182", "GmTv 181", "GmTv 197", "GmTv 198"};
    }

    @Override protected int[] hdmi(int centiHz) { return new int[] {1920, 1080, 0, 1, centiHz}; }

    @Override @Test public void everyRowAsRecorded() throws Exception { compare("g0130", "vendors/xgimi/hal/aidl-gmpf/test/menu/g0130.txt"); }
}

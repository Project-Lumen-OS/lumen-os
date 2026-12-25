// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** The menu of the Z9X, recorded: menu/g0082.txt. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlMenuTest extends MenuTrace {
    @Before public void process() { ShadowProcess.setPid(4321); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @Override protected void projector(String model) {
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.gsi"), "devices", model, "hal/picture_modes.tsv")));
        Vendor.second = true;
        boot();
    }

    @Override protected String call(Get g) {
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
            default: throw new AssertionError(g);
        }
    }

    @Override protected String[] pairs() {
        return new String[] {"667", "666", "176", "177", "174", "175", "669", "668", "693", "692", "695", "694", "691", "690", "689", "688", "665", "664",
                "635", "634", "660", "661", "61", "62", "152", "151", "290", "289", "292", "291", "552", "553", "585", "586", "587", "588", "172", "173",
                "580", "579", "42", "41", "633", "632", "543", "544", "648", "647", "g2 52", "g2 51", "g2 31", "g2 29", "g2 288", "g2 287", "g2 322", "g2 321",
                "g2 312", "g2 311", "g2 91", "g2 90"};
    }

    @Override protected int[] hdmi(int centiHz) { return new int[] {1920, 1080, 1 << 8, centiHz}; }

    @Override @Test public void everyRowAsRecorded() throws Exception { compare("g0082", "vendors/xgimi/hal/hidl-gmpf/test/menu/g0082.txt"); }
}

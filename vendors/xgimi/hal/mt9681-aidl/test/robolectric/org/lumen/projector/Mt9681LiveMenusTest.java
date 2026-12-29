// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.provider.Settings;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hal.GmpfHash;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.Model;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.panel.CustomPictures;
import org.lumen.projector.panel.MenuCheck;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/** {@link LiveMenu} of every MT9681 model on every stock firmware that its image takes: X50, TITAN, RS30, MIRA, AURA and the Dangbei S9 Ultra Max. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, FakeServices.class})
public final class Mt9681LiveMenusTest implements LiveMenu.World {
    private static final long STEP_MS = 100;
    private static final int HDR10 = 1, DOLBY = 2, HLG = 4, VIVID = 6;
    private static final String GAME = "Display 148";
    /** The iris wide open; the fields of the screen of the HDR page; what the switch of the picture mode is called; a filter that was set in the stock. */
    private static final int F2 = 20, SCREEN = 21, IMAX = 2;
    private static final String AUTO_SWITCHER = "function&auto_switcher", STOCK_FILTER = "/data/filter.cube";
    private static final int GAME_RUNS = 0, GAME_WAITS = 1, MANUAL = 0, AUTO = 1;
    private static final String[] PAIRS = {"GmTv 33", "GmTv 34", "Display 6", "Display 7", "Display 4", "Display 5", "GmTv 31", "GmTv 32", "GmTv 7", "GmTv 8", "GmTv 5", "GmTv 6",
            "GmTv 9", "GmTv 10", "GmTv 11", "GmTv 12", "GmTv 35", "GmTv 36", "GmTv 63", "GmTv 64", "GmTv 40", "GmTv 39", "GmTv 65", "GmTv 66", "GmTv 74", "GmTv 75",
            "GmAudio 6", "GmAudio 7", "GmAudio 22", "GmAudio 23", "GmAudio 24", "GmAudio 25", "GmAudio 39", "GmAudio 40", "Display 61", "Display 62", "Display 126", "Display 127",
            "ProjectorFocus 35", "ProjectorFocus 36", "ProjectorFocus 33", "ProjectorFocus 34", "ProjectorFocus 85", "ProjectorFocus 86", "ProjectorFocus 4", "ProjectorFocus 5", "MotionDetection 4", "MotionDetection 5", "GmFactory 45", "GmFactory 46",
            "GmFactory 36", "GmFactory 37", "MotionDetection 6", "MotionDetection 7", "MotionDetection 8", "MotionDetection 9", "Display 2", "Display 3",
            "Display 76", "Display 77", "Display 102", "Display 103", "Display 138", "Display 139", "Display 151", "Display 152", "Display 172", "Display 174",
            "Display 173", "Display 175", "Display 205", "Display 203", "Display 206", "Display 204", "GmTv 17", "GmTv 18", "GmTv 19", "GmTv 20", "GmTv 21", "GmTv 22",
            "GmTv 23", "GmTv 24", "GmTv 25", "GmTv 26", "GmTv 27", "GmTv 28", "GmTv 29", "GmTv 30", "GmTv 45", "GmTv 49", "GmTv 113", "GmTv 114", "GmTv 115", "GmTv 116",
            "GmTv 119", "GmTv 112", "GmTv 120", "GmTv 121", "GmTv 129", "GmTv 130", "GmTv 156", "GmTv 157", "GmTv 160", "GmTv 161", "GmTv 174", "GmTv 175",
            "GmTv 180", "GmTv 179", "GmTv 182", "GmTv 181", "GmTv 197", "GmTv 198", "GmTv 199", "GmTv 200", "System 226", "System 227", "System 228", "System 229", "System 220", "System 221",
            "System 210", "System 211", "System 212", "System 213", "System 218", "System 219"};

    @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
    public static Collection<Object[]> units() {
        List<Object[]> out = new ArrayList<>();
        for (Object[] m : Model.on("vendors/xgimi/hal/mt9681-aidl")) {
            for (String firmware : Model.of((String) m[0]).firmwares()) out.add(new Object[] {m[0], firmware});
        }
        return out;
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final Model model;
    private final String firmware;
    private LiveMenu menu;

    public Mt9681LiveMenusTest(String code, String firmware) {
        model = Model.of(code);
        this.firmware = firmware;
    }

    @Before public void menu() throws Exception {
        NamedResources.use(R.class);
        Vendor.reset();
        FakeServices.words = true;
        FakeServices.hash = Mt9681Unit.start(app, model, firmware);
        MenuOnScreen.install(app, model.json);
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        menu = new LiveMenu(app, model, this);
    }

    @After public void gone() {
        if (menu != null) menu.close();
        FakeServices.words = false;
        FakeServices.hash = GmpfHash.HB;
        Mt9681Unit.stop();
    }

    // ------------------------------------------------------------------ the vendor

    @Override public void evening(Runnable more) {
        settled();
        Vendor.ANSWERS.clear();
        Vendor.STRUCTS.clear();
        Vendor.BYTES.clear();
        Vendor.OTHERS.clear();
        Vendor.otherwise = 1;
        for (int i = 0; i < PAIRS.length; i += 2) Vendor.keeps(PAIRS[i], PAIRS[i + 1]);
        for (String zero : new String[] {"GmTv 4", "GmTv 78", "Display 152", "Display 174", "Display 25", "GmTv 64", "Display 3", "MotionDetection 9", "GmTv 161", "GmTv 127", "GmTv 132", "GmTv 163"}) {
            Vendor.ANSWERS.put(zero, 0);
        }
        Vendor.ANSWERS.put("Display 7", 6);
        Vendor.ANSWERS.put("Display 235", 0);                                                   // done
        Vendor.ANSWERS.put("Display 5", 16);
        Vendor.ANSWERS.put("GmTv 36", 2);
        Vendor.ANSWERS.put("Temperature 6", 41);
        Vendor.ANSWERS.put("GmTv 195", 52);
        Vendor.ANSWERS.put("GmTv 200", F2);
        Vendor.ANSWERS.put("GmTv 76", 100);
        Vendor.ANSWERS.put("GmTv 77", 10);
        Vendor.OTHERS.put("Display 192", 0.0);
        Vendor.OTHERS.put("System 209", "A,1");
        Vendor.OTHERS.put("GmTv 155", STOCK_FILTER);
        Vendor.STRUCTS.put("GmTv 38", new int[] {1920, 1080, 0, 1, 6_000});
        Vendor.STRUCTS.put("Display 57", new int[] {6, 3840, 2160, 6, 3840, 2160, 60});
        screen(10, 100);
        game(false, true);
        memory();
        app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE).edit().clear().commit();
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING,
                "[{\"pictureName\":\"" + LiveMenu.USER_NAME + "\",\"value\":" + LiveMenu.USER_MODE + "}]");
        ReflectionHelpers.setStaticField(CustomPictures.class, "made", null);
        more.run();
    }

    /** The screen of the HDR page: version, target, gain, size, two that nobody uses, and the 54 bytes that are reserved. */
    private static void screen(int gain, int size) {
        int[] all = new int[SCREEN];
        all[2] = gain;
        all[3] = size;
        all[6] = 54;
        Vendor.STRUCTS.put("GmTv 186", all);
    }

    /** What the vendor keeps that is more than one number. */
    private static void memory() {
        Map<Integer, int[]> points = new HashMap<>();
        Map<Integer, byte[]> colors = new HashMap<>();
        boolean[] switches = {false};
        Vendor.effect = call -> {
            switch (call.substring(0, call.indexOf('('))) {
                case "Display 22":
                case "Display 23":
                    Vendor.ANSWERS.put("Display 24", argument(call, 0));
                    Vendor.ANSWERS.put("Display 25", call.startsWith("Display 23") ? 1 : 0);
                    break;
                case "Display 146": Vendor.STRUCTS.get(GAME)[0] = argument(call, 0); break;
                case "Display 147": Vendor.STRUCTS.get(GAME)[1] = argument(call, 0); break;
                case "Display 76": Vendor.STRUCTS.get(GAME)[2] = argument(call, 0); break;
                case "Display 168": Vendor.ANSWERS.put("Display 28", 0); break;
                case "GmTv 73":
                    Vendor.ANSWERS.put("GmTv 77", argument(call, 0));
                    Vendor.ANSWERS.put("GmTv 76", argument(call, 1));
                    break;
                case "GmTv 154": Vendor.OTHERS.put("GmTv 155", ""); break;                      // only the original one is ever sent
                case "GmTv 162": switches[0] = argument(call, 1) == 1; break;
                case "GmTv 163": Vendor.ANSWERS.put("GmTv 163", argument(call, 0) == AUTO_SWITCHER.length() && switches[0] ? 1 : 0); break;
                case "GmTv 185": screen(argument(call, 4), argument(call, 5)); break;
                case "GmTv 166": Vendor.STRUCTS.put("GmTv 166", points.computeIfAbsent(argument(call, 0), level -> new int[] {level, 41, 42, 43})); break;
                case "GmTv 165": points.put(argument(call, 0), new int[] {argument(call, 3), argument(call, 4), argument(call, 5), argument(call, 6)}); break;
                case "GmTv 118": Vendor.BYTES.put("GmTv 118", colors.computeIfAbsent(argument(call, 1), type -> new byte[] {61, 62, 63, 64, 65, 66, 67})); break;
                case "GmTv 117": {
                    byte[] all = new byte[7];
                    for (int i = 0; i < all.length; i++) all[i] = (byte) (argument(call, 3 + i / Integer.BYTES) >> (Byte.SIZE * (i % Integer.BYTES)));
                    colors.put(argument(call, 1), all);
                    break;
                }
                default: break;
            }
        };
    }

    private static String[] arguments(String call) { return call.substring(call.indexOf('(') + 1, call.length() - 1).split(", "); }

    private static int argument(String call, int i) { return Integer.parseInt(arguments(call)[i]); }

    private static void game(boolean runs, boolean auto) { Vendor.STRUCTS.put(GAME, new int[] {runs ? GAME_RUNS : GAME_WAITS, auto ? AUTO : MANUAL, 1}); }

    @Override public void pictureMode(int id) { Vendor.ANSWERS.put("GmTv 34", id); }

    @Override public void input(int port) { Vendor.ANSWERS.put("GmTv 4", port); }

    @Override public void die() {
        Vendor.up = false;
        FakeServices.die(true);
    }

    @Override public void settled() {
        for (int i = 0; i < 6; i++) {
            Mt9681Unit.settle();
            shadowOf(Looper.getMainLooper()).idle();
            ShadowLooper.idleMainLooper();
        }
    }

    @Override public void pass(long ms) {
        for (long t = 0; t < ms; t += STEP_MS) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(STEP_MS));
            Mt9681Unit.settle();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    // ------------------------------------------------------------------ the menu

    @Test public void everyRowIsAnsweredAndEveryOptionTaken() {
        MenuCheck check = menu.rows().leaves(FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT)       // Android's sound: SoundOutputTest, OutputRowsTest
                .leaves(FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V)                   // read while their page is open
                .leaves(FeatureId.PICTURE_BLACK_TUNING, FeatureId.SERIAL_ID_GROUP, FeatureId.SERIAL_ID_NUMBER)    // a text and a broken number have no words in the parcel of this test, which the transport checks: SerialPageTest, LightRowsTest
                .shows(FeatureId.PICTURE_STYLE_FILTER, "custom");                                 // set in the stock, here only taken back
        if (model.menu.has(FeatureId.PICTURE_IRIS_LIGHT)) check.hides(FeatureId.PICTURE_IRIS_LIGHT);        // this unit has no tables of its laser
        if (model.menu.has(FeatureId.PICTURE_DB_SWITCH)) {                                        // by the firmware: the switch, or a page with the level and the masks
            boolean page = menu.store.offers(FeatureId.PICTURE_DB_SWITCH, FeatureStore.Origin.MENU);
            if (page) check.hides(FeatureId.PICTURE_DYNAMIC_BLACK);
            else check.hides(FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL, FeatureId.PICTURE_DB_RESET);
        }
        check.in(() -> evening(() -> { }));
        check.in(() -> evening(() -> input(LiveMenu.HDMI_1)));
        check.in(() -> evening(() -> {
            input(LiveMenu.HDMI_1);
            game(true, false);
        }));
        for (int hdr : new int[] {HDR10, DOLBY, HLG, VIVID}) check.in(() -> evening(() -> Vendor.ANSWERS.put("GmTv 78", hdr)));
        check.in(() -> evening(() -> pictureMode(LiveMenu.USER_MODE)));
        check.in(() -> evening(() -> pictureMode(IMAX)));
        check.in(() -> evening(() -> Vendor.ANSWERS.put("Display 174", 1)));                      // the dynamic black is on
        check.everythingIsAnswered();
    }

    @Test public void aWriteThatTheVendorDoesNotTakeIsNotDone() { menu.aWriteThatTheVendorDoesNotTakeIsNotDone(); }

    @Test public void aChoiceForAnotherInputIsNotDoneOnThisOne() { menu.aChoiceForAnotherInputIsNotDoneOnThisOne(); }

    @Test public void thePictureModeHasOneNameOnTheCardInItsListAndOnItsPage() { menu.thePictureModeHasOneName(); }

    @Test public void anOpenMenuFollowsTheVendor() { menu.anOpenMenuFollowsTheVendor(); }

    @Test public void afterARestartOfTheVendorTheNewValueStandsEverywhere() {
        VendorEvents.install();
        menu.afterARestartOfTheVendorTheNewValueStandsEverywhere();
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.provider.Settings;

import java.nio.file.Files;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.projector.game.Play6Game;
import org.lumen.projector.panel.MenuCheck;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemProperties;

/** {@link LiveMenu} of the Play 6. */
@Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = FakeHwBlob.class)
public final class Play6LiveMenuTest extends Play6Session implements LiveMenu.World {
    /** What the vendor of v1.7.116 calls its IGmpf2, and the length of a hash. */
    private static final String INTERFACE = "6816d9efd3c7da9c522bfa05b090f7a0795081319ee20396d1343c81a6380157";
    private static final int HASH = 32;
    private static final int CUSTOM = 3, MOVIE = 1, AI = 10, CUSTOM_LIGHT = 6;
    private static final String GAME = "g2 33";
    private static final int GAME_RUNS = 0, GAME_WAITS = 1, MANUAL = 0, AUTO = 1;
    private static final String[] PAIRS = {"667", "666", "176", "177", "328", "327", "61", "62", "152", "151", "552", "553", "585", "586", "172", "173", "580", "579",
            "669", "668", "655", "651", "650", "649", "671", "670", "685", "684", "174", "175", "683", "682", "681", "680", "679", "678", "677", "676", "675", "674",
            "673", "672", "693", "692", "695", "694", "691", "690", "689", "688", "660", "661", "665", "664", "635", "634", "633", "632", "195", "196", "648", "647",
            "g2 64", "g2 63", "g2 229", "g2 228", "g2 231", "g2 230", "g2 69", "g2 70"};

    private LiveMenu menu;

    @Override protected void vendor() {
        Vendor.second = true;
        Vendor.STRUCTS.put(FakeHwBinder.GET_HASH_CHAIN, new int[] {0, 0, 1, 0});
        byte[] hash = new byte[HASH];
        for (int i = 0; i < HASH; i++) hash[i] = (byte) Integer.parseInt(INTERFACE.substring(2 * i, 2 * i + 2), 16);
        Vendor.BYTES.put(FakeHwBinder.GET_HASH_CHAIN, hash);
    }

    @Before public void menu() throws Exception {
        Model model = Model.of("g0058");
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
        MenuOnScreen.install(app, model.json);
        ShadowSystemProperties.override("sys.lumen.nui_fifo", "ready");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        TestWindow.open();
        Play6Game.install(app);
        menu = new LiveMenu(app, model, this);
    }

    @After public void gone() {
        menu.close();
        TestWindow.close();
        ContrastHold.install(null);
    }

    // ------------------------------------------------------------------ the vendor

    @Override public void evening(Runnable more) {
        Hal.worker().removeCallbacksAndMessages(null);
        Ui.main().removeCallbacksAndMessages(null);
        Vendor.ANSWERS.clear();
        Vendor.STRUCTS.clear();
        Vendor.BYTES.clear();
        vendor();
        Vendor.otherwise = 1;
        for (int i = 0; i < PAIRS.length; i += 2) Vendor.keeps(PAIRS[i], PAIRS[i + 1]);
        for (String zero : new String[] {"696", "620", "327", "634", "173", "579"}) Vendor.ANSWERS.put(zero, 0);
        Vendor.ANSWERS.put("664", 2);
        Vendor.ANSWERS.put("661", 2);
        Vendor.ANSWERS.put("177", 7);
        Vendor.ANSWERS.put("438", 41);
        Vendor.STRUCTS.put("662", new int[] {1280, 720, 1 << 8, 6_000});       // smaller than the panel: it may stay as it is
        Vendor.BYTES.put("179", new byte[] {5, 6, 7, 0});
        game(false, true);
        Vendor.effect = call -> {
            switch (call.substring(0, call.indexOf('('))) {
                case "178": Vendor.BYTES.put("179", FakeHwParcel.sent.bytes()); break;
                case "g2 34": Vendor.STRUCTS.get(GAME)[1] = argument(call); break;
                case "g2 35": Vendor.STRUCTS.get(GAME)[0] = argument(call); break;
                default: break;
            }
        };
        app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE).edit().clear().commit();
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "");
        ContrastHold.install(app);
        more.run();
    }

    private static int argument(String call) { return Integer.parseInt(call.substring(call.indexOf('(') + 1, call.length() - 1)); }

    private static void game(boolean runs, boolean auto) { Vendor.STRUCTS.put(GAME, new int[] {runs ? GAME_RUNS : GAME_WAITS, auto ? AUTO : MANUAL, 1}); }

    @Override public void pictureMode(int id) { Vendor.ANSWERS.put("666", id); }

    @Override public void input(int port) { Vendor.ANSWERS.put("696", port); }

    @Override public void die() {
        Vendor.up = false;
        Vendor.die(true);
    }

    @Override public void settled() {
        for (int i = 0; i < 3; i++) {
            settle();
            ShadowLooper.idleMainLooper();
        }
    }

    @Override public void pass(long ms) { run(ms); }

    // ------------------------------------------------------------------ the menu

    @Test public void everyRowIsAnsweredAndEveryOptionTaken() {
        assertThat(Hal.hasGmpf2()).isTrue();
        MenuCheck check = menu.rows().leaves(FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT);           // Android's sound: SoundOutputTest, OutputRowsTest
        check.in(() -> evening(() -> pictureMode(MOVIE)));
        check.in(() -> evening(() -> pictureMode(AI)));
        check.in(() -> evening(() -> {
            pictureMode(CUSTOM);
            Vendor.ANSWERS.put("684", CUSTOM);
            Vendor.ANSWERS.put("175", CUSTOM_LIGHT);
        }));
        check.in(() -> evening(() -> input(LiveMenu.HDMI_1)));
        check.in(() -> evening(() -> {
            input(LiveMenu.HDMI_1);
            game(true, false);
        }));
        check.everythingIsAnswered();
    }

    @Test public void aWriteThatTheVendorDoesNotTakeIsNotDone() { menu.aWriteThatTheVendorDoesNotTakeIsNotDone(); }

    @Test public void aChoiceForAnotherInputIsNotDoneOnThisOne() { menu.aChoiceForAnotherInputIsNotDoneOnThisOne(); }

    @Test public void thePictureModeHasOneNameOnTheCardInItsListAndOnItsPage() { menu.thePictureModeHasOneName(); }

    @Test public void anOpenMenuFollowsTheVendor() { menu.anOpenMenuFollowsTheVendor(); }

    @Test public void afterARestartOfTheVendorTheNewValueStandsEverywhere() { menu.afterARestartOfTheVendorTheNewValueStandsEverywhere(); }
}

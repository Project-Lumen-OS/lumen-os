// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.provider.Settings;

import org.junit.After;
import org.junit.Before;
import org.lumen.menu.CustomModes;
import org.lumen.menu.Model;
import org.lumen.projector.GmpfFamily.Get;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.xgimi.audio.MediaPath;
import org.lumen.xgimi.audio.PathSwitch;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

/** The app of a gmpf projector that is set up, with everything that its menu asks, over a vendor that keeps what it is sent. */
abstract class MenuSession extends GmpfSession {
    static final int APPS = LiveMenu.APPS, HDMI_1 = LiveMenu.HDMI_1, GAME_PICTURE = LiveMenu.GAME_PICTURE, USER_MODE = LiveMenu.USER_MODE;

    final GmpfFamily family;

    MenuSession(GmpfFamily family) { this.family = family; }

    @Before public final void process() { family.clean(); }

    @Override protected final void boot() { family.boot(this); }

    @Override protected final void report(int type, String value) { family.report(type, value); }

    /** The app on a unit of {@code model}, past its first setup. */
    final void start(String model) throws Exception {
        family.tables(Model.of(model));
        boot();
        prop("sys.lumen.nui_fifo", "ready");
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        nameUserMode();
        ReflectionHelpers.setStaticField(AiScenePolicy.class, "sDriver", null);
        AiScenePolicy.install(app);
        Family.start(app);
        GmpfGame.keeps(app);
        TestWindow.open();
        quiet();
        Family.installEqualizer(app);
    }

    /** The stock's list of the modes that the user has made. */
    final void nameUserMode() {
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"" + LiveMenu.USER_NAME + "\",\"value\":" + USER_MODE + "}]");
    }

    /** What the app installed in the process is gone for the next test. */
    @After public final void leave() {
        TestWindow.close();
        quiet();
        ReflectionHelpers.setStaticField(AiScenePolicy.class, "sDriver", null);
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
        ContrastHold.install(null);
        GamePicture.installOwn(null);
    }

    /** No equalizer yet, and the vendor has heard of no output. */
    private static void quiet() {
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
        ReflectionHelpers.setStaticField(PathSwitch.class, "sConfirmed", MediaPath.NONE);
    }

    /** The vendor as {@code answers} has it after {@link #apps}, nothing stored by the app, no write of a moment ago. */
    final void fresh(Runnable answers) {
        hal.halHandler().removeCallbacksAndMessages(null);
        Ui.main().removeCallbacksAndMessages(null);
        apps();
        answers.run();
        for (String prefs : new String[] {"lumen_panel", "lumen_picture_hold", "lumen_game_values", "lumen_game_picture"}) {
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit();
        }
        ContrastHold.install(app);
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
    }

    final void answer(Get g, int value) { if (family.call(g) != null) Vendor.ANSWERS.put(family.call(g), value); }

    final void game(boolean runs, boolean auto, int option) {
        Vendor.STRUCTS.put(family.call(Get.GAME), new int[] {runs ? 0 : 1, auto ? 1 : 0, option});
        answer(Get.OPTION, option);
    }

    /** An evening with an app: Standard, half of the light, everything read, and the vendor takes what it is sent. */
    private void apps() {
        Vendor.ANSWERS.clear();
        Vendor.STRUCTS.clear();
        Vendor.BYTES.clear();
        Vendor.OTHERS.clear();
        Vendor.otherwise = 1;
        String[] pairs = family.pairs();
        for (int i = 0; i < pairs.length; i += 2) Vendor.keeps(pairs[i], pairs[i + 1]);
        for (Get zero : new Get[] {Get.SOURCE, Get.HDR, Get.BOOST, Get.DARK, Get.TO_2D, Get.RANGE, Get.DTS, Get.PUT_MODE, Get.NATIVE_FPS}) answer(zero, 0);
        answer(Get.SOURCE, APPS);
        answer(Get.LAMP, 6);
        answer(Get.LUMENS_MODE, 16);
        answer(Get.ASPECT, 2);
        answer(Get.BRIGHTNESS, 50);
        answer(Get.CONTRAST, 51);
        answer(Get.SATURATION, 52);
        answer(Get.SHARPNESS, 53);
        answer(Get.PROCESS, 2);
        answer(Get.TEMPERATURE, 41);
        answer(Get.NEW_USER_MODE, 52);
        answer(Get.GAMUT, 4);
        answer(Get.GAMMA, 10);
        Vendor.STRUCTS.put(family.call(Get.WB_POINT), new int[] {5, 41, 42, 43});
        Vendor.BYTES.put(family.call(Get.COLORS), new byte[] {61, 62, 63, 64, 65, 66, 67});
        game(false, true, 1);
        Vendor.STRUCTS.put(family.call(Get.HDMI), family.hdmi(6_000));
        if (family.call(Get.TIMING) != null) Vendor.STRUCTS.put(family.call(Get.TIMING), new int[10]);
    }

    /** {@link #settle}, and what the main thread waits for with a delay. */
    final void settled() {
        for (int i = 0; i < 3; i++) {
            settle();
            ShadowLooper.idleMainLooper();
        }
    }
}

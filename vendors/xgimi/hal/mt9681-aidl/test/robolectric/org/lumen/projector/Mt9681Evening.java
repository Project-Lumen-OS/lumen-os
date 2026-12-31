// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.os.SystemProperties;
import android.provider.Settings;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.runner.RunWith;
import org.lumen.aipq.PictureHold;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.FeatureFile;
import org.lumen.projector.model.RealCinema;
import org.lumen.projector.panel.CustomPictures;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.picture.ColorSequences;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.ui.KeyTools;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/**
 * An evening with an MT9681 projector: somebody chooses values in its menu, and its vendor writes down what comes and keeps it. The menu is
 * that of the app, from the row to the parcel.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, FakeVendor.class, WordParcel.class})
public abstract class Mt9681Evening {
    /** Every model of the family that the app runs on. */
    public static final List<String> MODELS = models();
    /** The vendor's numbers of what an evening has: an input, a content, a picture mode, the game mode. */
    public static final int APPS = 0, HDMI_2 = 2, SDR = 0, HDR10 = 1, DOLBY = 2, HLG = 4, AI = 10, SPORT = 9, PERFORMANCE = 5, OFFICE = 25, ON = 0, OFF = 1;
    private static final long STEP_MS = 50;

    public final Application app = RuntimeEnvironment.getApplication();
    public ProjectorFeatures menu;
    /** What the app has stored of the user's options for the picture. */
    public final Map<String, Integer> kept = new HashMap<>();
    public final PictureHold.Store store = new PictureHold.Store() {
        @Override public int get(String key, int none) { return kept.getOrDefault(key, none); }

        @Override public boolean put(String key, int value) {
            kept.put(key, value);
            return true;
        }
    };
    /** The game mode as getGameModeProp tells it: whether it runs, whether by itself, its speed. */
    private final int[] game = {OFF, 0, 1};

    private static List<String> models() {
        List<String> out = new ArrayList<>();
        for (Object[] m : Model.on("vendors/xgimi/hal/mt9681-aidl")) out.add((String) m[0]);
        return out;
    }

    /** The name of {@code model} at its vendor. */
    public static String code(String model) { return Model.of(model).menu.model(); }

    /** {@code test} on every model whose menu has {@code row}. */
    public final void everyModelWith(FeatureId row, Consumer<String> test) {
        int seen = 0;
        for (String m : MODELS) {
            on(m);
            if (!menu.implemented().contains(row)) continue;
            test.accept(m);
            seen++;
        }
        assertThat(seen).isGreaterThan(0);
    }

    /** The newest firmware of {@code model} whose calls are known. */
    public static Stock newest(String model) {
        Stock out = null;
        for (Stock s : Stock.values()) if (GmpfModel.ruleOf(code(model)).accepted(s.hash(), s.version)) out = s;
        if (out == null) throw new AssertionError("no firmware of " + model);
        return out;
    }

    /** An app is on screen, SDR in the sport mode, whose picture settings open. The iris is wide open, so the light level is free. */
    public final void on(String model) { on(model, newest(model)); }

    public final void on(String model, Stock firmware) {
        nobodyHasTheLens();
        try {
            NamedResources.use(R.class);
            FakeVendor.start(firmware);
            Mt9681Unit.start(app, Model.of(model), firmware.version);
            MenuOnScreen.install(app, Model.of(model).json);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        app.getSharedPreferences("lumen_panel", Context.MODE_PRIVATE).edit().clear().commit();
        ReflectionHelpers.setStaticField(CustomPictures.class, "made", null);
        boolean realCinema = !firmware.version.equals("v1.2.99") && !firmware.version.equals("v1.2.54");
        RealCinema.reader(m -> realCinema ? "<feature key=\"real_cinema_mode\" value=\"1\"/>" : null);
        projector();
        GeometryOwed.install(new OwedCalls(new OwedCalls.Memory(), (key, e) -> { }));
        PictureHolds.use(store);
        kept.clear();                                                              // nobody has touched this projector yet
        opens();
    }

    /** The app is a new process. What a test class before this one had open is not there: which classes share a process is another matter on each computer. */
    private static void nobodyHasTheLens() {
        ReflectionHelpers.<List<?>>getStaticField(KeyTools.class, "FRONT").clear();
        ReflectionHelpers.setStaticField(GeometryOwner.class, "sOpen", null);
        ReflectionHelpers.setStaticField(AkScreen.class, "sShown", false);
        ReflectionHelpers.setStaticField(AfCardOverlay.class, "sShown", false);
        ReflectionHelpers.setStaticField(AfTipsOverlay.class, "shown", null);
        ReflectionHelpers.setStaticField(PowerActions.class, "sBusy", false);
    }

    /** The app starts and its menu opens once, so that every interface has told its version. */
    public final void opens() {
        menu = MenuHost.newFeatures(app);
        read();
        FakeVendor.asked();
    }

    private void projector() {
        FakeVendor.isWilling();
        input(APPS);
        pictureMode(SPORT);
        FakeVendor.answers("getDlpLumensLevel", 7);
        FakeVendor.answers("GetIrisLevel", 20);
        FakeVendor.answers("getHumanDetectOnOff", 1);
        FakeVendor.answers("getSoundeffect", 20);
        FakeVendor.answers("getSoundProcessType", 2);
        FakeVendor.answers("getTvGammaLevel", 10);
        FakeVendor.answers("getDispColorSpace", 4);
        FakeVendor.answers("getCurrent3DFormat", 1);
        FakeVendor.answers("isVideoPlaying", 1);
        FakeVendor.answers("is3DFormatSupported", 1);
        FakeVendor.answers("getEdidVersion", 1);
        FakeVendor.answers("getAspectRatio", 2);
        FakeVendor.answers("getSystemTemperature", 41);
        FakeVendor.answers("getConsoleID", "A,1");
        FakeVendor.answers("getCustomized3DLut", "");
        FakeVendor.answersDouble("getVibrantHDRXCoeff", 0.0);
        FakeVendor.answers("autoKst", 1);
        for (String item : new String[] {"Brightness", "Contrast", "Saturation", "Sharpness"}) FakeVendor.answers("get" + item, 50);
        FakeVendor.answersStruct("getOutputTimingInfo", 6, 3840, 2160, 6, 3840, 2160, 60);
        hdmiPicture(1920, 1080, 6000);
        game(OFF, 0);
        screen(10, 100);
        FakeVendor.answers("getDolbyVisionTmaxGain", 10);
        FakeVendor.answers("getDolbyVisionTmaxSize", 100);
        for (int level : ColorSequences.WB_LEVELS) point(level, 50, 50, 50);
        for (int type = 0; type < 3; type++) colours(type, 0x32323232, 0x00323232);
        for (String gain : new String[] {"RedGain", "GreenGain", "BlueGain", "RedOffset", "GreenOffset", "BlueOffset"}) FakeVendor.answers("getColorTemp" + gain, 50);
        FakeVendor.answers("getGameModeOption", game[2]);
        FakeVendor.effect = this::keeps;
    }

    /** What the vendor keeps that is more than the last word of a call. */
    private void keeps(String call) {
        String[] w = call.split("[ ,]");
        switch (w[0]) {
            case "enable3D":
            case "enable3DTo2D":
                FakeVendor.answers("getCurrent3DFormat", Integer.parseInt(w[1]));
                FakeVendor.answers("is3DTo2DEnabled", w[0].equals("enable3DTo2D") ? 1 : 0);
                break;
            case "setConsoleID": FakeVendor.answers("getConsoleID", (char) Integer.parseInt(w[2]) + "," + w[3]); break;
            case "setVibrantHDRXCoeff": FakeVendor.answers("getVibrantHDRXCoeff", Integer.parseInt(w[1]), Integer.parseInt(w[2])); break;
            case "setGameModeState": game(Integer.parseInt(w[1]), game[1]); break;
            case "setGameModeType": game(game[0], Integer.parseInt(w[1])); break;
            case "setGameModeOption":
                game[2] = Integer.parseInt(w[1]);
                game(game[0], game[1]);
                break;
            case "setOneOfMultiPointWB": point(Integer.parseInt(w[1]), Integer.parseInt(w[5]), Integer.parseInt(w[6]), Integer.parseInt(w[7])); break;
            case "setHsyColorModel": colours(Integer.parseInt(w[2]), Integer.parseInt(w[4]), Integer.parseInt(w[5])); break;
            case "SetScreenMetaData": screen(Integer.parseInt(w[5]), Integer.parseInt(w[6])); break;
            case "setDolbyVisionTmax":
                FakeVendor.answers("getDolbyVisionTmaxGain", Integer.parseInt(w[1]));
                FakeVendor.answers("getDolbyVisionTmaxSize", Integer.parseInt(w[2]));
                break;
            case "toggleAutoMode": FakeVendor.answers("getExtDecInfo 22", Integer.parseInt(w[2])); break;
            case "setCustomized3DLut": FakeVendor.answers("getCustomized3DLut", ""); break;
            default: break;
        }
    }

    // ------------------------------------------------------------------ the projector
    /** The white balance at one grey level. */
    public static void point(int level, int red, int green, int blue) { FakeVendor.answersStruct("getOneOfMultiPointWB " + level, level, red, green, blue); }

    /** The colour correction: 0 hue, 1 saturation, 2 lightness; seven bytes, that of red lowest in the first word. */
    public static void colours(int type, int first, int second) { FakeVendor.answers("getHsyColorModel 0," + type, 1, 7, first, second); }

    /** The screen of the HDR page, with the 54 bytes that nobody uses. */
    public static void screen(int gain, int size) {
        int[] all = new int[21];
        all[2] = gain;
        all[3] = size;
        all[6] = 54;
        FakeVendor.answersStruct("GetScreenMetaData", all);
    }

    public static void input(int port) { FakeVendor.answers("getCurrentInputSource", port); }

    public static void pictureMode(int id) { FakeVendor.answers("getPictureMode", id); }

    public static void content(int hdr) { FakeVendor.answers("getHdrType", hdr); }

    public static void hdmiPicture(int width, int height, int centiHz) { FakeVendor.answers("getHdmiInfo", 1, 6 * Integer.BYTES, width, height, 0, 1, centiHz); }

    public final void game(int runs, int byItself) {
        game[0] = runs;
        game[1] = byItself;
        FakeVendor.answersStruct("getGameModeProp", game);
    }

    /** What this vendor does beside its own when {@code call} arrives, on top of what it did already. */
    public static void also(String call, Runnable happens) {
        Consumer<String> before = FakeVendor.effect;
        FakeVendor.effect = c -> {
            if (before != null) before.accept(c);
            if (c.equals(call) || c.startsWith(call + " ")) happens.run();
        };
    }

    public final boolean gameRuns() { return game[0] == ON; }

    // ------------------------------------------------------------------ the user
    /** Chooses {@code value}; its answer may be a question. */
    public final Result choose(FeatureId row, String value) { return answered(cb -> menu.set(row, value, cb)); }

    /** Chooses it and says yes, as whoever has no screen for a question does at once. */
    public final Result yes(FeatureId row, String value) { return answered(cb -> menu.setConfirmed(row, value, cb)); }

    public final Result run(FeatureId action) { return answered(cb -> menu.run(action, cb)); }

    public final MenuState read() { return answered(menu::read); }

    /** What {@code row} shows now, null for nothing. */
    public final String shows(FeatureId row) { return read().get(row); }

    private <T> T answered(Consumer<Consumer<T>> ask) {
        List<T> got = new ArrayList<>();
        ask.accept(got::add);
        settle();
        for (long t = 0; got.isEmpty() && t < 10_000; t += STEP_MS) pass(STEP_MS);
        if (got.size() != 1) throw new AssertionError(got.size() + " answers");
        return got.get(0);
    }

    /** The dynamic black of this model on its firmware has a level, on its page or in the row of steps. */
    public final boolean hasBlackLevel() {
        return menu.implemented().contains(FeatureId.PICTURE_DB_LEVEL) || menu.implemented().contains(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL);
    }

    /** What is due now on any thread of the app is done. */
    public static void settle() {
        for (int i = 0; i < 4; i++) {
            Mt9681Unit.settle();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    public static void pass(long ms) {
        for (long t = 0; t < ms; t += STEP_MS) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(STEP_MS));
            settle();
        }
    }

    // ------------------------------------------------------------------ the vendor
    /** What changed something since the last look, in order, without the reports to the serial port ({@code SerialPageTest}). */
    public static List<String> sent() {
        List<String> out = new ArrayList<>(FakeVendor.asked());
        out.removeIf(c -> FakeVendor.reads(c) || c.startsWith("setConsoleCmd "));
        return out;
    }

    /** The calls with these names since the last look, in order. */
    public static List<String> sentOf(String... methods) {
        List<String> out = new ArrayList<>(FakeVendor.asked());
        out.removeIf(c -> !List.of(methods).contains(c.split(" ")[0]));
        return out;
    }

    /** The vendor got {@code calls}, and the menu says that it is so. */
    public static void done(String what, Result r, String... calls) {
        assertWithMessage(what + " " + r.reason).that(r.kind).isEqualTo(ResultKind.DONE);
        assertWithMessage(what).that(sent()).containsExactlyElementsIn(calls).inOrder();
    }

    /** The vendor got {@code calls}, and the value is another one. */
    public static void failed(String what, Result r, String... calls) {
        assertWithMessage(what).that(r.kind).isEqualTo(ResultKind.FAILED);
        assertWithMessage(what).that(sent()).containsExactlyElementsIn(calls).inOrder();
    }

    /** Nothing went out, and the menu says {@code why}. */
    public static void refused(String what, Result r, String why) {
        assertWithMessage(what).that(r.kind).isEqualTo(ResultKind.REFUSED);
        assertWithMessage(what).that(r.reason).isEqualTo(why);
        assertWithMessage(what).that(sent()).isEmpty();
    }

    static String property(String name) { return SystemProperties.get(name); }

    @After public final void theEveningIsOver() {
        if (menu != null) settle();
        menu = null;
        FakeVendor.gone();
        Mt9681Unit.stop();
        PictureHolds.use(null);
        RealCinema.reader(FeatureFile::of);
    }
}

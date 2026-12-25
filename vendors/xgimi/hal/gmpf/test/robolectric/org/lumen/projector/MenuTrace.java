// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.provider.Settings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.junit.After;
import org.junit.Test;
import org.lumen.audio.MediaPath;
import org.lumen.audio.PathSwitch;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.picture.ContrastHold;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

/**
 * The menu of a gmpf projector, recorded in a file of its family: what every row shows, what it refuses and asks, and what the
 * vendor is sent for every choice, in the situations that change the answer. The calls and their order are proven on
 * projectors: a line that changes here changes what a projector does. After the first situation only the lines that differ
 * from it are written. A run that finds another record writes it to build/ of the tree beside the message.
 */
public abstract class MenuTrace extends GmpfSession {
    /** What the vendor is asked, by the name of its family's call. */
    protected enum Get {
        SOURCE, HDR, PICTURE_MODE, LAMP, LUMENS_MODE, BOOST, DARK, OPTION, GAME, FORMAT_3D, TO_2D, ASPECT, RANGE, EDID, MEMC, BRIGHTNESS,
        CONTRAST, SATURATION, SHARPNESS, SOUND, PROCESS, DTS, PUT_MODE, TEMPERATURE, NATIVE_FPS, NEW_USER_MODE, HDMI, TIMING, GAMUT, GAMMA, WB_POINT, COLORS
    }

    private static final int APPS = 0, HDMI_1 = 1, GAME_PICTURE = 4;
    /** Rows that the store of the menu has from elsewhere. */
    private static final EnumSet<FeatureId> NOT_HERE = EnumSet.of(FeatureId.SETTINGS_LAUNCHER, FeatureId.SETTINGS_RECENTS);
    /** A speed that the vendor does not take is given up by then. */
    private static final long SPEED_WAIT_MS = 6_000;
    /** The first of a read of everything: the source, the signal and the picture mode. */
    private static final int READ_BEGINS = 3;
    private static final Map<FeatureId, String[]> CHOICES = new EnumMap<>(FeatureId.class);

    static {
        CHOICES.put(FeatureId.EYE, new String[] {"on", "off"});
        CHOICES.put(FeatureId.EYE_ELDER_COLOR, new String[] {"off", "low", "medium", "high"});
        CHOICES.put(FeatureId.PICTURE_MODE, new String[] {"ai", "standard", "sport", "color_accuracy", "office", "performance", "custom_51", "game"});
        CHOICES.put(FeatureId.PICTURE_CUSTOM_BASE, new String[] {"standard", "sport"});
        CHOICES.put(FeatureId.PICTURE_COLOR_TEMP, new String[] {"d65", "color_temp_1", "standard", "movie"});
        CHOICES.put(FeatureId.PICTURE_MEMC, new String[] {"off", "low", "medium", "high"});
        CHOICES.put(FeatureId.PICTURE_3D, new String[] {"off", "sbs"});
        CHOICES.put(FeatureId.HDMI_RANGE, new String[] {"auto", "full", "limited"});
        CHOICES.put(FeatureId.HDMI_EDID, new String[] {"compat", "enhanced"});
        CHOICES.put(FeatureId.PICTURE_ASPECT, new String[] {"auto", "r4_3", "r16_9", "original"});
        CHOICES.put(FeatureId.SOUND_ENHANCEMENT, new String[] {"harman", "dts_vx"});
        CHOICES.put(FeatureId.SOUND_MODE, new String[] {"ai", "movie", "music", "sports", "karaoke"});
        CHOICES.put(FeatureId.GAME_MODE, new String[] {"off", "on", "auto"});
        CHOICES.put(FeatureId.GAME_SPEED, new String[] {"basic", "basic_hfr", "top_speed", "top_speed_hfr"});
        CHOICES.put(FeatureId.GAME_ALLM, new String[] {"signal", "device"});
        CHOICES.put(FeatureId.PROJECTION_MODE, new String[] {"auto", "table", "ceiling"});
        CHOICES.put(FeatureId.LAMP, new String[] {"1", "10"});
        CHOICES.put(FeatureId.PICTURE_WB11_LEVEL, new String[] {"5", "100"});
        CHOICES.put(FeatureId.PICTURE_CC_COLOR, new String[] {"red", "skin"});
        CHOICES.put(FeatureId.PICTURE_GAMUT, new String[] {"native", "bt2020", "adobe", "p3", "bt709"});
        CHOICES.put(FeatureId.PICTURE_GAMMA, new String[] {"bt1886", "st2084", "hlg", "manual"});
        CHOICES.put(FeatureId.PICTURE_GAMMA_INDEX, new String[] {"g1_8", "g2_6"});
        CHOICES.put(FeatureId.PICTURE_LOCAL_CONTRAST, new String[] {"off", "high"});
        CHOICES.put(FeatureId.PICTURE_NOISE, new String[] {"off", "auto"});
    }

    private final Map<String, String> first = new LinkedHashMap<>();
    private final StringBuilder record = new StringBuilder();
    private Map<String, String> now;
    private ProjectorFeatures menu;
    private Runnable answers;
    private List<String> wholeRead;

    /** The call of the family that reads {@code g}, null for one that it does not have. */
    protected abstract String call(Get g);

    /** The process of the app on the projector of the record, its tables read as at its start. */
    protected abstract void projector(String model) throws Exception;

    /** 1920 x 1080 with {@code centiHz}, as the family's struct of getHdmiInfo has it. */
    protected abstract int[] hdmi(int centiHz);

    /** The writes and the reads that answer them from then on: write, read, write, read. */
    protected abstract String[] pairs();

    protected final void answer(Get g, int value) { if (call(g) != null) Vendor.ANSWERS.put(call(g), value); }

    private void game(boolean runs, boolean auto, int option) {
        Vendor.STRUCTS.put(call(Get.GAME), new int[] {runs ? 0 : 1, auto ? 1 : 0, option});
        answer(Get.OPTION, option);
    }

    /** An evening with an app: Standard, half of the light, everything read, and the vendor takes what it is sent. */
    private void apps() {
        Vendor.ANSWERS.clear();
        Vendor.STRUCTS.clear();
        Vendor.BYTES.clear();
        Vendor.otherwise = 1;
        String[] pairs = pairs();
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
        Vendor.STRUCTS.put(call(Get.WB_POINT), new int[] {5, 41, 42, 43});
        Vendor.BYTES.put(call(Get.COLORS), new byte[] {61, 62, 63, 64, 65, 66, 67});
        game(false, true, 1);
        Vendor.STRUCTS.put(call(Get.HDMI), hdmi(6_000));
        if (call(Get.TIMING) != null) Vendor.STRUCTS.put(call(Get.TIMING), new int[10]);
    }

    /** What this record installed in the process is gone for the next test. */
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

    protected final void compare(String model, String golden) throws Exception {
        projector(model);
        prop("sys.lumen.nui_fifo", "ready");
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        Settings.System.putString(app.getContentResolver(), CustomModes.SETTING, "[{\"pictureName\":\"Kino\",\"value\":51}]");
        ReflectionHelpers.setStaticField(AiScenePolicy.class, "sDriver", null);
        AiScenePolicy.install(app);
        Family.useStockRules();
        GmpfGame.keeps(app);
        TestWindow.open();
        quiet();
        Family.installEqualizer(app);

        situation("an app, Standard", () -> {});
        situation("an app in HDR10 with the user's Boost and dynamic black", () -> {
            answer(Get.HDR, 1);
            answer(Get.BOOST, 1);
            answer(Get.DARK, 1);
        });
        situation("an app in Dolby Vision", () -> answer(Get.HDR, 2));
        situation("an app in HLG with a gamma of its own", () -> {
            answer(Get.HDR, 4);
            answer(Get.GAMMA, 3);
        });
        situation("an app in 3D", () -> answer(Get.FORMAT_3D, 2));
        situation("an app with the original frame rate", () -> answer(Get.NATIVE_FPS, 1));
        situation("the picture mode AI", () -> answer(Get.PICTURE_MODE, 10));
        situation("the scene Film of AI", () -> answer(Get.PICTURE_MODE, 16));
        situation("Performance", () -> {
            answer(Get.PICTURE_MODE, 5);
            answer(Get.LUMENS_MODE, 15);
            answer(Get.BOOST, 1);
        });
        situation("Office", () -> {
            answer(Get.PICTURE_MODE, 25);
            answer(Get.LUMENS_MODE, 12);
            answer(Get.BOOST, 1);
        });
        situation("a picture mode of the user", () -> answer(Get.PICTURE_MODE, 51));
        situation("HDMI, the game mode waits", () -> answer(Get.SOURCE, HDMI_1));
        situation("HDMI, the game mode Auto runs over the user's picture mode", () -> {
            answer(Get.SOURCE, HDMI_1);
            game(true, true, 1);
        });
        situation("HDMI, the game mode On runs at top speed with its own picture", () -> {
            answer(Get.SOURCE, HDMI_1);
            answer(Get.PICTURE_MODE, GAME_PICTURE);
            game(true, false, 2);
        });
        situation("HDMI at 120 Hz, the game mode Off, no HFR speed", () -> {
            answer(Get.SOURCE, HDMI_1);
            Vendor.STRUCTS.put(call(Get.HDMI), hdmi(12_000));
            game(false, false, 0);
        });
        situation("HDMI, answers that no list has", () -> {
            answer(Get.SOURCE, HDMI_1);
            answer(Get.HDR, 9);
            answer(Get.PICTURE_MODE, 7);
            answer(Get.LUMENS_MODE, 3);
            answer(Get.MEMC, 7);
            answer(Get.ASPECT, 5);
            answer(Get.RANGE, 9);
            answer(Get.EDID, 3);
            answer(Get.SOUND, 20);
            answer(Get.PROCESS, 5);
            answer(Get.GAMUT, 6);
            answer(Get.GAMMA, 13);
            game(false, false, 3);
        });
        situation("HDMI, the vendor says no", () -> {
            answer(Get.SOURCE, HDMI_1);
            Vendor.otherwise = 0;
            Vendor.keepsNothing();
            for (Get g : new Get[] {Get.PICTURE_MODE, Get.FORMAT_3D, Get.EDID, Get.MEMC, Get.SOUND}) answer(g, 1);
        });
        situation("the vendor is away", () -> {
            Vendor.up = false;
            Vendor.die(false);
        });
        check(golden);
    }

    private void situation(String name, Runnable answers) {
        now = new LinkedHashMap<>();
        this.answers = answers;
        fresh();
        order();
        MenuState st = read();
        wholeRead = named(order());
        now.put("a read", String.join(" ", wholeRead));
        shown(st);
        rules(st);
        if (Vendor.up) writes();
        record.append("==== ").append(name).append('\n');
        for (Map.Entry<String, String> e : now.entrySet()) {
            if (!e.getValue().equals(first.get(e.getKey()))) record.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        for (String k : first.keySet()) if (!now.containsKey(k) && (Vendor.up || !k.startsWith("set "))) record.append(k).append(": -\n");
        if (first.isEmpty()) first.putAll(now);
    }

    /** The projector as the situation has it, the adapter as after the start of the app, nothing stored, no write of a moment ago. */
    private void fresh() {
        hal.halHandler().removeCallbacksAndMessages(null);
        Ui.main().removeCallbacksAndMessages(null);
        apps();
        answers.run();
        for (String prefs : new String[] {"lumen_panel", "lumen_picture_hold", "lumen_game_values", "lumen_game_picture"}) {
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit();
        }
        ContrastHold.install(app);
        ReflectionHelpers.setStaticField(GmpfBase.class, "sWrittenOpt", null);
        menu = Family.menu().features(app);
        settled();
    }

    private MenuState read() {
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settled();
        return out[0];
    }

    private void shown(MenuState st) {
        for (Map.Entry<String, String> e : st.asMap().entrySet()) if (!NOT_HERE.contains(FeatureId.known(e.getKey()))) now.put("value " + e.getKey(), "'" + e.getValue() + "'");
        now.put("hidden", new TreeSet<>(st.hiddenSet()).toString());
        now.put("format", String.valueOf(st.format()));
        now.put("signal", String.valueOf(st.signal()));
        now.put("notes", MenuSpec.GAME + "=" + st.note(MenuSpec.GAME) + ", " + FeatureId.SOUND_ENHANCEMENT + "=" + st.note(FeatureId.SOUND_ENHANCEMENT));
        now.put("input of the white balance", String.valueOf(st.note(FeatureId.PICTURE_WB)));
        now.put("curves", String.valueOf(st.options(FeatureId.PICTURE_GAMMA)));
        now.put("label of AI", String.valueOf(st.label(FeatureId.SOUND_MODE, "ai")));
        now.put("instead of a colour temperature", String.valueOf(st.placeholder(FeatureId.PICTURE_COLOR_TEMP)));
        now.put("equalizer disabled", String.valueOf(st.disabled(FeatureId.SOUND_EQ)));
    }

    private List<FeatureId> rows() {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : EnumSet.complementOf(NOT_HERE)) if (ProjectorFeatures.offers(menu.implemented(), f) && menu.available(f.row())) out.add(f);
        return out;
    }

    private static String[] values(FeatureId f) {
        if (CHOICES.containsKey(f)) return CHOICES.get(f);
        if (f.kind == FeatureKind.SLIDER) return f == FeatureId.PICTURE_PQ ? new String[0] : new String[] {"55"};
        return f.kind == FeatureKind.TOGGLE ? new String[] {"on", "off"} : new String[0];
    }

    private void rules(MenuState st) {
        now.put("rows", rows().toString());
        for (String section : new String[] {MenuSpec.GAME, MenuSpec.EYE, MenuSpec.PICTURE}) rule("page " + section, menu.blockedPage(section, st), null);
        for (FeatureId f : rows()) {
            rule(f + " closed", menu.locked(f, st), null);
            rule(f + "", menu.blocked(f, null, st), menu.confirm(f, null, st));
            for (String v : values(f)) rule(f + "=" + v, menu.blocked(f, v, st), menu.confirm(f, v, st));
        }
    }

    private void rule(String what, Note no, ProjectorFeatures.Confirm question) {
        if (no != null || question != null) now.put("rule " + what, (no == null ? "" : text(no)) + (question == null ? "" : " asks " + question));
    }

    private static String text(Note n) {
        return (n.title == null ? "" : n.title.replace("\u0000", "") + ": ") + (n.text != null ? "'" + n.text + "'" : n.res) + (n.args.length == 0 ? "" : Arrays.toString(n.args))
                + (n.toast ? " (toast)" : "");
    }

    private void writes() {
        for (FeatureId f : rows()) {
            if (f.kind == FeatureKind.ACTION) {
                write(f, null, false);
                continue;
            }
            for (String v : values(f)) if (write(f, v, false)) write(f, v, true);
        }
    }

    /** One choice or action ({@code v} null) on a fresh adapter; true when it was answered with a question. */
    private boolean write(FeatureId f, String v, boolean confirmed) {
        fresh();
        read();
        order();
        Result[] out = new Result[1];
        if (v == null) menu.run(f, r -> out[0] = r);
        else if (confirmed) menu.setConfirmed(f, v, r -> out[0] = r);
        else menu.set(f, v, r -> out[0] = r);
        settled();
        run(1_500);
        if (out[0] == null) run(SPEED_WAIT_MS);
        settled();
        Result r = out[0];
        String what = r == null ? "no answer" : r.kind + (r.reason == null ? "" : " " + r.reason) + (r.note == null ? "" : " note " + text(r.note))
                + (r.confirm == null ? "" : " asks " + r.confirm);
        now.put("set " + f + (v == null ? "" : "=" + v) + (confirmed ? " after yes" : ""), what + " | " + calls(named(order())));
        return r != null && r.kind == ResultKind.ASK;
    }

    /** The colour space is asked for the picture mode that is in use: the same call of a read after another one was chosen. */
    private List<String> named(List<String> calls) {
        List<String> out = new ArrayList<>();
        for (String c : calls) out.add(c.startsWith(call(Get.GAMUT) + "(") ? c.replaceFirst(", \\d+\\)", ", its mode)") : c);
        return out;
    }

    /** The calls with every whole read of the projector as one word. */
    private String calls(List<String> all) {
        List<String> begin = wholeRead.subList(0, Math.min(READ_BEGINS, wholeRead.size()));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < all.size(); ) {
            if (i + begin.size() > all.size() || begin.isEmpty() || !all.subList(i, i + begin.size()).equals(begin)) {
                out.add(all.get(i++));
                continue;
            }
            out.add("READ");
            for (int at = 0; i < all.size(); i++, at++) {
                int found = wholeRead.subList(at, wholeRead.size()).indexOf(all.get(i));
                if (found < 0) break;
                at += found;
            }
        }
        return String.join(" ", out);
    }

    private void settled() {
        for (int i = 0; i < 3; i++) {
            settle();
            ShadowLooper.idleMainLooper();
        }
    }

    private void check(String golden) throws IOException {
        Path tree = Path.of(System.getProperty("lumen.gsi")), file = tree.resolve(golden);
        String got = record.toString();
        if (Files.isRegularFile(file) && Files.readString(file).equals(got)) return;
        File out = tree.resolve("build").resolve(file.getFileName()).toFile();
        out.getParentFile().mkdirs();
        Files.writeString(out.toPath(), got);
        List<String> want = Files.isRegularFile(file) ? Files.readAllLines(file) : List.of(), have = Arrays.asList(got.split("\n"));
        int at = 0;
        while (at < want.size() && at < have.size() && want.get(at).equals(have.get(at))) at++;
        assertWithMessage("%s, line %s; the whole new record: %s", golden, at + 1, out).that(at < have.size() ? have.get(at) : "the end")
                .isEqualTo(at < want.size() ? want.get(at) : "the end");
    }

    @Test public abstract void everyRowAsRecorded() throws Exception;
}

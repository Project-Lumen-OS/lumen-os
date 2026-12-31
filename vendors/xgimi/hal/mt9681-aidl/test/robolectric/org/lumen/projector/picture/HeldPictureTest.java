// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.game.GameFrameRate;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuTokens;

/**
 * What the vendor of an MT9681 projector moves by itself, and what the user can have held: the option Same contrast and DBLE everywhere, the
 * tone mapping over the start of a game, and the original frame rate in the game mode.
 */
public final class HeldPictureTest extends Mt9681Evening {
    private static final FeatureId SAME = FeatureId.PICTURE_KEEP_CONTRAST, GAME = FeatureId.GAME_MODE, GAME_FRAME = FeatureId.GAME_NATIVE_FPS, MOTION = FeatureId.PICTURE_MEMC;
    private static final int IMAX = 2, HDR10_PLUS = 5, VIVID = 6;

    private static int now(String getter) { return FakeVendor.answer(getter); }

    private void goes(FeatureId row, String value) {
        Result r = yes(row, value);
        assertWithMessage(row + " " + value + " " + r.reason).that(r.kind).isEqualTo(ResultKind.DONE);
    }

    private boolean has(FeatureId f) { return menu.implemented().contains(f); }

    /** The vendor has loaded another picture, and the app hears of it. */
    private static List<String> anotherPicture() {
        sent();
        AiScenes.checkHolds(5, "picturemode:9");
        pass(2_000);
        return sent();
    }

    // ------------------------------------------------------------------ the same contrast and DBLE everywhere
    /** The four settings, each as its getter, what the user has, what another picture brings, and the call that puts it back. */
    private Map<String, int[]> held() {
        Map<String, int[]> all = new TreeMap<>();
        if (has(FeatureId.PICTURE_AI_CONTRAST)) all.put("getAIContrastStatus", new int[] {0, 1});
        if (has(FeatureId.PICTURE_LOCAL_CONTRAST)) all.put("getUcdLevel", new int[] {2, 0});
        if (has(FeatureId.PICTURE_DYNAMIC_CONTRAST)) all.put("getTvDynamicContrastEnable", new int[] {1, 0});
        if (has(FeatureId.PICTURE_DYNAMIC_BLACK) || has(FeatureId.PICTURE_DB_SWITCH)) all.put("getDynamicBlackType", new int[] {1, 0});
        if (hasBlackLevel()) all.put("getDynamicBlackLevel", new int[] {3, 0});
        return all;
    }

    /** DBLE of them, with its level. */
    private Map<String, int[]> dble() {
        Map<String, int[]> black = held();
        black.keySet().removeIf(getter -> !getter.startsWith("getDynamicBlack"));
        return black;
    }

    private static final Map<String, String> BACK = Map.of("getAIContrastStatus", "toggleAIContrast 0,0", "getUcdLevel", "setUcdLevel 0,2", "getTvDynamicContrastEnable",
            "setTvDynamicContrastEnable 0,1", "getDynamicBlackType", "setDynamicBlackType 1", "getDynamicBlackLevel", "setDynamicBlackLevel 3");

    private static void are(Map<String, int[]> settings, int which) { settings.forEach((getter, v) -> FakeVendor.answers(getter, v[which])); }

    private static List<String> back(Map<String, int[]> settings) {
        List<String> out = new ArrayList<>();
        settings.keySet().forEach(g -> out.add(BACK.get(g)));
        return out;
    }

    @Test public void withoutTheOptionTheVendorDecides() {
        everyModelWith(SAME, m -> {
            assertWithMessage(m).that(shows(SAME)).isEqualTo("off");
            are(held(), 1);
            FakeVendor.asked();
            AiScenes.checkHolds(5, "picturemode:9");
            pass(2_000);
            assertWithMessage(m + ", not even asked").that(FakeVendor.asked()).isEmpty();
        });
    }

    @Test public void withTheOptionEveryPictureHasTheUsersValues() {
        everyModelWith(SAME, m -> {
            Map<String, int[]> all = held();
            assertWithMessage(m).that(all.size()).isAtLeast(3);
            are(all, 0);
            goes(SAME, "on");
            assertWithMessage(m).that(shows(SAME)).isEqualTo("on");
            assertWithMessage(m + ", all as it is").that(anotherPicture()).isEmpty();
            for (int hdr : new int[] {SDR, HDR10}) {
                content(hdr);
                are(all, 1);
                assertWithMessage(m + hdr).that(anotherPicture()).containsExactlyElementsIn(back(all));
            }
            assertWithMessage(m + ", with HDR10 its rows stay").that(read().hidden(FeatureId.PICTURE_AI_CONTRAST)).isFalse();
            boolean everyFormat = ModelMenu.dbleInEveryFormat(code(m));
            for (int other : new int[] {DOLBY, HDR10_PLUS, HLG, VIVID}) {
                content(other);
                are(all, 1);
                assertWithMessage(m + ", of a picture of its own at most DBLE " + other).that(anotherPicture())
                        .containsExactlyElementsIn(everyFormat && other != VIVID ? back(dble()) : List.of());
            }
            are(all, 1);
            content(HDR10);
            pictureMode(IMAX);
            assertWithMessage(m + ", IMAX").that(anotherPicture()).isEmpty();
            pictureMode(SPORT);
            assertWithMessage(m + ", after IMAX").that(anotherPicture()).containsExactlyElementsIn(back(all));
            goes(SAME, "off");
            are(all, 1);
            assertWithMessage(m + ", given up").that(anotherPicture()).isEmpty();
        });
    }

    @Test public void theLastChoiceIsTheOneThatIsHeld() {
        on("h0063", Stock.TITAN_V1344);
        are(held(), 0);
        goes(SAME, "on");
        goes(FeatureId.PICTURE_LOCAL_CONTRAST, "high");
        goes(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
        goes(FeatureId.PICTURE_AI_CONTRAST, "on");
        goes(FeatureId.PICTURE_DB_LEVEL, "low");
        FakeVendor.answers("getUcdLevel", 0);
        FakeVendor.answers("getTvDynamicContrastEnable", 1);
        FakeVendor.answers("getAIContrastStatus", 0);
        FakeVendor.answers("getDynamicBlackLevel", 3);
        assertThat(anotherPicture()).containsExactly("setUcdLevel 0,3", "setTvDynamicContrastEnable 0,0", "toggleAIContrast 0,1", "setDynamicBlackLevel 1");
        FakeVendor.answers("getDynamicBlackType", 2);                                // the switch of the stock never writes this
        assertThat(anotherPicture()).isEmpty();
    }

    /** The user puts DBLE on in a film in Dolby Vision, where the vendor has it off until then, and wants it in the next film too. */
    @Test public void aChoiceInDolbyVisionCountsWhereItIsHeldThere() {
        for (String m : new String[] {"h0063", "g0111", "g0170"}) {
            on(m);
            List<String> back = ModelMenu.dbleInEveryFormat(code(m)) ? List.of("setDynamicBlackType 1") : List.of();
            FeatureId dble = has(FeatureId.PICTURE_DB_SWITCH) ? FeatureId.PICTURE_DB_SWITCH : FeatureId.PICTURE_DYNAMIC_BLACK;
            FakeVendor.answers("getDynamicBlackType", 0);
            goes(SAME, "on");
            content(DOLBY);
            goes(dble, "on");
            content(SDR);
            FakeVendor.answers("getDynamicBlackType", 0);
            assertWithMessage(m).that(anotherPicture()).containsExactlyElementsIn(back);
            goes(SAME, "off");
            content(DOLBY);
            FakeVendor.answers("getDynamicBlackType", 1);
            goes(SAME, "on");
            FakeVendor.answers("getDynamicBlackType", 0);
            assertWithMessage(m + ", switched on in the film").that(anotherPicture()).containsExactlyElementsIn(back);
        }
    }

    /** 3D for glasses has DBLE off, or the user has it as he likes: the option waits for its end in every format. */
    @Test public void nothingOfDbleIsSentIn3d() {
        for (int film : new int[] {SDR, HDR10, DOLBY, HDR10_PLUS, HLG}) {
            on("h0063");
            FakeVendor.answers("getDynamicBlackType", 1);
            goes(SAME, "on");
            content(film);
            FakeVendor.answers("getCurrent3DFormat", 2);
            FakeVendor.answers("getDynamicBlackType", 0);
            anotherPicture();
            assertWithMessage("type " + film).that(now("getDynamicBlackType")).isEqualTo(0);
            FakeVendor.answers("getCurrent3DFormat", 1);
            assertWithMessage("type " + film + ", at its end").that(anotherPicture()).contains("setDynamicBlackType 1");
        }
    }

    /** The vendor says several times that it has loaded a picture. Each word brought two checks of its own, and that of the light level writes every time. */
    @Test public void aBurstOfEventsIsCheckedTwice() {
        on("g0111");
        goes(SAME, "on");
        FakeVendor.asked();
        for (int i = 0; i < 5; i++) {
            AiScenes.checkHolds(5, "picturemode:9");
            pass(100);
        }
        pass(2_000);
        assertThat(sentOf("getUcdLevel")).hasSize(2);
        AiScenes.checkHolds(5, "picturemode:9");
        pass(1_000);
        AiScenes.checkHolds(0, "status:3");
        pass(2_000);
        assertWithMessage("the first check of the one, both of the other").that(sentOf("getUcdLevel")).hasSize(3);
    }

    /** At the vendor the rainbow reduction switches DBLE and the tone mapping switches the AI contrast. */
    @Test public void aSwitchDoesNotTakeAHeldValueWithIt() {
        for (boolean option : new boolean[] {false, true}) {
            on("g0111", Stock.X50_V1338);
            also("setRainbowReductionStatus", () -> FakeVendor.answers("getDynamicBlackType", now("getRainbowReductionStatus")));
            also("ToggleHDRDyToneMapping", () -> FakeVendor.answers("getAIContrastStatus", now("GetHDRDyToneMappingStatus")));
            if (option) goes(SAME, "on");
            sent();
            goes(FeatureId.PICTURE_ANTI_RBE, "on");
            assertThat(sent()).containsExactlyElementsIn(option ? List.of("setRainbowReductionStatus 1", "setDynamicBlackType 0") : List.of("setRainbowReductionStatus 1")).inOrder();
            content(HDR10);
            goes(FeatureId.PICTURE_HDR_MAPPING, "on");
            assertThat(sent()).containsExactlyElementsIn(option ? List.of("ToggleHDRDyToneMapping 0,1", "toggleAIContrast 0,0") : List.of("ToggleHDRDyToneMapping 0,1")).inOrder();
            goes(FeatureId.PICTURE_ANTI_RBE, "off");
            content(SDR);
            pictureMode(OFFICE);
            sent();
            goes(FeatureId.PICTURE_ANTI_RBE, "on");
            assertWithMessage("where the stock refuses DBLE").that(sentOf("setDynamicBlackType")).isEmpty();
        }
    }

    // ------------------------------------------------------------------ the start of a game
    /** The vendor drops the tone mapping with the switch of the game mode, and the stock has no word for that. */
    @Test public void theToneMappingOfTheUserOutlastsTheSwitchOfTheGameMode() {
        everyModelWith(FeatureId.PICTURE_HDR_MAPPING, m -> {
            input(HDMI_2);
            content(HDR10);
            FakeVendor.answers("GetHDRDyToneMappingStatus", 1);
            also("setGameModeState", () -> FakeVendor.answers("GetHDRDyToneMappingStatus", 0));
            goes(GAME, "on");
            assertWithMessage(m).that(sent()).containsExactly("setGameModeOption 1", "setGameModeType 0", "setGameModeState 0", "ToggleHDRDyToneMapping 0,1").inOrder();
            content(SDR);
            goes(GAME, "off");
            assertWithMessage(m + ", SDR has none").that(sentOf("ToggleHDRDyToneMapping")).isEmpty();
        });
    }

    // ------------------------------------------------------------------ the original frame in a game
    /** The game picture has a motion setting of its own: the switch of the game mode loads it, and the user's comes back with its end. */
    private final class Motion {
        private int[] mine = {0, 0}, games = {0, 0};
        private boolean running;

        Motion() {
            also("setGameModeState", () -> {
                boolean runs = gameRuns();
                int[] now = {now("getFDBoostStatus"), now("getMemcLevel")};
                if (runs == running) return;
                running = runs;
                if (runs) mine = now;
                else games = now;
                int[] next = runs ? games : mine;
                FakeVendor.answers("getFDBoostStatus", next[0]);
                FakeVendor.answers("getMemcLevel", next[1]);
            });
        }

    }

    /** The moment after the start of a game when the app sends its values again. */
    private List<String> lookAgain() {
        sent();
        HalThread.post("frame", g -> GameFrameRate.look(g.hdmi, g.picture, menu.implemented()));
        settle();
        return sent();
    }

    @Test public void theOriginalFrameFollowsTheUserIntoTheGame() {
        Object[][] units = {{"g0111", Stock.X50_V1338}, {"g0155", newest("g0155")}, {"h0062", Stock.TITAN_V1344}, {"h0063", Stock.TITAN_V1299}};
        for (Object[] u : units) {
            on((String) u[0], (Stock) u[1]);
            String what = u[0] + " " + u[1];
            input(HDMI_2);
            new Motion();
            goes(MOTION, "original");
            goes(GAME, "on");
            assertWithMessage(what + ", as the stock").that(lookAgain()).isEmpty();
            assertWithMessage(what).that(now("getFDBoostStatus")).isEqualTo(0);
            goes(GAME, "off");
            goes(GAME_FRAME, "on");
            goes(GAME, "on");
            assertWithMessage(what).that(lookAgain()).containsExactlyElementsIn(u[1] == Stock.TITAN_V1299 ? List.of("toggleFDBoost 0,1", "setOutputTiming 6")
                    : List.of("toggleFDBoost 0,1")).inOrder();
            assertWithMessage(what + ", it is so").that(lookAgain()).isEmpty();
            content(HDR10);
            FakeVendor.answers("getFDBoostStatus", 0);
            assertWithMessage(what + ", a picture that the user has never shown").that(lookAgain()).isEmpty();
            content(SDR);
            FakeVendor.answers("getFDBoostStatus", 1);
            goes(GAME, "off");
            assertWithMessage(what).that(lookAgain()).isEmpty();
            goes(MOTION, "medium");
            goes(GAME, "on");
            assertWithMessage(what + ", another choice is not carried in").that(lookAgain()).containsExactly("toggleFDBoost 0,0", "setMemcLevel 0,0").inOrder();
            goes(GAME, "off");
            assertWithMessage(what).that(shows(MOTION)).isEqualTo("medium");
        }
    }

    @Test public void theGamePictureGetsItsOwnMotionBackWithTheOption() {
        on("g0111");
        input(HDMI_2);
        new Motion();
        goes(MOTION, "original");
        goes(GAME_FRAME, "on");
        goes(GAME, "on");
        lookAgain();
        goes(GAME_FRAME, "off");
        assertThat(sent()).containsExactly("toggleFDBoost 0,0", "setMemcLevel 0,0").inOrder();
        assertThat(lookAgain()).isEmpty();
        goes(GAME, "off");
        assertThat(shows(MOTION)).isEqualTo("original");
        goes(GAME_FRAME, "on");
        goes(GAME, "on");
        FakeVendor.answersStruct("getOutputTimingInfo", 4, 3840, 2160, 6, 3840, 2160, 120);
        assertWithMessage("Ultra 120 Hz").that(lookAgain()).isEmpty();
        FakeVendor.answersStruct("getOutputTimingInfo", 6, 3840, 2160, 6, 3840, 2160, 60);
        input(APPS);
        assertWithMessage("not on HDMI").that(lookAgain()).isEmpty();
    }

    @Test public void theRowIsThatOfAnOriginalFrameAndAGameMode() {
        for (String m : MODELS) {
            on(m);
            boolean both = has(GAME) && ModelMenu.of(code(m)).originalFrame();
            assertWithMessage(m).that(has(GAME_FRAME)).isEqualTo(both);
            if (!both) refused(m, choose(GAME_FRAME, "on"), "unavailable");
        }
    }

    // ------------------------------------------------------------------ the original frame itself
    private static final int ULTRA_120 = 4;

    /** On 1.2.99 of the TITANs it is a timing of the panel too, which IMAX and VRR refuse. The frame stays, and the user hears why it may stutter. */
    @Test public void theOriginalFrameOfTheOldTitansIsATimingToo() {
        on("h0062", Stock.TITAN_V1299);
        done("", choose(MOTION, "original"), "toggleFDBoost 0,1", "setOutputTiming 6");
        String[] words = {MenuTokens.R_ORIGINAL_IMAX, MenuTokens.R_ORIGINAL_VIDEO};
        for (int imax = 0; imax < 2; imax++) {
            FakeVendor.answers("getFDBoostStatus", 0);
            FakeVendor.answers("getImaxType", imax);
            FakeVendor.answers("setOutputTiming", 0);
            Result r = choose(MOTION, "original");
            assertThat(r.note.res).isEqualTo(words[imax]);
            assertThat(r.note.toast).isTrue();
            done("the frame is there", r, "toggleFDBoost 0,1", "setOutputTiming 6");
        }
        FakeVendor.loses("setOutputTiming", true);
        assertThat(choose(MOTION, "original").note.res).isEqualTo(MenuTokens.R_ORIGINAL_VIDEO);
        sent();
        done("no other level has a timing", choose(MOTION, "high"), "toggleFDBoost 0,0", "setMemcLevel 0,3");
    }

    @Test public void everyOtherOriginalFrameIsOneCall() {
        Object[][] units = {{"g0111", Stock.X50_V1338}, {"g0100", newest("g0100")}, {"g0155", newest("g0155")}, {"h0061", Stock.TITAN_V1344}, {"h0062", Stock.X50_V1338}};
        for (Object[] u : units) {
            on((String) u[0], (Stock) u[1]);
            Result r = choose(MOTION, "original");
            assertWithMessage("" + u[0]).that(r.note).isNull();
            assertWithMessage("" + u[0]).that(r.after.get(MOTION)).isEqualTo("original");
            done("" + u[0], r, "toggleFDBoost 0,1");
            done("" + u[0], choose(MOTION, "low"), "toggleFDBoost 0,0", "setMemcLevel 0,1");
        }
    }

    @Test public void ultra120And3dRefuseTheOriginalFrame() {
        for (Stock s : new Stock[] {Stock.TITAN_V1299, Stock.TITAN_V1344}) {
            on("h0062", s);
            FakeVendor.answersStruct("getOutputTimingInfo", ULTRA_120, 3840, 2160, 6, 3840, 2160, 120);
            refused("120 Hz", choose(MOTION, "original"), MenuTokens.R_ORIGINAL_120);
            FakeVendor.loses("getOutputTimingInfo", true);
            FakeVendor.answers("getCurrent3DFormat", 3);
            refused("3D", choose(MOTION, "original"), MenuTokens.R_ORIGINAL_3D);
            FakeVendor.loses("getCurrent3DFormat", true);
            assertWithMessage("a lost read is no reason").that(choose(MOTION, "original").kind).isEqualTo(ResultKind.DONE);
        }
    }

    @Test public void aModelWithoutItIsNotTold() {
        for (String m : MODELS) {
            on(m);
            if (ModelMenu.of(code(m)).originalFrame()) continue;
            assertWithMessage(m).that(choose(MOTION, "original").kind).isEqualTo(ResultKind.REFUSED);
            assertWithMessage(m).that(sent()).isEmpty();
        }
    }
}

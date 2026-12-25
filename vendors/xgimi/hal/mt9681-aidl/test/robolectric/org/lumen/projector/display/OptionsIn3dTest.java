// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.picture.AiScenes;
import org.lumen.projector.picture.PictureHolds;

/**
 * What the user can have turned off while 3D for glasses runs: DBLE, the rainbow reduction and the original frame rate. All three are off
 * until somebody asks for them, borrow the setting only for the 3D, and give it back however the 3D ends.
 */
public final class OptionsIn3dTest extends Mt9681Evening {
    private static final FeatureId STEREO = FeatureId.PICTURE_3D, DBLE = FeatureId.PICTURE_DBLE_OFF_3D, RAINBOW = FeatureId.PICTURE_ANTI_RBE_OFF_3D,
            FRAME = FeatureId.PICTURE_NATIVE_FPS_OFF_3D;
    private static final String STARTS = "enable3D 2", ENDS = "enable3D 1", DBLE_OFF = "setDynamicBlackType 0", DBLE_ON = "setDynamicBlackType 1",
            RAINBOW_OFF = "setRainbowReductionStatus 0", RAINBOW_ON = "setRainbowReductionStatus 1", FRAME_ON = "toggleFDBoost 0,1";
    private static final String[] FRAME_OFF = {"toggleFDBoost 0,0", "setMemcLevel 0,0"};

    private static void isOn(String getter, int value) { FakeVendor.answers(getter, value); }

    private static int now(String getter) { return FakeVendor.answer(getter); }

    /** The rows of DBLE on this firmware: a page of its own, or one switch. */
    private FeatureId dbleRow() { return menu.implemented().contains(FeatureId.PICTURE_DB_SWITCH) ? FeatureId.PICTURE_DB_SWITCH : FeatureId.PICTURE_DYNAMIC_BLACK; }

    private void goes(FeatureId row, String value) {
        Result r = yes(row, value);
        assertWithMessage(row + " " + value + " " + r.reason).that(r.kind).isEqualTo(ResultKind.DONE);
    }

    private List<String> stereo(String mode) {
        sent();
        goes(STEREO, mode);
        return sent();
    }

    /** 3D ends without the user: the vendor drops it, or the watch sees that the video is over. */
    private static void ends(boolean byTheVendor) {
        if (byTheVendor) FakeVendor.answers("getCurrent3DFormat", 1);
        else FakeVendor.answers("isVideoPlaying", 0);
        pass(2 * StereoRun.WATCH_MS + StereoRun.SETTLE_MS);
        FakeVendor.answers("isVideoPlaying", 1);
    }

    // ------------------------------------------------------------------ DBLE
    @Test public void dbleGoesForTheGlassesAndComesBackWithItsLevel() {
        everyModelWith(DBLE, m -> {
            boolean level = menu.implemented().contains(FeatureId.PICTURE_DB_LEVEL);
            isOn("getDynamicBlackType", 1);
            isOn("getDynamicBlackLevel", 3);
            assertWithMessage(m).that(shows(DBLE)).isEqualTo("off");
            assertWithMessage(m + ", as the stock").that(stereo("sbs")).containsExactly(STARTS);
            assertWithMessage(m + ", as the stock").that(stereo("off")).containsExactly(ENDS);
            goes(DBLE, "on");
            assertWithMessage(m).that(shows(DBLE)).isEqualTo("on");
            assertWithMessage(m).that(stereo("sbs")).containsExactly(STARTS, DBLE_OFF).inOrder();
            read();
            pass(StereoRun.WATCH_MS);
            assertWithMessage(m + ", once for one 3D").that(sent()).isEmpty();
            isOn("getDynamicBlackLevel", 1);                                         // the vendor drops it with the switch
            if (level) assertWithMessage(m).that(stereo("off")).containsExactly(ENDS, DBLE_ON, "setDynamicBlackLevel 3").inOrder();
            else assertWithMessage(m).that(stereo("off")).containsExactly(ENDS, DBLE_ON).inOrder();
            assertWithMessage(m + ", nobody wears glasses").that(stereo("sbs_2d")).containsExactly("enable3DTo2D 2");
            stereo("off");
            assertWithMessage(m + ", nothing to give back").that(now("getDynamicBlackType")).isEqualTo(1);
        });
    }

    @Test public void dbleComesBackHoweverThe3dEnds() {
        on("g0111");
        isOn("getDynamicBlackType", 1);
        goes(DBLE, "on");
        for (boolean byTheVendor : new boolean[] {false, true}) {
            stereo("tb");
            assertThat(now("getDynamicBlackType")).isEqualTo(0);
            ends(byTheVendor);
            assertWithMessage("by the vendor: " + byTheVendor).that(now("getDynamicBlackType")).isEqualTo(1);
        }
    }

    /** The vendor keeps DBLE for each input, so it goes back where it was taken from. */
    @Test public void dbleComesBackOnlyOnItsOwnInput() {
        on("g0111");
        isOn("getDynamicBlackType", 1);
        goes(DBLE, "on");
        stereo("sbs");
        input(HDMI_2);
        ends(true);
        assertThat(sentOf("setDynamicBlackType")).isEmpty();
        input(APPS);
        AiScenes.checkHolds(0, "status:3");                                          // the signal stands
        pass(2_000);
        assertThat(sentOf("setDynamicBlackType")).containsExactly(DBLE_ON);
    }

    @Test public void whatTheUserChoosesIn3dStays() {
        on("g0111");
        isOn("getDynamicBlackType", 1);
        goes(DBLE, "on");
        stereo("sbs");
        goes(dbleRow(), "on");
        assertThat(stereo("off")).containsExactly(ENDS);
        assertThat(now("getDynamicBlackType")).isEqualTo(1);
        goes(DBLE, "off");
        stereo("sbs");
        assertThat(now("getDynamicBlackType")).isEqualTo(1);
        goes(DBLE, "on");
        assertWithMessage("the option counts at once").that(now("getDynamicBlackType")).isEqualTo(0);
        goes(DBLE, "off");
        assertWithMessage("and lasts for this 3D").that(now("getDynamicBlackType")).isEqualTo(0);
        stereo("off");
        assertThat(now("getDynamicBlackType")).isEqualTo(1);
    }

    @Test public void whereTheVendorRefusesDbleNothingIsSent() {
        on("g0111");
        isOn("getDynamicBlackType", 1);
        goes(DBLE, "on");
        pictureMode(OFFICE);
        assertThat(stereo("sbs")).containsExactly(STARTS);
        assertThat(stereo("off")).containsExactly(ENDS);
    }

    // ------------------------------------------------------------------ the rainbow reduction
    /** Its switch moves two others at the vendor: they stay as they are. */
    private void linked() {
        also("setRainbowReductionStatus", () -> {
            isOn("getDynamicBlackType", now("getRainbowReductionStatus"));
            isOn("getDlpLumensMode", 0);
        });
    }

    @Test public void theRainbowReductionGoesAloneAndComesBackInItsMode() {
        everyModelWith(RAINBOW, m -> {
            boolean mode = menu.implemented().contains(FeatureId.PICTURE_ANTI_RBE_MODE);
            boolean black = menu.implemented().contains(dbleRow());
            linked();
            isOn("getRainbowReductionStatus", 1);
            isOn("getRainbowReductionLevel", 1);
            isOn("getDynamicBlackType", 1);
            isOn("getDlpLumensMode", 16);
            assertWithMessage(m + ", as the stock").that(stereo("sbs")).containsExactly(STARTS);
            assertWithMessage(m + ", as the stock").that(stereo("off")).containsExactly(ENDS);
            goes(RAINBOW, "on");
            List<String> all = stereo("sbs");
            assertWithMessage(m).that(all.subList(0, 3)).containsExactly(STARTS, RAINBOW_OFF, "setDlpLumensMode 16").inOrder();
            assertWithMessage(m).that(all.contains(DBLE_ON)).isEqualTo(black);
            assertWithMessage(m).that(all).doesNotContain("setRainbowReductionLevel 0");
            isOn("getRainbowReductionLevel", 0);                                     // the vendor drops it with the switch
            all = stereo("off");
            assertWithMessage(m).that(all.subList(0, 3)).containsExactly(ENDS, RAINBOW_ON, "setDlpLumensMode 16").inOrder();
            assertWithMessage(m).that(all.contains("setRainbowReductionLevel 1")).isEqualTo(mode);
            assertWithMessage(m).that(now("getDlpLumensMode")).isEqualTo(16);
            if (black) assertWithMessage(m).that(now("getDynamicBlackType")).isEqualTo(1);
        });
    }

    /** One value for every input: it comes back wherever the 3D ended, also in an app that has started again since. */
    @Test public void theRainbowReductionComesBackEverywhereAndAfterARestart() {
        on("h0062");
        isOn("getRainbowReductionStatus", 1);
        goes(RAINBOW, "on");
        stereo("sbs");
        input(HDMI_2);
        ends(true);
        assertThat(now("getRainbowReductionStatus")).isEqualTo(1);
        input(APPS);
        stereo("sbs");
        assertThat(now("getRainbowReductionStatus")).isEqualTo(0);
        FakeVendor.answers("getCurrent3DFormat", 1);
        restart();
        AiScenes.checkHolds(0, "status:3");
        pass(2_000);
        assertThat(sentOf("setRainbowReductionStatus")).containsExactly(RAINBOW_ON);
        AiScenes.checkHolds(0, "status:3");
        pass(2_000);
        assertThat(sent()).isEmpty();
    }

    /** The app starts again and knows what it has stored. Nobody opens its menu. */
    private void restart() {
        java.util.Map<String, Integer> disk = new java.util.HashMap<>(kept);
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return disk.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                disk.put(key, value);
                return true;
            }
        });
    }

    @Test public void eachOfTheTwoGivesBackItsOwn() {
        on("g0111");
        linked();
        isOn("getRainbowReductionStatus", 1);
        isOn("getDynamicBlackType", 1);
        isOn("getDynamicBlackLevel", 3);
        goes(RAINBOW, "on");
        goes(DBLE, "on");
        stereo("sbs");
        assertThat(now("getDynamicBlackType")).isEqualTo(0);
        assertThat(now("getRainbowReductionStatus")).isEqualTo(0);
        stereo("off");
        pass(5_000);
        assertThat(now("getDynamicBlackType")).isEqualTo(1);
        assertThat(now("getDynamicBlackLevel")).isEqualTo(3);
        assertThat(now("getRainbowReductionStatus")).isEqualTo(1);
        stereo("sbs");
        goes(FeatureId.PICTURE_ANTI_RBE, "on");
        sent();
        goes(STEREO, "off");
        assertWithMessage("the user's own").that(sentOf("setRainbowReductionStatus")).isEmpty();
        pictureMode(OFFICE);
        stereo("sbs");
        assertWithMessage("the vendor's own link, which the stock refuses to the user here").that(sentOf("setDynamicBlackType")).isEmpty();
    }

    // ------------------------------------------------------------------ the original frame
    /** On the timing of the original frame the vendor starts no 3D at all. */
    private void frameStopsThe3d() {
        for (String call : new String[] {"enable3D", "enable3DTo2D"}) also(call, () -> { if (now("getFDBoostStatus") == 1) FakeVendor.answers("getCurrent3DFormat", 1); });
    }

    @Test public void theOriginalFrameGoesBeforeThe3dAndComesBackAfterIt() {
        Object[][] units = {{"g0111", Stock.X50_V1338}, {"g0155", newest("g0155")}, {"h0062", Stock.TITAN_V1344}, {"h0063", Stock.TITAN_V1299}};
        for (Object[] u : units) {
            on((String) u[0], (Stock) u[1]);
            frameStopsThe3d();
            boolean timing = u[1] == Stock.TITAN_V1299;                             // its original frame is a timing of its own
            isOn("getFDBoostStatus", 1);
            yes(STEREO, "sbs");
            assertWithMessage(u[0] + ", as the stock: no 3D").that(shows(STEREO)).isEqualTo("off");
            assertWithMessage("" + u[0]).that(sent()).containsExactly(STARTS);
            goes(FRAME, "on");
            assertWithMessage("" + u[0]).that(stereo("sbs")).containsExactly(FRAME_OFF[0], FRAME_OFF[1], STARTS).inOrder();
            assertWithMessage("" + u[0]).that(shows(STEREO)).isEqualTo("sbs");
            if (timing) assertWithMessage("" + u[0]).that(stereo("off")).containsExactly(ENDS, FRAME_ON, "setOutputTiming 6").inOrder();
            else assertWithMessage("" + u[0]).that(stereo("off")).containsExactly(ENDS, FRAME_ON).inOrder();
            assertWithMessage("" + u[0]).that(shows(FeatureId.PICTURE_MEMC)).isEqualTo("original");
            assertWithMessage(u[0] + ", 2D is a mode of the same timing").that(stereo("sbs_2d")).containsExactly(FRAME_OFF[0], FRAME_OFF[1], "enable3DTo2D 2").inOrder();
            ends(false);
            assertWithMessage("" + u[0]).that(now("getFDBoostStatus")).isEqualTo(1);
        }
    }

    @Test public void theOriginalFrameIsNotTakenInVain() {
        on("g0111");
        frameStopsThe3d();
        isOn("getFDBoostStatus", 1);
        goes(FRAME, "on");
        content(HDR10);
        refused("a reason of the stock", yes(STEREO, "sbs"), Mt9681Stereo.R_HDR);
        content(SDR);
        FakeVendor.answers(STARTS, 0);
        FakeVendor.stubborn("enable3D", true);
        assertThat(yes(STEREO, "sbs").kind).isEqualTo(ResultKind.FAILED);
        assertWithMessage("a 3D that did not start").that(sent()).containsExactly(FRAME_OFF[0], FRAME_OFF[1], STARTS, FRAME_ON).inOrder();
        FakeVendor.answers(STARTS, 1);
        FakeVendor.stubborn("enable3D", false);
        FakeVendor.stubborn("toggleFDBoost", true);
        assertThat(yes(STEREO, "sbs").kind).isEqualTo(ResultKind.FAILED);
        assertWithMessage("a frame that does not go").that(sentOf("enable3D")).isEmpty();
        FakeVendor.stubborn("toggleFDBoost", false);
        goes(FeatureId.PICTURE_MEMC, "low");
        assertWithMessage("there is no original frame").that(stereo("sbs")).containsExactly(STARTS);
        assertThat(stereo("off")).containsExactly(ENDS);
    }

    @Test public void anotherMotionSettingIn3dWins() {
        on("g0111");
        isOn("getFDBoostStatus", 1);
        goes(FRAME, "on");
        stereo("sbs");
        goes(FeatureId.PICTURE_MEMC, "medium");
        assertThat(stereo("off")).containsExactly(ENDS);
        assertThat(shows(FeatureId.PICTURE_MEMC)).isEqualTo("medium");
        goes(FeatureId.PICTURE_MEMC, "original");
        stereo("sbs");
        FakeVendor.answersStruct("getOutputTimingInfo", 4, 3840, 2160, 6, 3840, 2160, 120);
        assertWithMessage("Ultra 120 Hz has no original frame").that(stereo("off")).containsExactly(ENDS);
        FakeVendor.answersStruct("getOutputTimingInfo", 6, 3840, 2160, 6, 3840, 2160, 60);
        goes(FeatureId.PICTURE_MEMC, "original");
        stereo("sbs");
        FakeVendor.answers("getCurrent3DFormat", 1);
        restart();
        AiScenes.checkHolds(5, "picturemode:9");
        pass(2_000);
        assertWithMessage("after a restart").that(sent()).containsExactly(FRAME_ON);
    }

    // ------------------------------------------------------------------ who has them
    @Test public void aRowIsWhereBothOfItsSettingsAre() {
        for (String m : MODELS) {
            on(m);
            boolean stereo = menu.implemented().contains(STEREO);
            assertWithMessage(m).that(menu.implemented().contains(DBLE)).isEqualTo(stereo && menu.implemented().contains(dbleRow()));
            assertWithMessage(m).that(menu.implemented().contains(RAINBOW)).isEqualTo(stereo && menu.implemented().contains(FeatureId.PICTURE_ANTI_RBE));
            assertWithMessage(m).that(menu.implemented().contains(FRAME)).isEqualTo(stereo && ModelMenu.of(code(m)).originalFrame());
            for (FeatureId row : new FeatureId[] {DBLE, RAINBOW, FRAME}) if (!menu.implemented().contains(row)) refused(m + row, choose(row, "on"), "unavailable");
        }
    }

    /** Nothing may be borrowed that could not be given back. */
    @Test public void withoutAPlaceToKeepItAnOptionIsNotTaken() {
        on("g0111");
        PictureHolds.use(null);
        for (FeatureId row : new FeatureId[] {DBLE, RAINBOW, FRAME, FeatureId.PICTURE_KEEP_CONTRAST}) {
            assertThat(choose(row, "on").kind).isEqualTo(ResultKind.FAILED);
            assertThat(shows(row)).isEqualTo("off");
        }
        assertThat(sent()).isEmpty();
    }
}

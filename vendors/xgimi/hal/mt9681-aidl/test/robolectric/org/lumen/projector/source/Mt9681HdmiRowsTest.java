// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.MenuTokens;

/** What an MT9681 projector does for the HDMI input on its window: the mode of the port, its range, the aspect ratio and the game mode. */
public final class Mt9681HdmiRowsTest extends Mt9681Evening {
    private static final Map<FeatureId, String> ROWS = Map.of(FeatureId.HDMI_RANGE, "full", FeatureId.HDMI_EDID, "hdmi_1_4", FeatureId.GAME_MODE, "on",
            FeatureId.GAME_SPEED, "top_speed", FeatureId.GAME_ALLM, "signal");
    private static final int GAME_PICTURE = 4;

    private void onHdmi(String model) {
        on(model);
        input(HDMI_2);
    }

    @Test public void withoutHdmiNothingIsReadOrSent() {
        everyModelWith(FeatureId.HDMI_EDID, m -> {
            for (int elsewhere : new int[] {APPS, -1, 4, 34}) {
                input(elsewhere);
                MenuState now = read();
                for (FeatureId f : ROWS.keySet()) {
                    assertWithMessage(m + f).that(now.get(f)).isNull();
                    assertWithMessage("not there, which is no failed read").that(now.known(f)).isEqualTo(Known.ABSENT);
                    refused(m + f, yes(f, ROWS.get(f)), MenuTokens.R_HDMI_ONLY);
                }
                assertWithMessage(m).that(now.get(FeatureId.PICTURE_ASPECT)).isNull();
            }
        });
    }

    @Test public void theModeOfThePort() {
        for (int port = 1; port <= 3; port++) {
            on("g0111");
            input(port);
            assertThat(shows(FeatureId.HDMI_EDID)).isEqualTo("hdmi_2_0");
            done("it is so already", choose(FeatureId.HDMI_EDID, "hdmi_2_0"));
            done("", choose(FeatureId.HDMI_EDID, "hdmi_1_4"), "setEdidVersion 0");
            assertThat(shows(FeatureId.HDMI_EDID)).isEqualTo("hdmi_1_4");
            done("", choose(FeatureId.HDMI_EDID, "hdmi_2_0"), "setEdidVersion 1");
        }
        for (int other : new int[] {2, 3, -1}) {                                     // 2 is what an old version of Lumen wrote
            FakeVendor.answers("getEdidVersion", other);
            assertThat(shows(FeatureId.HDMI_EDID)).isEqualTo("hdmi_1_4");
            done("" + other, choose(FeatureId.HDMI_EDID, "hdmi_1_4"), "setEdidVersion 0");
        }
    }

    @Test public void theRangeOfTheSignal() {
        onHdmi("g0155");
        for (int i = 0; i < MenuTokens.RANGE_TOKENS.length; i++) {
            Result r = choose(FeatureId.HDMI_RANGE, MenuTokens.RANGE_TOKENS[i]);
            assertThat(r.after.get(FeatureId.HDMI_RANGE)).isEqualTo(MenuTokens.RANGE_TOKENS[i]);
            done("" + i, r, "setHdmiRange " + i);
        }
        assertThat(MenuTokens.RANGE_TOKENS).asList().containsExactly("auto", "full", "limited").inOrder();
        FakeVendor.answers("getHdmiRange", 3);
        assertThat(shows(FeatureId.HDMI_RANGE)).isEmpty();
    }

    @Test public void theAspectRatio() {
        everyModelWith(FeatureId.PICTURE_ASPECT, m -> {
            input(HDMI_2);
            Object[][] shapes = {{"r4_3", 0}, {"r16_9", 1}, {"original", 4}, {"auto", 2}};
            for (Object[] s : shapes) {
                Result r = choose(FeatureId.PICTURE_ASPECT, (String) s[0]);
                assertWithMessage(m).that(r.after.get(FeatureId.PICTURE_ASPECT)).isEqualTo(s[0]);
                done(m, r, "setAspectRatio " + s[1]);
                done(m + ", as it is", choose(FeatureId.PICTURE_ASPECT, (String) s[0]));
            }
            failed(m, choose(FeatureId.PICTURE_ASPECT, "r21_9"));
            pictureMode(AI);
            done(m + ", not on the page that AI closes", choose(FeatureId.PICTURE_ASPECT, "r4_3"), "setAspectRatio 0");
            pictureMode(GAME_PICTURE);
            refused(m, choose(FeatureId.PICTURE_ASPECT, "auto"), MenuTokens.R_GAME);
            pictureMode(SPORT);
            game(ON, 0);
            refused(m, choose(FeatureId.PICTURE_ASPECT, "auto"), MenuTokens.R_GAME);
            game(OFF, 0);
            input(APPS);
            assertWithMessage(m).that(choose(FeatureId.PICTURE_ASPECT, "auto").kind).isEqualTo(ResultKind.REFUSED);
            assertWithMessage(m).that(sent()).isEmpty();
            input(HDMI_2);
            FakeVendor.answers("getAspectRatio", 3);
            assertWithMessage(m).that(shows(FeatureId.PICTURE_ASPECT)).isEmpty();
        });
    }

    // ------------------------------------------------------------------ the game mode
    /** By hand it starts with the speed of the input, or the vendor would take that of the last one. */
    @Test public void theGameModeIsItsSpeedItsTypeAndItsState() {
        everyModelWith(FeatureId.GAME_MODE, m -> {
            input(HDMI_2);
            done(m, choose(FeatureId.GAME_MODE, "auto"), "setGameModeType 1");
            assertWithMessage(m).that(shows(FeatureId.GAME_MODE)).isEqualTo("auto");
            done(m, choose(FeatureId.GAME_MODE, "on"), "setGameModeOption 1", "setGameModeType 0", "setGameModeState 0");
            assertWithMessage(m).that(shows(FeatureId.GAME_MODE)).isEqualTo("on");
            done(m, choose(FeatureId.GAME_MODE, "off"), "setGameModeType 0", "setGameModeState 1");
        });
    }

    @Test public void theSignalOfTheDeviceCountsOnlyInAuto() {
        onHdmi("g0111");
        game(ON, 0);
        assertThat(shows(FeatureId.GAME_ALLM)).isNull();
        refused("", choose(FeatureId.GAME_ALLM, "signal"), "unavailable");
        game(OFF, 1);
        done("", choose(FeatureId.GAME_ALLM, "signal"), "setAllmEnable 1");
        done("", choose(FeatureId.GAME_ALLM, "device"), "setAllmEnable 0");
    }

    /** Top speed needs the full frame: the corners go before the speed, after a question. */
    @Test public void topSpeedTakesTheKeystoneBackFirst() {
        everyModelWith(FeatureId.GAME_SPEED, m -> {
            input(HDMI_2);
            game(OFF, 1);
            refused(m + ", only while the game mode is on by hand", yes(FeatureId.GAME_SPEED, "top_speed"), "unavailable");
            game(ON, 0);
            Result r = choose(FeatureId.GAME_SPEED, "top_speed");
            assertWithMessage(m).that(r.kind).isEqualTo(ResultKind.ASK);
            assertWithMessage(m).that(r.confirm.message).isEqualTo("speed_top_confirm");
            assertWithMessage(m).that(r.confirm.okFirst).isFalse();
            assertWithMessage(m).that(sent()).isEmpty();
            r = yes(FeatureId.GAME_SPEED, "top_speed");
            List<String> all = sent();
            if (ModelMenu.refusesCall(code(m), "correctKeystoneReset")) assertWithMessage(m).that(all).containsExactly("setGameModeOption 2");
            else assertWithMessage(m).that(all).containsExactly("correctKeystoneReset 0", "setGameModeOption 2").inOrder();
            assertWithMessage(m).that(r.after.get(FeatureId.GAME_SPEED)).isEqualTo("top_speed");
            done(m, choose(FeatureId.GAME_SPEED, "basic"), "setGameModeOption 1");
        });
    }

    /** The picture must not lie: these moves would undo the full frame of top speed. */
    @Test public void atTopSpeedNothingMovesThePicture() {
        onHdmi("g0111");
        game(ON, 0);
        yes(FeatureId.GAME_SPEED, "top_speed");
        MenuState now = read();
        sent();
        Map<FeatureId, String> words = Map.of(FeatureId.KEYSTONE_AK_NOW, "game_fast_ak", FeatureId.KEYSTONE_MANUAL, "game_fast_keystone", FeatureId.ZOOM, "game_fast_zoom",
                FeatureId.KEYSTONE_ROTATION, "game_fast_rotation");
        words.forEach((f, word) -> assertWithMessage(f.id).that(menu.blocked(f, null, now).res).isEqualTo(word));
        Result r = run(FeatureId.KEYSTONE_AK_NOW);
        assertThat(r.reason).isEqualTo("game_fast_ak");
        assertThat(sent()).isEmpty();
    }
}

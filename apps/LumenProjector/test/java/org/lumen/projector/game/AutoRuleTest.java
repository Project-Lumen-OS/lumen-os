// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.projector.game.AutoRule.Why;

/** What the stock player does with the game mode of an input on Auto: when it starts, when it ends, and what it reads for that. */
public final class AutoRuleTest {
    private static final AutoRule.Start START = (h, option) -> h.gameOptionSet(option) & h.gameStateSet(true);
    private final GameVendor vendor = new GameVendor(new GameVendor.Lane());

    AutoRuleTest() {
        vendor.auto = true;
        vendor.runs = false;
        vendor.has.put("switch", 1);
    }

    private List<String> asked(Why why, Boolean console) throws Exception {
        AutoRule.Answer a = AutoRule.check(vendor, why, 1, console, START);
        assertWithMessage(a.line).that(a.on != null).isEqualTo(vendor.calls.toString().contains("game="));
        return vendor.calls();
    }

    private boolean sends(Why why, Boolean console) throws Exception { return asked(why, console).stream().anyMatch(c -> c.startsWith("game=")); }

    /** HDR10 on Auto, and the console asks for the low latency. */
    @Test
    void aSourceThatAsksForTheGameModeGetsIt() throws Exception {
        vendor.has.put("speed", 1);
        assertWithMessage("the speed that is there is sent again, the type stays").that(asked(Why.ALLM_ON, false))
                .containsExactly("speed?", "game?", "switch?", "speed=1", "game=on").inOrder();
        assertWithMessage("it runs already").that(sends(Why.ALLM_ON, false)).isFalse();
        vendor.has.put("allm", 0);
        assertThat(asked(Why.ALLM_OFF, true)).containsExactly("speed?", "game?", "switch?", "allm?", "game=off").inOrder();
        assertThat(vendor.auto).isTrue();
    }

    @Test
    void withTheSwitchOnTheSourceDecides() throws Exception {
        assertWithMessage("a console that asks for nothing").that(sends(Why.SWITCH_ON, true)).isFalse();
        vendor.has.put("allm", 1);
        assertWithMessage("the event told of the switch").that(asked(Why.SWITCH_ON, null)).containsExactly("speed?", "game?", "allm?", "speed=0", "game=on").inOrder();
        assertWithMessage("no console, but it asks").that(sends(Why.SHOWN, false)).isFalse();
        vendor.has.put("allm", 0);
        assertWithMessage("a console that sends no ALLM: stock looks at ALLM alone").that(sends(Why.SHOWN, true)).isTrue();
        assertThat(vendor.runs).isFalse();
    }

    @Test
    void withTheSwitchOffTheDeviceDecides() throws Exception {
        vendor.has.put("switch", 0);
        assertThat(sends(Why.ALLM_ON, false)).isFalse();
        assertThat(sends(Why.ALLM_OFF, false)).isFalse();
        assertWithMessage("nobody knows what is there").that(sends(Why.SWITCH_OFF, null)).isFalse();
        assertWithMessage("the event told of the switch").that(asked(Why.SWITCH_OFF, true)).containsExactly("speed?", "game?", "speed=0", "game=on").inOrder();
        vendor.has.put("allm", 1);
        assertWithMessage("a console").that(asked(Why.SHOWN, true)).containsExactly("speed?", "game?", "switch?").inOrder();
        assertWithMessage("an unread list ends nothing").that(sends(Why.GAME_CHANGED, null)).isFalse();
        assertThat(sends(Why.GAME_CHANGED, false)).isTrue();
        assertThat(vendor.runs).isFalse();
    }

    @Test
    void offAndOnAreTheUsers() throws Exception {
        vendor.auto = false;
        for (boolean runs : new boolean[] {false, true}) {
            vendor.runs = runs;
            for (Why w : Why.values()) for (Boolean console : new Boolean[] {true, false, null}) assertWithMessage(w + " " + runs).that(asked(w, console)).containsExactly("speed?", "game?");
        }
    }

    @Test
    void answersThatDoNotFitChangeNothing() throws Exception {
        vendor.runs = true;
        vendor.has.put("speed", -1);
        assertWithMessage("no speed: nothing more is read").that(asked(Why.SHOWN, false)).containsExactly("speed?");
        vendor.has.put("speed", 0);
        vendor.otherSpeed = 3;
        assertWithMessage("two answers of two moments").that(asked(Why.SHOWN, false)).containsExactly("speed?", "game?");
    }

    @Test
    void whoMayNotStartReadsNoMore() throws Exception {
        AutoRule.Answer a = AutoRule.check(vendor, Why.ALLM_OFF, 1, true, null);
        assertThat(a.on).isNull();
        assertThat(vendor.calls()).containsExactly("speed?", "game?");
    }

    @Test
    void theEventsOfTheVendor() {
        assertThat(AutoRule.why(19, "status:1")).isEqualTo(Why.ALLM_ON);
        assertThat(AutoRule.why(19, "status:0")).isEqualTo(Why.ALLM_OFF);
        assertThat(AutoRule.why(20, "sw:1")).isEqualTo(Why.SWITCH_ON);
        assertThat(AutoRule.why(20, "sw:0")).isEqualTo(Why.SWITCH_OFF);
        assertThat(AutoRule.why(16, "1,0,0")).isEqualTo(Why.GAME_CHANGED);
        for (String none : new String[] {null, "x"}) assertThat(AutoRule.why(19, none)).isNull();
        assertWithMessage("a picture mode").that(AutoRule.why(5, "picturemode:2")).isNull();
    }

    @Test
    void whenTheVendorMayHavePutItsOwnPictureOn() {
        assertThat(AutoRule.restyles(16, "1,0,0")).isTrue();
        assertThat(AutoRule.restyles(13, "Hdrtype:1")).isTrue();
        assertThat(AutoRule.restyles(0, "status:3")).isTrue();
        assertThat(AutoRule.restyles(0, "status:1")).isFalse();
        assertWithMessage("the echo of a style").that(AutoRule.restyles(5, "picturemode:4")).isFalse();
    }

    private String line(Why why, Boolean console) throws Exception { return AutoRule.check(vendor, why, 1, console, START).line; }

    /** A report of a user is read by these lines. */
    @Test
    void theLineTellsWhoDecided() throws Exception {
        assertThat(line(Why.ALLM_ON, false)).isEqualTo("started as stock -> true: not running, type Auto, option 0, by ALLM: on");
        assertThat(line(Why.ALLM_OFF, false)).isEqualTo("ended as stock -> true: running, type Auto, option 0, by ALLM: off");
        vendor.has.put("switch", 0);
        assertThat(line(Why.SHOWN, null)).isEqualTo("kept: not running, type Auto, option 0, by the device: not known");
        assertThat(line(Why.SHOWN, false)).isEqualTo("kept: not running, type Auto, option 0, by the device: no console");
        vendor.runs = true;
        assertThat(line(Why.SHOWN, true)).isEqualTo("kept: running, type Auto, option 0, by the device: a console");
        vendor.auto = false;
        vendor.has.put("speed", 2);
        assertThat(GameState.of(vendor.gameProp()).toString()).isEqualTo("running, type Manual, option 2");
    }

    /** What a family does not tell is not known, and what it does not say it does not do. */
    @Test
    void aFamilyThatLeavesACallOut() throws Exception {
        GameHal bare = new NoGameHal() { };
        assertThat(bare.refusesAuto()).isFalse();
        assertThat(bare.stereo()).isFalse();
        assertThat(bare.ultra120()).isNull();
        assertThat(bare.fullFrame()).isNull();
    }
}

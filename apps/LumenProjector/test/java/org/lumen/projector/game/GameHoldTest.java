// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * What Lumen sends a gmpf projector for a console on an HDMI input, and what it gives back: evenings with a console, a player, two
 * inputs and a process that dies, as the vendor sees them.
 */
public final class GameHoldTest extends HoldEvening {
    // ================================================================== a console

    @Test
    void aConsoleOnAutoGetsTheGameModeAndKeepsItWhileItIsThere() {
        behind.put(1, PS5);
        assertWithMessage("its name and its picture settle first").that(shown(1, 1_400)).isEmpty();
        assertWithMessage("the type stays Auto, the speed is there already").that(after(3_000)).containsExactly("game=on");
        assertThat(told).containsExactly("PlayStation 5");
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 1, 1, 0});
        assertThat(after(20 * MINUTE)).isEmpty();
        assertThat(hold.leads()).isTrue();
    }

    /** Every start makes the console connect again: an input that comes back with its console is sent nothing. */
    @Test
    void theHomeScreenInBetweenCostsNoNewConnection() {
        behind.put(1, PS5);
        shown(1, 5_000);
        assertThat(shown(0, MINUTE)).isEmpty();
        assertThat(shown(1, 30_000)).isEmpty();
        assertWithMessage("told once in half an hour").that(told).hasSize(1);
        shown(0, 40 * MINUTE);
        assertThat(shown(1, 30_000)).isEmpty();
        assertThat(told).hasSize(2);
    }

    /** With the type Auto the vendor reads Auto and not On, which once counted as a change by the user. */
    @Test
    void aGameAt120HzGetsTopSpeedLater() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(vendor.runs).isTrue();
        vendor.rate = 11_988;
        assertWithMessage("the speed as from the menus, with the keystone").that(event(SIGNAL, "status:3", 20_000))
                .containsExactly("speed=2", "game=on", "keystone reset").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 1, 2, 0});
        assertThat(after(10 * MINUTE)).isEmpty();
        assertWithMessage("a menu at 60 Hz takes nothing back").that(event(SIGNAL, "status:3", 0)).isEmpty();
        vendor.rate = 6_000;
        assertThat(after(MINUTE)).isEmpty();
    }

    @Test
    void aSourceAt120HzStartsAtTopSpeed() {
        vendor.rate = 11_988;
        assertWithMessage("no name, no ALLM: 100 Hz and more is a game").that(shown(1, 5_000)).containsExactly("speed=2", "game=on", "keystone reset").inOrder();
        assertThat(told).containsExactly("null 120 top");
        vendor.rate = 6_000;
        assertWithMessage("its menu runs at 60 Hz").that(event(SIGNAL, "status:3", 5 * MINUTE)).isEmpty();
    }

    @Test
    void aKeystoneIsNotTakenAway() {
        behind.put(1, PS5);
        vendor.rate = 11_988;
        disk.fullFrame = false;
        assertThat(shown(1, MINUTE)).containsExactly("game=on");
        disk.fullFrame = true;
        vendor.fullFrame = false;
        assertThat(after(10 * MINUTE)).isEmpty();
        vendor.fullFrame = true;
        assertWithMessage("asked again after a while").that(after(10 * MINUTE)).containsExactly("speed=2", "game=on", "keystone reset").inOrder();
    }

    @Test
    void theHighFrameRateForConsolesIsAnOption() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        behind.put(1, PS5);
        assertThat(shown(1, MINUTE)).containsExactly("speed=1", "game=on").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 0, 1, 0});
        disk.fast = false;
        assertWithMessage("nothing under a running game").that(after(MINUTE)).isEmpty();
        shown(0, MINUTE);
        assertWithMessage("off again at the next time").that(shown(1, MINUTE)).containsExactly("speed=0", "game=on").inOrder();
    }

    @Test
    void aMakersNumberAloneWaitsForAName() {
        behind.put(1, GamePeer.console(null, "PlayStation", "sony", "a device of Sony"));
        assertThat(shown(1, 2_900)).isEmpty();
        behind.put(1, PLAYER);
        assertWithMessage("it was a player").that(after(MINUTE)).isEmpty();
    }

    @Test
    void nothingGoesOutWhileTheLinkIsInTraining() {
        behind.put(1, PS5);
        vendor.ready = false;
        assertThat(shown(1, MINUTE)).isEmpty();
        vendor.ready = true;
        assertThat(event(SIGNAL, "status:3", 5_000)).containsExactly("game=on");
    }

    @Test
    void nothingGoesOutBeforeTheFirstSetup() {
        setUp = false;
        behind.put(1, PS5);
        assertThat(shown(1, MINUTE)).isEmpty();
        setUp = true;
        assertThat(after(MINUTE)).containsExactly("game=on");
    }

    // ================================================================== ALLM

    @Test
    void theVendorsEventStartsItAtOnce() {
        assertThat(shown(1, 5 * MINUTE)).isEmpty();
        vendor.has.put("allm", 1);
        assertWithMessage("once it took up to 26 s").that(event(ALLM, "status:1", 500)).containsExactly("game=on");
        assertThat(told).containsExactly("null ALLM");
        vendor.has.put("allm", 0);
        assertThat(event(ALLM, "status:0", 7_000)).isEmpty();
        assertThat(after(10_000)).containsExactly("game=off");
        vendor.has.put("allm", 1);
        assertWithMessage("the next game").that(event(ALLM, "status:1", 500)).containsExactly("game=on");
    }

    @Test
    void aLookFindsItWithoutAnEvent() {
        vendor.has.put("allm", 1);
        assertWithMessage("it has to hold for two seconds then").that(shown(1, 3_000)).isEmpty();
        assertThat(after(3_000)).containsExactly("game=on");
    }

    /** The vendor writes another EDID with the game mode: the source goes away for some seconds, and its CEC device with it. */
    @Test
    void theNewConnectionAfterOurOwnWriteEndsNothing() {
        behind.put(1, PS5);
        vendor.has.put("allm", 1);
        assertThat(shown(1, 5_000)).containsExactly("game=on");
        behind.put(1, PLAYER);
        vendor.ready = false;
        hold.devicesChanged();
        assertThat(event(SIGNAL, "status:1", 4_000)).isEmpty();
        vendor.ready = true;
        assertThat(event(SIGNAL, "status:3", 5_000)).isEmpty();
        behind.put(1, PS5);
        hold.devicesChanged();
        assertThat(after(5 * MINUTE)).isEmpty();
        assertThat(vendor.runs).isTrue();
        vendor.has.put("allm", 0);
        event(ALLM, "status:0", 0);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertWithMessage("the picture is up again, so what is there now is judged").that(after(MINUTE)).containsExactly("game=off");
    }

    // ================================================================== the user's own choice

    @Test
    void offStaysOff() {
        input(1, GameState.OFF, GameState.BASIC_HFR);
        behind.put(1, PS5);
        vendor.has.put("allm", 1);
        vendor.rate = 11_988;
        assertThat(shown(1, 5 * MINUTE)).isEmpty();
        assertThat(event(ALLM, "status:1", MINUTE)).isEmpty();
        shown(0, MINUTE);
        assertWithMessage("the next evening too").that(shown(1, 5 * MINUTE)).isEmpty();
        assertThat(told).isEmpty();
        vendor.auto = true;
        hold.chosen(GameState.AUTO);
        assertWithMessage("Auto chosen: the console is there").that(after(5_000)).contains("game=on");
    }

    @Test
    void offChosenInAGameEndsItForGood() {
        behind.put(1, PS5);
        vendor.rate = 11_988;
        shown(1, MINUTE);
        vendor.auto = vendor.runs = false;                                  // the row Game mode: Off
        hold.chosen(GameState.OFF);
        assertWithMessage("the speed that Lumen set goes, the game mode is the user's").that(after(MINUTE)).containsExactly("speed=1");
        assertThat(disk.kept).isEmpty();
        assertThat(after(5 * MINUTE)).isEmpty();
        shown(0, MINUTE);
        assertThat(shown(1, 5 * MINUTE)).isEmpty();
    }

    @Test
    void onStaysOnAfterTheConsole() {
        input(1, GameState.ON, GameState.BASIC_HFR);
        behind.put(1, PS5);
        vendor.rate = 11_988;
        assertThat(shown(1, MINUTE)).containsExactly("speed=2", "type=manual", "game=on", "keystone reset").inOrder();
        vendor.rate = 6_000;
        behind.put(1, PLAYER);
        shown(0, MINUTE);
        assertThat(shown(1, MINUTE)).containsExactly("speed=1");
        assertThat(vendor.runs).isTrue();
    }

    @Test
    void aMarkedInputGetsItOverOffAndGivesItBack() {
        input(1, GameState.OFF, GameState.BASIC_HFR);
        disk.marked.add(1);
        disk.consoles = false;
        assertThat(shown(1, MINUTE)).containsExactly("type=manual", "game=on").inOrder();
        assertThat(disk.kept.get(1)[0]).isEqualTo(GameState.OFF);
        behind.put(1, PS5);
        disk.consoles = true;
        disk.marked.clear();
        hold.settings();
        assertWithMessage("without the mark the user's Off leads, whatever stands there").that(after(MINUTE)).containsExactly("type=manual", "game=off").inOrder();
        assertThat(after(5 * MINUTE)).isEmpty();
    }

    @Test
    void offOnAMarkedInputHoldsForThisTime() {
        disk.marked.add(1);
        shown(1, MINUTE);
        vendor.auto = vendor.runs = false;
        hold.chosen(GameState.OFF);
        assertThat(after(10 * MINUTE)).isEmpty();
        shown(0, MINUTE);
        assertThat(shown(1, MINUTE)).containsExactly("type=manual", "game=on").inOrder();
    }

    @Test
    void whatTheUserChoseInAGameIsWhatComesBack() {
        input(1, GameState.AUTO, GameState.BASIC_HFR);
        behind.put(1, PS5);
        shown(1, MINUTE);
        vendor.auto = false;                                                // the row Game mode: On
        hold.chosen(GameState.ON);
        assertThat(after(MINUTE)).isEmpty();
        assertWithMessage("on the disk too").that(disk.kept.get(1)[0]).isEqualTo(GameState.ON);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertWithMessage("On is not ended").that(after(MINUTE)).isEmpty();
        assertThat(vendor.runs).isTrue();
        assertThat(disk.kept).isEmpty();
    }

    @Test
    void aSpeedThatTheUserSetStays() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        behind.put(1, PS5);
        shown(1, MINUTE);
        vendor.gameOptionSet(GameState.TOP);
        assertThat(vendor.gameOption()).isEqualTo(GameState.TOP);
        vendor.calls();
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertThat(after(MINUTE)).containsExactly("game=off");
        assertThat(vendor.has.get("speed")).isEqualTo(GameState.TOP);
    }

    @Test
    void theSwitchTurnedOffEndsItAtOnce() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        disk.consoles = false;
        hold.settings();
        assertThat(after(1_000)).containsExactly("game=off");
        assertThat(after(5 * MINUTE)).isEmpty();
        shown(0, MINUTE);
        assertThat(shown(1, 5 * MINUTE)).isEmpty();
    }

    // ================================================================== the console goes

    @Test
    void anotherDeviceOnTheInputEndsIt() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        behind.put(1, PS5);
        shown(1, MINUTE);
        shown(0, MINUTE);
        behind.put(1, PLAYER);
        assertThat(shown(1, 8_000)).isEmpty();
        assertThat(after(8_000)).containsExactly("game=off", "speed=0").inOrder();
        assertThat(disk.kept).isEmpty();
        assertThat(hold.leads()).isFalse();
    }

    @Test
    void aLinkThatFlapsDoesNotGoOnForEver() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertThat(after(30_000)).containsExactly("game=off");
        behind.put(1, PS5);
        hold.devicesChanged();
        assertThat(after(MINUTE)).isEmpty();
        assertThat(after(2 * MINUTE)).containsExactly("game=on");
    }

    /** A console that sleeps has no picture: there is nothing to judge, and nobody to see it. */
    @Test
    void withoutAPictureNothingEnds() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        behind.put(1, PLAYER);
        vendor.ready = false;
        hold.devicesChanged();
        assertThat(event(SIGNAL, "status:1", 30 * MINUTE)).isEmpty();
        behind.put(1, PS5);
        vendor.ready = true;
        hold.devicesChanged();
        assertWithMessage("it wakes up").that(event(SIGNAL, "status:3", MINUTE)).isEmpty();
        assertThat(vendor.runs).isTrue();
    }

    @Test
    void whatTheVendorDoesNotTakeBackIsLeftAfterThreeTries() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        vendor.yes = false;
        behind.put(1, PLAYER);
        hold.devicesChanged();
        vendor.stays = true;
        assertThat(after(5 * MINUTE)).containsExactly("game=off", "game=off", "game=off");
        assertThat(disk.kept).isEmpty();
    }

    // ================================================================== two inputs

    @Test
    void eachInputHasItsOwn() {
        input(2, GameState.OFF, GameState.TOP);
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(shown(2, 5 * MINUTE)).isEmpty();
        assertWithMessage("a late answer for HDMI 1 is not about HDMI 2").that(disk.kept.keySet()).containsExactly(1);
        behind.put(1, PLAYER);
        assertThat(shown(1, MINUTE)).containsExactly("game=off");
    }

    @Test
    void anInputThatLeavesInTheMiddleIsSentNothing() {
        behind.put(1, PS5);
        shown(1, 1_499);
        vendor.shows(2);                                                    // the vendor is faster than the news of it
        assertThat(after(10_000)).isEmpty();
        assertThat(disk.kept).isEmpty();
        hold.shown(2);
        assertThat(after(MINUTE)).isEmpty();
    }

    // ================================================================== a process that dies, a vendor that says no

    @Test
    void aProcessThatDiesBetweenTheDiskAndTheVendorLosesNothing() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        disk.kept.put(1, new int[] {GameState.AUTO, 0, 1, 0});              // on the disk, but nothing went out
        behind.put(1, PS5);
        assertThat(shown(1, MINUTE)).containsExactly("speed=1", "game=on").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 0, 1, 0});
    }

    @Test
    void aProcessThatDiesBetweenTwoCallsKnowsTheOldSpeed() {
        input(1, GameState.AUTO, GameState.BASIC_HFR);                      // the speed went out, the game mode did not
        disk.fast = true;
        disk.kept.put(1, new int[] {GameState.AUTO, 0, 1, 0});
        behind.put(1, PS5);
        assertThat(shown(1, MINUTE)).containsExactly("game=on");
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertThat(after(MINUTE)).containsExactly("game=off", "speed=0").inOrder();
    }

    @Test
    void anUpdateInTheMiddleOfAGameGoesOn() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        hold = process();
        assertWithMessage("the same settings, no new connection").that(shown(1, MINUTE)).isEmpty();
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertThat(after(MINUTE)).containsExactly("game=off");
    }

    @Test
    void theHalThatGoesAwayInTheMiddle() {
        behind.put(1, PS5);
        shown(1, 1_000);
        lane.away = true;
        assertThat(after(MINUTE)).isEmpty();
        lane.away = false;
        hold.shown(1);                                                      // the input window decides again after the connect
        assertThat(after(5_000)).containsExactly("game=on");
    }

    @Test
    void aFullDiskSendsNothing() {
        disk.full = true;
        behind.put(1, PS5);
        assertThat(shown(1, 10 * MINUTE)).isEmpty();
        assertThat(told).containsExactly("refused");
    }

    @Test
    void in3DItIsTriedThreeTimesAndToldOnce() {
        vendor.stereo = true;
        behind.put(1, PS5);
        assertThat(shown(1, 10 * MINUTE)).isEmpty();
        assertThat(event(SIGNAL, "status:3", 10 * MINUTE)).isEmpty();
        assertThat(told).containsExactly("refused");
        vendor.stereo = false;
        shown(0, MINUTE);
        assertThat(shown(1, MINUTE)).containsExactly("game=on");
    }

    @Test
    void aVendorThatDoesNotTellTheGameModeIsSentNothing() {
        vendor.silent.add("game");
        behind.put(1, PS5);
        assertThat(shown(1, 10 * MINUTE)).isEmpty();
        assertThat(told).containsExactly("refused");
        assertThat(disk.kept).isEmpty();
    }

    @Test
    void topSpeedRunsOnlyWithTheKeystoneReset() {
        vendor.silent.add("keystone");
        vendor.rate = 11_988;
        assertThat(shown(1, 5_000)).containsExactly("speed=2", "game=on", "keystone reset", "speed=1").inOrder();
        assertThat(disk.kept.get(1)[2]).isEqualTo(GameState.BASIC_HFR);
    }

    // ================================================================== Ultra 120 Hz

    @Test
    void ultra120ComesBackAfterTheGame() {
        vendor.has.put("ultra", 1);
        vendor.gameEndsUltra = true;
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(vendor.has.get("ultra")).isEqualTo(0);
        assertWithMessage("not between two inputs").that(shown(2, MINUTE)).isEmpty();
        assertThat(shown(0, 3_900)).isEmpty();
        assertThat(after(200)).containsExactly("ultra=1");
        assertThat(after(MINUTE)).isEmpty();
        assertThat(disk.owed).isFalse();
    }

    /** The power may go right after the start: what it takes away is written down before, and nothing is owed for one that did not go out. */
    @Test
    void ultra120IsOwedBeforeTheGameStarts() {
        vendor.has.put("ultra", 1);
        vendor.gameEndsUltra = true;
        int[] off = {0};
        vendor.written = () -> {
            if (vendor.has.get("ultra") != 0) return;
            off[0]++;
            assertThat(disk.owed).isTrue();
        };
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(off[0]).isAtLeast(1);
        vendor.written = () -> { };
        shown(0, MINUTE);
        assertThat(disk.owed).isFalse();
        vendor.refuses.add("game");
        input(2, GameState.AUTO, GameState.BASIC_HFR);
        behind.put(2, PS5);
        assertThat(shown(2, MINUTE)).contains("game=on");
        assertWithMessage("the vendor said no to the start").that(disk.owed).isFalse();
    }

    /** The start would take it from the user, and after a power cut nobody would give it back. */
    @Test
    void withoutUltra120OnTheDiskNoGameModeStarts() {
        vendor.has.put("ultra", 1);
        vendor.gameEndsUltra = true;
        disk.ultraFull = true;
        behind.put(1, PS5);
        assertThat(shown(1, 10 * MINUTE)).isEmpty();
        assertThat(told).containsExactly("refused");
        assertThat(disk.kept).isEmpty();
        assertThat(vendor.has.get("ultra")).isEqualTo(1);
    }

    @Test
    void ultra120ThatTheVendorDoesNotTakeBackStaysOwed() {
        disk.owed = true;
        vendor.has.put("ultra", 0);
        vendor.refuses.add("ultra");
        vendor.deaf.add("ultra");
        assertThat(shown(0, MINUTE)).containsExactly("ultra=1");
        assertThat(disk.owed).isTrue();
        vendor.refuses.clear();
        vendor.deaf.clear();
        shown(1, MINUTE);
        assertThat(shown(0, MINUTE)).containsExactly("ultra=1");
        assertThat(disk.owed).isFalse();
    }

    @Test
    void ultra120ThatWasOffStaysOff() {
        vendor.gameEndsUltra = true;
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(shown(0, MINUTE)).isEmpty();
        vendor.has.put("ultra", 1);
        shown(1, MINUTE);
        assertWithMessage("no start, so nothing is owed").that(disk.owed).isFalse();
    }

    @Test
    void ultra120ThatTheUserSwitchedOnAgainIsLeftAlone() {
        disk.owed = true;
        vendor.has.put("ultra", 1);
        assertThat(shown(0, MINUTE)).isEmpty();
        assertThat(disk.owed).isFalse();
        disk.owed = true;
        vendor.silent.add("ultra");
        assertWithMessage("not known: asked after the next input").that(shown(0, MINUTE)).isEmpty();
        assertThat(disk.owed).isTrue();
    }

    // ================================================================== the vendor is left in peace

    @Test
    void anInputWithAConsoleIsNotAskedForEver() {
        disk.top = false;                                                   // nothing to wait for any more
        behind.put(1, PS5);
        shown(1, MINUTE);
        vendor.calls();
        lane.run(10 * MINUTE);
        assertThat(vendor.calls()).isEmpty();
    }

    @Test
    void withTheScreenOffNothingIsAsked() {
        shown(1, MINUTE);
        hold.screen(false);
        lane.run(1);
        vendor.calls();
        lane.run(10 * MINUTE);
        assertThat(vendor.calls()).isEmpty();
        behind.put(1, PS5);
        hold.screen(true);
        assertThat(after(20_000)).containsExactly("game=on");
    }

    @Test
    void withoutASwitchAndAMarkNothingIsAsked() {
        disk.consoles = false;
        behind.put(1, PS5);
        shown(1, 10 * MINUTE);
        assertThat(vendor.calls()).isEmpty();
        assertThat(hold.leads()).isFalse();
    }

    /** Where the stock has an Auto of its own, it waits only while this class has the input: by the switch, or by the mark. */
    @Test
    void itSaysWhetherItStartsTheGameModeOfTheInput() {
        assertWithMessage("the apps").that(hold.starts()).isFalse();
        shown(1, 100);
        assertWithMessage("the switch").that(hold.starts()).isTrue();
        disk.consoles = false;
        assertWithMessage("neither").that(hold.starts()).isFalse();
        disk.marked.add(1);
        assertWithMessage("the mark").that(hold.starts()).isTrue();
        shown(2, 100);
        assertWithMessage("the mark of the other input").that(hold.starts()).isFalse();
        shown(0, 100);
        disk.consoles = true;
        assertWithMessage("the apps again").that(hold.starts()).isFalse();
    }
}

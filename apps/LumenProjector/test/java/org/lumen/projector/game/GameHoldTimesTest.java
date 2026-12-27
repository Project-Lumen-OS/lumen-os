// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The times of the settings for a console: when an input is looked at and how often, when it gets them, when what the user had comes
 * back, and what the log tells of it. A report of a user is read by these lines.
 */
public final class GameHoldTimesTest extends HoldEvening {
    private static final GamePeer SONY = GamePeer.console(null, "PlayStation", "sony", "a device of Sony");
    private static final String NONE = "HDMI 1 gets no settings for a console: ", LOOK = "link?", ASK = "allm?";

    /** How often the vendor was asked {@code call} in the next {@code ms}. */
    private int asked(String call, long ms) {
        vendor.calls();
        lane.run(ms);
        return (int) vendor.calls().stream().filter(call::equals).count();
    }

    /** So many lines of the log since the last look had {@code part}. */
    private int lines(String part) { return (int) lane.log().stream().filter(l -> l.contains(part)).count(); }

    /** Lumen's settings are on HDMI 1 since an evening before, and the vendor still has them. */
    private void keptSince(int option, int set) {
        input(1, GameState.AUTO, set);
        vendor.runs = true;
        disk.kept.put(1, new int[] {GameState.AUTO, option, set, 0});
    }

    // ================================================================== when an input gets them

    @Test
    void aNameThatComesLateIsHeardAtOnce() {
        shown(1, 2_000);
        behind.put(1, PS5);
        assertThat(after(999)).isEmpty();
        assertWithMessage("the second look at the names").that(after(1)).containsExactly("game=on");
    }

    /** Its name may still say that it is a player. Reading the same number again does not begin the wait anew. */
    @Test
    void aMakersNumberAloneCountsAfterTwoSeconds() {
        lane.run(MINUTE);
        behind.put(1, SONY);
        assertThat(shown(1, 2_999)).isEmpty();
        assertThat(after(1)).containsExactly("game=on");
    }

    /** An input that comes back with settings is looked at sooner, and its console still has to stand there for a second. */
    @Test
    void aConsoleCountsAfterItsFirstSecond() {
        lane.run(MINUTE);
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        disk.kept.put(1, new int[] {GameState.AUTO, 0, 1, 0});
        behind.put(1, PS5);
        vendor.shows(1);
        hold.shown(1);
        hold.settings();
        assertThat(after(999)).isEmpty();
        assertThat(after(1)).containsExactly("speed=1", "game=on").inOrder();
    }

    @Test
    void anAllmThatALookFoundHasToHoldForTwoSeconds() {
        vendor.has.put("allm", 1);
        shown(1, 2_500);                                                    // found after 1.5 s
        hold.devicesChanged();
        assertThat(after(999)).isEmpty();
        assertThat(after(1)).containsExactly("game=on");
    }

    @Test
    void aHundredHertzIsAGame() {
        vendor.rate = 10_000;
        assertThat(shown(1, 1_500)).containsExactly("speed=2", "game=on", "keystone reset").inOrder();
    }

    /** A family that cannot tell whether the link stands. */
    @Test
    void withoutALinkToAskThePictureCountsAsThere() {
        vendor.noLink = true;
        behind.put(1, PS5);
        assertThat(shown(1, 5_000)).containsExactly("game=on");
    }

    // ================================================================== the events of the vendor

    @Test
    void aPictureThatComesUpHasTheNamesReadAgain() {
        shown(1, 5 * MINUTE);                                               // a player, looked at seldom by now
        behind.put(1, PS5);
        assertThat(event(SIGNAL, "status:3", 1_000)).containsExactly("game=on");
    }

    @Test
    void aPictureThatWasAwayIsJudgedASecondAfterItCameBack() {
        shown(1, 5 * MINUTE);
        event(SIGNAL, "status:1", 0);
        behind.put(1, PS5);
        assertThat(event(SIGNAL, "status:3", 1_000)).containsExactly("game=on");
    }

    /** The next source on the same cable says itself whether it wants the game mode. */
    @Test
    void theAllmOfASourceGoesWithItsPicture() {
        shown(1, 5_000);
        vendor.has.put("allm", 1);
        assertThat(event(ALLM, "status:1", 20_000)).containsExactly("game=on");
        assertWithMessage("no end of a picture").that(event(SIGNAL, "status:4", MINUTE)).isEmpty();
        vendor.has.put("allm", 0);
        vendor.ready = false;
        event(SIGNAL, "status:1", 1_000);
        vendor.ready = true;
        assertThat(event(SIGNAL, "status:3", MINUTE)).containsExactly("game=off");
    }

    /** The light came back, or the service of the vendor did: what it has now is read at once. */
    @Test
    void theSameInputAgainIsLookedAtAtOnce() {
        disk.top = false;
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(asked(LOOK, MINUTE)).isEqualTo(0);
        hold.shown(1);
        assertWithMessage("the look, and the start that finds everything there").that(asked(LOOK, 200)).isEqualTo(2);
    }

    // ================================================================== how often it looks

    @Test
    void anInputWithoutAConsoleIsLookedAtLessAndLess() {
        vendor.shows(1);
        hold.shown(1);
        assertWithMessage("every 3 s").that(asked(LOOK, 2 * MINUTE)).isEqualTo(40);
        assertWithMessage("the names three times, and with every fourth look").that(names).isEqualTo(13);
        assertWithMessage("after two minutes every 24 s").that(asked(LOOK, 10 * MINUTE)).isEqualTo(25);
        assertWithMessage("with every second one the names").that(names).isEqualTo(25);
        hold.onTvEvent(ALLM, "status:0");
        lane.run(0);
        assertWithMessage("an event: two minutes of every 3 s again").that(asked(LOOK, 143_999)).isEqualTo(40);
        assertThat(asked(LOOK, 1)).isEqualTo(1);
    }

    @Test
    void theNameOfAConsoleIsReadOnce() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(names).isEqualTo(1);
        behind.put(2, SONY);
        shown(2, MINUTE);
        assertWithMessage("it may still get one").that(names).isEqualTo(4);
    }

    @Test
    void aRunningConsoleIsLookedAtForAHighFrameRateAlone() {
        behind.put(1, PS5);
        shown(1, 1_500);
        assertThat(asked(LOOK, 10 * MINUTE)).isEqualTo(100);
        assertThat(asked(ASK, MINUTE)).isEqualTo(0);
        vendor.ready = false;
        event(SIGNAL, "status:1", 10 * MINUTE);
        assertWithMessage("it sleeps").that(asked(LOOK, 10 * MINUTE)).isEqualTo(25);
    }

    @Test
    void settingsWithoutAConsoleAreLookedAtEvery3Seconds() {
        keptSince(1, 1);
        assertThat(shown(1, 10_000)).isEmpty();
        assertWithMessage("with every look the names").that(names).isEqualTo(6);
        assertWithMessage("a game may begin meanwhile").that(asked(ASK, 499)).isEqualTo(0);
        assertThat(after(1)).containsExactly("game=off");
    }

    @Test
    void theAllmIsAskedForOnlyWhereItSaysSomething() {
        setUp = false;                                                      // nothing starts yet
        shown(1, 0);
        assertThat(asked(ASK, MINUTE)).isEqualTo(20);
        hold.onTvEvent(ALLM, "status:1");
        assertWithMessage("the event has told it").that(asked(ASK, MINUTE)).isEqualTo(0);
        shown(0, MINUTE);
        disk.consoles = false;
        disk.marked.add(1);
        shown(1, 0);
        assertWithMessage("the mark is enough").that(asked(ASK, MINUTE)).isEqualTo(0);
    }

    @Test
    void unprovenSettingsAreAskedForTheAllmToo() {
        keptSince(1, 1);
        vendor.stereo = true;                                               // nothing can be proven in 3D
        behind.put(1, PS5);
        shown(1, 0);
        assertThat(asked(ASK, MINUTE)).isEqualTo(10);
    }

    // ================================================================== top speed later

    @Test
    void twoLooksInARowAreAHighFrameRate() {
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.rate = 10_000;
        assertThat(after(8_499)).isEmpty();
        assertThat(after(1)).containsExactly("speed=2", "game=on", "keystone reset").inOrder();
        assertThat(lines("HDMI 1 sends 100 Hz or more: top speed")).isEqualTo(1);
        vendor.rate = 6_000;
        behind.put(1, PLAYER);
        assertWithMessage("and back with the console").that(event(SIGNAL, "status:3", MINUTE)).containsExactly("game=off", "speed=1").inOrder();
    }

    @Test
    void theHomeScreenAfterTopSpeedCostsNoNewConnection() {
        behind.put(1, PS5);
        shown(1, MINUTE);
        vendor.rate = 11_988;
        after(MINUTE);
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 1, 2, 0});
        shown(0, MINUTE);
        assertThat(shown(1, MINUTE)).isEmpty();
    }

    @Test
    void aKeystoneIsAskedAboutAgainAfterFiveMinutes() {
        behind.put(1, PS5);
        vendor.rate = 11_988;
        vendor.fullFrame = false;
        assertThat(shown(1, 8_000)).containsExactly("game=on");
        vendor.fullFrame = true;
        assertThat(after(299_499)).isEmpty();
        assertThat(after(1)).contains("speed=2");
    }

    /** After a power cut the top speed would be taken for the user's own, and his would never come back. */
    @Test
    void topSpeedThatIsNotOnTheDiskWaitsFiveMinutes() {
        behind.put(1, PS5);
        shown(1, 5_000);
        disk.full = true;
        vendor.rate = 10_000;
        assertThat(after(8_500)).isEmpty();
        assertThat(lines("HDMI 1 gets no top speed: it is not on the disk")).isEqualTo(1);
        assertThat(disk.kept.get(1)[2]).isEqualTo(GameState.BASIC_HFR);
        disk.full = false;
        assertThat(after(299_499)).isEmpty();
        assertThat(after(MINUTE)).contains("speed=2");
        vendor.rate = 6_000;
        behind.put(1, PLAYER);
        assertThat(event(SIGNAL, "status:3", MINUTE)).containsExactly("game=off", "speed=1").inOrder();
    }

    @Test
    void in3DTopSpeedIsNotTriedOnThisInputAnyMore() {
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.stereo = true;
        vendor.rate = 11_988;
        assertThat(after(MINUTE)).isEmpty();
        vendor.stereo = false;
        assertThat(after(20 * MINUTE)).isEmpty();
    }

    @Test
    void withoutAnAnswerTopSpeedWaits() {
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.rate = 11_988;
        vendor.otherSpeed = GameState.TOP;
        assertThat(after(MINUTE)).isEmpty();
        vendor.otherSpeed = -1;
        assertThat(after(MINUTE)).contains("speed=2");
    }

    @Test
    void anInputThatLeavesBeforeTopSpeedKeepsWhatItHas() {
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.rate = 11_988;
        after(3_000);                                                       // the first of the two looks
        vendor.then.put("link", () -> vendor.shows(2));
        assertThat(after(6_000)).isEmpty();
        assertThat(lines("top speed")).isEqualTo(0);
        assertThat(disk.kept.get(1)[2]).isEqualTo(GameState.BASIC_HFR);
    }

    @Test
    void topSpeedThatTheVendorDoesNotTakeIsTriedOnce() {
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.rate = 11_988;
        vendor.deaf.add("speed");
        changes = 0;
        assertThat(asked("speed=2", 30 * MINUTE)).isEqualTo(1);
        assertThat(disk.kept.get(1)[2]).isEqualTo(GameState.BASIC_HFR);
        assertThat(changes).isEqualTo(1);
    }

    /** The write is lost, and nobody reads a speed back. What Lumen has set there is still the one before, so the user's comes back later. */
    @Test
    void aTopSpeedThatGetsLostKeepsWhatTheUserHad() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        behind.put(1, PS5);
        shown(1, 5_000);
        vendor.rate = 11_988;
        vendor.lost.add("speed");
        assertThat(asked("speed=2", 30 * MINUTE)).isEqualTo(1);
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 0, 1, 0});
        vendor.lost.clear();
        vendor.rate = 6_000;
        behind.put(1, PLAYER);
        assertThat(event(SIGNAL, "status:3", MINUTE)).containsExactly("game=off", "speed=0").inOrder();
    }

    // ================================================================== when they go

    @Test
    void aConsoleThatIsGoneTakesThemAfterEightSeconds() {
        behind.put(1, PS5);
        shown(1, 17_500);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertWithMessage("the names are read a second later, and then every 3 s").that(after(9_999)).isEmpty();
        assertThat(after(1)).containsExactly("game=off");
    }

    @Test
    void anEventAtTheEndOfTheEightSecondsIsEnough() {
        behind.put(1, PS5);
        shown(1, 17_500);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        after(8_000);
        hold.devicesChanged();
        assertThat(after(999)).isEmpty();
        assertThat(after(1)).containsExactly("game=off");
    }

    /** The vendor writes another EDID with the game mode, and the source is away for a moment. */
    @Test
    void aNewConnectionHasTenSeconds() {
        behind.put(1, PS5);
        assertThat(shown(1, 1_500)).containsExactly("game=on");
        behind.put(1, PLAYER);
        hold.devicesChanged();
        assertThat(after(8_500)).isEmpty();
        hold.devicesChanged();
        assertThat(after(1_499)).isEmpty();
        assertThat(after(1)).containsExactly("game=off");
    }

    /** It was set to Off in the XGIMI system meanwhile. */
    @Test
    void anOffThatLumenHasNotHeardOfCountsFromTheFirstLook() {
        input(1, GameState.OFF, GameState.BASIC_HFR);
        disk.kept.put(1, new int[] {GameState.AUTO, 0, 1, 0});
        behind.put(1, PS5);
        assertThat(shown(1, 10_499)).isEmpty();
        assertWithMessage("the speed goes back, the game mode is the user's").that(after(1)).containsExactly("speed=0");
        assertThat(disk.kept).isEmpty();
        assertThat(lane.log()).containsAtLeast("HDMI 1: a console, but the user has set the game mode to Off",
                "HDMI 1: the user has set the game mode to Off, its settings go in 8000 ms", "HDMI 1 gets back what it had (the user's Off)").inOrder();
    }

    @Test
    void aSourceAt120HzEndsWithTheUsersOff() {
        vendor.rate = 11_988;
        shown(1, MINUTE);
        vendor.auto = vendor.runs = false;
        hold.chosen(GameState.OFF);
        assertThat(after(MINUTE)).containsExactly("speed=1");
    }

    @Test
    void aSourceAt120HzEndsWithTheSwitch() {
        vendor.rate = 11_988;
        shown(1, MINUTE);
        disk.consoles = false;
        hold.settings();
        assertThat(after(1_000)).containsExactly("game=off", "speed=1").inOrder();
    }

    /** What went on as a game while it was on the window is judged anew after the vendor was away. */
    @Test
    void aSourceInItsMenusIsJudgedAnewAfterTheVendorWasAway() {
        vendor.rate = 11_988;
        shown(1, MINUTE);
        vendor.rate = 6_000;
        assertThat(after(MINUTE)).isEmpty();
        hold.shown(1);
        assertThat(after(MINUTE)).containsExactly("game=off", "speed=1").inOrder();
    }

    /** The next console may come on the same cable. */
    @Test
    void afterTheEndItIsLookedAtOftenAgain() {
        behind.put(1, PS5);
        shown(1, 10 * MINUTE);
        behind.put(1, PLAYER);
        hold.devicesChanged();
        while (!vendor.writes().contains("game=off")) lane.run(1);
        assertThat(asked(LOOK, MINUTE)).isEqualTo(20);
    }

    // ================================================================== a vendor that says no

    @Test
    void in3DItIsTriedEvery30SecondsAndGivenUpAfterThree() {
        vendor.stereo = true;
        behind.put(1, PS5);
        shown(1, 1_500);
        assertThat(lines(NONE + "3D is on, the vendor has no game mode then")).isEqualTo(1);
        after(29_999);
        assertThat(lines(NONE)).isEqualTo(0);
        after(1);
        assertThat(lines(NONE)).isEqualTo(1);
        after(29_999);
        assertThat(told).isEmpty();
        after(1);
        assertThat(told).containsExactly("refused");
        assertThat(lines(NONE)).isEqualTo(1);
        after(10 * MINUTE);
        assertThat(lines(NONE)).isEqualTo(0);
        event(SIGNAL, "status:3", 5_000);
        assertWithMessage("a new picture").that(lines(NONE)).isEqualTo(1);
        after(10 * MINUTE);
        lane.log();
        hold.settings();
        after(1_000);
        assertWithMessage("a change of the user").that(lines(NONE)).isEqualTo(1);
        assertWithMessage("told once for this input").that(told).containsExactly("refused");
    }

    /** What was refused before a start is no part of the next three. */
    @Test
    void aStartForgetsTheRefusalsBeforeIt() {
        vendor.stereo = true;
        behind.put(1, PS5);
        shown(1, 40_000);                                                   // refused twice
        vendor.stereo = false;
        assertThat(after(30_000)).containsExactly("game=on");
        vendor.stereo = true;
        hold.shown(1);
        after(5_000);
        assertThat(told).containsExactly("PlayStation 5");
    }

    @Test
    void settingsThatAreStillThereForgetThemToo() {
        keptSince(1, 1);
        vendor.stereo = true;
        behind.put(1, PS5);
        shown(1, 40_000);
        vendor.stereo = false;
        assertThat(after(30_000)).isEmpty();
        vendor.stereo = true;
        hold.shown(1);
        after(5_000);
        assertThat(told).containsExactly("PlayStation 5");
    }

    @Test
    void nothingIsSentToAnInputThatLeftSinceTheLook() {
        behind.put(1, PS5);
        vendor.then.put("link", () -> vendor.shows(2));
        assertThat(shown(1, 2_000)).isEmpty();
        assertThat(lines(NONE + "source 2 is on the window")).isEqualTo(1);
        assertThat(disk.kept).isEmpty();
    }

    @Test
    void nothingIsSentWhenThePictureWentSinceTheLook() {
        behind.put(1, PS5);
        vendor.then.put("allm", () -> vendor.ready = false);
        assertThat(shown(1, 2_000)).isEmpty();
        assertThat(lines(NONE + "no stable HDMI picture: test")).isEqualTo(1);
    }

    /** The user is faster: the new speed is the one that comes back later. */
    @Test
    void aSpeedThatChangesInTheMiddleIsTheOneThatIsKept() {
        behind.put(1, PS5);
        vendor.then.put("game", () -> vendor.has.put("speed", GameState.TOP));
        assertThat(shown(1, 2_999)).isEmpty();
        assertThat(lines(NONE + "the speed has changed")).isEqualTo(1);
        assertThat(disk.kept).isEmpty();
        assertThat(after(1)).containsExactly("game=on");
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 3, 3, 0});
    }

    /** Nobody knows how far it came, so what the user had stays on the disk, and it is tried again. */
    @Test
    void aStartThatGetsLostIsTriedAgain() {
        behind.put(1, PS5);
        vendor.lost.add("game");
        shown(1, 5_000);
        assertThat(lane.log()).containsAtLeast("console start: java.lang.IllegalStateException: game got lost", NONE + "the vendor did not answer").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 1, 1, 0});
        vendor.lost.clear();
        assertThat(after(30_000)).containsExactly("game=on");
    }

    @Test
    void answersThatDoNotFitAreNoStart() {
        behind.put(1, PS5);
        vendor.otherSpeed = GameState.TOP;
        assertThat(shown(1, 2_000)).isEmpty();
        assertThat(lines(NONE + "the vendor's answers about the game mode do not fit")).isEqualTo(1);
    }

    @Test
    void withoutTopSpeedTheHighFrameRateStays() {
        vendor.rate = 11_988;
        vendor.refuses.add("speed");
        vendor.deaf.add("speed");
        assertThat(shown(1, 1_500)).containsExactly("speed=2", "game=on").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 1, 1, 0});
    }

    @Test
    void aVendorThatTakesNoSpeedStillGetsTheGameMode() {
        input(1, GameState.AUTO, GameState.BASIC);
        disk.fast = true;
        vendor.rate = 11_988;
        vendor.refuses.add("speed");
        vendor.deaf.add("speed");
        assertThat(shown(1, 1_500)).containsExactly("speed=2", "speed=1", "game=on").inOrder();
        assertThat(disk.kept.get(1)).isEqualTo(new int[] {GameState.AUTO, 0, 0, 0});
        assertThat(lines("HDMI 1: speed 0 (the vendor said no), game mode on -> true")).isEqualTo(1);
    }

    // ================================================================== the way back

    /** The end of a game with the settings {@code option}, {@code set}, up to the last try. */
    private List<String> end(int option, int set) {
        keptSince(option, set);
        return shown(1, 5 * MINUTE);
    }

    @Test
    void withoutAnAnswerNothingGoesBackAndItIsTriedThreeTimes() {
        vendor.otherSpeed = GameState.TOP;
        assertThat(end(1, 1)).isEmpty();
        assertThat(lines("HDMI 1: not taken 3 times, left as it is")).isEqualTo(1);
    }

    @Test
    void aGameModeThatStaysOnIsTriedAgainAlthoughTheSpeedWentBack() {
        vendor.refuses.add("game");
        vendor.stays = true;
        assertThat(end(0, 1)).containsExactly("game=off", "speed=0", "game=off", "game=off").inOrder();
        assertThat(lines("HDMI 1: not taken 3 times, left as it is")).isEqualTo(1);
    }

    @Test
    void aSpeedThatDoesNotGoBackIsTriedAgain() {
        vendor.refuses.add("speed");
        vendor.deaf.add("speed");
        assertThat(end(0, 1)).containsExactly("game=off", "speed=0", "speed=0", "speed=0").inOrder();
        assertThat(lines("HDMI 1: not taken 3 times, left as it is")).isEqualTo(1);
    }

    @Test
    void aManualGameModeNeedsBothOfItsCalls() {
        input(1, GameState.ON, GameState.BASIC_HFR);
        disk.kept.put(1, new int[] {GameState.OFF, 1, 1, 0});
        vendor.refuses.add("game");
        vendor.stays = true;
        assertThat(shown(1, 5 * MINUTE)).containsExactly("type=manual", "game=off", "type=manual", "game=off", "type=manual", "game=off").inOrder();
    }

    /** Settings of an older version: the user had top speed. The stock resets the keystone after every change to it. */
    @Test
    void topSpeedComesBackWithItsKeystoneReset() {
        assertThat(end(3, 1)).containsExactly("game=off", "speed=3", "keystone reset").inOrder();
        assertThat(lines("not taken")).isEqualTo(0);
    }

    @Test
    void whatTheUserChangedSinceIsInTheLogAndIsNoFailure() {
        keptSince(0, 1);
        vendor.has.put("speed", GameState.TOP);
        assertThat(shown(1, 5 * MINUTE)).containsExactly("game=off");
        List<String> log = lane.log();
        assertThat(log).contains("the speed has been changed since: 3");
        assertThat(log.toString()).doesNotContain("not taken");
        keptSince(0, 1);
        vendor.auto = false;
        hold = process();
        assertThat(shown(1, 5 * MINUTE)).containsExactly("speed=0");
        assertThat(lane.log()).contains("the game mode has been changed since: running, type Manual, option 1");
    }

    // ================================================================== Ultra 120 Hz

    @Test
    void ultra120ComesBackWhenTheProjectorIsSwitchedOnToo() {
        disk.owed = true;
        hold.screen(false);
        after(MINUTE);
        hold.screen(true);
        assertThat(after(3_999)).isEmpty();
        assertThat(after(1)).containsExactly("ultra=1");
        assertThat(lines("Ultra 120 Hz back after the game mode -> true")).isEqualTo(1);
    }

    // ================================================================== what the user and the menu are told

    @Test
    void oneConsoleIsToldOnceWhicheverInputItIsOn() {
        behind.put(1, PS5);
        behind.put(2, PS5);
        shown(1, 5_000);
        assertThat(shown(2, 5_000)).containsExactly("game=on");
        assertThat(told).hasSize(1);
    }

    @Test
    void aSourceWithoutANameIsToldForEachInput() {
        vendor.rate = 11_988;
        shown(1, 5_000);
        shown(2, 5_000);
        assertThat(told).containsExactly("null 120 top", "null 120 top");
    }

    @Test
    void theSameConsoleIsToldAgainAfterHalfAnHour() {
        lane.run(40 * MINUTE);
        behind.put(1, PS5);
        shown(1, 1_800);
        assertThat(told).hasSize(1);
        shown(0, 30 * MINUTE - 1_800);
        shown(1, 1_800);
        assertThat(told).hasSize(2);
        shown(0, MINUTE);
        shown(1, MINUTE);
        assertThat(told).hasSize(2);
    }

    @Test
    void theMenuAndTheCueFollow() {
        behind.put(1, PS5);
        shown(1, 5_000);
        assertThat(changes).isEqualTo(1);
        assertWithMessage("a cue of the input before").that(overs).isEqualTo(1);
        vendor.rate = 11_988;
        after(MINUTE);
        assertWithMessage("top speed").that(changes).isEqualTo(2);
        vendor.rate = 6_000;
        behind.put(1, PLAYER);
        event(SIGNAL, "status:3", MINUTE);
        assertThat(changes).isEqualTo(3);
        assertWithMessage("a cue about a console that is gone").that(overs).isEqualTo(2);
        hold.screen(false);
        after(0);
        assertThat(overs).isEqualTo(3);
    }

    // ================================================================== the log

    @Test
    void theLogTellsTheEvening() {
        behind.put(1, PS5);
        shown(1, 5_000);
        assertThat(lane.log()).containsExactly("HDMI 1 is on the window", "HDMI 1: a PlayStation 5", "HDMI 1 has a picture: test",
                "HDMI 1 gets the settings for a console (CONSOLE, a PlayStation 5): not running, type Auto, option 1 -> speed 1",
                "HDMI 1: speed 1, game mode on -> true").inOrder();
        shown(0, MINUTE);
        shown(1, 5_000);
        assertThat(lane.log()).containsExactly("HDMI 1 is on the window, it has the settings for a console", "HDMI 1: a PlayStation 5", "HDMI 1 has a picture: test",
                "HDMI 1 keeps its settings for a console (CONSOLE, a PlayStation 5): running, type Auto, option 1").inOrder();
        behind.put(1, PLAYER);
        hold.devicesChanged();
        after(MINUTE);
        assertThat(lane.log()).containsExactly("HDMI 1: no console among [a player]", "HDMI 1: no console any more, its settings go in 8000 ms",
                "HDMI 1 gets back what it had (no console)").inOrder();
    }

    @Test
    void theLogTellsOfTheAllmOnce() {
        shown(1, 5_000);
        lane.log();
        for (int i = 0; i < 2; i++) event(ALLM, "status:1", 0);
        assertThat(lines("HDMI 1 ALLM on")).isEqualTo(1);
        for (int i = 0; i < 2; i++) event(ALLM, "status:0", 0);
        assertThat(lines("HDMI 1 ALLM off")).isEqualTo(1);
    }

    @Test
    void theLogTellsOfThePictureAndOfReadsThatFail() {
        vendor.silent.add("allm");
        shown(1, 2_000);
        assertThat(lane.log()).containsExactly("HDMI 1 is on the window", "ALLM of HDMI 1: java.lang.IllegalStateException: allm does not answer",
                "HDMI 1 has a picture: test").inOrder();
        vendor.ready = false;
        after(3_000);
        assertThat(lines("HDMI 1 waits for a stable HDMI picture: test")).isEqualTo(1);
        vendor.silent.add("source");
        after(3_000);
        assertThat(lines("console look: java.lang.IllegalStateException: source does not answer")).isEqualTo(1);
    }

    @Test
    void theLogTellsWhatTheStartWentWithout() {
        moved = "moved to Auto";
        vendor.silent.add("ultra");
        vendor.silent.add("keystone");
        vendor.rate = 11_988;
        shown(1, 5_000);
        List<String> log = lane.log();
        assertThat(log).containsAtLeast("HDMI 1 game mode type: moved to Auto", "not answered: java.lang.IllegalStateException: ultra does not answer").inOrder();
        assertThat(log.stream().filter(l -> l.startsWith("no keystone reset, so no top speed: ")).count()).isEqualTo(1);
    }

    /** Nothing of Lumen's is on this input, so nothing goes. */
    @Test
    void theLogOfAnInputThatTheUserHasSetToOff() {
        input(1, GameState.OFF, GameState.BASIC_HFR);
        behind.put(1, PS5);
        shown(1, MINUTE);
        assertThat(lane.log()).containsExactly("HDMI 1 is on the window", "HDMI 1: a PlayStation 5", "HDMI 1 has a picture: test",
                "HDMI 1: a console, but the user has set the game mode to Off").inOrder();
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.menu.PowerAction.MENU;
import static org.lumen.menu.PowerAction.MENU_SLEEP;
import static org.lumen.menu.PowerAction.NONE;
import static org.lumen.menu.PowerAction.RELIGHT;
import static org.lumen.menu.PowerAction.SLEEP;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/**
 * Presses of the remote's power key as the framework sends them (the first repeat after 400 ms, then every 50 ms): what
 * each one does, with either setting, around a wake, with the light turned off, and when something refuses it.
 */
final class PowerPressTest {
    private PowerKeyChoice setting = PowerKeyChoice.SLEEP;
    private boolean menuOpen;
    private String refused;
    private int asked;
    private final Light light = new Light();
    private final LampOff lampOff = new LampOff(light, new Mark());
    private final PowerPress key = new PowerPress(lampOff, () -> setting, () -> menuOpen, () -> {
        asked++;
        return refused;
    });
    /** The time of the next press. */
    private long t = 10_000;

    private static final class Light implements LampOff.Light {
        final List<String> calls = new ArrayList<>();
        @Override public void off(Consumer<Boolean> done) { calls.add("off"); done.accept(true); }
        @Override public void on(Runnable lit) {
            calls.add("on");
            lit.run();
        }
    }

    private static final class Mark implements LampOff.Marker {
        private boolean set;
        @Override public boolean thisBoot() { return set; }
        @Override public boolean earlierBoot() { return false; }
        @Override public void keep(Consumer<Boolean> kept) {
            set = true;
            kept.accept(true);
        }
        @Override public void clear() { set = false; }
    }

    /** A press that goes down at {@code down} and is let go after {@code heldMs}; what it did, in order. */
    private List<PowerAction> press(long down, long heldMs, boolean canceled, boolean beganAsleep) {
        List<PowerAction> did = new ArrayList<>();
        did.add(key.on(true, 0, down, down, false, beganAsleep));
        int repeat = 0;
        for (long at = 400; at <= heldMs; at += 50) did.add(key.on(true, ++repeat, down, down + at, false, beganAsleep));
        did.add(key.on(false, 0, down, down + heldMs, canceled, beganAsleep));
        did.removeIf(a -> a == NONE);
        t = down + heldMs + 1_000;
        return did;
    }

    private List<PowerAction> shortPress() { return press(t, 100, false, false); }

    private List<PowerAction> hold() { return press(t, 3_000, false, false); }

    // ------------------------------------------------------------------ the two settings
    @Test
    void theSettingSaysWhatAShortPressDoesAndTheHoldDoesTheOther() {
        assertThat(shortPress()).containsExactly(SLEEP);
        assertThat(hold()).containsExactly(MENU);
        setting = PowerKeyChoice.POWER_MENU;
        assertThat(shortPress()).containsExactly(MENU);
        assertThat(hold()).containsExactly(SLEEP);
    }

    @Test
    void withoutASettingItIsStock() {
        setting = null;
        assertThat(shortPress()).containsExactly(MENU);
        assertThat(hold()).containsExactly(SLEEP);
    }

    @Test
    void theHoldBeginsAt700MsWhileTheKeyIsStillDown() {
        assertThat(press(t, 699, false, false)).containsExactly(SLEEP);
        assertThat(press(t, 700, false, false)).containsExactly(MENU);
        // the time counts, not the number of the repeats
        key.on(true, 0, 50_000, 50_000, false, false);
        assertThat(key.on(true, 30, 50_000, 50_699, false, false)).isEqualTo(NONE);
        assertThat(key.on(true, 1, 50_000, 50_700, false, false)).isEqualTo(MENU);
        assertThat(key.on(false, 0, 50_000, 50_800, false, false)).isEqualTo(NONE);
    }

    // ------------------------------------------------------------------ the open power menu
    /** A press that powered off here left the HDMI device unable to turn the projector on again. */
    @Test
    void aShortPressInTheOpenPowerMenuIsItsSleepWithEitherSetting() {
        for (PowerKeyChoice c : PowerKeyChoice.values()) {
            setting = c;
            menuOpen = true;
            assertThat(shortPress()).containsExactly(MENU_SLEEP);
            assertThat(hold()).containsExactly(c.hold());
        }
    }

    @Test
    void theHoldThatOpensTheMenuDoesNotSleepWhenTheKeyIsLetGo() {
        key.on(true, 0, t, t, false, false);
        assertThat(key.on(true, 1, t, t + 700, false, false)).isEqualTo(MENU);
        menuOpen = true;
        assertThat(key.on(false, 0, t, t + 900, false, false)).isEqualTo(NONE);
    }

    // ------------------------------------------------------------------ events that are no press of ours
    @Test
    void aCanceledPressDoesNothing() {
        assertThat(press(t, 100, true, false)).isEmpty();
    }

    @Test
    void anUpOrARepeatWithoutItsDownDoesNothing() {
        assertThat(key.on(false, 0, 10, 50, false, false)).isEqualTo(NONE);
        assertThat(key.on(true, 25, 10, 2_000, false, false)).isEqualTo(NONE);
        key.on(true, 0, 20, 20, false, false);
        assertThat(key.on(true, 20, 21, 2_000, false, false)).isEqualTo(NONE);
        assertThat(key.on(false, 0, 21, 2_100, false, false)).isEqualTo(NONE);
        assertWithMessage("every UP ends the press").that(key.on(false, 0, 20, 2_200, false, false)).isEqualTo(NONE);
    }

    @Test
    void aNewDownTakesOverFromAPressWhoseUpGotLost() {
        key.on(true, 0, 4_000, 4_000, false, false);
        key.on(true, 0, 4_001, 4_001, false, false);
        assertThat(key.on(true, 20, 4_000, 5_000, false, false)).isEqualTo(NONE);
        assertThat(key.on(false, 0, 4_001, 4_100, false, false)).isEqualTo(SLEEP);
        assertWithMessage("a second UP").that(key.on(false, 0, 4_001, 4_200, false, false)).isEqualTo(NONE);
    }

    // ------------------------------------------------------------------ what refuses a press
    /** The start of the projector, a power action that runs, a curtain over the picture. */
    @Test
    void aRefusedPressDoesNothingToItsEnd() {
        refused = "a power action runs";
        key.on(true, 0, t, t, false, false);
        refused = null;
        assertWithMessage("the action ended meanwhile").that(key.on(true, 1, t, t + 800, false, false)).isEqualTo(NONE);
        assertThat(key.on(false, 0, t, t + 900, false, false)).isEqualTo(NONE);
        t += 2_000;
        assertThat(shortPress()).containsExactly(SLEEP);
    }

    /** The question may lift a curtain, so it is asked once for a press, and not for one that does nothing anyway. */
    @Test
    void theQuestionIsAskedOnceAndOnlyForAPressThatWouldCount() {
        hold();
        assertThat(asked).isEqualTo(1);
        press(t, 100, false, true);
        key.onSleep();
        shortPress();
        key.onWake(t);
        shortPress();
        lampOff.turnOff(ok -> { });
        shortPress();
        assertThat(asked).isEqualTo(1);
    }

    // ------------------------------------------------------------------ Turn off screen
    @Test
    void withTheLightTurnedOffAPressOnlyGivesItBack() {
        for (boolean held : new boolean[] {false, true}) {
            lampOff.turnOff(ok -> { });
            assertThat(held ? hold() : shortPress()).containsExactly(RELIGHT);
            assertThat(lampOff.isOff()).isFalse();
            assertThat(shortPress()).containsExactly(SLEEP);
        }
        assertThat(light.calls).containsExactly("off", "on", "off", "on").inOrder();
    }

    @Test
    void theLightTurnedOffComesBackDuringAWakeToo() {
        key.onSleep();
        key.onWake(t);
        lampOff.turnOff(ok -> { });
        assertThat(press(t + 500, 100, false, false)).containsExactly(RELIGHT);
    }

    // ------------------------------------------------------------------ the wake
    @Test
    void thePressThatWakesTheProjectorDoesNothingMore() {
        assertThat(press(t, 3_000, false, true)).isEmpty();
        assertThat(shortPress()).containsExactly(SLEEP);
    }

    @Test
    void asleepNoPressActs() {
        key.onSleep();
        assertThat(key.isAsleep()).isTrue();
        assertThat(shortPress()).isEmpty();
        key.onWake(t);
        assertThat(key.isAsleep()).isFalse();
    }

    /** Stock: a light check a second after the wake and then every second, the wake is over when one reads the light on. */
    @Test
    void theWakeLastsUntilTheLightReadsOn() {
        key.onSleep();
        key.onWake(60_000);
        assertThat(press(61_200, 100, false, false)).isEmpty();
        assertThat(key.lightCheck(61_000, false)).isEqualTo(1_000);
        assertThat(key.lightCheck(62_000, false)).isEqualTo(1_000);
        assertThat(press(62_100, 800, false, false)).isEmpty();
        assertThat(key.lightCheck(63_000, true)).isEqualTo(-1);
        assertWithMessage("no more checks").that(key.lightCheck(64_000, false)).isEqualTo(-1);
        assertWithMessage("it went down before the light").that(press(62_900, 100, false, false)).isEmpty();
        assertThat(press(63_000, 100, false, false)).containsExactly(SLEEP);
    }

    /** Also the whole wake of a projector whose curtain covers it: the light check reads on at once. */
    @Test
    void theWakeIsNeverShorterThanItsEcho() {
        key.onSleep();
        key.onWake(70_000);
        assertThat(key.lightCheck(70_000, true)).isEqualTo(-1);
        assertThat(press(71_499, 100, false, false)).isEmpty();
        assertThat(press(71_500, 100, false, false)).containsExactly(SLEEP);
    }

    @Test
    void aLightThatNeverReadsOnEndsTheWakeAtTheSeventhCheck() {
        key.onSleep();
        key.onWake(100_000);
        long at = 101_000;
        int more = 0;
        for (long next; (next = key.lightCheck(at, false)) > 0; at += next) more++;
        assertThat(more).isEqualTo(6);
        assertThat(at).isEqualTo(107_000);
        assertThat(press(106_900, 100, false, false)).isEmpty();
        assertThat(press(107_000, 100, false, false)).containsExactly(SLEEP);
    }

    @Test
    void withoutAnyLightCheckTheWakeEndsAfterSevenSeconds() {
        key.onSleep();
        key.onWake(200_000);
        assertThat(press(206_999, 100, false, false)).isEmpty();
        assertThat(press(207_000, 100, false, false)).containsExactly(SLEEP);
    }

    @Test
    void aNewSleepDuringTheWakeStartsOver() {
        key.onSleep();
        key.onWake(300_000);
        key.onSleep();
        assertThat(press(309_000, 100, false, false)).isEmpty();
        key.onWake(310_000);
        key.lightCheck(311_000, true);
        assertThat(press(312_000, 100, false, false)).containsExactly(SLEEP);
    }

    /** Before any sleep of this process there is no wake to wait for. */
    @Test
    void afterAStartOfTheAppInUseAPressActsAtOnce() {
        assertThat(key.lightCheck(5, false)).isEqualTo(-1);
        assertThat(press(5, 100, false, false)).containsExactly(SLEEP);
    }

    /** A report from an X50: it slept, one press woke it, and the echo of that press put it to sleep again. */
    @Test
    void oneSleepAndOneWakePressAreNoSecondSleep() {
        List<PowerAction> all = new ArrayList<>(press(500_000, 100, false, false));
        key.onSleep();
        all.addAll(press(530_000, 100, false, true));
        key.onWake(530_050);
        all.addAll(press(532_300, 100, false, false));
        assertThat(all).containsExactly(SLEEP);
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/**
 * DlpPower against the stock sequence of 1.1.52.6 (hippo PowerPolicy.onSleep / onWakeUp, DlpDisplayPolicy.setEnable,
 * BaseDisplayPolicy.setEnable; services.jar JmgoPowerManager.sleep / wakeUp): the exact HAL calls, their order and
 * count per user action.
 */
class DlpPowerTest {
    private final FakeShark hal = new FakeShark();
    private final DlpPower power = hal.power();

    @Test
    void sleepWritesTheFlagThenLightOffCheckedThenActuatorOff() {
        assertThat(power.sleep()).isTrue();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("sleep: light off, actuator off");
    }

    @Test
    void lightStillOnIsTriedAgainAtMostThreeTimes() {
        hal.getAnswers.add(1);
        hal.getAnswers.add(1);
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 205 0", "get 205", "put 205 0",
            "get 205", "put 208 0").inOrder();
    }

    @Test
    void afterThreeFailedTriesTheActuatorStillGoesOff() {
        for (int i = 0; i < 5; i++) hal.getAnswers.add(1);
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 205 0", "get 205", "put 205 0",
            "get 205", "put 208 0").inOrder();
        assertThat(hal.log).contains("sleep: light still on after 3 tries, actuator off");
    }

    @Test
    void aRefusedPutIsTriedAgainWithoutARead() {
        hal.putAnswers.add(-1);
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aPutOfZeroCountsAsSuccess() {
        hal.putAnswers.add(0);
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aReadOtherThanOneCountsAsOff() {
        hal.getAnswers.add(2);
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aDeadHalFailsEveryTryAndStillSendsTheActuator() {
        hal.dead = true;
        assertThat(power.sleep()).isTrue();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "put 205 0", "put 205 0", "put 208 0").inOrder();
        assertThat(hal.log).contains("sleep: light still on after 3 tries, actuator off");
    }

    @Test
    void aSecondSleepSendsNothing() {
        power.sleep();
        hal.calls.clear();
        assertThat(power.sleep()).isFalse();
        assertThat(hal.calls).isEmpty();
    }

    @Test
    void wakeAfterSleepAsksForTheLightAndLightOnSendsActuatorThenLight() {
        power.sleep();
        hal.flagValue = "1";
        hal.calls.clear();
        assertThat(power.wake()).isEqualTo(DlpWake.LIGHT);
        assertThat(hal.calls).isEmpty();
        power.lightOn();
        assertThat(hal.calls).containsExactly("put 208 1", "put 205 1").inOrder();
        assertThat(hal.log).contains("wake: actuator on, light on");
    }

    @Test
    void theLightComesBackOneSecondAfterTheWakeAsStockOnADlpc84xx() {
        assertThat(DlpPower.WAKE_DELAY_MS).isEqualTo(1000L);
    }

    @Test
    void wakeWithoutSleepSendsNothing() {
        assertThat(power.wake()).isEqualTo(DlpWake.NONE);
        assertThat(hal.calls).isEmpty();
    }

    @Test
    void aSleepBeforeTheDelayedLightSendsNothingAndTheNextWakeLights() {
        power.sleep();
        hal.flagValue = "1";
        assertThat(power.wake()).isEqualTo(DlpWake.LIGHT);
        hal.calls.clear();
        hal.log.clear();
        power.wakeAborted();
        assertThat(hal.log).containsExactly("sleep before the light came back: nothing sent");
        assertThat(power.sleep()).isFalse();
        assertThat(hal.calls).isEmpty();
        assertThat(power.wake()).isEqualTo(DlpWake.LIGHT);
        power.lightOn();
        assertThat(hal.calls).containsExactly("put 208 1", "put 205 1").inOrder();
    }

    @Test
    void withoutTheRealWakeCheckEveryWakeLightsAgain() {
        DlpPower lumen = new DlpPower(hal, hal, log -> { }, false);
        lumen.sleep();
        assertThat(hal.flagValue).isEqualTo("0");
        hal.calls.clear();
        assertThat(lumen.wake()).isEqualTo(DlpWake.LIGHT);
        lumen.lightOn();
        assertThat(hal.calls).containsExactly("put 208 1", "put 205 1").inOrder();
    }

    @Test
    void aWakeWithTheKernelFlagStillZeroIsNoRealWake() {
        power.sleep();
        hal.calls.clear();
        assertThat(power.wake()).isEqualTo(DlpWake.SLEEP_AGAIN);
        assertThat(hal.calls).isEmpty();
        hal.flagValue = "1";
        assertThat(power.wake()).isEqualTo(DlpWake.LIGHT);
    }

    @Test
    void aSecondWakeAsksNothing() {
        power.sleep();
        hal.flagValue = "1";
        power.wake();
        assertThat(power.wake()).isEqualTo(DlpWake.NONE);
    }

    @Test
    void lightOnWithoutASleepKeepsTheLightAsTheStockReferenceCount() {
        power.lightOn();
        assertThat(hal.calls).containsExactly("put 208 1").inOrder();
        assertThat(hal.log).contains("wake: actuator on, light kept (ref 2)");
    }

    @Test
    void sleepWakeSleepRepeatsTheSameCalls() {
        power.sleep();
        hal.flagValue = "1";
        power.wake();
        power.lightOn();
        hal.calls.clear();
        assertThat(power.sleep()).isTrue();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void theFlagFileIsTheStockKernelNode() {
        assertThat(DlpPower.WAKEUP_FLAG).isEqualTo("/sys/power/power_wakeup_flag");
    }

    @Test
    void aFailedReadCountsAsOffAsStockGetBoolean() {
        hal.deadGet = true;
        power.sleep();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("DISPLAY_IS_ENABLE: not running", "sleep: light off, actuator off")
            .inOrder();
    }

    @Test
    void everyRetryAndEveryFailedCallIsLogged() {
        hal.getAnswers.add(1);
        hal.putAnswers.add(0);
        hal.putAnswers.add(0);
        power.sleep();
        assertThat(hal.log).containsExactly("sleep: light off failed, try again", "sleep: light off, actuator off")
            .inOrder();
        hal.dead = true;
        hal.flagValue = "1";
        power.wake();
        hal.log.clear();
        assertThat(power.lightOn()).isFalse();
        assertThat(hal.log).containsExactly("DISPLAY_SET_ACTUATOR_ENABLE 1: not running",
            "DISPLAY_SET_ENABLE 1: not running", "wake: the light was not taken").inOrder();
        hal.dead = false;
        assertThat(power.relight()).isTrue();
    }

    @Test
    void aWakeThatIsNoRealWakeIsLogged() {
        hal.flagValue = "0";
        assertThat(power.wake()).isEqualTo(DlpWake.SLEEP_AGAIN);
        assertThat(hal.log).containsExactly("wake: wake flag 0, no real wake: sleep again");
    }

    @Test
    void turnOffScreenIsTheLightAndThenTheActuator() {
        assertThat(power.dark()).isTrue();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("turn off screen: light off");
        hal.calls.clear();
        assertThat(power.relight()).isTrue();
        assertThat(hal.calls).containsExactly("put 205 1", "put 208 1").inOrder();
        assertThat(hal.log).contains("light on");
    }

    @Test
    void aLightThatDoesNotReadOffIsSwitchedOnAgain() {
        hal.getAnswers.add(1);
        assertThat(power.dark()).isFalse();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 205 1").inOrder();
        assertThat(hal.log).containsExactly("turn off screen: light not read off");
    }

    @Test
    void aRefusedOrUnreadTurnOffIsNoTurnOff() {
        hal.putAnswers.add(-1);
        assertThat(power.dark()).isFalse();
        assertThat(hal.calls).containsExactly("put 205 0", "put 205 1").inOrder();
        hal.deadGet = true;
        assertThat(power.dark()).isFalse();
    }

    @Test
    void theSleepOwnsALightThatWasTurnedOff() {
        power.dark();
        power.sleep();
        hal.calls.clear();
        power.relight();
        assertThat(hal.calls).isEmpty();
        hal.flagValue = "1";
        assertThat(power.wake()).isEqualTo(DlpWake.LIGHT);
        power.lightOn();
        assertThat(hal.calls).containsExactly("put 208 1", "put 205 1").inOrder();
    }

    /** The host asks again after a false, so one refused call of the two is enough, and a light that nobody has to bring back is no failure. */
    @Test
    void aLightThatTheVendorTookByHalvesIsAskedForAgain() {
        power.sleep();
        hal.flagValue = "1";
        power.wake();
        for (int[] answers : new int[][] {{-1, 0}, {0, -1}}) {
            for (int a : answers) hal.putAnswers.add(a);
            assertThat(power.relight()).isFalse();
        }
        hal.putAnswers.add(-1);
        assertThat(power.lightOn()).isFalse();
        power.sleep();
        hal.flagValue = "1";
        power.wake();
        assertThat(power.lightOn()).isTrue();
        power.sleep();
        hal.flagValue = "1";
        power.wake();
        hal.putAnswers.add(0);
        hal.putAnswers.add(-1);
        assertThat(power.lightOn()).isFalse();
        power.sleep();
        assertThat(power.relight()).isTrue();
    }

    @Test
    void theLightReadsOnOffOrNotAtAll() {
        hal.getAnswers.add(1);
        assertThat(power.lit()).isTrue();
        assertThat(power.lit()).isFalse();
        hal.deadGet = true;
        assertThat(power.lit()).isNull();
    }
}

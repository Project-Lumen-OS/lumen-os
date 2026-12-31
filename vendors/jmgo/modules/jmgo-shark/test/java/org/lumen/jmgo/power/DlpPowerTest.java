// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * DlpPower against the stock sequence of 1.1.52.6 (hippo PowerPolicy.onSleep / onWakeUp, DlpDisplayPolicy.setEnable;
 * services.jar JmgoPowerManager.sleep / wakeUp): the exact HAL calls, their order and count per user action. What the wake
 * has beside the stock's is the start of the chip in the dark and the look at light and lasers.
 */
class DlpPowerTest {
    private final FakeShark hal = new FakeShark();
    private final DlpPower power = hal.power();

    private List<String> calls() {
        List<String> out = List.copyOf(hal.calls);
        hal.calls.clear();
        return out;
    }

    private void slept() {
        assertThat(power.sleep(true)).isTrue();
        hal.flag = "1";
        hal.calls.clear();
        hal.log.clear();
    }

    @Test
    void sleepWritesTheFlagThenLightOffCheckedThenActuatorOff() {
        assertThat(power.sleep(true)).isTrue();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("sleep: light off, actuator off");
        assertThat(hal.enable + hal.lasers).isEqualTo(0);
    }

    /** With the flag the kernel would drop the keys of an Android that is awake again already. */
    @Test
    void aSleepThatIsOverAlreadyLeavesTheKeysAlone() {
        assertThat(power.sleep(false)).isTrue();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(power.realWake()).isTrue();
    }

    @Test
    void lightStillOnIsTriedAgainAtMostThreeTimes() {
        hal.getAnswers.add(1);
        hal.getAnswers.add(1);
        power.sleep(true);
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 205 0", "get 205", "put 205 0",
            "get 205", "put 208 0").inOrder();
    }

    @Test
    void afterThreeFailedTriesTheActuatorStillGoesOff() {
        for (int i = 0; i < 5; i++) hal.getAnswers.add(1);
        power.sleep(true);
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 205 0", "get 205", "put 205 0",
            "get 205", "put 208 0").inOrder();
        assertThat(hal.log).contains("sleep: light still on after 3 tries, actuator off");
    }

    @Test
    void aRefusedPutIsTriedAgainWithoutARead() {
        hal.putAnswers.add(-1);
        power.sleep(true);
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aReadOtherThanOneCountsAsOff() {
        hal.getAnswers.add(2);
        power.sleep(true);
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aDeadHalFailsEveryTryAndStillSendsTheActuator() {
        hal.dead = true;
        assertThat(power.sleep(true)).isTrue();
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "put 205 0", "put 205 0", "put 208 0").inOrder();
        assertThat(hal.log).contains("sleep: light still on after 3 tries, actuator off");
    }

    @Test
    void aSecondSleepSendsNothing() {
        slept();
        assertThat(power.sleep(true)).isFalse();
        assertThat(hal.calls).isEmpty();
    }

    @Test
    void theWakeStartsTheChipInTheDarkThenActuatorThenLightAndLooksAtBoth() {
        slept();
        hal.lasers = 1;
        assertThat(power.wake()).isTrue();
        assertThat(hal.calls).isEmpty();
        assertThat(power.start()).isTrue();
        assertThat(calls()).containsExactly("put 205 0");
        assertThat(hal.lasers).isEqualTo(0);
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.ON);
        assertThat(hal.calls).containsExactly("put 208 1", "put 205 1", "get 205", "get 215").inOrder();
        assertThat(hal.log).containsExactly("the light engine starts", "wake: actuator on, light on").inOrder();
    }

    /** The driver refuses the read, and the vendor says -1 for it; a freeze of 0 and of 1 are answers. */
    @Test
    void theChipIsReadyWhenItsFreezeCanBeRead() {
        hal.starting = 1;
        assertThat(power.ready()).isFalse();
        assertThat(power.ready()).isTrue();
        hal.getAnswers.add(1);
        assertThat(power.ready()).isTrue();
        hal.deadGet = true;
        assertThat(power.ready()).isFalse();
        assertThat(hal.calls).containsExactly("get 204", "get 204", "get 204", "get 204");
    }

    @Test
    void theLightComesBackOneSecondAfterTheWakeAsStockOnADlpc84xx() {
        assertThat(DlpPower.WAKE_DELAY_MS).isEqualTo(1000L);
    }

    @Test
    void wakeWithoutSleepSendsNothing() {
        assertThat(power.wake()).isFalse();
        assertThat(hal.calls).isEmpty();
    }

    /** The flag as in the stock. The lasers that were switched off in between change nothing. */
    @Test
    void aSleepBeforeTheStartSendsTheFlagAloneAndTheNextWakeLights() {
        slept();
        power.lasersOff();
        hal.calls.clear();
        assertThat(power.wake()).isTrue();
        assertThat(power.sleep(true)).isTrue();
        assertThat(calls()).containsExactly("flag 0");
        assertThat(hal.log).containsExactly("sleep before the light came back: it is off");
        assertThat(power.sleep(true)).isFalse();
        assertThat(hal.calls).isEmpty();
        assertThat(power.wake()).isTrue();
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.ON);
    }

    /** What this process has not switched off itself may be lit: a sleep then sends everything. */
    @Test
    void aSleepSwitchesOffWhereAnythingMayBeLit() {
        String[] off = {"put 205 0", "get 205", "put 208 0"};
        slept();
        power.wake();
        power.start();
        hal.calls.clear();
        power.sleep(false);
        assertThat(calls()).containsExactlyElementsIn(off).inOrder();

        for (int refused = 0; refused < 2; refused++) {         // the light, then the actuator of the sleep before
            power.wake();
            power.start();
            if (refused == 0) for (int i = 0; i < 5; i++) hal.getAnswers.add(1);
            else hal.putAnswers.addAll(List.of(0, -1));
            power.sleep(false);
            hal.getAnswers.clear();
            power.wake();
            hal.calls.clear();
            power.sleep(false);
            assertThat(calls()).containsExactlyElementsIn(off).inOrder();
        }

        DlpPower next = hal.power();                            // the app starts again
        hal.enable = 0;
        next.adopt();
        next.wake();
        hal.calls.clear();
        next.sleep(false);
        assertThat(calls()).containsExactlyElementsIn(off).inOrder();
    }

    @Test
    void aSecondWakeAsksNothing() {
        slept();
        power.wake();
        assertThat(power.wake()).isFalse();
    }

    @Test
    void theFlagFileIsTheStockKernelNode() {
        assertThat(DlpPower.WAKEUP_FLAG).isEqualTo("/sys/power/power_wakeup_flag");
    }

    /** Stock JmgoPowerManager.checkWakeUpFlagStatus: only the "0" of its own sleep is no real wake. */
    @Test
    void aWakeIsRealOnceTheKernelHasSlept() {
        power.sleep(true);
        assertThat(power.realWake()).isFalse();
        hal.flag = "1";
        assertThat(power.realWake()).isTrue();
        hal.flag = null;
        assertThat(power.realWake()).isTrue();
        hal.flag = "0";
        power.wake();
        assertThat(power.realWake()).isTrue();
    }

    @Test
    void theKeysComeBackOnlyWhereTheKernelStillDropsThem() {
        power.keysBack();
        hal.flag = null;
        power.keysBack();
        assertThat(hal.calls).isEmpty();
        hal.flag = "0";
        power.keysBack();
        assertThat(hal.calls).containsExactly("flag 1");
        assertThat(hal.log).containsExactly("the kernel still dropped the keys: on again");
    }

    @Test
    void theLasersThatAResumeLitGoOffAlone() {
        slept();
        power.keepLasersOff();
        assertThat(calls()).containsExactly("get 215");
        hal.lasers = 1;
        power.keepLasersOff();
        assertThat(calls()).containsExactly("get 215", "put 215 0").inOrder();
        assertThat(hal.lasers).isEqualTo(0);
        assertThat(hal.log).containsExactly("the lasers were lit without a picture");
        hal.deadGet = true;
        power.keepLasersOff();
        assertThat(calls()).containsExactly("get 215", "put 215 0").inOrder();
        power.lasersOff();
        assertThat(calls()).containsExactly("put 215 0");
    }

    /** The chip that a resume has not started yet must not start for it: then only the lasers go off. */
    @Test
    void anAppThatStartsInASleepTakesItOver() {
        hal.enable = 0;
        power.adopt();
        assertThat(calls()).containsExactly("get 205", "put 215 0").inOrder();
        assertThat(power.sleep(true)).isFalse();
        assertThat(power.wake()).isTrue();
    }

    @Test
    void aLightThatTheProcessBeforeLeftOnGoesOffInTheSleep() {
        power.adopt();
        assertThat(calls()).containsExactly("get 205", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("the app starts in a sleep: light off, actuator off");
        hal.deadGet = true;
        hal.enable = 1;
        power.adopt();
        assertThat(calls()).containsExactly("get 205", "put 205 0", "get 205", "put 208 0").inOrder();
    }

    @Test
    void aFailedReadCountsAsOffAsStockGetBoolean() {
        hal.deadGet = true;
        power.sleep(true);
        assertThat(hal.calls).containsExactly("flag 0", "put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("DISPLAY_IS_ENABLE: not running", "sleep: light off, actuator off")
            .inOrder();
    }

    @Test
    void everyRetryAndEveryFailedCallIsLogged() {
        hal.getAnswers.add(1);
        power.sleep(true);
        assertThat(hal.log).containsExactly("sleep: light off failed, try again", "sleep: light off, actuator off")
            .inOrder();
        hal.dead = true;
        power.wake();
        hal.log.clear();
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.REFUSED);
        assertThat(hal.log).containsExactly("DISPLAY_SET_ACTUATOR_ENABLE 1: not running",
            "DISPLAY_SET_ENABLE 1: not running", "DISPLAY_IS_ENABLE: not running", "the light was not taken",
            "DISPLAY_SET_LSR_ENABLE 0: not running").inOrder();
        hal.dead = false;
        assertThat(power.relight(false)).isEqualTo(DlpPower.Light.ON);
    }

    @Test
    void turnOffScreenIsTheLightAndThenTheActuator() {
        assertThat(power.dark()).isTrue();
        assertThat(calls()).containsExactly("put 205 0", "get 205", "put 208 0").inOrder();
        assertThat(hal.log).containsExactly("turn off screen: light off");
        assertThat(power.relight(false)).isEqualTo(DlpPower.Light.ON);
        assertThat(hal.calls).containsExactly("get 204", "put 205 1", "put 208 1", "get 205", "get 215").inOrder();
        assertThat(hal.log).contains("light on");
    }

    /** The vendor's service was away when the wake wanted to start it. */
    @Test
    void aChipThatIsNotThereStartsInTheDarkBeforeItsLight() {
        hal.putAnswers.add(-1);
        assertThat(power.start()).isFalse();
        hal.calls.clear();
        hal.starting = 1;
        assertThat(power.relight(false)).isEqualTo(DlpPower.Light.ON);
        assertThat(hal.calls).containsExactly("get 204", "put 205 0", "get 204", "put 205 1", "put 208 1", "get 205", "get 215").inOrder();
    }

    /** Its lasers would light a white wall. Only when it has had its time it gets the light all the same, for the read may be what fails. */
    @Test
    void aChipThatDoesNotComeGetsNoLight() {
        hal.starting = 2;
        assertThat(power.relight(false)).isEqualTo(DlpPower.Light.REFUSED);
        assertThat(calls()).containsExactly("get 204", "put 205 0", "get 204").inOrder();
        hal.starting = 1;
        hal.putAnswers.add(-1);
        assertThat(power.relight(false)).isEqualTo(DlpPower.Light.REFUSED);
        assertThat(calls()).containsExactly("get 204", "put 205 0").inOrder();
        hal.starting = 2;
        assertThat(power.relight(true)).isEqualTo(DlpPower.Light.ON);
        assertThat(calls()).containsExactly("get 204", "put 205 0", "get 204", "put 205 1", "put 208 1", "get 205", "get 215").inOrder();
    }

    /** The driver lights the lasers before it asks the chip, and leaves them on when the chip does not answer. */
    @Test
    void aLightThatTheChipDoesNotHaveTakesItsLasersBack() {
        for (int chip : new int[] {0, -1}) {
            hal.getAnswers.add(chip);
            assertThat(power.lightOn()).isEqualTo(DlpPower.Light.HALF);
            assertThat(calls()).containsExactly("put 208 1", "put 205 1", "get 205", "put 215 0").inOrder();
            assertThat(hal.lasers).isEqualTo(0);
        }
        hal.putAnswers.addAll(List.of(0, -1));
        hal.enable = 0;
        hal.lasers = 1;
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.REFUSED);
        assertThat(hal.lasers).isEqualTo(0);
    }

    /** The picture is there, and only the actuator or the look at the lasers fails: it stays. */
    @Test
    void aPictureThatTheChipHasIsNotSwitchedOff() {
        hal.putAnswers.add(-1);
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.REFUSED);
        hal.getAnswers.addAll(List.of(1, -1));
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.HALF);
        assertThat(hal.calls).doesNotContain("put 215 0");
        assertThat(hal.lasers).isEqualTo(1);
    }

    @Test
    void aLightThatDoesNotReadOffIsSwitchedOnAgain() {
        hal.getAnswers.add(1);
        assertThat(power.dark()).isFalse();
        assertThat(hal.calls).containsExactly("put 205 0", "get 205", "get 204", "put 205 1", "get 205", "get 215").inOrder();
        assertThat(hal.log).containsExactly("light on", "turn off screen: light not read off").inOrder();
    }

    /** In a wake whose chip has not started: the wake brings the light, and a 205 = 1 would be a white wall. */
    @Test
    void aTurnOffThatFailsLightsNoLasersWithoutAChip() {
        hal.putAnswers.add(-1);
        hal.starting = 1;
        assertThat(power.dark()).isFalse();
        assertThat(hal.calls).containsExactly("put 205 0", "get 204").inOrder();
    }

    @Test
    void aRefusedOrUnreadTurnOffIsNoTurnOff() {
        hal.putAnswers.add(-1);
        assertThat(power.dark()).isFalse();
        assertThat(hal.calls).containsExactly("put 205 0", "get 204", "put 205 1", "get 205", "get 215").inOrder();
        hal.deadGet = true;
        assertThat(power.dark()).isFalse();
    }

    /** Its way back after a failure is a light that comes on: not in a sleep. */
    @Test
    void inASleepNeitherTurnOffScreenNorItsEndSendsAnything() {
        power.dark();
        slept();
        hal.enable = 1;
        assertThat(power.dark()).isFalse();
        assertThat(power.relight(true)).isEqualTo(DlpPower.Light.ON);
        assertThat(hal.calls).isEmpty();
        assertThat(power.wake()).isTrue();
        assertThat(power.dark()).isTrue();
    }

    /** The host asks again after both, so one refused call of the two is enough. */
    @Test
    void aLightThatTheVendorTookByHalvesIsNoLight() {
        slept();
        power.wake();
        for (int[] answers : new int[][] {{-1, 0}, {0, -1}}) {
            for (int a : answers) hal.putAnswers.add(a);
            assertThat(power.lightOn()).isEqualTo(DlpPower.Light.REFUSED);
            for (int a : answers) hal.putAnswers.add(a);
            assertThat(power.relight(false)).isEqualTo(DlpPower.Light.REFUSED);
        }
        for (int[] reads : new int[][] {{0, 1}, {1, 0}, {1, -1}}) {
            for (int a : reads) hal.getAnswers.add(a);
            hal.log.clear();
            assertThat(power.lightOn()).isEqualTo(DlpPower.Light.HALF);
            assertThat(hal.log).containsExactly("the light was taken, but does not read on");
            hal.getAnswers.clear();
        }
        assertThat(power.lightOn()).isEqualTo(DlpPower.Light.ON);
    }

    @Test
    void aPictureIsLightAndLasersTogether() {
        assertThat(power.shines()).isTrue();
        hal.lasers = 0;
        assertThat(power.shines()).isFalse();
        hal.lasers = 1;
        hal.enable = 0;
        assertThat(power.shines()).isFalse();
        hal.enable = 1;
        hal.deadGet = true;
        assertThat(power.shines()).isFalse();
    }

    @Test
    void theLightReadsOnOffOrNotAtAll() {
        assertThat(power.lit()).isTrue();
        hal.enable = 0;
        assertThat(power.lit()).isFalse();
        hal.deadGet = true;
        assertThat(power.lit()).isNull();
    }
}

// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

/**
 * The light of a JMGO over the sleeps and wakes of the kernel and of Android, over a light engine that does what the driver of the KD21CN does. No way
 * may end with bare laser light or with a dark picture, and each test says what is sent on its way.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = AndroidCalls.Lock.class)
public final class DlpLightTest {
    private static final long START_MS = 2_700;
    private static final String[] OFF = {"flag 0", "put 205 0", "put 208 0"};
    /** The look at the lasers behind the start is one of the guard: the start had stopped the thread as a sleep of the kernel does. */
    private static final String[] WAKE = {"put 205 0", "put 215 0", "put 208 1", "put 205 1"};

    /**
     * The driver: a resume lights the lasers, the next write of 205 starts the chip, and until then 208 is skipped and 204 cannot be read. Each write of 205
     * gives the lasers its value before anything else.
     */
    private static final class Engine extends FakeShark {
        boolean waits;
        /** The chip does not come up: it takes nothing and answers nothing, no write starts it again, and the lasers follow 205 all the same. */
        boolean broken;
        int actuator = 1;
        /** The lasers do not follow the next writes of 205 = 1. */
        int stuck;
        /** What happens while the chip starts. */
        Runnable meanwhile = () -> { };

        @Override public int put(SharkCall call, int value) throws SharkException {
            if (call == SharkCall.DISPLAY_SET_ENABLE && waits && !dead) {
                lasers = value;
                assertWithMessage("the chip starts in the dark").that(lasers).isEqualTo(0);
                meanwhile.run();
                ShadowSystemClock.advanceBy(Duration.ofMillis(START_MS));
                waits = false;
            }
            if (call == SharkCall.DISPLAY_SET_ENABLE && broken && !dead) {
                lasers = value;
                putAnswers.add(-1);
            }
            int answer = super.put(call, value);
            if (call == SharkCall.DISPLAY_SET_ACTUATOR_ENABLE && !waits && !broken && !dead) actuator = value;
            if (call == SharkCall.DISPLAY_SET_ENABLE && value == 1 && stuck-- > 0) lasers = 0;
            return answer;
        }

        @Override public int get(SharkCall call) throws SharkException {
            boolean chip = call == SharkCall.DISPLAY_IS_FREEZE || call == SharkCall.DISPLAY_IS_ENABLE && broken;
            if (chip && (waits || broken) && !dead) getAnswers.add(-1);
            return super.get(call);
        }

        void resumed() {
            lasers = 1;
            waits = true;
            enable = 0;
        }

        boolean bare() { return lasers == 1 && (waits || broken || enable == 0); }

        boolean picture() { return !waits && !broken && enable == 1 && lasers == 1 && actuator == 1; }
    }

    private final Engine engine = new Engine();
    private DlpLight light;
    private boolean on = true;
    private int sentBack;
    /** How long the wall was white (ms). */
    private long white;

    @Before public void app() {
        AppProcess.quit("jmgo-light");
        light = new DlpLight(RuntimeEnvironment.getApplication(), engine.power());
        AndroidCalls.reset();
    }

    /** {@code ms} go by: what was sent, without the reads. */
    private List<String> sent(long ms) {
        for (long t = 0; t < ms; t += 50) {
            AppProcess.run(50, 50);
            if (engine.bare()) white += 50;
        }
        List<String> out = new ArrayList<>();
        for (String c : engine.calls) if (!c.startsWith("get ")) out.add(c);
        engine.calls.clear();
        return out;
    }

    private void screenOff() {
        on = false;
        light.onScreenOff(() -> on);
    }

    private void screenOn() {
        on = true;
        light.onScreenOn(() -> on, () -> sentBack++);
    }

    /** The kernel sleeps for a minute and something wakes it. */
    private void kernelSleeps() {
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(1));
        engine.flag = "1";
        engine.resumed();
    }

    private void slept() {
        screenOff();
        assertThat(sent(300)).containsExactlyElementsIn(OFF).inOrder();
        kernelSleeps();
    }

    private void start(boolean dark) {
        AppProcess.quit("jmgo-light");
        light = new DlpLight(RuntimeEnvironment.getApplication(), engine.power());
        light.onStart(!on, () -> on, () -> sentBack++, dark);
    }

    private void endsWithAPicture() {
        assertThat(engine.picture()).isTrue();
        assertThat(sent(20_000)).isEmpty();
        assertThat(engine.picture()).isTrue();
    }

    // ---- the kernel wakes, Android does not

    @Test public void aResumeThatWakesNobodyLeavesTheWallDark() {
        slept();
        assertThat(sent(100)).containsExactly("put 215 0");
        assertThat(white).isEqualTo(0);
        sent(700);
        engine.lasers = 1;                                      // the second time
        assertThat(sent(100)).containsExactly("put 215 0");
        assertThat(sent(60_000)).isEmpty();
        assertThat(engine.bare()).isFalse();
        assertThat(engine.waits).isTrue();
    }

    /** The driver lights them too when a suspend is given up, and uptime goes on over it. */
    @Test public void aSuspendThatTheKernelGivesUpIsAStopToo() {
        screenOff();
        sent(300);
        ShadowSystemClock.advanceBy(Duration.ofMillis(700));
        engine.resumed();
        assertThat(sent(100)).containsExactly("put 215 0");
        assertThat(engine.bare()).isFalse();
    }

    /** 140 ms between two looks may be a busy thread or a suspend that ended early: nobody can tell, so the lasers are read once a second in any case. */
    @Test public void aStopThatIsTooShortToBeSeenIsAnsweredWithinASecond() {
        screenOff();
        sent(5_000);
        ShadowSystemClock.advanceBy(Duration.ofMillis(140));
        engine.resumed();
        assertThat(sent(1_050)).containsExactly("put 215 0");
        assertThat(engine.bare()).isFalse();
    }

    /** What lights them the second time is not known, and it may come without any stop. */
    @Test public void lasersThatCameOnWithoutAStopGoOffWithinASecond() {
        slept();
        sent(4_000);
        for (int i = 0; i < 3; i++) {
            engine.lasers = 1;
            assertThat(sent(1_050)).containsExactly("put 215 0");
        }
    }

    /** The vendor was away when Android went to sleep: the light stayed on for as long as something kept the kernel awake. */
    @Test public void aSleepThatTheVendorDidNotHearIsDarkOnceItIsBack() {
        engine.dead = true;
        screenOff();
        sent(3_000);
        engine.dead = false;
        sent(1_050);
        assertThat(engine.lasers).isEqualTo(0);
        kernelSleeps();
        screenOn();
        sent(1_200);
        endsWithAPicture();
    }

    @Test public void eachResumeOfANightIsAnswered() {
        slept();
        for (int i = 0; i < 5; i++) {
            assertThat(sent(100)).containsExactly("put 215 0");
            kernelSleeps();
        }
    }

    /** The kernel stays up for the work and no longer. */
    @Test public void theWakeLockEndsWithTheWork() {
        slept();
        AndroidCalls.calls();
        sent(1_900);
        assertThat(AndroidCalls.calls().toString()).contains("hold LumenJmgoLightGuard for 2200");
        sent(300);
        assertThat(AndroidCalls.calls().toString()).contains("let go LumenJmgoLightGuard");
        sent(60_000);
        assertThat(AndroidCalls.calls()).isEmpty();
    }

    // ---- a wake

    @Test public void theLightEngineStartsASecondAfterTheWakeAndTheLightFollowsIt() {
        slept();
        sent(100);
        screenOn();
        assertThat(sent(900)).isEmpty();
        assertThat(sent(200)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
        assertThat(white).isEqualTo(0);
    }

    /** Both came with the resume: the lasers go off before the wake is a second old. */
    @Test public void aWakeRightAtTheResumeIsNotWhiteEither() {
        slept();
        screenOn();
        assertThat(sent(100)).containsExactly("put 215 0");
        sent(700);
        engine.lasers = 1;
        assertThat(sent(100)).containsExactly("put 215 0");
        assertThat(sent(300)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
        assertThat(white).isEqualTo(0);
    }

    @Test public void theLightWaitsForAChipThatIsNotThereYet() {
        slept();
        sent(100);
        screenOn();
        engine.starting = 10;
        assertThat(sent(2_000)).doesNotContain("put 205 1");
        assertThat(sent(1_200)).containsExactly("put 208 1", "put 205 1").inOrder();
        endsWithAPicture();
    }

    /** Fifteen seconds, then on all the same: dark for ever would be worse. */
    @Test public void aChipThatNeverSaysItIsReadyGetsItsLightInTheEnd() {
        slept();
        sent(100);
        screenOn();
        engine.starting = Integer.MAX_VALUE;
        assertThat(sent(12_000)).doesNotContain("put 205 1");
        assertThat(sent(3_000)).containsExactly("put 205 0", "put 205 1", "put 208 1").inOrder();
        endsWithAPicture();
    }

    /** The driver lights the lasers and only then sees that the chip is not there: the last word was a 205 = 1, and the wall stayed white for good. */
    @Test public void aLightEngineThatDoesNotComeUpLeavesNoWhiteWall() {
        slept();
        sent(100);
        engine.broken = true;
        screenOn();
        List<String> all = sent(100_000);
        int lit = all.indexOf("put 205 1");
        assertThat(all.subList(lit, lit + 3)).containsExactly("put 205 1", "put 208 1", "put 215 0").inOrder();
        assertWithMessage("once, and then no light without a chip").that(all.lastIndexOf("put 205 1")).isEqualTo(lit);
        assertThat(sent(60_000)).isEmpty();
        assertThat(engine.lasers).isEqualTo(0);
        assertThat(white).isEqualTo(0);
        screenOff();
        sent(300);
        engine.broken = false;                                  // the next resume of the kernel gives it a new start
        kernelSleeps();
        screenOn();
        sent(1_200);
        endsWithAPicture();
    }

    /** It is asked every second whether it is there now. */
    @Test public void aLightEngineThatComesUpLateIsLit() {
        slept();
        sent(100);
        engine.broken = true;
        screenOn();
        sent(30_000);
        engine.broken = false;
        assertThat(sent(1_100)).containsExactly("put 205 1", "put 208 1").inOrder();
        endsWithAPicture();
        assertThat(white).isEqualTo(0);
    }

    @Test public void aDisplayThatIsNotOnGetsNoLight() {
        slept();
        sent(100);
        light.onScreenOn(() -> on, () -> sentBack++);
        assertThat(sent(5_000)).isEmpty();
        on = true;
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
    }

    /** A second later the light is sent again, light first, as at the end of "Turn off screen". */
    @Test public void aLightWithoutLasersIsSentAgain() {
        slept();
        sent(100);
        screenOn();
        engine.stuck = 2;
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        assertThat(engine.lasers).isEqualTo(0);
        assertThat(sent(2_100)).containsExactly("put 205 1", "put 208 1", "put 205 1", "put 208 1").inOrder();
        endsWithAPicture();
    }

    @Test public void aLightThatNeverReadsOnIsNotSentForEver() {
        slept();
        sent(100);
        screenOn();
        engine.stuck = Integer.MAX_VALUE;
        sent(1_100);
        assertThat(sent(60_000)).hasSize(2 * (DlpLight.HALF_TRIES - 1));
    }

    /** The vendor's service starts again just then: the projector stayed dark until the next sleep. */
    @Test public void aVendorThatDoesNotAnswerIsAskedAgain() {
        slept();
        engine.dead = true;
        screenOn();
        assertThat(sent(5_000)).doesNotContain("put 205 1");
        engine.dead = false;
        assertWithMessage("the lasers of the resume first").that(sent(1_100)).containsExactly("put 215 0", "put 205 0", "put 215 0", "put 208 1", "put 205 1").inOrder();
        endsWithAPicture();
    }

    /** Longer than a light engine is waited for: the first call that it takes still starts the engine in the dark. */
    @Test public void aVendorThatIsAwayForLongIsAskedAgainToo() {
        slept();
        engine.dead = true;
        screenOn();
        assertThat(sent(20_000)).contains("put 205 1");
        engine.dead = false;
        assertThat(sent(1_100)).containsExactly("put 205 0", "put 205 1", "put 208 1").inOrder();
        endsWithAPicture();
    }

    // ---- a sleep right after a wake

    /** Nothing but the flag, which every sleep of the stock writes: the light is still off, and a 205 = 0 would only start the engine. */
    @Test public void aSleepBeforeTheLightEngineStartsSendsOnlyTheFlag() {
        slept();
        sent(100);
        screenOn();
        sent(500);
        screenOff();
        assertThat(sent(9_900)).containsExactly("flag 0");
        assertThat(sent(50_000)).containsExactly("flag 1");
        screenOn();
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
    }

    /** Its suspend is given up, and the vendor presses the power key: the projector came on by itself right after the user had switched it off. */
    @Test public void aSleepRightAfterAWakeIsNotEndedByAWakeThatIsNone() {
        slept();
        sent(100);
        screenOn();
        sent(500);
        screenOff();
        sent(300);
        ShadowSystemClock.advanceBy(Duration.ofMillis(700));
        engine.resumed();
        screenOn();
        assertThat(sent(200)).containsExactly("put 215 0");
        assertThat(sentBack).isEqualTo(1);
    }

    @Test public void aSleepWhileTheLightEngineStartsEndsInTheDark() {
        slept();
        sent(100);
        screenOn();
        engine.meanwhile = this::screenOff;
        assertThat(sent(1_100)).containsExactly("put 205 0", "put 215 0", "flag 0", "put 205 0", "put 208 0").inOrder();
        assertThat(sent(5_000)).isEmpty();
        assertThat(engine.lasers + engine.actuator).isEqualTo(0);
        engine.meanwhile = () -> { };
        kernelSleeps();
        sent(100);
        screenOn();
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
    }

    /** Off and on again within the start: Android is awake when the app hears of it, so its keys stay and the light comes. */
    @Test public void aSleepAndAWakeWhileTheLightEngineStartsEndInAPicture() {
        slept();
        sent(100);
        screenOn();
        engine.meanwhile = () -> {
            screenOff();
            screenOn();
        };
        assertThat(sent(1_100)).containsExactly("put 205 0", "put 215 0", "put 205 0", "put 208 0").inOrder();
        assertThat(sent(1_000)).containsExactly("put 205 0", "put 208 1", "put 205 1").inOrder();
        endsWithAPicture();
        assertThat(sentBack).isEqualTo(0);
    }

    @Test public void aSleepEndsTheTries() {
        slept();
        engine.dead = true;
        screenOn();
        sent(20_000);
        screenOff();
        engine.dead = false;
        assertThat(sent(5_000)).doesNotContain("put 205 1");
        assertThat(engine.bare()).isFalse();
    }

    // ---- "Turn off screen"

    /** Refused, and what should have left the picture as it was got lost too: nobody looked, and the picture stayed dark. */
    @Test public void aTurnOffThatFailsLeavesAPicture() {
        engine.getAnswers.add(1);                               // 205 does not read off
        engine.getAnswers.add(-1);                              // and the freeze cannot be read
        List<Boolean> done = new ArrayList<>();
        light.turnOff(done::add);
        assertThat(sent(100)).containsExactly("put 205 0");
        assertThat(done).containsExactly(false);
        assertThat(sent(1_000)).containsExactly("put 205 1", "put 208 1").inOrder();
        endsWithAPicture();
    }

    @Test public void aScreenThatIsOffBeforeTheSleepIsLitByTheWake() {
        List<Boolean> done = new ArrayList<>();
        light.turnOff(done::add);
        assertThat(sent(100)).containsExactly("put 205 0", "put 208 0").inOrder();
        assertThat(done).containsExactly(true);
        slept();
        sent(100);
        screenOn();
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
    }

    @Test public void turnOffScreenInAWakeStaysDarkUntilItsEnd() {
        slept();
        sent(100);
        screenOn();
        sent(500);
        light.turnOff(off -> { });
        assertThat(sent(5_000)).containsExactly("put 205 0", "put 208 0").inOrder();
        List<String> lit = new ArrayList<>();
        light.turnOn(() -> lit.add("lit"));
        assertThat(sent(100)).containsExactly("put 205 1", "put 208 1").inOrder();
        assertThat(lit).containsExactly("lit");
        endsWithAPicture();
    }

    /** The wake brings the light, and who waits for it hears of it then. */
    @Test public void theEndOfTurnOffScreenWaitsForAWakeThatIsUnderWay() {
        slept();
        sent(100);
        screenOn();
        List<String> lit = new ArrayList<>();
        light.turnOn(() -> lit.add("lit"));
        assertThat(sent(900)).isEmpty();
        assertThat(lit).isEmpty();
        assertThat(sent(200)).containsExactlyElementsIn(WAKE).inOrder();
        assertThat(lit).containsExactly("lit");
    }

    @Test public void turnOffScreenAndItsEndSendNothingInASleep() {
        slept();
        sent(100);
        List<Boolean> done = new ArrayList<>();
        light.turnOff(done::add);
        light.turnOn(() -> { });
        assertThat(sent(5_000)).isEmpty();
        assertThat(done).containsExactly(false);
    }

    // ---- the app dies and starts again

    @Test public void theFirstStartOfABootSendsNothing() {
        engine.enable = 0;
        start(false);
        AppProcess.run(5_000, 50);
        assertThat(engine.calls).isEmpty();
    }

    @Test public void anAppThatStartsInASleepKeepsTheLasersOffAndLightsTheWake() {
        slept();
        start(false);
        assertThat(sent(100)).containsExactly("put 215 0");
        kernelSleeps();
        assertThat(sent(100)).containsExactly("put 215 0");
        screenOn();
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
    }

    /** The process before it had seen the wake and not lit it, or neither the sleep nor the wake. */
    @Test public void anAppThatStartsInAnUnfinishedWakeFinishesIt() {
        slept();
        on = true;
        start(false);
        assertThat(sent(100)).containsExactly("put 215 0");
        assertThat(sent(1_000)).containsExactlyElementsIn(WAKE).inOrder();
        endsWithAPicture();
    }

    /** The vendor's service and the app had both started again beside a picture. Nobody knows what is lit then, so the sleep sends all of its calls. */
    @Test public void aSleepBesideAStartThatCouldReadNothingSwitchesEverythingOff() {
        slept();
        sent(100);
        screenOn();
        sent(3_000);
        engine.dead = true;
        start(false);
        sent(500);
        engine.dead = false;
        screenOff();
        assertThat(sent(300)).containsExactlyElementsIn(OFF).inOrder();
        assertThat(engine.enable + engine.lasers + engine.actuator).isEqualTo(0);
    }

    @Test public void aSleepBesideThatStartEndsInTheDark() {
        slept();
        on = true;
        start(false);
        sent(500);
        screenOff();
        assertThat(sent(9_000)).containsAtLeastElementsIn(OFF).inOrder();
        assertThat(engine.enable + engine.lasers).isEqualTo(0);
    }

    @Test public void anAppThatStartsBesideALightLeavesIt() {
        slept();
        sent(100);
        screenOn();
        sent(3_000);
        start(false);
        assertThat(sent(5_000)).isEmpty();
        light.turnOff(off -> { });
        sent(100);
        start(true);
        assertThat(sent(5_000)).isEmpty();
        assertThat(engine.enable).isEqualTo(0);
    }

    // ---- a wake that the kernel does not know

    @Test public void aWakeWithoutASleepOfTheKernelGoesBackToSleep() {
        screenOff();
        sent(300);
        screenOn();
        sent(50);
        assertThat(sentBack).isEqualTo(0);
        sent(100);
        assertThat(sentBack).isEqualTo(1);
        screenOff();
        assertThat(sent(3_000)).isEmpty();
        kernelSleeps();
        sent(100);
        screenOn();
        assertThat(sent(1_100)).containsExactlyElementsIn(WAKE).inOrder();
        assertThat(sentBack).isEqualTo(1);
    }

    /**
     * A unit whose flag reads 0 behind a sleep that the clock ended, as was measured once. The vendor's press of the power key wakes Android each time, and nothing is lit.
     * When something keeps the kernel awake then, the remote works again after ten seconds: with the 0 it was dead.
     */
    @Test public void aWakeByTheClockThatLeavesTheFlagLightsNothingAndTheRemoteStillWorks() {
        screenOff();
        sent(300);
        for (int night = 1; night <= 3; night++) {
            ShadowSystemClock.simulateDeepSleep(Duration.ofHours(1));
            engine.resumed();
            screenOn();
            assertThat(sent(200)).containsExactly("put 215 0");
            assertThat(sentBack).isEqualTo(night);
            screenOff();
            assertThat(sent(5_000)).isEmpty();
            assertThat(engine.bare()).isFalse();
        }
        assertThat(sent(30_000)).containsExactly("flag 1");
        screenOn();
        sent(1_200);
        endsWithAPicture();
        assertThat(sentBack).isEqualTo(3);
    }

    @Test public void anAndroidThatDoesNotGoBackToSleepIsAwake() {
        screenOff();
        sent(300);
        screenOn();
        assertThat(sent(2_000)).isEmpty();
        assertThat(sent(200)).containsExactly("flag 1");
        assertThat(sent(1_000)).containsExactly("put 205 0", "put 208 1", "put 205 1").inOrder();
        endsWithAPicture();
    }

    /** Something keeps the kernel awake: without its keys nobody could wake the projector. */
    @Test public void aKernelThatDoesNotSleepTakesKeysAgain() {
        screenOff();
        assertThat(sent(9_900)).containsExactlyElementsIn(OFF).inOrder();
        assertThat(sent(400)).containsExactly("flag 1");
        screenOn();
        assertThat(sent(1_100)).containsExactly("put 205 0", "put 208 1", "put 205 1").inOrder();
        assertThat(sentBack).isEqualTo(0);
        endsWithAPicture();
    }

    @Test public void aSuspendThatIsGivenUpHoldsTheKeysBackOnceMore() {
        screenOff();
        sent(9_000);
        ShadowSystemClock.advanceBy(Duration.ofMillis(700));
        assertThat(sent(9_000)).containsExactly("put 215 0");
        assertThat(sent(1_500)).containsExactly("flag 1");
    }

    /** Android tells of the end of the display late: it may be on again, and then the kernel must not drop the keys. */
    @Test public void aQuickWakeKeepsItsKeys() {
        light.onScreenOff(() -> true);
        assertThat(sent(100)).containsExactly("put 205 0", "put 208 0").inOrder();
        screenOn();
        assertThat(sent(1_100)).containsExactly("put 205 0", "put 208 1", "put 205 1").inOrder();
        endsWithAPicture();

        int[] looks = {0};
        light.onScreenOff(() -> looks[0]++ > 0);                // the key came through right before the flag
        assertThat(sent(100)).containsExactly("flag 0", "put 205 0", "put 208 0", "flag 1").inOrder();
        screenOn();
        assertThat(sent(1_100)).contains("put 205 1");
        assertThat(sentBack).isEqualTo(0);
    }
}

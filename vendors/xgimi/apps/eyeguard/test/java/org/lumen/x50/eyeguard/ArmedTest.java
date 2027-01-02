// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.x50.eyeguard.Given.PID;
import static org.lumen.x50.eyeguard.Given.SIGNAL;
import static org.lumen.x50.eyeguard.Given.START;
import static org.lumen.x50.eyeguard.Given.STARTED;
import static org.lumen.x50.eyeguard.Given.VENDOR;
import static org.lumen.x50.eyeguard.Given.WINDOW_END;
import static org.lumen.x50.eyeguard.Given.handshake;
import static org.lumen.x50.eyeguard.Given.told;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Whether the vendor looks for people in front of the lens, from what an app can see of it. Whatever is not known ends as "nobody looks": the vendor
 * waits 300 s for its boot signal and then gives up for good, so a wrong "yes" leaves the light on in somebody's eyes.
 */
final class ArmedTest {
    private static void yes(Armed a, String why) {
        assertThat(a.toString()).isEqualTo("ARMED (" + why + ")");
        assertThat(a.armed()).isTrue();
        assertThat(a.notArmed()).isFalse();
        assertThat(a.off()).isFalse();
        assertThat(a.cause).isEqualTo(BlankCause.NONE);
    }

    private static void wait(Armed a, String why) {
        assertThat(a.toString()).isEqualTo("PENDING (" + why + ")");
        assertThat(a.armed()).isFalse();
        assertThat(a.notArmed()).isFalse();
        assertThat(a.off()).isFalse();
        assertThat(a.cause).isEqualTo(BlankCause.NONE);
    }

    private static void no(Armed a, BlankCause cause, String why) {
        assertThat(a.toString()).isEqualTo("NOT_ARMED (" + why + ")");
        assertThat(a.notArmed()).isTrue();
        assertThat(a.armed()).isFalse();
        assertThat(a.off()).isFalse();
        assertThat(a.cause).isEqualTo(cause);
    }

    // ------------------------------------------------------------------ the boot signal
    @Test
    void theBootSignalCountsUntilTheVendorStopsWaiting() {
        yes(Armed.of(60_000, START, PID, told(SIGNAL, 2)), "boot signal 20 s after the vendor start, 33 -> 2");
        yes(Armed.of(900_000, START, PID, told(WINDOW_END, 2)), "boot signal 270 s after the vendor start, 33 -> 2");
        no(Armed.of(900_000, START, PID, told(WINDOW_END + 1_000, 2)), BlankCause.LATE, "boot signal 271 s after the vendor start");
        no(Armed.of(900_000, START, PID, told(WINDOW_END + 1, 2)), BlankCause.LATE, "boot signal 270 s after the vendor start");
        assertWithMessage("the vendor waits 3000 times 100 ms, less what the clocks may differ").that(Armed.WINDOW_MS).isAtMost(300_000 - 30_000);
        yes(Armed.of(60_000, "1000000", PID, told(0, 2)), "boot signal 0 s after the vendor start, 33 -> 2");
    }

    @Test
    void untilTheSignalIsSentThePictureStaysAsOnTheStock() {
        wait(Armed.of(WINDOW_END, START, PID, told(-1, -1)), "boot signal not sent yet");
        no(Armed.of(WINDOW_END + 1, START, PID, told(-1, -1)), BlankCause.LATE, "no boot signal 270 s after the vendor start");
        Handshake.Status lost = told(-1, -1);
        lost.gaveUp = true;
        no(Armed.of(20_000, START, PID, lost), BlankCause.NO_ANSWER, "the boot signal could not be delivered");
    }

    /** A vendor program that was started again waits for a signal that nobody sends any more. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"999", "", " ", "4530"})
    void anotherProcessOfTheVendorNeverGotTheSignal(String now) {
        no(Armed.of(60_000, START, now, told(SIGNAL, 2)), BlankCause.RESTARTED, "xgimi_middle pid 453 -> " + now);
        no(Armed.of(60_000, START, now, told(SIGNAL, -1)), BlankCause.RESTARTED, "xgimi_middle pid 453 -> " + now);
    }

    @Test
    void aProcessThatNobodyKnewIsNoneToCompareWith() {
        Handshake.Status s = told(SIGNAL, 2);
        s.pidAtStop = "";
        no(Armed.of(60_000, START, "", s), BlankCause.RESTARTED, "xgimi_middle pid  -> ");
        s.pidAtStop = null;
        no(Armed.of(60_000, START, PID, s), BlankCause.RESTARTED, "xgimi_middle pid null -> 453");
        s.pidAtStop = " 453\n";
        assertThat(Armed.of(60_000, START, "453 ", s).armed()).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "x", "0", "-4000000000", "999999"})
    void withoutTheStartOfTheVendorNothingIsProven(String start) {
        String why = "no start time of xgimi_middle (" + start + ")";
        Detector.Track steady = steady(20_000, 60_000);
        no(Armed.of(60_000, start, PID, told(SIGNAL, 2)), BlankCause.NO_ANSWER, why);
        no(Armed.withDetector(handshake(60_000), 60_000, start, -1, steady), BlankCause.NO_ANSWER, why);
        assertThat(Armed.withSwitch(handshake(60_000), "", -1, 0, 60_000, start).cause).isEqualTo(BlankCause.NO_ANSWER);
    }

    // ------------------------------------------------------------------ what the vendor says of it
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void theVendorHasToSayThatItKnows(int state) {
        no(Armed.of(60_000, START, PID, told(SIGNAL, state)), BlankCause.NOT_CONFIRMED, "33 getBootAnimState -> " + state);
    }

    /** A busy boot loses a question now and then, which once turned the picture off for nothing. */
    @Test
    void aLostAnswerIsAskedAgainForAWhile() {
        Handshake.Status s = told(SIGNAL, -1);
        wait(Armed.of(SIGNAL + 600, START, PID, s), "boot signal delivered, 33 getBootAnimState not read yet");
        s.unreadable = 4;
        wait(Armed.of(SIGNAL + 9_000, START, PID, s), "33 getBootAnimState unreadable (4/5), reading again");
        wait(Armed.of(WINDOW_END, START, PID, s), "33 getBootAnimState unreadable (4/5), reading again");
        no(Armed.of(WINDOW_END + 1, START, PID, s), BlankCause.NO_ANSWER, "33 getBootAnimState not read 270 s after the vendor start");
        s.seen = true;                                                             // hours later, one of the looks of every minute
        wait(Armed.of(9_000_000, START, PID, s), "33 getBootAnimState unreadable (4/5), reading again");
        s.unreadable = 5;
        no(Armed.of(9_000_000, START, PID, s), BlankCause.NO_ANSWER, "33 getBootAnimState unreadable 5 times in a row");
        s.unreadable = 9;
        no(Armed.of(SIGNAL + 12_000, START, PID, s), BlankCause.NO_ANSWER, "33 getBootAnimState unreadable 9 times in a row");
    }

    // ------------------------------------------------------------------ the program that looks for people
    private static Detector.Track steady(long from, long now) {
        Detector.Track d = new Detector.Track("hd_server2");
        d.observe(from, "running", "2949", STARTED);
        d.observe(now, "running", "2949", STARTED);
        return d;
    }

    private static Armed with(Detector.Track d, long now) { return Armed.withDetector(handshake(now), now, START, -1, d); }

    @Test
    void theDetectorHasToRunForAWhile() {
        wait(with(steady(20_000, 31_999), 31_999), "hd_server2 pid 2949 up for 11 s only");
        yes(with(steady(20_000, 32_000), 32_000), "boot signal 20 s after the vendor start, 33 -> 2, hd_server2 pid 2949 up 12 s");
    }

    /** One boot had the signal, the drawer and the right answer, but no detector, and an older rule was content with that. */
    @Test
    void aDetectorThatNeverStartsIsNoneAfterHalfAMinute() {
        Detector.Track none = new Detector.Track("hd_server2");
        none.observe(20_000, "", "", "");
        wait(with(none, VENDOR + 30_000), "human detection server hd_server2 not started yet");
        no(with(none, VENDOR + 30_001), BlankCause.DETECTOR_MISSING, "human detection server hd_server2 never started (30 s after the vendor start)");
    }

    /** init starts it again every 5 s early in a boot, which is as on the stock, but not for ever. */
    @Test
    void aDetectorThatDoesNotSettleIsNoneAfterTheBoot() {
        Detector.Track d = new Detector.Track("hd_server2");
        d.observe(20_000, "running", "1952", STARTED);
        d.observe(25_000, "restarting", "", STARTED);
        wait(with(d, 40_000), "hd_server2 not running");
        wait(with(d, WINDOW_END), "hd_server2 not running");
        no(with(d, WINDOW_END + 1), BlankCause.DETECTOR_UNSTEADY, "human detection server not running steadily: hd_server2 not running, 0 stop(s) in 10 min");
        d.observe(WINDOW_END + 1, "running", "9999", STARTED);
        assertThat(with(d, WINDOW_END + 1).why).contains("hd_server2 pid 9999 up for 0 s only");
        no(with(d, WINDOW_END + 5_001), BlankCause.DETECTOR_UNSTEADY, "human detection server not running steadily: hd_server2 pid 9999 up for 5 s only, 0 stop(s) in 10 min");
    }

    @Test
    void aDetectorThatIsComingBackIsSaidDifferently() {
        no(Given.blind(BlankCause.DETECTOR_RESTARTED), BlankCause.DETECTOR_RESTARTED,
                "human detection server not running steadily: hd_server2 not running, 1 stop(s) in 10 min (restarting, back once it runs steadily)");
        no(Given.blind(BlankCause.DETECTOR_UNSTEADY), BlankCause.DETECTOR_UNSTEADY, "human detection server not running steadily: hd_server2 not running, 1 stop(s) in 10 min");
    }

    /** They do not change what the user is told, but a problem report shows a loop by them. */
    @Test
    void theLogCountsTheStops() {
        Detector.Track d = steady(380_000, 399_000);
        for (long t = 400_000; t <= 450_000; t += 5_000) d.observe(t, "running", String.valueOf(t / 1_000), STARTED);
        assertThat(with(d, 440_000).why).contains(" 3 stop(s) in 10 min (restarting");
        assertThat(with(d, 450_000).why).endsWith(" 3 stop(s) in 10 min");
    }

    /** Old stops count neither for the reason nor in the log. */
    @Test
    void onlyTheStopsOfTheLastTenMinutesAreSaid() {
        Detector.Track d = steady(20_000, 60_000);
        d.observe(400_000, "running", "3001", STARTED);
        d.observe(500_000, "running", "3001", STARTED);
        d.observe(1_000_001, "restarting", "", STARTED);
        assertThat(with(d, 1_000_001).why).contains(" 1 stop(s) in 10 min (restarting");
        assertThat(with(d, 1_000_000).why).contains(" 2 stop(s) in 10 min (restarting");
    }

    @Test
    void theDetectorDoesNotReplaceTheHandshake() {
        Detector.Track d = steady(20_000, 32_000);
        Armed blind = Armed.of(32_000, START, PID, told(SIGNAL, 1)), waiting = Armed.of(32_000, START, PID, told(-1, -1));
        assertThat(Armed.withDetector(blind, 32_000, START, -1, d)).isSameInstanceAs(blind);
        assertThat(Armed.withDetector(waiting, 32_000, START, -1, d)).isSameInstanceAs(waiting);
    }

    /** RS30, MIRA and AURA: the vendor program itself looks for people. Their stock has no detector to wait for, and waiting for it once covered every RS30. */
    @Test
    void whereTheVendorProgramLooksItselfTheHandshakeIsEnough() {
        Detector.Track inside = new Detector.Track("");
        yes(with(inside, 40_000), "boot signal 20 s after the vendor start, 33 -> 2, detection runs inside xgimi_middle (no detector service on this model)");
        yes(with(inside, 9_000_000), "boot signal 20 s after the vendor start, 33 -> 2, detection runs inside xgimi_middle (no detector service on this model)");
        Armed blind = Given.blind(BlankCause.RESTARTED), waiting = Given.pending();
        assertThat(Armed.withDetector(blind, 60_000, START, -1, inside)).isSameInstanceAs(blind);
        assertThat(Armed.withDetector(waiting, 20_000, START, -1, inside)).isSameInstanceAs(waiting);
    }

    // ------------------------------------------------------------------ switched on again by the user
    /** The vendor starts its detector only then, so its time to start begins there and the picture stays on. */
    @Test
    void aDetectorThatIsSwitchedOnGetsItsTime() {
        long on = 600_000;
        Detector.Track none = new Detector.Track("hd_server2");
        wait(Armed.withDetector(handshake(on), on + 30_000, START, on, none), "human detection server hd_server2 not started yet");
        no(Armed.withDetector(handshake(on), on + 30_001, START, on, none), BlankCause.DETECTOR_MISSING,
                "human detection server hd_server2 never started (30 s after the switch was turned on)");
        Detector.Track back = steady(20_000, 60_000);
        back.observe(500_000, "stopped", "", STARTED);
        wait(Armed.withDetector(handshake(on), on + 42_000, START, on, back), "hd_server2 not running");
        no(Armed.withDetector(handshake(on), on + 42_001, START, on, back), BlankCause.DETECTOR_UNSTEADY,
                "human detection server not running steadily: hd_server2 not running, 0 stop(s) in 10 min");
        back.observe(on + 29_000, "running", "9001", STARTED);
        yes(Armed.withDetector(handshake(on), on + 41_000, START, on, back), "boot signal 20 s after the vendor start, 33 -> 2, hd_server2 pid 9001 up 12 s");
    }

    /** Switched off, the vendor stops its detector itself: that is no stop from which it comes back. */
    @Test
    void aStopFromBeforeTheSwitchOnPromisesNothing() {
        long on = 600_000;
        Detector.Track off = steady(20_000, 599_000);
        off.observe(on - 1, "stopped", "", STARTED);
        wait(Armed.withDetector(handshake(on), on + 42_000, START, on, off), "hd_server2 not running");
        assertThat(Armed.withDetector(handshake(on), on + 42_001, START, on, off).cause).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
    }

    @Test
    void aSwitchFromBeforeTheVendorStartedSaysNothing() {
        Detector.Track none = new Detector.Track("hd_server2");
        for (long on : new long[] {-1, 1_000, VENDOR}) {
            wait(Armed.withDetector(handshake(34_000), VENDOR + 30_000, START, on, none), "human detection server hd_server2 not started yet");
            no(Armed.withDetector(handshake(34_001), VENDOR + 30_001, START, on, none), BlankCause.DETECTOR_MISSING,
                    "human detection server hd_server2 never started (30 s after the vendor start)");
        }
    }

    // ------------------------------------------------------------------ the switch of the user
    /** Off is the choice of the user, whatever else is wrong: the stock looks for nobody then and leaves the picture on. */
    @Test
    void switchedOffThereIsNothingToGuard() {
        for (Armed h : new Armed[] {Given.armed(), Given.pending(), Given.blind(BlankCause.RESTARTED)}) {
            for (String property : new String[] {"", "true", "false"}) {
                Armed a = Armed.withSwitch(h, property, 0, 0, 60_000, START);
                assertThat(a.toString()).isEqualTo("OFF (eye protection switched off by the user (62 getHumanDetectOnOff -> false))");
                assertThat(a.off()).isTrue();
                assertThat(a.notArmed()).isFalse();
                assertThat(a.armed()).isFalse();
                assertThat(a.cause).isEqualTo(BlankCause.NONE);
            }
        }
    }

    @Test
    void switchedOnTheRestDecides() {
        for (Armed h : new Armed[] {Given.armed(), Given.pending(), Given.blind(BlankCause.RESTARTED)}) {
            for (String property : new String[] {"", null, "true", " true "}) assertThat(Armed.withSwitch(h, property, 1, 0, 60_000, START)).isSameInstanceAs(h);
        }
    }

    /** Each system keeps the property in its own data, so an older "false" was still there after the user had switched on in the stock, and the picture went dark. */
    @ParameterizedTest
    @ValueSource(strings = {"false", "0", "x"})
    void theVendorsSwitchCountsAndNotThePropertyOfOneSystem(String property) {
        yes(Armed.withSwitch(Given.armed(), property, 1, 0, 60_000, START),
                "boot signal 20 s after the vendor start, 33 -> 2, 62 on (persist.sys.humandetect.enable=" + property + " in this system's /data ignored)");
        for (Armed h : new Armed[] {Given.pending(), Given.blind(BlankCause.RESTARTED)}) assertThat(Armed.withSwitch(h, property, 1, 0, 60_000, START)).isSameInstanceAs(h);
        wait(Armed.withSwitch(Given.armed(), property, -1, 0, 60_000, START), "eye protection switch (62 getHumanDetectOnOff) not read yet");
    }

    /** A switch that cannot be read may be on. */
    @Test
    void aSwitchThatNobodyCanReadIsNoSwitchOff() {
        wait(Armed.withSwitch(Given.armed(), "false", -1, 4, WINDOW_END, START), "eye protection switch (62 getHumanDetectOnOff) not read yet");
        no(Armed.withSwitch(Given.armed(), "false", -1, 5, 60_000, START), BlankCause.NO_ANSWER, "62 getHumanDetectOnOff unreadable 5 times in a row");
        no(Armed.withSwitch(Given.armed(), "", -1, 4, WINDOW_END + 1, START), BlankCause.NO_ANSWER, "62 getHumanDetectOnOff not read 270 s after the vendor start");
        Armed blind = Given.blind(BlankCause.NOT_CONFIRMED);
        assertThat(Armed.withSwitch(blind, "", -1, 5, 60_000, START)).isSameInstanceAs(blind);
        wait(Armed.withSwitch(Given.armed(), "", -1, 0, 60_000, "1000000"), "eye protection switch (62 getHumanDetectOnOff) not read yet");
    }
}

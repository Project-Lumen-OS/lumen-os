// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.x50.eyeguard.Given.CARD_MODEL;
import static org.lumen.x50.eyeguard.Given.DIED;
import static org.lumen.x50.eyeguard.Given.DRAWER;
import static org.lumen.x50.eyeguard.Given.GONE;
import static org.lumen.x50.eyeguard.Given.armed;
import static org.lumen.x50.eyeguard.Given.blind;
import static org.lumen.x50.eyeguard.Given.off;
import static org.lumen.x50.eyeguard.Given.pending;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;

/**
 * When the picture is covered, when it comes back and what the user is told: the watch looks once a second, and the real action ({@link Enforce}) is
 * done on a window that the test plays. Each test names what happens with its second.
 */
final class GuardTest {
    private final Guard guard = new Guard();
    private final List<String> seen = new ArrayList<>();

    private NuiState drawer = DRAWER;
    private Armed state = armed();
    private boolean booted = true;
    /** The second of the next look. */
    private int now;

    /** The window over the picture; whether it comes and goes when it is asked to; whether anybody answers at all; the mode of the user (0 the mask, 1 the whole picture). */
    private boolean covered, comes = true, goes = true, answers = true;
    private int mode;
    /** The action hangs: its end comes when the test says so. */
    private boolean hangs;
    private Enforce.Outcome late;

    private final Enforce.Hal screen = new Enforce.Hal() {
        @Override public int mode() {
            if (!answers) throw new IllegalStateException("gone");
            return mode;
        }

        @Override public boolean pictureShown() {
            if (!answers) throw new IllegalStateException("gone");
            return !covered;
        }

        @Override public boolean coverPicture() {
            covered = comes;
            return true;
        }

        @Override public boolean uncoverPicture() {
            covered = !goes;
            return true;
        }
    };

    private void note(Guard.Step st) {
        if (st.notice() != null) {
            assertThat(st.reason()).isNotNull();
            seen.add(now + " " + st.notice() + " " + (st.cause() != BlankCause.NONE ? st.cause() : st.reason().kind()));
        } else {
            assertThat(st.reason()).isNull();
            assertThat(st.cause()).isEqualTo(BlankCause.NONE);
        }
        if (st.dismiss()) seen.add(now + " over");
        assertThat(st.action() != Action.NONE || st.notice() != null || st.dismiss() || st == Guard.Step.NONE).isTrue();
    }

    /** Looks every second, until before this one. */
    private void until(int second) {
        for (; now < second; now++) {
            Guard.Step st = guard.tick(drawer, state, booted, now * 1_000L);
            note(st);
            if (st.action() == Action.NONE) continue;
            seen.add(now + (st.action() == Action.MODE ? " mode?" : " " + st.action().name().toLowerCase(Locale.ROOT)));
            Enforce.Outcome o = Enforce.run(screen, st.action());
            if (hangs) late = o;
            else note(guard.done(o, now * 1_000L));
        }
    }

    /** What has happened since the last question. */
    private void happened(String... what) {
        assertThat(seen).containsExactlyElementsIn(what).inOrder();
        seen.clear();
    }

    /** The picture is covered since second 0, and the user knows why. */
    private void blindFor(BlankCause why) {
        state = blind(why);
        until(20);
        happened("0 cover", "10 BLANKED " + why);
        assertThat(guard.blanked()).isTrue();
        assertThat(guard.coverWanted()).isTrue();
    }

    // ------------------------------------------------------------------ nothing to do
    @Test
    void aGuardedPictureIsLeftAlone() {
        booted = false;
        drawer = NuiState.of("ok", "", "", false);
        state = pending();
        until(30);
        booted = true;
        drawer = DRAWER;
        until(60);
        state = armed();
        until(900);
        happened();
        assertThat(guard.blanked()).isFalse();
        assertThat(guard.coverWanted()).isFalse();
    }

    // ------------------------------------------------------------------ nobody looks for people
    @Test
    void whenNobodyLooksThePictureIsCoveredAtOnceAndTheReasonSaidOnce() {
        blindFor(BlankCause.LATE);
        until(200);
        happened("60 cover", "120 cover", "180 cover");
        assertThat(covered).isTrue();
    }

    /** The cover never waits for the start, its words do. */
    @Test
    void theWordsWaitForTheStart() {
        booted = false;
        state = blind(BlankCause.NOT_CONFIRMED);
        until(30);
        happened("0 cover");
        booted = true;
        until(45);
        happened("40 BLANKED NOT_CONFIRMED");
    }

    @Test
    void theLatestReasonIsSaid() {
        state = blind(BlankCause.LATE);
        until(1);
        state = blind(BlankCause.RESTARTED);
        until(2);
        state = pending();
        until(20);
        happened("0 cover", "10 BLANKED RESTARTED");
    }

    /** That the picture comes back by itself is a promise. When it does not hold any more, the user hears of it, but never the other way round. */
    @Test
    void aPromiseThatDoesNotHoldIsTakenBack() {
        blindFor(BlankCause.DETECTOR_RESTARTED);
        until(30);
        state = blind(BlankCause.DETECTOR_UNSTEADY);
        until(40);
        happened("30 BLANKED DETECTOR_UNSTEADY");
        state = blind(BlankCause.DETECTOR_RESTARTED);
        until(50);
        state = blind(BlankCause.RESTARTED);
        until(59);
        happened();
    }

    @Test
    void theNextTimeItIsSaidAgain() {
        blindFor(BlankCause.DETECTOR_RESTARTED);
        state = armed();
        until(30);
        happened("21 uncover", "21 over");
        state = blind(BlankCause.LATE);
        until(40);
        happened("30 cover", "30 BLANKED LATE");
    }

    // ------------------------------------------------------------------ the detector ends and starts again
    /** Each look sees the process that {@code pid} has in this second, "" for none, until before second {@code to}. */
    private void detector(Detector.Track seenOfIt, int to, IntFunction<String> pid) {
        while (now < to) {
            long ms = now * 1_000L;
            String p = pid.apply(now);
            seenOfIt.observe(ms, p.isEmpty() ? "restarting" : "running", p, Given.STARTED);
            state = Armed.withDetector(Given.handshake(ms), ms, Given.START, -1, seenOfIt);
            until(now + 1);
        }
    }

    private Detector.Track runsSinceTheStart() {
        Detector.Track d = new Detector.Track("hd_server2");
        now = 250;
        detector(d, 400, s -> "100");
        happened();
        return d;
    }

    /** Covered in the second of the stop, and back with the second good look after 12 s of a steady run: every time, however often it stops. */
    @Test
    void eachStopCoversAtOnceAndAGoodRunEndsIt() {
        Detector.Track d = runsSinceTheStart();
        for (int at = 400; at < 500; at += 30) {
            int stop = at;
            detector(d, at + 30, s -> s < stop + 2 ? "" : String.valueOf(stop));
            happened(at + " cover", at + " BLANKED DETECTOR_RESTARTED", at + 15 + " uncover", at + 15 + " over");
        }
    }

    /** The cover stays through the whole loop. Only its words change, once, when nothing has come back for 42 s. */
    @Test
    void aLoopStaysCoveredAndThePromiseIsTakenBack() {
        detector(runsSinceTheStart(), 600, s -> String.valueOf(Math.min(s, 500) / 5));
        happened("400 cover", "400 BLANKED DETECTOR_RESTARTED", "443 BLANKED DETECTOR_UNSTEADY", "460 cover", "513 uncover", "513 over");
    }

    /** This app was started again long after the boot, and nobody had to restart the projector for the picture. */
    @Test
    void aLateStartOfThisAppPromisesThePicture() {
        now = 600;
        detector(new Detector.Track("hd_server2"), 700, s -> "100");
        happened("600 cover", "610 BLANKED DETECTOR_RESTARTED", "613 uncover", "613 over");
    }

    // ------------------------------------------------------------------ and again somebody does
    @Test
    void thePictureComesBackAfterTwoGoodLooks() {
        blindFor(BlankCause.RESTARTED);
        state = armed();
        until(21);
        assertThat(covered).isTrue();
        until(400);
        happened("21 uncover", "21 over");
        assertThat(covered).isFalse();
        assertThat(guard.blanked()).isFalse();
        assertThat(guard.coverWanted()).isFalse();
    }

    @Test
    void twoGoodLooksAreOneAfterTheOther() {
        blindFor(BlankCause.RESTARTED);
        for (Armed between : new Armed[] {blind(BlankCause.RESTARTED), pending()}) {
            state = armed();
            until(now + 1);
            state = between;
            until(now + 1);
        }
        state = armed();
        until(25);
        happened();
        until(30);
        happened("25 uncover", "25 over");
    }

    /** What is not known does not end a blank, and neither does a detector without the mask that the user has chosen. */
    @Test
    void aDoubtGivesNoPictureBack() {
        blindFor(BlankCause.RESTARTED);
        state = pending();
        until(100);
        state = armed();
        drawer = GONE;
        until(200);
        happened("60 cover", "120 cover", "180 cover");
        assertThat(covered).isTrue();
    }

    /** The words are not said over a picture that is there again. */
    @Test
    void aShortBlankDuringTheStartIsNotToldAfterwards() {
        booted = false;
        state = blind(BlankCause.LATE);
        until(2);
        state = armed();
        until(10);
        booted = true;
        until(100);
        happened("0 cover", "3 uncover", "3 over");
    }

    @Test
    void aCoverThatDoesNotGoIsPutUpAgainForAMinute() {
        blindFor(BlankCause.RESTARTED);
        state = armed();
        goes = false;
        until(60);
        happened("21 uncover", "22 cover");
        assertThat(guard.coverWanted()).isTrue();
        goes = true;
        until(200);
        happened("81 uncover", "81 over");
    }

    /** The window that is on its way out must not be brought back by the watch. */
    @Test
    void theCoverIsNotWantedWhileItGoes() {
        blindFor(BlankCause.RESTARTED);
        state = armed();
        hangs = true;
        until(25);
        happened("21 uncover");
        assertThat(guard.coverWanted()).isFalse();
        assertThat(guard.blanked()).isTrue();
        note(guard.done(late, 25_000));
        happened("25 over");
    }

    @Test
    void aProtectionThatIsLostWhileTheCoverGoesCoversAgainAtOnce() {
        blindFor(BlankCause.RESTARTED);
        state = armed();
        hangs = true;
        until(23);
        state = blind(BlankCause.RESTARTED);
        until(24);
        note(guard.done(late, 23_500));
        hangs = false;
        until(26);
        happened("21 uncover", "24 cover");
        assertThat(covered).isTrue();
        state = armed();                                                           // the window went as it should, so there is no minute to wait
        until(30);
        happened("27 uncover", "27 over");
    }

    // ------------------------------------------------------------------ the mask over a person
    /** The mask of the stock cannot be drawn: the picture stays only for the mode that does without it. */
    @Test
    void withoutTheMaskTheModeOfTheUserDecides() {
        mode = 1;
        until(5);
        drawer = GONE;
        until(130);
        happened("5 mode?", "65 mode?", "125 mode?");
        assertThat(guard.blanked()).isFalse();
        mode = 0;
        until(190);
        happened("185 mode?", "186 cover", "186 BLANKED_MASK MISSING");
        assertThat(guard.coverWanted()).isTrue();
        drawer = DRAWER;
        until(300);
        happened("191 uncover", "191 over");
    }

    @Test
    void aModeThatCannotBeReadIsNoneThatDoesWithoutTheMask() {
        until(20);
        drawer = DIED;
        answers = false;
        until(21);
        answers = true;
        until(25);
        happened("20 mode?", "21 cover", "21 BLANKED_MASK DOWN");
    }

    @Test
    void theDrawerIsAskedForOnlyWhileItIsMissing() {
        mode = 1;
        drawer = GONE;
        until(10);
        drawer = DRAWER;
        until(200);
        happened("0 mode?");
        drawer = GONE;
        until(202);
        happened("200 mode?");
    }

    /** Before the start is over, a drawer that is missing for good is a fault already, one that is late is none. */
    @Test
    void aMissingMaskCoversDuringTheStart() {
        booted = false;
        drawer = NuiState.of("missing", "", "", false);
        until(5);
        booted = true;
        drawer = GONE;
        until(16);
        happened("0 mode?", "1 cover", "15 BLANKED_MASK MISSING");
    }

    /** The question for the mode was no cover, so what it brings does not count any more. */
    @Test
    void aProtectionThatIsLostDuringTheQuestionForTheModeCoversAtOnce() {
        mode = 1;
        drawer = GONE;
        hangs = true;
        until(1);
        state = blind(BlankCause.RESTARTED);
        until(3);
        note(guard.done(late, 2_900));
        hangs = false;
        until(20);
        happened("0 mode?", "3 cover", "10 BLANKED RESTARTED");
    }

    /** RS30, MIRA and AURA: this app draws the window itself. */
    @Test
    void aProjectorWithoutADrawerIsGuardedByItsDetectionAlone() {
        drawer = CARD_MODEL;
        until(100);
        happened();
        state = blind(BlankCause.RESTARTED);
        until(102);
        state = armed();
        until(110);
        happened("100 cover", "100 BLANKED RESTARTED", "103 uncover", "103 over");
    }

    // ------------------------------------------------------------------ a cover that fails
    @Test
    void aCoverThatDoesNotComeIsTriedAgainAndTheUserWarned() {
        until(20);
        comes = false;
        state = blind(BlankCause.LATE);
        until(300);
        happened("20 cover", "22 cover", "27 cover", "27 FAILED OK", "37 cover", "67 cover", "127 cover", "187 cover", "247 cover");
        assertThat(guard.coverWanted()).isFalse();
        comes = true;
        until(400);
        happened("307 cover", "307 BLANKED LATE", "367 cover");
        assertThat(guard.coverWanted()).isTrue();
    }

    @Test
    void anActionThatHangsIsNotDoubledAndTheUserWarned() {
        until(20);
        hangs = true;
        state = blind(BlankCause.LATE);
        until(100);
        happened("20 cover", "35 FAILED OK");
        note(guard.done(late, 100_000));
        happened("100 BLANKED LATE");
        hangs = false;
        until(170);
        happened("160 cover");
    }

    /** It was seen on the screen: a window that does not answer later is no window that went away. */
    @Test
    void aCoverThatIsUpIsNotCalledFailedForAnAnswerThatIsLost() {
        blindFor(BlankCause.RESTARTED);
        answers = false;
        until(100);
        happened("60 cover", "62 cover", "67 cover", "77 cover");
        assertThat(guard.coverWanted()).isTrue();
        answers = true;
        until(110);
        happened("107 cover");
    }

    @Test
    void aCoverThatWentAwayAndDoesNotComeBackIsAWarning() {
        blindFor(BlankCause.RESTARTED);
        comes = false;
        until(61);
        happened("60 cover");
        assertThat(guard.coverWanted()).isFalse();
        until(70);
        happened("62 cover", "67 cover", "67 FAILED OK");
        comes = true;
        until(80);
        comes = false;                                                             // it was up again in between, so the count begins again
        until(150);
        happened("77 cover", "137 cover", "139 cover", "144 cover");
    }

    /** The warning of a question that hung, before anybody could read it. */
    @Test
    void aWarningThatIsOutdatedIsNotSaid() {
        booted = false;
        mode = 1;
        drawer = GONE;
        hangs = true;
        until(20);
        note(guard.done(late, 20_000));
        drawer = DRAWER;
        until(30);
        booted = true;
        until(60);
        happened("0 mode?");
    }

    // ------------------------------------------------------------------ switched off by the user
    /** The stock looks for nobody then and leaves the picture on. */
    @Test
    void switchedOffNothingIsCoveredWhateverIsMissing() {
        state = off();
        for (NuiState d : new NuiState[] {DRAWER, DIED, GONE}) {
            drawer = d;
            until(now + 100);
        }
        happened();
        assertThat(guard.blanked()).isFalse();
    }

    @Test
    void switchedOffOverTheCoverItGoes() {
        blindFor(BlankCause.LATE);
        drawer = DIED;
        state = off();
        until(200);
        happened("21 uncover", "21 over");
        assertThat(guard.blanked()).isFalse();
    }

    @Test
    void switchedOffTheDrawerIsNotAskedForAndSwitchedOnAtOnce() {
        mode = 1;
        drawer = DIED;
        until(10);
        state = off();
        until(20);
        state = armed();
        until(30);
        happened("0 mode?", "20 mode?");
    }

    /** The answer for the mode comes when the user has already switched off. */
    @Test
    void aLateAnswerCoversNothingAfterTheSwitch() {
        drawer = DIED;
        hangs = true;
        until(1);
        state = off();
        until(2);
        note(guard.done(late, 1_500));
        hangs = false;
        until(100);
        happened("0 mode?");
        assertThat(guard.blanked()).isFalse();
    }

    /** The five waits after a failure, and that nothing is asked for twice in one second. */
    @Test
    void theWatchNeverActsTwiceInOneSecond() {
        comes = false;
        state = blind(BlankCause.LATE);
        until(600);
        List<String> covers = new ArrayList<>(seen);
        covers.removeIf(e -> !e.endsWith("cover"));
        assertWithMessage("%s", covers).that(covers).containsNoDuplicates();
        assertThat(covers.subList(0, 6)).containsExactly("0 cover", "2 cover", "7 cover", "17 cover", "47 cover", "107 cover").inOrder();
    }
}

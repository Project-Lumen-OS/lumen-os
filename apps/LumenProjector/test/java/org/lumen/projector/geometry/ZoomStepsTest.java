// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;

/**
 * The steps of the network API on a zoom lens and on the shift of a lens: what is sent, how long is waited, what is answered, and that
 * it always closes.
 */
public final class ZoomStepsTest {
    private final List<String> sent = new ArrayList<>();
    private final List<Long> slept = new ArrayList<>();
    private int at = 2, rule;
    private boolean opens = true, up = true, held;
    private String lost = "";
    /** The eye protection lets it. */
    private BooleanSupplier may = () -> true;
    /** Where the lens stands ("left,right" and "up,down" of the stock), null = the vendor does not say it; and whether it stands still. */
    private String horizontal = "0.2,0", vertical = "0,0.2";
    private ShiftIo.Says says = ShiftIo.Says.MOVES;
    /** Where the lens stands after a small step, null = as before; and the step had its turn, but nothing was sent. */
    private String ends;
    private boolean kept;
    private static final long RESTS_MS = 300;
    private final List<String> log = new ArrayList<>();

    private final ZoomIo io = new ZoomIo() {
        private final ZoomScale dial = new ZoomScale(new ZoomScale.Bounds(10, 0, 0), 4, 0, 0, 0);

        private void call(String what) throws IOException {
            sent.add(what);
            if (lost.equals(what)) throw new IOException("lost");
        }

        private Size size() { return new Size(dial, at, at, 0, 0); }

        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) throws Exception {
            call("open");
            return opens;
        }

        @Override public Size size(Size last) { return size(); }

        @Override public Press press(Size last, int dir) throws Exception {
            call(dir > 0 ? "smaller" : "bigger");
            if (dial.move(at, dir) == null) return new Press(Answer.END, last);
            at += dir;
            return new Press(Answer.MOVED, size());
        }

        @Override public int lens() { return at; }

        @Override public Size page(boolean position, Size last) throws Exception {
            call(position ? "the page of the shift" : "the page of the size");
            return last;
        }

        @Override public ShiftIo shift() {
            return new ShiftIo() {
                @Override public Place press(Way way, boolean repeat) throws Exception {
                    call("start " + way);
                    return Place.SAME;
                }

                @Override public Place fine(Way way) throws Exception {
                    call("fine " + way);
                    if (ends != null) vertical = ends;
                    return kept ? Place.SAME : Place.SAME.rests(RESTS_MS);
                }

                @Override public Place release(Way way) throws Exception {
                    call("stop");
                    return Place.SAME;
                }

                @Override public Place look() throws Exception {
                    call("look");
                    return horizontal == null ? Place.SAME.says(says) : Place.of(LensSpot.of(horizontal, vertical, 0, LensSpot.Motion.RESTS)).says(says);
                }
            };
        }

        @Override public Size rested(Size last) throws Exception {
            call("rested");
            return last;
        }

        @Override public boolean close(String who, boolean moved) {
            sent.add(moved ? "close, the lens moved" : "close");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    private final CardVendor<ZoomIo> vendor = new CardVendor<ZoomIo>() {
        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<ZoomIo> job) {
            if (!up) return false;
            if (held) {
                held = false;
                return true;                                             // it waits behind another call
            }
            try {
                job.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }
    };

    private Result zoom(String dir, int steps) { return new ZoomSteps(vendor, () -> may.getAsBoolean(), slept::add, log::add).run(LensSteps.ZOOM, dir, steps); }

    private Result shift(String dir, int steps) { return new ZoomSteps(vendor, () -> may.getAsBoolean(), slept::add, log::add).run(LensSteps.SHIFT, dir, steps); }

    @Test public void stepsAreThePressesOfTheScreen() {
        assertThat(zoom(LensSteps.SMALLER, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "smaller", "smaller", "close, the lens moved").inOrder();
        assertThat(slept).containsExactly(ZoomSession.GAP_MS);
    }

    @Test public void theEndIsAnAnswerOfItsOwn() {
        at = 0;
        Result r = zoom(LensSteps.BIGGER, 3);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "bigger", "close").inOrder();
        at = 1;
        assertThat(zoom(LensSteps.BIGGER, 3).kind).isEqualTo(ResultKind.DONE);       // it went as far as it could
    }

    @Test public void aLostStepFailsAndStillCloses() {
        lost = "smaller";
        assertThat(zoom(LensSteps.SMALLER, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "smaller", "close").inOrder();
        assertThat(log.get(0)).isEqualTo("step: java.io.IOException: lost");
    }

    @Test public void anOpeningThatFailsHalfWayIsClosed() {
        lost = "open";
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "close").inOrder();
    }

    @Test public void nothingIsSentForARuleOrAWordThatNobodyKnows() {
        rule = 7;
        ZoomSteps held = new ZoomSteps(vendor, () -> may.getAsBoolean(), slept::add, log::add);
        assertThat(held.run(LensSteps.ZOOM, LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(held.rule()).isEqualTo(7);                               // whoever asked has the words for it
        assertThat(log).containsExactly("refused by a rule of the stock");
        assertThat(shift(LensSteps.UP, 1).kind).isEqualTo(ResultKind.FAILED);
        rule = 0;
        assertThat(shift("in", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(shift(null, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(zoom("in", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(zoom(null, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(new ZoomSteps(vendor, () -> may.getAsBoolean(), slept::add, line -> { }).run(LensSteps.FOCUS, LensSteps.NEAR, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).isEmpty();
    }

    @Test public void withoutAVendorItFails() {
        up = false;
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
    }

    @Test public void aCallerThatIsStoppedStillCloses() {
        Result r = new ZoomSteps(vendor, () -> may.getAsBoolean(), ms -> { throw new InterruptedException(); }, line -> { }).run(LensSteps.ZOOM, LensSteps.SMALLER, 2);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "smaller", "close, the lens moved").inOrder();
    }

    /** The vendor goes away between two steps: the end of the session cannot be sent, and the log says so. */
    @Test public void aVendorThatGoesAwayInTheMiddle() {
        Result r = new ZoomSteps(vendor, () -> may.getAsBoolean(), ms -> up = false, log::add).run(LensSteps.ZOOM, LensSteps.SMALLER, 2);
        assertThat(r.kind).isEqualTo(ResultKind.DONE);                                 // one step was taken
        assertThat(sent).containsExactly("open", "smaller").inOrder();
        assertThat(log).containsExactly("step: java.lang.IllegalStateException: the projector does not answer",
                "close: java.lang.IllegalStateException: the projector does not answer").inOrder();
    }

    // ------------------------------------------------------------------ the shift of the lens
    @Test public void aStepOfTheShiftIsAShortPressOfItsArrow() {
        assertThat(shift(LensSteps.UP, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "start UP", "stop", "start UP", "stop", "look", "close").inOrder();
        assertThat(slept).containsExactly(LensPulse.SHIFT_MS, LensPulse.GAP_MS, LensPulse.SHIFT_MS).inOrder();
    }

    /** At this end the motor would press against its stop. The other way is free. */
    @ParameterizedTest
    @CsvSource({"up, down, '0,0', '1,0'", "down, up, '0,0', '0,1'", "right, left, '0,1', '0,0'", "left, right, '1,0', '0,0'"})
    public void atAnEndTheLensDoesNotStart(String way, String back, String h, String v) {
        horizontal = h;
        vertical = v;
        Result r = shift(way, 1);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "close").inOrder();
        sent.clear();
        assertThat(shift(back, 1).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).contains("start " + back.toUpperCase(java.util.Locale.ROOT));
    }

    @Test public void aLensWhosePlaceNobodyKnowsStillMoves() {
        horizontal = null;
        assertThat(shift(LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).contains("start LEFT");
    }

    @Test public void aLensThatStoodStillIsNoStep() {
        says = ShiftIo.Says.REFUSED;
        assertThat(shift(LensSteps.DOWN, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsAtLeast("start DOWN", "stop", "look", "close").inOrder();
    }

    /** A start that fails half way may have reached the motor. */
    @Test public void aLostStartGetsItsStop() {
        lost = "start RIGHT";
        assertThat(shift(LensSteps.RIGHT, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "start RIGHT", "stop", "close").inOrder();
        assertThat(log.get(0)).isEqualTo("shift: java.io.IOException: lost");
    }

    @Test public void aSessionThatDoesNotOpenMovesNothing() {
        opens = false;
        assertThat(shift(LensSteps.UP, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open");
    }

    @Test public void aCallerThatIsStoppedStopsTheLens() {
        Result r = new ZoomSteps(vendor, () -> may.getAsBoolean(), ms -> { throw new InterruptedException(); }, log::add).run(LensSteps.SHIFT, LensSteps.UP, 2);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "start UP", "stop", "close").inOrder();
    }

    // ------------------------------------------------------------------ the shift of the lens in small steps
    private Result fine(String dir, int steps) { return new ZoomSteps(vendor, () -> may.getAsBoolean(), slept::add, log::add).run(LensSteps.SHIFT_FINE, dir, steps); }

    @Test public void aSmallStepIsOnePressWithFineStepsOn() {
        assertThat(fine(LensSteps.UP, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine UP", "look", "fine UP", "look", "rested", "close").inOrder();
        assertThat(slept).containsExactly(ZoomSession.FINE_GAP_MS, RESTS_MS).inOrder();
    }

    @Test public void smallStepsEndWhereTheLensEnds() {
        ends = "1,0";                                                           // the top
        assertThat(fine(LensSteps.UP, 3).kind).isEqualTo(ResultKind.DONE);       // it went as far as it could
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine UP", "look", "rested", "close").inOrder();
        sent.clear();
        Result r = fine(LensSteps.UP, 3);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "close").inOrder();
    }

    /** A counted move has no end of its own, so none goes out from a place that nobody knows. */
    @Test public void fromAnUnknownPlaceNoSmallStepGoesOut() {
        horizontal = "";
        assertThat(fine(LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        horizontal = null;
        assertThat(fine(LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).doesNotContain("fine LEFT");
        assertThat(slept).isEmpty();
    }

    @Test public void aSmallStepThatTheVendorRefusesIsTheLastOne() {
        says = ShiftIo.Says.REFUSED;
        assertThat(fine(LensSteps.DOWN, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine DOWN", "look", "rested", "close").inOrder();
    }

    /** The place was known a moment ago and is not when the step has its turn. */
    @Test public void aSmallStepThatWasNotSentIsNoSuccess() {
        kept = true;
        assertThat(fine(LensSteps.DOWN, 1).kind).isEqualTo(ResultKind.FAILED);
        sent.clear();
        ends = "0,1";                                                           // somebody else has moved it to the bottom
        Result r = fine(LensSteps.DOWN, 3);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine DOWN", "look", "close").inOrder();
    }

    // ------------------------------------------------------------------ the eye protection comes up
    /** Somebody comes near the lens in the pause after the first step. What was opened is closed, and nothing else moves. */
    private Result somebodyComes(String motor, String dir) {
        boolean[] there = {false};
        sent.clear();
        may = () -> !there[0];
        return new ZoomSteps(vendor, may, ms -> there[0] |= sent.contains("smaller") || sent.contains("stop") || sent.contains("fine UP"), log::add).run(motor, dir, 5);
    }

    @Test public void theEyeProtectionIsAskedBeforeEveryStep() {
        somebodyComes(LensSteps.ZOOM, LensSteps.SMALLER);
        assertWithMessage("no autofocus either").that(sent).containsExactly("open", "smaller", "close").inOrder();
        assertThat(somebodyComes(LensSteps.SHIFT, LensSteps.UP).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "start UP", "stop", "look", "close").inOrder();
        assertThat(somebodyComes(LensSteps.SHIFT_FINE, LensSteps.UP).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine UP", "look", "rested", "close").inOrder();
    }

    /** It waited behind something else on the vendor's thread, and the first step had not gone out. */
    @Test public void theEyeProtectionIsAskedBeforeTheFirstStepToo() {
        may = () -> false;
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(shift(LensSteps.UP, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(fine(LensSteps.UP, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsNoneOf("smaller", "start UP", "stop", "fine UP", "rested");
        assertThat(slept).isEmpty();
    }

    @Test public void aLostSmallStepIsTheLastOne() {
        lost = "fine DOWN";
        assertThat(fine(LensSteps.DOWN, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine DOWN", "close").inOrder();
        assertThat(log.get(0)).isEqualTo("fine shift: java.io.IOException: lost");
    }

    @Test public void smallStepsStopForAnAutoKeystone() {
        boolean[] runs = {false};
        GeometryOwner.keystone(() -> runs[0]);
        try {
            Result r = new ZoomSteps(vendor, () -> may.getAsBoolean(), ms -> runs[0] = true, log::add).run(LensSteps.SHIFT_FINE, LensSteps.UP, 3);
            assertThat(r.kind).isEqualTo(ResultKind.FAILED);
            assertThat(sent.stream().filter("fine UP"::equals).count()).isEqualTo(1);       // it began in the pause before the second
        } finally {
            GeometryOwner.keystone(null);
        }
    }

    @Test public void smallStepsOfACallerThatIsStopped() {
        Result r = new ZoomSteps(vendor, () -> may.getAsBoolean(), ms -> { throw new InterruptedException(); }, log::add).run(LensSteps.SHIFT_FINE, LensSteps.UP, 2);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "the page of the shift", "look", "fine UP", "look", "close").inOrder();
        assertThat(fine("in", 1).kind).isEqualTo(ResultKind.FAILED);
    }

    /** While it waits for the vendor's thread, which is busy with something else. */
    @Test public void aCallerThatIsStoppedInTheQueueStaysStopped() {
        held = true;
        Thread.currentThread().interrupt();
        assertThat(shift(LensSteps.UP, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(sent).isEmpty();
    }
}

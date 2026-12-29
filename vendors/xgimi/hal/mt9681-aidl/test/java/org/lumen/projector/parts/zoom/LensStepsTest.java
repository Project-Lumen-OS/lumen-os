// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomSteps;

/** The steps of the network API on an MT9681 projector: the calls of the screen, and what became of them: done, at the end, or not done. */
public final class LensStepsTest {
    private static final String LEFT = "shiftMove[" + ZoomHal.SHIFT_LEFT + "]", STOP = "shiftMove[" + ZoomHal.SHIFT_STOP + "]", SETTLE = "shiftCompensation[]",
            LAST = "pushPullScreenState[0]";
    private static final int IN_A_GAME = 7;

    private final MovingVendor vendor = new MovingVendor();
    private final List<Long> waits = new ArrayList<>();
    private int rule;
    private final Mt9681Zoom zoom = new Mt9681Zoom(vendor.hal, IN_A_GAME, line -> { });
    private final CardVendor<ZoomIo> thread = new CardVendor<ZoomIo>() {
        @Override public boolean ready() { return true; }

        @Override public boolean run(Job<ZoomIo> job) {
            try {
                job.run(zoom);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }
    };

    private Result run(String motor, String dir, int steps) {
        vendor.sent.clear();
        waits.clear();
        ZoomSteps lens = new ZoomSteps(thread, () -> true, waits::add, line -> { });
        Result r = lens.run(motor, dir, steps);
        rule = lens.rule();
        return r;
    }

    private String last() { return vendor.sent.get(vendor.sent.size() - 1); }

    @Test public void aGameAtTopSpeedHoldsTheLensForTheNetworkToo() {
        vendor.speed = 3;
        vendor.plays = true;
        run(LensSteps.ZOOM, LensSteps.SMALLER, 1);
        assertThat(rule).isEqualTo(IN_A_GAME);
        run(LensSteps.SHIFT, LensSteps.LEFT, 1);
        assertThat(rule).isEqualTo(IN_A_GAME);
        assertThat(vendor.sent).isEmpty();
        vendor.plays = false;
        run(LensSteps.ZOOM, LensSteps.SMALLER, 1);
        assertThat(rule).isEqualTo(0);
    }

    @Test
    public void twoStepsOfTheLensShiftAreTwoShortPresses() {
        assertThat(run(LensSteps.SHIFT, LensSteps.LEFT, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(vendor.sent).containsExactly("pushPullScreenState[1]", "shiftKstAlgInfo[]", "shiftPage[false]", "zoomStart[]", "shiftPage[true]",
                "kstPrepare[true, 1]", LEFT, STOP, SETTLE, LEFT, STOP, SETTLE, "zoomFinish[]", "kstPrepare[false, 1]", LAST).inOrder();
        assertThat(waits).containsExactly(LensPulse.SHIFT_MS, LensPulse.GAP_MS, LensPulse.SHIFT_MS).inOrder();
    }

    /** The counted twin of the held move, as many motor steps as one press of the page with small steps on; the compensation once, after the last. */
    @Test
    public void smallStepsAreCountedMovesOfTheMotor() {
        String left = "shiftSteps[" + (ZoomHal.SHIFT_LEFT + ZoomHal.SHIFT_STEPS_OFFSET) + ", " + ZoomHal.SHIFT_FINE_STEPS + "]";
        assertThat(run(LensSteps.SHIFT_FINE, LensSteps.LEFT, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(vendor.sent).containsExactly("pushPullScreenState[1]", "shiftKstAlgInfo[]", "shiftPage[false]", "zoomStart[]", "shiftPage[true]",
                "kstPrepare[true, 1]", left, left, SETTLE, "zoomFinish[]", "kstPrepare[false, 1]", LAST).inOrder();
        assertThat(waits).containsExactly(150L, LensHold.FINE_SETTLE_MS).inOrder();
        vendor.horizontal = "1,0";
        assertThat(run(LensSteps.SHIFT_FINE, LensSteps.LEFT, 1).reason).isEqualTo(LensSteps.AT_END);
        vendor.horizontal = null;
        assertThat(run(LensSteps.SHIFT_FINE, LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(vendor.sent).doesNotContain(left);
        assertThat(last()).isEqualTo(LAST);
    }

    /** The place is known at the opening, and the read right before the step fails once. */
    @Test
    public void aSmallStepThatWasNotSentIsNoSuccess() {
        vendor.blindAt = 3;                                              // the look at the opening asks for both axes
        assertThat(run(LensSteps.SHIFT_FINE, LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(vendor.sent.stream().filter(c -> c.startsWith("shiftSteps"))).isEmpty();
        assertThat(last()).isEqualTo(LAST);
        assertThat(run(LensSteps.SHIFT_FINE, LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.DONE);
    }

    @Test
    public void theWordsAreThoseOfThePictureAlsoUnderACeiling() {
        vendor.put = Placement.FRONT_CEILING;
        run(LensSteps.SHIFT, LensSteps.LEFT, 1);
        assertThat(vendor.sent).contains("shiftMove[" + ZoomHal.SHIFT_RIGHT + "]");
        assertThat(vendor.sent).doesNotContain(LEFT);
    }

    @Test
    public void atTheEndNothingMovesAndEverythingCloses() {
        vendor.horizontal = "1,0";
        Result r = run(LensSteps.SHIFT, LensSteps.LEFT, 2);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(vendor.sent).doesNotContain(LEFT);
        assertThat(last()).isEqualTo(LAST);
        assertThat(run(LensSteps.SHIFT, LensSteps.RIGHT, 1).kind).isEqualTo(ResultKind.DONE);
    }

    @Test
    public void aVendorThatSaysNoAndDoesNotMoveIsAFailure() {
        vendor.refused.add(LEFT);
        assertThat(run(LensSteps.SHIFT, LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.FAILED);
        vendor.movesH = true;                                           // it said no, but the lens moves
        assertThat(run(LensSteps.SHIFT, LensSteps.LEFT, 1).kind).isEqualTo(ResultKind.DONE);
    }

    @Test
    public void aStartThatGotLostIsStoppedAndEndsTheRun() {
        vendor.lost.add(LEFT);
        assertThat(run(LensSteps.SHIFT, LensSteps.LEFT, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(vendor.sent.stream().filter(LEFT::equals).count()).isEqualTo(1);
        assertThat(vendor.sent).contains(STOP);
        assertThat(last()).isEqualTo(LAST);
    }

    @Test
    public void aStepOfTheZoomFocusesAtTheEnd() {
        assertThat(run(LensSteps.ZOOM, LensSteps.SMALLER, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(vendor.sent).containsExactly("pushPullScreenState[1]", "shiftKstAlgInfo[]", "shiftPage[false]", "zoomStart[]", "kstPrepare[true, 2]",
                "zoomOptical[4]", "zoomOptical[5]", "shiftProMode[]", "zoomAutoFocus[]", "zoomFinish[]", "kstPrepare[false, 2]", LAST).inOrder();
    }

    @Test
    public void aDialThatCannotBeReadFailsAndCloses() {
        vendor.digital = 9;
        assertThat(run(LensSteps.ZOOM, LensSteps.BIGGER, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(last()).isEqualTo(LAST);
        assertThat(run(LensSteps.SHIFT, LensSteps.UP, 1).kind).isEqualTo(ResultKind.DONE);        // the lens can be moved all the same
        assertThat(run(LensSteps.SHIFT, "north", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(vendor.sent).isEmpty();
    }
}

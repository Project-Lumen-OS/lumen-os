// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.LensPulse;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.geometry.Way;

/**
 * The lens shift (LensHold): a held arrow moves the motor once and every way out of it is a stop, also after a
 * call the vendor did not take; at the ends of the travel no counted step goes out (the motor has no end check of its
 * own), on a desk and under a ceiling.
 */
public final class LensShiftTest {
    private static final String PREPARE = "kstPrepare[true, 1]", SETTLE = "shiftCompensation[]";

    private final MovingVendor vendor = new MovingVendor();
    private final List<String> sent = vendor.sent;
    private final LensHold lens = new LensHold(vendor.hal);

    private static String move(int direction) { return "shiftMove[" + direction + "]"; }

    private static String step(int direction) {
        return "shiftSteps[" + (direction + ZoomHal.SHIFT_STEPS_OFFSET) + ", " + ZoomHal.SHIFT_FINE_STEPS + "]";
    }

    @Test
    public void aHeldArrowMovesOnceAndAnotherOneStopsFirst() throws Exception {
        lens.press(Way.RIGHT);
        lens.press(Way.RIGHT);                                     // the key repeats
        assertThat(lens.moving()).isTrue();
        lens.press(Way.LEFT);
        assertThat(lens.stop()).isTrue();
        assertThat(lens.stop()).isFalse();
        lens.hide();
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_RIGHT), move(ZoomHal.SHIFT_STOP), SETTLE, move(ZoomHal.SHIFT_LEFT),
                move(ZoomHal.SHIFT_STOP), SETTLE, "kstPrepare[false, 1]").inOrder();
    }

    /** One step of the network API: the vendor refuses the start, but nobody knows whether the motor runs. */
    @Test
    public void aStepWhoseStartGotLostIsStoppedAndEndsTheRun() {
        vendor.lost.add(move(ZoomHal.SHIFT_LEFT));
        List<Long> waits = new ArrayList<>();
        assertThrows(IOException.class, () -> LensPulse.run(new LensPulse.Motor() {
            @Override public boolean start() throws Exception {
                lens.press(Way.LEFT);
                return true;
            }

            @Override public void stop() throws Exception { lens.stop(); }
        }, 2, LensPulse.SHIFT_MS, waits::add));
        assertThat(waits).isEmpty();
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_LEFT), move(ZoomHal.SHIFT_STOP), SETTLE).inOrder();
        assertThat(lens.moving()).isFalse();
    }

    @Test
    public void theEndIsReachedAtNinetyNinePercent() throws Exception {
        vendor.horizontal = "0,0.99";
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        assertThat(sent).containsExactly(PREPARE);                     // the page may prepare, the motor stays still
        vendor.horizontal = "0,0.989";
        assertThat(lens.nudge(Way.RIGHT)).isTrue();
        assertThat(sent).containsExactly(PREPARE, step(ZoomHal.SHIFT_RIGHT)).inOrder();
    }

    /** Under a ceiling the vendor's two values change sides, and so does the way the motor turns. */
    @Test
    public void theEndsChangeSidesUnderACeiling() throws Exception {
        vendor.horizontal = "1,0";
        vendor.vertical = "0,1";
        assertThat(lens.nudge(Way.LEFT)).isFalse();                // on a desk these are the left end and the bottom
        assertThat(lens.nudge(Way.DOWN)).isFalse();
        vendor.put = Placement.FRONT_CEILING;
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        assertThat(lens.nudge(Way.UP)).isFalse();
        assertThat(sent).containsExactly(PREPARE);
        assertThat(lens.nudge(Way.LEFT)).isTrue();
        assertThat(sent).containsExactly(PREPARE, step(ZoomHal.SHIFT_RIGHT)).inOrder();
    }

    /** The compensation moves the picture: it waits for the stop that went through. */
    @Test
    public void aLostStopIsSentAgainBeforeAnythingElse() throws Exception {
        lens.press(Way.RIGHT);
        vendor.lost.add(move(ZoomHal.SHIFT_STOP));
        assertThrows(IOException.class, lens::stop);
        assertThat(lens.moving()).isTrue();
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_RIGHT), move(ZoomHal.SHIFT_STOP)).inOrder();
        vendor.lost.clear();
        assertThat(lens.stop()).isTrue();
        assertThat(lens.moving()).isFalse();
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_RIGHT), move(ZoomHal.SHIFT_STOP), move(ZoomHal.SHIFT_STOP), SETTLE).inOrder();
    }

    /** The motor counts its steps without an end check, so it needs a position to start from. */
    @Test
    public void noCountedStepFromAnUnknownPosition() throws Exception {
        vendor.horizontal = "37,0";                                    // a percent is no share of the travel
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        vendor.horizontal = "";
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        assertThat(sent).containsExactly(PREPARE);
        lens.press(Way.RIGHT);                                         // held, the vendor stops it at the end by itself
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_RIGHT)).inOrder();
    }

    @Test
    public void aLensThatADeadProcessLeftMovingIsStoppedBeforeTheNextMove() throws Exception {
        lens.press(Way.UP);
        sent.clear();
        vendor.process();
        LensHold next = new LensHold(vendor.hal);
        assertThat(next.moving()).isFalse();
        next.press(Way.DOWN);
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_STOP), SETTLE, move(ZoomHal.SHIFT_DOWN)).inOrder();
    }

    /** Nobody after this process would know that the motor runs, so it does not. */
    @Test
    public void aMotorThatCannotBeWrittenDownIsStoppedAtOnce() throws Exception {
        lens.firstKey();
        vendor.diskFull = true;
        assertThrows(HeldMotor.NotWritten.class, () -> lens.press(Way.UP));
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_UP), move(ZoomHal.SHIFT_STOP)).inOrder();
        assertThat(lens.moving()).isFalse();
    }

    /** The page that moves the picture is not opened either, and the next arrow tries again. */
    @Test
    public void aPageThatCannotBeWrittenDownIsNotOpened() throws Exception {
        vendor.diskFull = true;
        assertThrows(OwedCalls.NotKept.class, () -> lens.press(Way.UP));
        lens.hide();
        assertThat(sent).isEmpty();
        vendor.diskFull = false;
        lens.press(Way.UP);
        assertThat(sent).containsExactly(PREPARE, move(ZoomHal.SHIFT_UP)).inOrder();
    }

    /** A counted step on top of a held arrow: two moves at a time would leave the motor to whichever ends last. */
    @Test
    public void aCountedStepStopsTheHeldMoveFirst() throws Exception {
        lens.press(Way.UP);
        sent.clear();
        assertThat(lens.nudge(Way.RIGHT)).isTrue();
        assertThat(sent).containsExactly(move(ZoomHal.SHIFT_STOP), SETTLE, step(ZoomHal.SHIFT_RIGHT)).inOrder();
        assertThat(lens.refused()).isFalse();
        vendor.refused.add(step(ZoomHal.SHIFT_LEFT));
        lens.nudge(Way.LEFT);
        assertThat(lens.refused()).isTrue();
    }

    /** Only the arrow that was refused is: not the next one, whose call got lost or was not sent. */
    @Test
    public void theNextArrowIsNotRefusedBecauseOfTheLast() throws Exception {
        vendor.refused.add(move(ZoomHal.SHIFT_LEFT));
        lens.press(Way.LEFT);
        lens.stop();
        vendor.lost.add(move(ZoomHal.SHIFT_RIGHT));
        assertThrows(IOException.class, () -> lens.press(Way.RIGHT));
        assertThat(lens.refused()).isFalse();
        lens.stop();
        lens.press(Way.LEFT);
        lens.stop();
        assertThat(lens.refused()).isTrue();
        vendor.vertical = "1,0";
        assertThat(lens.nudge(Way.UP)).isFalse();
        assertThat(lens.refused()).isFalse();
    }

    /** The end of the page: the compensation of the counted steps got lost, and the vendor is told all the same that the page is gone. */
    @Test
    public void aLostCompensationDoesNotKeepThePageOpen() throws Exception {
        lens.nudge(Way.RIGHT);
        vendor.lost.add(SETTLE);
        sent.clear();
        assertThrows(IOException.class, lens::hide);
        assertThat(sent).containsExactly(SETTLE, "kstPrepare[false, 1]").inOrder();
        assertThat(GeometryOwed.owed(GeometryOwed.prepare(1))).isFalse();
    }

    @Test
    public void theAnswerOfTheLastArrowIsKeptUntilThePageGoes() throws Exception {
        vendor.refused.add(move(ZoomHal.SHIFT_LEFT));
        lens.press(Way.LEFT);
        assertThat(lens.moving()).isTrue();                            // whatever it answered, the stop goes out
        lens.stop();
        assertThat(lens.refused()).isTrue();
        assertThat(lens.pressed()).isEqualTo(Way.LEFT);
        lens.press(Way.RIGHT);
        assertThat(lens.refused()).isFalse();
        lens.hide();
        assertThat(lens.pressed()).isNull();
    }
}

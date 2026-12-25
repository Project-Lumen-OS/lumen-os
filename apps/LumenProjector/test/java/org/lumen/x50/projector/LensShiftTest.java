// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.LensPulse;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.geometry.Way;

/**
 * The lens shift page (LensHold): a held arrow moves the motor once and every way out of it is a stop, also after a
 * call the vendor did not take; at the ends of the travel no counted step goes out (the motor has no end check of its
 * own), on a desk and under a ceiling.
 */
public final class LensShiftTest {
    private static final String PREPARE = "kstPrepare[true, 1]", SETTLE = "shiftCompensation[]";

    private final List<String> sent = new ArrayList<>();
    private int put = Placement.FRONT_DESK;
    private String horizontal = "0,0", vertical = "0,0";
    /** The shiftMove type the vendor does not take, -1: it takes them all. */
    private int lost = -1;

    /** The vendor: answers the put mode and the two positions, writes down every other call. */
    private final Hal vendor = (Hal) Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class}, (proxy, m, args) -> {
        if (m.getName().equals("putMode")) return put;
        if (m.getName().equals("shiftPosition")) return (int) args[0] == 0 ? horizontal : vertical;
        sent.add(m.getName() + (args == null ? "[]" : Arrays.toString(args)));
        if (m.getName().equals("shiftMove") && (int) args[0] == lost) throw new IOException("lost");
        return m.getReturnType() == boolean.class ? true : null;
    });
    private final LensHold lens = new LensHold(vendor);

    private static String move(int direction) { return "shiftMove[" + direction + "]"; }

    private static String step(int direction) {
        return "shiftSteps[" + (direction + Hal.SHIFT_STEPS_OFFSET) + ", " + Hal.SHIFT_FINE_STEPS + "]";
    }

    @BeforeEach
    public void nothingOwed() {
        GeometryOwed.install(new OwedCalls(new OwedCalls.Memory()));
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
        assertThat(sent).containsExactly(PREPARE, move(Hal.SHIFT_RIGHT), move(Hal.SHIFT_STOP), SETTLE, move(Hal.SHIFT_LEFT),
                move(Hal.SHIFT_STOP), SETTLE, "kstPrepare[false, 1]").inOrder();
    }

    /** One step of the network API: the vendor refuses the start, but nobody knows whether the motor runs. */
    @Test
    public void aStepWhoseStartGotLostIsStoppedAndEndsTheRun() {
        lost = Hal.SHIFT_LEFT;
        List<Long> waits = new ArrayList<>();
        assertThrows(IOException.class, () -> LensPulse.run(new LensPulse.Motor() {
            @Override public void start() throws Exception { lens.press(Way.LEFT); }

            @Override public void stop() throws Exception { lens.stop(); }
        }, 2, LensPulse.SHIFT_MS, waits::add));
        assertThat(waits).isEmpty();
        assertThat(sent).containsExactly(PREPARE, move(Hal.SHIFT_LEFT), move(Hal.SHIFT_STOP), SETTLE).inOrder();
        assertThat(lens.moving()).isFalse();
    }

    @Test
    public void theEndIsReachedAtNinetyNinePercent() throws Exception {
        horizontal = "0,0.99";
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        assertThat(sent).containsExactly(PREPARE);                     // the page may prepare, the motor stays still
        horizontal = "0,0.989";
        assertThat(lens.nudge(Way.RIGHT)).isTrue();
        assertThat(sent).containsExactly(PREPARE, step(Hal.SHIFT_RIGHT)).inOrder();
    }

    /** Under a ceiling the vendor's two values change sides, and so does the way the motor turns. */
    @Test
    public void theEndsChangeSidesUnderACeiling() throws Exception {
        horizontal = "1,0";
        vertical = "0,1";
        assertThat(lens.nudge(Way.LEFT)).isFalse();                // on a desk these are the left end and the bottom
        assertThat(lens.nudge(Way.DOWN)).isFalse();
        put = Placement.FRONT_CEILING;
        assertThat(lens.nudge(Way.RIGHT)).isFalse();
        assertThat(lens.nudge(Way.UP)).isFalse();
        assertThat(sent).containsExactly(PREPARE);
        assertThat(lens.nudge(Way.LEFT)).isTrue();
        assertThat(sent).containsExactly(PREPARE, step(Hal.SHIFT_RIGHT)).inOrder();
    }

    /** The compensation moves the picture: it waits for the stop that went through. */
    @Test
    public void aLostStopIsSentAgainBeforeAnythingElse() throws Exception {
        lens.press(Way.RIGHT);
        lost = Hal.SHIFT_STOP;
        assertThrows(IOException.class, lens::stop);
        assertThat(lens.moving()).isTrue();
        assertThat(sent).containsExactly(PREPARE, move(Hal.SHIFT_RIGHT), move(Hal.SHIFT_STOP)).inOrder();
        lost = -1;
        assertThat(lens.stop()).isTrue();
        assertThat(lens.moving()).isFalse();
        assertThat(sent).containsExactly(PREPARE, move(Hal.SHIFT_RIGHT), move(Hal.SHIFT_STOP), move(Hal.SHIFT_STOP), SETTLE).inOrder();
    }
}
